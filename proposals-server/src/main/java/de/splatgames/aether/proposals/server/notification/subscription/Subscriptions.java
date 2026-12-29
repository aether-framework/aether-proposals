/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.proposals.server.notification.subscription;

import de.splatgames.aether.proposals.server.person.PersonId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores what people watch and answers who watches an item at which level.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A person has at most one subscription per item; {@link #choose} replaces it, {@link #unwatch} deletes it.</li>
 *   <li>{@link #watchFor} adds a subscription only where the person has none for the item, so an automatic watch
 *       never overrides a choice, muting included.</li>
 *   <li>The level that counts for a discussion is the most specific subscription: the discussion's, else its
 *       proposal's, else its project's ({@link #levels}).</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Thread-safe; every method is one statement in the caller's transaction, if there is one, and two writes for the
 * same item at the same time leave one row.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class Subscriptions {

    /**
     * The columns a {@link Subscription} is read from, with the project key.
     */
    @NotNull
    private static final String COLUMNS = "p.key, p.name, p.number_prefix, p.number_width, s.target, s.number, "
            + "s.level, s.origin, s.created_at, s.updated_at, "
            + "CASE s.target WHEN 'proposal' THEN (SELECT pr.title FROM proposal pr WHERE pr.project_id = s.project_id "
            + "AND pr.number = s.number) WHEN 'discussion' THEN (SELECT d.title FROM discussion d "
            + "WHERE d.project_id = s.project_id AND d.number = s.number) END AS title";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the store.
     *
     * @param database the database
     * @throws NullPointerException if {@code database} is {@code null}
     */
    public Subscriptions(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Sets the level a person chose for an item, replacing any subscription the person had for it.
     *
     * @param person  the person
     * @param project the project's id
     * @param target  what kind of item
     * @param number  the proposal or discussion number, 0 for the project
     * @param level   the level
     * @param at      when
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code number} does not fit the target
     */
    public void choose(@NotNull final PersonId person, @NotNull final UUID project, @NotNull final WatchTarget target,
                       final int number, @NotNull final WatchLevel level, @NotNull final Instant at) {
        Objects.requireNonNull(level, "level");
        checkNumber(target, number);
        this.database.sql("INSERT INTO notification_subscription (person_id, project_id, target, number, level, "
                        + "origin, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, 'chosen', ?, ?) "
                        + "ON CONFLICT (person_id, project_id, target, number) DO UPDATE SET level = EXCLUDED.level, "
                        + "origin = 'chosen', updated_at = EXCLUDED.updated_at")
                .params(person.value(), Objects.requireNonNull(project, "project"), target.code(), number,
                        level.code(), Timestamp.from(at), Timestamp.from(at))
                .update();
    }

    /**
     * Watches an item for a person at level {@link WatchLevel#ALL}, unless the person already has a subscription for
     * it, chosen or not.
     *
     * @param person  the person
     * @param project the project's id
     * @param target  what kind of item
     * @param number  the proposal or discussion number, 0 for the project
     * @param origin  why the person watches it
     * @param at      when
     * @return {@code true} if a subscription was added
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code number} does not fit the target, or {@code origin} is
     *                                  {@link WatchOrigin#CHOSEN}
     */
    public boolean watchFor(@NotNull final PersonId person, @NotNull final UUID project,
                            @NotNull final WatchTarget target, final int number, @NotNull final WatchOrigin origin,
                            @NotNull final Instant at) {
        return this.watchFor(person, project, target, number, origin, WatchLevel.ALL, at);
    }

    /**
     * Watches an item for a person at a given level, unless the person already has a subscription for it, chosen or
     * not; a muted item stays muted.
     *
     * @param person  the person
     * @param project the project's id
     * @param target  what kind of item
     * @param number  the proposal or discussion number, 0 for the project
     * @param origin  why the person watches it
     * @param level   the level to watch it at, {@link WatchLevel#ALL} or {@link WatchLevel#IMPORTANT}
     * @param at      when
     * @return {@code true} if a subscription was added
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code number} does not fit the target, {@code origin} is
     *                                  {@link WatchOrigin#CHOSEN} or {@code level} is {@link WatchLevel#NONE}
     */
    public boolean watchFor(@NotNull final PersonId person, @NotNull final UUID project,
                            @NotNull final WatchTarget target, final int number, @NotNull final WatchOrigin origin,
                            @NotNull final WatchLevel level, @NotNull final Instant at) {
        if (Objects.requireNonNull(level, "level") == WatchLevel.NONE) {
            throw new IllegalArgumentException("nobody is muted for somebody");
        }
        if (Objects.requireNonNull(origin, "origin") == WatchOrigin.CHOSEN) {
            throw new IllegalArgumentException("a chosen level is set with choose, not watched for somebody");
        }
        checkNumber(target, number);
        return this.database.sql("INSERT INTO notification_subscription (person_id, project_id, target, number, level, "
                        + "origin, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
                .params(person.value(), Objects.requireNonNull(project, "project"), target.code(), number,
                        level.code(), origin.code(), Timestamp.from(at), Timestamp.from(at))
                .update() == 1;
    }

    /**
     * Stops watching an item: deletes the person's subscription for it. The person is still told about it through a
     * subscription of a wider item, and is watched for again when they next post in it or are mentioned in it.
     *
     * @param person  the person
     * @param project the project's id
     * @param target  what kind of item
     * @param number  the proposal or discussion number, 0 for the project
     * @return {@code true} if there was a subscription
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean unwatch(@NotNull final PersonId person, @NotNull final UUID project,
                           @NotNull final WatchTarget target, final int number) {
        return this.database.sql("DELETE FROM notification_subscription WHERE person_id = ? AND project_id = ? "
                        + "AND target = ? AND number = ?")
                .params(person.value(), Objects.requireNonNull(project, "project"), target.code(), number)
                .update() == 1;
    }

    /**
     * Returns a person's subscription for one item.
     *
     * @param person  the person
     * @param project the project's id
     * @param target  what kind of item
     * @param number  the proposal or discussion number, 0 for the project
     * @return the subscription, empty if the person has none for the item
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<Subscription> find(@NotNull final PersonId person, @NotNull final UUID project,
                                       @NotNull final WatchTarget target, final int number) {
        return this.database.sql("SELECT " + COLUMNS + " FROM notification_subscription s JOIN project p "
                        + "ON p.id = s.project_id WHERE s.person_id = ? AND s.project_id = ? AND s.target = ? "
                        + "AND s.number = ?")
                .params(person.value(), Objects.requireNonNull(project, "project"), target.code(), number)
                .query(Subscriptions::map).optional();
    }

    /**
     * Returns every subscription of a person, by project key, then target, then number.
     *
     * @param person the person
     * @return the subscriptions
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<Subscription> of(@NotNull final PersonId person) {
        return List.copyOf(this.database.sql("SELECT " + COLUMNS + " FROM notification_subscription s JOIN project p "
                        + "ON p.id = s.project_id WHERE s.person_id = ? ORDER BY p.key, CASE s.target "
                        + "WHEN 'project' THEN 0 WHEN 'proposal' THEN 1 ELSE 2 END, s.number")
                .param(person.value()).query(Subscriptions::map).list());
    }

    /**
     * Returns the level that counts for each person with a subscription that covers a discussion: the discussion's
     * own, else its proposal's, else its project's.
     *
     * @param project    the project's id
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null} for a general topic
     * @return the levels by person, ordered by the person's id
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public @Unmodifiable Map<PersonId, WatchLevel> levels(@NotNull final UUID project, final int discussion,
                                                          @Nullable final Integer proposal) {
        final Map<PersonId, WatchLevel> levels = new TreeMap<>(Comparator.comparing(PersonId::value));
        this.covering(project, discussion, proposal).forEach((person, covering) -> levels.put(person,
                covering.level()));
        return Collections.unmodifiableMap(levels);
    }

    /**
     * Returns the subscription that counts for each person with one that covers a discussion, as
     * {@link #levels} picks it, with what it is about.
     *
     * @param project    the project's id
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null} for a general topic
     * @return the subscriptions that count, by person, ordered by the person's id
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public @Unmodifiable Map<PersonId, Covering> covering(@NotNull final UUID project, final int discussion,
                                                          @Nullable final Integer proposal) {
        final Map<PersonId, Covering> best = new TreeMap<>(Comparator.comparing(PersonId::value));
        this.database.sql("SELECT person_id, target, level FROM notification_subscription WHERE project_id = ? "
                        + "AND (target = 'project' OR (target = 'discussion' AND number = ?) "
                        + "OR (target = 'proposal' AND number = ?))")
                .params(Objects.requireNonNull(project, "project"), discussion, proposal == null ? -1 : proposal)
                .query((row, index) -> new Covering(PersonId.of(row.getObject("person_id", UUID.class)),
                        WatchTarget.fromCode(row.getString("target")), WatchLevel.fromCode(row.getString("level"))))
                .list()
                .forEach(covering -> best.merge(covering.person(), covering,
                        (one, other) -> one.target().specificity() >= other.target().specificity() ? one : other));
        return Collections.unmodifiableMap(best);
    }

    /**
     * Tells whether the item a watch would name exists.
     *
     * @param project the project's id
     * @param target  the target
     * @param number  the proposal or discussion number; 0 for the project
     * @return {@code true} if the project, the proposal or the discussion exists
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public boolean exists(@NotNull final UUID project, @NotNull final WatchTarget target, final int number) {
        Objects.requireNonNull(project, "project");
        return switch (Objects.requireNonNull(target, "target")) {
            case PROJECT -> number == 0;
            case PROPOSAL -> number >= 1 && this.database.sql("SELECT count(*) FROM proposal WHERE project_id = ? "
                    + "AND number = ?").params(project, number).query(Integer.class).single() > 0;
            case DISCUSSION -> number >= 1 && this.database.sql("SELECT count(*) FROM discussion "
                    + "WHERE project_id = ? AND number = ?").params(project, number).query(Integer.class).single() > 0;
        };
    }

    /**
     * Checks that a number fits its target.
     *
     * @param target the target
     * @param number the number
     * @throws NullPointerException     if {@code target} is {@code null}
     * @throws IllegalArgumentException if a project's number is not 0, or another number is below 1
     */
    private static void checkNumber(@NotNull final WatchTarget target, final int number) {
        if ((Objects.requireNonNull(target, "target") == WatchTarget.PROJECT) != (number == 0) || number < 0) {
            throw new IllegalArgumentException("a project is watched with number 0, a proposal or discussion with "
                    + "its number from 1; got " + target.code() + " " + number);
        }
    }

    /**
     * Reads a subscription from a row.
     *
     * @param row   the row
     * @param index the row's index
     * @return the subscription
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Subscription map(@NotNull final ResultSet row, final int index) throws SQLException {
        final WatchTarget target = WatchTarget.fromCode(row.getString("target"));
        final int number = row.getInt("number");
        final String label = target == WatchTarget.PROPOSAL ? row.getString("number_prefix") + "-"
                + String.format(Locale.ROOT, "%0" + row.getInt("number_width") + "d", number) : null;
        return new Subscription(row.getString("key"), row.getString("name"), target, number, label,
                row.getString("title"), WatchLevel.fromCode(row.getString("level")),
                WatchOrigin.fromCode(row.getString("origin")), row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }

    /**
     * One subscription row that covers a discussion.
     *
     * <p>Immutable and thread-safe.
     *
     * @param person the person
     * @param target what it is about
     * @param level  its level
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Covering(@NotNull PersonId person, @NotNull WatchTarget target, @NotNull WatchLevel level) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Covering {
            Objects.requireNonNull(person, "person");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(level, "level");
        }
    }
}
