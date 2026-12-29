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

package de.splatgames.aether.proposals.server.notification.delivery;

import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEventRecorder;
import de.splatgames.aether.proposals.server.notification.subscription.Subscriptions;
import de.splatgames.aether.proposals.server.notification.subscription.WatchOrigin;
import de.splatgames.aether.proposals.server.notification.subscription.WatchTarget;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Writes every discussion event into the notification journal, in the transaction of the change that raised it, and
 * wakes the {@link NotificationWorker} once that transaction committed.
 *
 * <p>The journal row commits with the change or rolls back with it, so no committed change loses its notifications
 * however the server stops afterwards: the worker reads the journal when it starts again. Besides the row, only the
 * actor's own watch is written on the request's thread: whoever posts or decides watches the proposal or topic from
 * that commit on, so the watch they see right after acting is already the server's, never one the worker sets a
 * moment later. A watch the person has there already stays as it is.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class EventJournal implements DiscussionEventRecorder {

    /**
     * The columns an event is read from.
     */
    @NotNull
    static final String COLUMNS = "id, kind, project, discussion, proposal, post, actor, actor_kind, agent, "
            + "happened_at, post_id, reply_to, username, mentioned, overruled, revision, state_from, state_to, "
            + "note, told, granted, attempts";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Tells the time a written event is due.
     */
    @NotNull
    private final Clock clock;

    /**
     * The worker to wake, looked up late since it needs the delivery that needs nothing of this.
     */
    @NotNull
    private final ObjectProvider<NotificationWorker> worker;

    /**
     * The watches, for the actor's own.
     */
    @NotNull
    private final Subscriptions subscriptions;

    /**
     * Creates the journal.
     *
     * @param database the database
     * @param clock    tells the time
     * @param worker        the worker to wake
     * @param subscriptions the watches, for the actor's own
     * @throws NullPointerException if an argument is {@code null}
     */
    public EventJournal(@NotNull final JdbcClient database, @NotNull final Clock clock,
                        @NotNull final ObjectProvider<NotificationWorker> worker,
                        @NotNull final Subscriptions subscriptions) {
        this.database = Objects.requireNonNull(database, "database");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions");
    }

    /**
     * Writes an event into the journal and wakes the worker after the commit, or at once without a transaction. A
     * new post or a decision also makes its actor watch the proposal or topic, unless they have a watch there.
     *
     * @param event the event
     * @throws NullPointerException if {@code event} is {@code null}
     */
    @Override
    public void record(@NotNull final DiscussionEvent event) {
        Objects.requireNonNull(event, "event");
        UUID postId = null;
        Integer replyTo = null;
        String username = null;
        UUID mentioned = null;
        Boolean overruled = null;
        Integer revision = null;
        String from = null;
        String to = null;
        String note = null;
        String[] told = null;
        String[] granted = null;
        final String kind;
        WatchOrigin own = null;
        switch (event) {
            case DiscussionEvent.PostCreated created -> {
                kind = "post";
                own = WatchOrigin.POSTED;
                postId = created.postId();
                replyTo = created.replyTo();
            }
            case DiscussionEvent.Mentioned mention -> {
                kind = "mention";
                username = mention.username();
                mentioned = mention.person() == null ? null : mention.person().value();
            }
            case DiscussionEvent.Quoted quote -> {
                kind = "quote";
                replyTo = quote.quoted();
                mentioned = quote.person().value();
            }
            case DiscussionEvent.ConcernRaised raised -> kind = "concern";
            case DiscussionEvent.ConcernResolved resolved -> {
                kind = "resolved";
                overruled = resolved.overruled();
                revision = resolved.revision();
            }
            case DiscussionEvent.DecisionMade decided -> {
                kind = "decision";
                own = WatchOrigin.DECIDED;
                from = decided.from();
                to = decided.to();
                revision = decided.revision();
            }
            case DiscussionEvent.MoveAsked asked -> {
                kind = "ask";
                mentioned = asked.person().value();
                from = asked.from();
                to = asked.to();
                note = asked.note();
            }
            case DiscussionEvent.AskDeclined declined -> {
                kind = "ask-declined";
                mentioned = declined.person().value();
                from = declined.from();
                to = declined.to();
                note = declined.note();
            }
            case DiscussionEvent.StateMoved moved -> {
                kind = "moved";
                from = moved.from();
                to = moved.to();
                note = moved.note();
                told = ids(moved.told());
                granted = ids(moved.granted());
            }
            case DiscussionEvent.PostAnswered answered -> {
                kind = "answered";
                mentioned = answered.person().value();
                revision = answered.revision();
                note = answered.note();
            }
            case DiscussionEvent.PositionTaken taken -> {
                kind = "position";
                to = taken.stance();
                revision = taken.revision();
                note = taken.note();
                told = ids(taken.told());
            }
            case DiscussionEvent.VersionPublished published -> {
                kind = "version";
                revision = published.revision();
                note = published.note();
                told = ids(published.told());
            }
        }
        this.database.sql("INSERT INTO notification_event (kind, project, discussion, proposal, post, actor, "
                        + "actor_kind, agent, happened_at, post_id, reply_to, username, mentioned, overruled, "
                        + "revision, state_from, state_to, note, told, granted, next_try_at) "
                        + "VALUES (:kind, :project, :discussion, :proposal, :post, :actor, :actorKind, :agent, :at, "
                        + ":postId, :replyTo, :username, :mentioned, :overruled, :revision, :from, :to, :note, "
                        + "CAST(:told AS uuid[]), CAST(:granted AS uuid[]), :due)")
                .param("kind", kind).param("project", event.project()).param("discussion", event.discussion())
                .param("proposal", event.proposal()).param("post", event.post())
                .param("actor", event.actor().person().value()).param("actorKind", event.actor().kind().name())
                .param("agent", event.actor().agent()).param("at", Timestamp.from(event.at()))
                .param("postId", postId).param("replyTo", replyTo).param("username", username)
                .param("mentioned", mentioned).param("overruled", overruled).param("revision", revision)
                .param("from", from).param("to", to).param("note", note).param("told", told)
                .param("granted", granted).param("due", Timestamp.from(this.clock.instant()))
                .update();
        if (own != null) {
            this.watchOwn(event, own);
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new Wake(this));
        } else {
            this.wake();
        }
    }

    /**
     * Makes the actor of an event watch its proposal or topic in the event's transaction, unless they have a watch
     * there; the worker's own attempt later finds the watch and leaves it.
     *
     * @param event  the event
     * @param origin how the actor took part
     */
    private void watchOwn(@NotNull final DiscussionEvent event, @NotNull final WatchOrigin origin) {
        final Optional<UUID> project = this.database.sql("SELECT id FROM project WHERE key = ? AND deleted_at IS NULL")
                .param(event.project()).query(UUID.class).optional();
        if (project.isEmpty()) {
            return;
        }
        final WatchTarget target = event.proposal() == null ? WatchTarget.DISCUSSION : WatchTarget.PROPOSAL;
        final int number = event.proposal() == null ? event.discussion() : event.proposal();
        this.subscriptions.watchFor(event.actor().person(), project.get(), target, number, origin, event.at());
    }

    /**
     * Wakes the worker, if there is one.
     */
    private void wake() {
        final NotificationWorker found = this.worker.getIfAvailable();
        if (found != null) {
            found.kick();
        }
    }

    /**
     * Wakes the worker once the raising transaction committed.
     *
     * @param journal the journal whose worker is woken
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Wake(@NotNull EventJournal journal) implements TransactionSynchronization {

        /**
         * Wakes the worker.
         */
        @Override
        public void afterCommit() {
            this.journal.wake();
        }
    }

    /**
     * Reads an event of the journal back.
     *
     * @param row   a row with the {@link #COLUMNS}
     * @param index the row number
     * @return the event with its journal id
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    static Journaled read(@NotNull final ResultSet row, final int index) throws SQLException {
        final String project = row.getString("project");
        final int discussion = row.getInt("discussion");
        final Integer proposal = row.getObject("proposal", Integer.class);
        final int post = row.getInt("post");
        final PersonId person = PersonId.of(row.getObject("actor", UUID.class));
        final Actor actor = ActorKind.valueOf(row.getString("actor_kind")) == ActorKind.AGENT
                ? Actor.agent(person, Objects.requireNonNull(row.getString("agent"), "agent"))
                : Actor.person(person);
        final Instant at = row.getTimestamp("happened_at").toInstant();
        final Integer revision = row.getObject("revision", Integer.class);
        final DiscussionEvent event = switch (row.getString("kind")) {
            case "post" -> new DiscussionEvent.PostCreated(project, discussion, proposal, post, actor, at,
                    row.getObject("post_id", UUID.class), row.getObject("reply_to", Integer.class));
            case "mention" -> {
                final UUID mentioned = row.getObject("mentioned", UUID.class);
                yield new DiscussionEvent.Mentioned(project, discussion, proposal, post, actor, at,
                        row.getString("username"), mentioned == null ? null : PersonId.of(mentioned));
            }
            case "quote" -> new DiscussionEvent.Quoted(project, discussion, proposal, post, actor, at,
                    row.getInt("reply_to"), PersonId.of(Objects.requireNonNull(row.getObject("mentioned", UUID.class),
                            "mentioned")));
            case "concern" -> new DiscussionEvent.ConcernRaised(project, discussion, proposal, post, actor, at);
            case "resolved" -> new DiscussionEvent.ConcernResolved(project, discussion, proposal, post, actor, at,
                    row.getBoolean("overruled"), revision);
            case "decision" -> new DiscussionEvent.DecisionMade(project, discussion, proposal, post, actor, at,
                    row.getString("state_from"), row.getString("state_to"), revision == null ? 0 : revision);
            case "ask" -> new DiscussionEvent.MoveAsked(project, discussion, Objects.requireNonNull(proposal,
                    "proposal"), post, actor, at, row.getString("state_from"), row.getString("state_to"),
                    PersonId.of(Objects.requireNonNull(row.getObject("mentioned", UUID.class), "mentioned")),
                    row.getString("note"));
            case "ask-declined" -> new DiscussionEvent.AskDeclined(project, discussion, Objects.requireNonNull(
                    proposal, "proposal"), post, actor, at, row.getString("state_from"), row.getString("state_to"),
                    PersonId.of(Objects.requireNonNull(row.getObject("mentioned", UUID.class), "mentioned")),
                    row.getString("note"));
            case "moved" -> new DiscussionEvent.StateMoved(project, discussion, Objects.requireNonNull(proposal,
                    "proposal"), post, actor, at, row.getString("state_from"), row.getString("state_to"),
                    row.getString("note"), people(row.getArray("told")), people(row.getArray("granted")));
            case "answered" -> new DiscussionEvent.PostAnswered(project, discussion, Objects.requireNonNull(proposal,
                    "proposal"), post, actor, at, revision == null ? 1 : revision, row.getString("note"),
                    PersonId.of(Objects.requireNonNull(row.getObject("mentioned", UUID.class), "mentioned")));
            case "position" -> new DiscussionEvent.PositionTaken(project, discussion, Objects.requireNonNull(
                    proposal, "proposal"), post, actor, at, row.getString("state_to"), revision == null ? 1 : revision,
                    row.getString("note"), people(row.getArray("told")));
            case "version" -> new DiscussionEvent.VersionPublished(project, discussion, Objects.requireNonNull(
                    proposal, "proposal"), post, actor, at, revision == null ? 1 : revision, row.getString("note"),
                    people(row.getArray("told")));
            default -> throw new SQLException("unknown kind of notification event");
        };
        return new Journaled(row.getLong("id"), event, row.getInt("attempts"));
    }

    /**
     * Writes people as the text of a {@code uuid[]} parameter.
     *
     * @param people the people
     * @return their ids as text
     */
    @NotNull
    private static String[] ids(@NotNull final List<PersonId> people) {
        return people.stream().map(person -> person.value().toString()).toArray(String[]::new);
    }

    /**
     * Reads people from a {@code uuid[]} column.
     *
     * @param column the column's value, or {@code null}
     * @return the people, empty for {@code null}
     * @throws SQLException if the array cannot be read
     */
    @NotNull
    private static List<PersonId> people(@Nullable final Array column) throws SQLException {
        if (column == null) {
            return List.of();
        }
        final List<PersonId> people = new ArrayList<>();
        for (final Object id : (Object[]) column.getArray()) {
            people.add(PersonId.of(id instanceof UUID uuid ? uuid : UUID.fromString(id.toString())));
        }
        return people;
    }

    /**
     * An event as the journal holds it.
     *
     * @param id       its journal id
     * @param event    the event
     * @param attempts how often expanding it failed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Journaled(long id, @NotNull DiscussionEvent event, int attempts) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if {@code event} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Journaled {
            Objects.requireNonNull(event, "event");
        }
    }
}
