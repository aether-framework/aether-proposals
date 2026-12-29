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

package de.splatgames.aether.proposals.server.discussion.review;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores review rounds and their extensions.
 *
 * <p>The database keeps at most one open round per discussion and refuses to change or delete an extension. The class
 * is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ReviewRepository {

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the repository.
     *
     * @param database the database
     * @throws NullPointerException if {@code database} is {@code null}
     */
    public ReviewRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Stores a new round.
     *
     * @param discussion the discussion, locked by the caller
     * @param postSeq    the number of the announcement post, or {@code null} for a round opened by itself
     * @param revision   the version under review, or {@code null} if none is published
     * @param openedAt   when
     * @param openedBy   who, and the agent that acted for them
     * @param endsOn     the last day
     * @return the number of the new round
     * @throws NullPointerException if {@code discussion}, {@code openedAt}, {@code openedBy} or {@code endsOn} is
     *                              {@code null}
     */
    public int insert(@NotNull final UUID discussion, @Nullable final Integer postSeq,
                      @Nullable final Integer revision, @NotNull final Instant openedAt,
                      @NotNull final Actor openedBy, @NotNull final LocalDate endsOn) {
        return this.database.sql("INSERT INTO review_round (discussion_id, round, post_seq, revision, opened_at, "
                        + "opened_by, actor_kind, agent, agent_token, ends_on) VALUES (?, (SELECT coalesce(max(round), "
                        + "0) + 1 FROM review_round WHERE discussion_id = ?), ?, ?, ?, ?, ?, ?, ?, ?) RETURNING round")
                .params(Objects.requireNonNull(discussion, "discussion"), discussion, postSeq, revision,
                        Timestamp.from(openedAt), openedBy.person().value(), openedBy.kind().code(),
                        openedBy.agent(), openedBy.token(), Date.valueOf(endsOn))
                .query(Integer.class).single();
    }

    /**
     * Returns every proposal of a project that has a discussion, with its state and whether the discussion has an
     * open round, for bringing the rounds in step with the states.
     *
     * @param project the project
     * @return every proposal of the project with a discussion, by number
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Standing> standings(@NotNull final UUID project) {
        return this.database.sql("SELECT p.id, p.number, p.state, p.state_entered_at, p.head_revision, d.id AS "
                        + "discussion_id, EXISTS (SELECT 1 FROM review_round r WHERE r.discussion_id = d.id AND NOT "
                        + "r.closed) AS has_open FROM proposal p JOIN discussion d ON d.proposal_id = p.id "
                        + "WHERE p.project_id = ? ORDER BY p.number")
                .param(Objects.requireNonNull(project, "project"))
                .query((row, index) -> new Standing(row.getObject("id", UUID.class), row.getInt("number"),
                        row.getString("state"), row.getTimestamp("state_entered_at").toInstant(),
                        row.getInt("head_revision"), row.getObject("discussion_id", UUID.class),
                        row.getBoolean("has_open")))
                .list();
    }

    /**
     * Returns the state of the proposal a discussion belongs to.
     *
     * @param discussion the discussion
     * @return the state's key and when the proposal entered it; empty for a topic
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    public Optional<Entered> entered(@NotNull final UUID discussion) {
        return this.database.sql("SELECT p.state, p.state_entered_at FROM discussion d JOIN proposal p "
                        + "ON p.id = d.proposal_id WHERE d.id = ?")
                .param(Objects.requireNonNull(discussion, "discussion"))
                .query((row, index) -> new Entered(row.getString("state"),
                        row.getTimestamp("state_entered_at").toInstant()))
                .optional();
    }

    /**
     * Closes the open round of a discussion, if there is one.
     *
     * @param discussion the discussion, locked by the caller
     * @return whether a round was closed
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    public boolean closeOpen(@NotNull final UUID discussion) {
        return this.database.sql("UPDATE review_round SET closed = true WHERE discussion_id = ? AND NOT closed")
                .param(Objects.requireNonNull(discussion, "discussion")).update() > 0;
    }

    /**
     * Moves the last day of a round and records the extension.
     *
     * @param discussion the discussion, locked by the caller
     * @param round      the round
     * @param extension  the extension
     * @param proposal   the proposal whose trail holds the extension's line
     * @throws NullPointerException if an argument is {@code null}
     */
    public void extend(@NotNull final UUID discussion, final int round, @NotNull final ReviewExtension extension,
                       @NotNull final UUID proposal) {
        this.database.sql("INSERT INTO review_extension (discussion_id, round, seq, old_ends_on, new_ends_on, at, "
                        + "actor_id, actor_kind, agent, agent_token, reason, proposal_id, trail_seq) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(Objects.requireNonNull(discussion, "discussion"), round, extension.seq(),
                        Date.valueOf(extension.oldEndsOn()), Date.valueOf(extension.newEndsOn()),
                        Timestamp.from(extension.at()), extension.actor().person().value(),
                        extension.actor().kind().code(), extension.actor().agent(), extension.actor().token(),
                        extension.reason(),
                        Objects.requireNonNull(proposal, "proposal"), extension.trailSeq())
                .update();
        this.database.sql("UPDATE review_round SET ends_on = ? WHERE discussion_id = ? AND round = ?")
                .params(Date.valueOf(extension.newEndsOn()), discussion, round).update();
    }

    /**
     * Returns the rounds of a discussion with their extensions.
     *
     * @param discussion the discussion
     * @return the rounds, oldest first
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ReviewRound> list(@NotNull final UUID discussion) {
        Objects.requireNonNull(discussion, "discussion");
        final List<Row> rows = this.database.sql("SELECT round, post_seq, revision, opened_at, opened_by, actor_kind, "
                        + "agent, agent_token, ends_on, closed FROM review_round WHERE discussion_id = ? ORDER BY "
                        + "round")
                .param(discussion).query(ReviewRepository::row).list();
        return rows.stream().map(row -> new ReviewRound(discussion, row.round(), row.postSeq(), row.revision(),
                row.openedAt(), row.openedBy(), row.endsOn(), null, row.closed(),
                this.extensions(discussion, row.round()))).toList();
    }

    /**
     * Returns the open round of a discussion.
     *
     * @param discussion the discussion
     * @return the open round, empty if none is open
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    public Optional<ReviewRound> open(@NotNull final UUID discussion) {
        return this.list(discussion).stream().filter(round -> !round.closed()).findFirst();
    }

    /**
     * Returns the extensions of a round.
     *
     * @param discussion the discussion
     * @param round      the round
     * @return the extensions, oldest first
     */
    @NotNull
    @Unmodifiable
    private List<ReviewExtension> extensions(@NotNull final UUID discussion, final int round) {
        return this.database.sql("SELECT seq, old_ends_on, new_ends_on, at, actor_id, actor_kind, agent, "
                        + "agent_token, reason, trail_seq FROM review_extension WHERE discussion_id = ? AND round = "
                        + "? ORDER BY seq")
                .params(discussion, round)
                .query((row, index) -> new ReviewExtension(row.getInt("seq"),
                        row.getDate("old_ends_on").toLocalDate(), row.getDate("new_ends_on").toLocalDate(),
                        row.getTimestamp("at").toInstant(), new Actor(new PersonId(row.getObject("actor_id",
                        UUID.class)), ActorKind.fromCode(row.getString("actor_kind")), row.getString("agent"),
                        row.getObject("agent_token", UUID.class)), row.getString("reason"), row.getInt("trail_seq")))
                .list();
    }

    /**
     * Maps a row of a round.
     *
     * @param row   the row
     * @param index its number
     * @return the row's values
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Row row(@NotNull final ResultSet row, final int index) throws SQLException {
        return new Row(row.getInt("round"), row.getObject("post_seq", Integer.class),
                row.getObject("revision", Integer.class), row.getTimestamp("opened_at").toInstant(),
                new Actor(new PersonId(row.getObject("opened_by", UUID.class)),
                        ActorKind.fromCode(row.getString("actor_kind")), row.getString("agent"),
                        row.getObject("agent_token", UUID.class)),
                row.getDate("ends_on").toLocalDate(), row.getBoolean("closed"));
    }

    /**
     * The columns of a round, before its extensions are read.
     *
     * @param round    the number
     * @param postSeq  the announcement post, or {@code null}
     * @param revision the version, or {@code null}
     * @param openedAt when
     * @param openedBy who
     * @param endsOn   the last day
     * @param closed   whether it is over
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(int round, @Nullable Integer postSeq, @Nullable Integer revision, @NotNull Instant openedAt,
                       @NotNull Actor openedBy, @NotNull LocalDate endsOn, boolean closed) {
    }

    /**
     * A proposal and whether its discussion has an open round.
     *
     * @param proposal   the proposal's identifier
     * @param number     its number
     * @param state      the key of its state
     * @param enteredAt  when it entered that state
     * @param head       its newest published version, 0 for none
     * @param discussion its discussion's identifier
     * @param hasOpen    whether the discussion has an open round
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Standing(@NotNull UUID proposal, int number, @NotNull String state, @NotNull Instant enteredAt,
                           int head, @NotNull UUID discussion, boolean hasOpen) {
    }

    /**
     * The state a proposal stands in, and since when.
     *
     * @param state     the key of the state
     * @param enteredAt when the proposal entered it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entered(@NotNull String state, @NotNull Instant enteredAt) {
    }
}
