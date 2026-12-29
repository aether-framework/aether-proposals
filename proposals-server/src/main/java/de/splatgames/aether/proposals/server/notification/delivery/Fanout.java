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
import de.splatgames.aether.proposals.server.discussion.event.Mentions;
import de.splatgames.aether.proposals.server.notification.Readers;
import de.splatgames.aether.proposals.server.notification.inbox.Fold;
import de.splatgames.aether.proposals.server.notification.inbox.Inbox;
import de.splatgames.aether.proposals.server.notification.inbox.InboxReason;
import de.splatgames.aether.proposals.server.notification.mail.EmailMode;
import de.splatgames.aether.proposals.server.notification.mail.Notice;
import de.splatgames.aether.proposals.server.notification.mail.NotificationMails;
import de.splatgames.aether.proposals.server.notification.mail.NotificationSettings;
import de.splatgames.aether.proposals.server.notification.mail.Recipient;
import de.splatgames.aether.proposals.server.notification.mail.SettingsStore;
import de.splatgames.aether.proposals.server.notification.subscription.Subscriptions;
import de.splatgames.aether.proposals.server.notification.subscription.WatchLevel;
import de.splatgames.aether.proposals.server.notification.subscription.WatchOrigin;
import de.splatgames.aether.proposals.server.notification.subscription.WatchTarget;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Delivers the events of the {@link EventJournal} to the people they concern; the {@link NotificationWorker} drives
 * it, never a request.
 *
 * <h2>Who is told</h2>
 * <ul>
 *   <li>A new post or a raised concern: everyone who watches the topic, the proposal or the project with the level
 *       {@link WatchLevel#ALL}; the most specific watch counts, so muting a proposal silences it in a watched
 *       project.</li>
 *   <li>A mention: the person mentioned, unless they muted the topic or the proposal; muting the whole project does
 *       not silence a mention by name.</li>
 *   <li>A quote of an earlier post: the author of the quoted post, by the same rule as a mention.</li>
 *   <li>A decision: everyone who watches with {@link WatchLevel#ALL} or {@link WatchLevel#IMPORTANT}.</li>
 *   <li>A resolved concern: as a new post, in the inbox only.</li>
 * </ul>
 * Nobody is told about their own action, also when an agent acted for them, and nobody who may not read the project
 * when the event is delivered.
 *
 * <h2>Watching by taking part</h2>
 * Who posts watches the proposal or topic from then on, so does who is mentioned in it and who decides it; authors of a
 * proposal watch it from the start. The person who creates a project, its first deciders and its members who write
 * watch the whole project ({@link de.splatgames.aether.proposals.server.notification.subscription.ProjectWatches}).
 * These watches never replace one the person chose, and nobody whose watch that counts here is muted starts watching
 * by being mentioned.
 *
 * <h2>Mail</h2>
 * Each person is mailed as they chose: at once, in the daily digest, or not at all; mentions and decisions can come at
 * once beside a digest, and so can quotes. A new post that also mentions or quotes the person or raises a concern is
 * mailed once, as the mention, the quote or the concern.
 *
 * <h2>Two steps, each safe to repeat</h2>
 * <ol>
 *   <li>{@link #expandDue} takes one event of the journal, makes people watch what they took part in, works out who
 *       is told and writes one delivery row per person, all in one transaction.</li>
 *   <li>{@link #deliverDue} takes a batch of delivery rows and, for each, folds the inbox entry, writes the mail and
 *       deletes the row in the same transaction, so each person is told exactly once. Settings, accounts and read
 *       access of the whole batch are read in a few queries, the actor's name once per event. If the batch fails, its
 *       rows are delivered one by one, each in its own transaction, so one person whose delivery fails never keeps
 *       the others waiting; the failing row is tried again after a growing pause and given up, with a log line,
 *       after {@value #MAX_ATTEMPTS} attempts.</li>
 * </ol>
 * Rows are claimed with {@code FOR UPDATE SKIP LOCKED}, so several servers share the work without telling anyone
 * twice, and in the order of event and person, so they lock in the same order.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class Fanout {

    /**
     * How often an event or a delivery is tried before it is given up.
     */
    static final int MAX_ATTEMPTS = 8;

    /**
     * The most delivery rows one transaction takes.
     */
    static final int BATCH = 200;

    /**
     * The pause after the first failure; it doubles with every further one.
     */
    @NotNull
    private static final Duration FIRST_PAUSE = Duration.ofSeconds(30);

    /**
     * The longest pause between two attempts.
     */
    @NotNull
    private static final Duration LONGEST_PAUSE = Duration.ofHours(1);

    /**
     * The log.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(Fanout.class);

    /**
     * The read access.
     */
    @NotNull
    private final Readers readers;

    /**
     * The watches.
     */
    @NotNull
    private final Subscriptions subscriptions;

    /**
     * The inbox.
     */
    @NotNull
    private final Inbox inbox;

    /**
     * The mail settings.
     */
    @NotNull
    private final SettingsStore settings;

    /**
     * The mail writer.
     */
    @NotNull
    private final NotificationMails mails;

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Runs every step in a transaction of its own.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells which rows are due.
     */
    @NotNull
    private final Clock clock;

    /**
     * Stores the projects' templates, to name states as people see them.
     */
    @NotNull
    private final TemplateStore templates;

    /**
     * Creates the delivery.
     *
     * @param readers       the read access
     * @param subscriptions the watches
     * @param inbox         the inbox
     * @param settings      the mail settings
     * @param mails         the mail writer
     * @param database      the database
     * @param transactions  the transaction manager
     * @param clock         tells which rows are due
     * @param templates     the projects' templates, to name states
     * @throws NullPointerException if an argument is {@code null}
     */
    public Fanout(@NotNull final Readers readers, @NotNull final Subscriptions subscriptions,
                  @NotNull final Inbox inbox, @NotNull final SettingsStore settings,
                  @NotNull final NotificationMails mails, @NotNull final JdbcClient database,
                  @NotNull final PlatformTransactionManager transactions, @NotNull final Clock clock,
                  @NotNull final TemplateStore templates) {
        this.readers = Objects.requireNonNull(readers, "readers");
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions");
        this.inbox = Objects.requireNonNull(inbox, "inbox");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.mails = Objects.requireNonNull(mails, "mails");
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.templates = Objects.requireNonNull(templates, "templates");
    }

    /**
     * Expands due events of the journal into delivery rows, one event per transaction.
     *
     * @param limit the most events to take
     * @return how many events were taken, whether they succeeded or not
     */
    public int expandDue(final int limit) {
        int taken = 0;
        while (taken < limit) {
            final AtomicLong claimed = new AtomicLong(-1);
            final AtomicInteger attempts = new AtomicInteger();
            try {
                final Boolean found = this.transactions.execute(status -> {
                    final Optional<EventJournal.Journaled> next = this.database.sql("SELECT " + EventJournal.COLUMNS
                                    + " FROM notification_event WHERE NOT expanded AND next_try_at <= ? "
                                    + "ORDER BY next_try_at, id LIMIT 1 FOR UPDATE SKIP LOCKED")
                            .param(Timestamp.from(this.clock.instant()))
                            .query(EventJournal::read).optional();
                    if (next.isEmpty()) {
                        return false;
                    }
                    claimed.set(next.get().id());
                    attempts.set(next.get().attempts());
                    this.expand(next.get());
                    return true;
                });
                if (!Boolean.TRUE.equals(found)) {
                    return taken;
                }
            } catch (final RuntimeException exception) {
                if (claimed.get() < 0) {
                    throw exception;
                }
                this.failEvent(claimed.get(), attempts.get(), exception);
            }
            taken++;
        }
        return taken;
    }

    /**
     * Delivers one batch of due delivery rows.
     *
     * @return how many rows were taken, whether they succeeded or not
     */
    public int deliverDue() {
        try {
            final Integer delivered = this.transactions.execute(status -> {
                final List<Due> claimed = this.claim(null);
                this.deliver(claimed);
                return claimed.size();
            });
            return delivered == null ? 0 : delivered;
        } catch (final RuntimeException exception) {
            LOGGER.debug("A batch of notifications failed; its people are told one by one", exception);
            return this.deliverOneByOne();
        }
    }

    /**
     * Delivers the due rows one per transaction, after a batch of them failed.
     *
     * @return how many rows were taken
     */
    private int deliverOneByOne() {
        final List<Due> due = this.database.sql("SELECT event_id, person_id, attempts FROM notification_delivery "
                        + "WHERE next_try_at <= ? ORDER BY event_id, person_id LIMIT ?")
                .params(Timestamp.from(this.clock.instant()), BATCH)
                .query((row, index) -> new Due(row.getLong("event_id"), PersonId.of(row.getObject("person_id",
                        UUID.class)), row.getInt("attempts"))).list();
        for (final Due one : due) {
            try {
                this.transactions.executeWithoutResult(status -> this.deliver(this.claim(one)));
            } catch (final RuntimeException exception) {
                this.failDelivery(one, exception);
            }
        }
        return due.size();
    }

    /**
     * Claims due delivery rows.
     *
     * @param only the one row to claim, or {@code null} for a batch
     * @return the claimed rows, ordered by event and person
     */
    @NotNull
    private List<Due> claim(@Nullable final Due only) {
        final List<Object> params = new ArrayList<>();
        params.add(Timestamp.from(this.clock.instant()));
        String sql = "SELECT event_id, person_id, attempts FROM notification_delivery WHERE next_try_at <= ? ";
        if (only != null) {
            sql += "AND event_id = ? AND person_id = ? ";
            params.add(only.event());
            params.add(only.person().value());
        }
        params.add(BATCH);
        return this.database.sql(sql + "ORDER BY event_id, person_id LIMIT ? FOR UPDATE SKIP LOCKED")
                .params(params)
                .query((row, index) -> new Due(row.getLong("event_id"), PersonId.of(row.getObject("person_id",
                        UUID.class)), row.getInt("attempts"))).list();
    }

    /**
     * Expands one event in the current transaction.
     *
     * @param journaled the event
     */
    private void expand(@NotNull final EventJournal.Journaled journaled) {
        final DiscussionEvent event = journaled.event();
        final Readers.Check check = this.readers.check();
        final Optional<Project> found = check.project(event.project());
        final Optional<Post> post = found.flatMap(project -> this.post(project, event));
        if (post.isEmpty()) {
            this.database.sql("DELETE FROM notification_event WHERE id = ?").param(journaled.id()).update();
            return;
        }
        final Project project = found.get();
        if (event instanceof DiscussionEvent.StateMoved || event instanceof DiscussionEvent.DecisionMade
                || event instanceof DiscussionEvent.AskDeclined) {
            // The asks the request entries tell of are closed: nobody waits for those people any more.
            this.inbox.settle(project.id(), event.discussion(), event.at());
        }
        final Map<PersonId, Subscriptions.Covering> covering = this.subscriptions.covering(project.id(),
                event.discussion(), event.proposal());
        final WatchTarget target = event.proposal() == null ? WatchTarget.DISCUSSION : WatchTarget.PROPOSAL;
        final int number = event.proposal() == null ? event.discussion() : event.proposal();
        final PersonId actor = event.actor().person();
        final InboxReason reason = reason(event, null);
        final List<PersonId> recipients = new ArrayList<>();
        switch (event) {
            case DiscussionEvent.PostCreated created when post.get().reasoned() -> {
                // The decision's or the position's own entry tells it with its outcome or stance and quotes this
                // post; the post is not told again, so nobody reads the same reason twice.
                this.database.sql("DELETE FROM notification_event WHERE id = ?").param(journaled.id()).update();
                return;
            }
            case DiscussionEvent.PostCreated created -> {
                this.watch(actor, project, target, number, WatchOrigin.POSTED, event, check);
                // An answer reaches the person answered as a mention does, whatever they chose short of muting.
                final PersonId answered = post.get().answered();
                if (answered != null && audible(covering.get(answered))) {
                    recipients.add(answered);
                }
            }
            case DiscussionEvent.DecisionMade decided -> this.watch(actor, project, target, number,
                    WatchOrigin.DECIDED, event, check);
            case DiscussionEvent.Mentioned mentioned when mentioned.person() != null -> {
                final Subscriptions.Covering counts = covering.get(mentioned.person());
                if (counts == null || counts.level() != WatchLevel.NONE) {
                    this.watch(mentioned.person(), project, target, number, WatchOrigin.MENTIONED, event, check);
                }
                if (audible(counts)) {
                    recipients.add(mentioned.person());
                }
            }
            case DiscussionEvent.Quoted quoted -> {
                final Subscriptions.Covering counts = covering.get(quoted.person());
                if (counts == null || counts.level() != WatchLevel.NONE || counts.target() == WatchTarget.PROJECT) {
                    recipients.add(quoted.person());
                }
            }
            case DiscussionEvent.MoveAsked asked -> {
                // An ask reaches the person asked as a mention does, whatever they chose short of muting.
                if (audible(covering.get(asked.person()))) {
                    recipients.add(asked.person());
                }
            }
            case DiscussionEvent.AskDeclined declined -> {
                if (audible(covering.get(declined.person()))) {
                    recipients.add(declined.person());
                }
            }
            case DiscussionEvent.StateMoved moved -> {
                // A move reaches the people whose ask it granted, its authors and those who act next as a mention
                // does, whatever they chose short of muting; followers below hear of it as of a decision.
                for (final PersonId person : moved.granted()) {
                    if (!recipients.contains(person) && audible(covering.get(person))) {
                        recipients.add(person);
                    }
                }
                for (final PersonId person : moved.told()) {
                    if (!recipients.contains(person) && audible(covering.get(person))) {
                        recipients.add(person);
                    }
                }
            }
            case DiscussionEvent.PostAnswered answered -> {
                if (audible(covering.get(answered.person()))) {
                    recipients.add(answered.person());
                }
            }
            case DiscussionEvent.PositionTaken taken -> {
                // Taking a position follows the proposal at the important level, so its holder hears of the next
                // version and the decision; a muted proposal stays muted, and a closer watch is never lowered.
                final Subscriptions.Covering held = covering.get(actor);
                if (held == null || held.level() == WatchLevel.IMPORTANT) {
                    this.watch(actor, project, target, number, WatchOrigin.POSITIONED, WatchLevel.IMPORTANT, event,
                            check);
                }
                // A position reaches the proposal's authors as a mention does, whatever they chose short of
                // muting; followers of everything below hear of it too.
                for (final PersonId person : taken.told()) {
                    if (!recipients.contains(person) && audible(covering.get(person))) {
                        recipients.add(person);
                    }
                }
            }
            case DiscussionEvent.VersionPublished published -> {
                // A new version reaches everyone who holds a position on the proposal as a mention does, whatever
                // they chose short of muting it; its followers below hear of it as of a decision.
                for (final PersonId person : published.told()) {
                    if (!recipients.contains(person) && audible(covering.get(person))) {
                        recipients.add(person);
                    }
                }
            }
            default -> {
                // Raising or resolving a concern follows a post, which already made its author watch.
            }
        }
        if (!(event instanceof DiscussionEvent.Mentioned) && !(event instanceof DiscussionEvent.Quoted)
                && (!reason.postless() || reason == InboxReason.DECISION || reason == InboxReason.MOVED
                || reason == InboxReason.POSITION || reason == InboxReason.VERSION)) {
            covering.forEach((person, counts) -> {
                if (!recipients.contains(person) && (counts.level() == WatchLevel.ALL
                        || (counts.level() == WatchLevel.IMPORTANT
                        && (reason == InboxReason.DECISION || reason == InboxReason.MOVED
                        || reason == InboxReason.VERSION)))) {
                    recipients.add(person);
                }
            });
        }
        recipients.removeIf(actor::equals);
        check.preload(recipients);
        final String[] told = recipients.stream().filter(person -> check.mayRead(person, project, event.proposal()))
                .map(person -> person.value().toString()).toArray(String[]::new);
        if (told.length == 0) {
            this.database.sql("DELETE FROM notification_event WHERE id = ?").param(journaled.id()).update();
            return;
        }
        this.database.sql("INSERT INTO notification_delivery (event_id, person_id, next_try_at) "
                        + "SELECT ?, person, ? FROM unnest(?::uuid[]) AS person ON CONFLICT DO NOTHING")
                .params(journaled.id(), Timestamp.from(this.clock.instant()), told).update();
        this.database.sql("UPDATE notification_event SET expanded = true WHERE id = ?").param(journaled.id()).update();
    }

    /**
     * Delivers claimed rows in the current transaction and deletes them.
     *
     * @param claimed the rows, ordered by event and person
     */
    private void deliver(@NotNull final List<Due> claimed) {
        if (claimed.isEmpty()) {
            return;
        }
        final Map<Long, List<PersonId>> byEvent = new LinkedHashMap<>();
        final Set<PersonId> people = new HashSet<>();
        for (final Due due : claimed) {
            byEvent.computeIfAbsent(due.event(), event -> new ArrayList<>()).add(due.person());
            people.add(due.person());
        }
        final Map<Long, DiscussionEvent> events = new HashMap<>();
        this.database.sql("SELECT " + EventJournal.COLUMNS + " FROM notification_event WHERE id = ANY(?::bigint[])")
                .param(byEvent.keySet().stream().map(String::valueOf).toArray(String[]::new))
                .query(EventJournal::read).list()
                .forEach(journaled -> events.put(journaled.id(), journaled.event()));
        final Set<PersonId> named = new HashSet<>(people);
        events.values().forEach(event -> named.add(event.actor().person()));
        final Map<PersonId, Person> accounts = this.accounts(named);
        final Map<PersonId, NotificationSettings> chosen = this.settings.ofAll(people);
        final Readers.Check check = this.readers.check();
        check.preload(people);
        for (final Map.Entry<Long, List<PersonId>> entry : byEvent.entrySet()) {
            final DiscussionEvent event = events.get(entry.getKey());
            if (event != null) {
                this.deliver(entry.getKey(), event, entry.getValue(), accounts, chosen, check);
            }
            this.database.sql("DELETE FROM notification_delivery WHERE event_id = ? AND person_id = ANY(?::uuid[])")
                    .params(entry.getKey(), entry.getValue().stream().map(person -> person.value().toString())
                            .toArray(String[]::new))
                    .update();
        }
        this.database.sql("DELETE FROM notification_event e WHERE e.id = ANY(?::bigint[]) AND e.expanded "
                        + "AND NOT EXISTS (SELECT 1 FROM notification_delivery d WHERE d.event_id = e.id)")
                .param(byEvent.keySet().stream().map(String::valueOf).toArray(String[]::new))
                .update();
    }

    /**
     * Tells the people of one event.
     *
     * @param id       the event's journal id
     * @param event    the event
     * @param people   who is told
     * @param accounts the accounts of the people and the actor
     * @param chosen   the settings of the people
     * @param check    the read access
     */
    private void deliver(final long id, @NotNull final DiscussionEvent event, @NotNull final List<PersonId> people,
                         @NotNull final Map<PersonId, Person> accounts,
                         @NotNull final Map<PersonId, NotificationSettings> chosen,
                         @NotNull final Readers.Check check) {
        final Optional<Project> found = check.project(event.project());
        final Optional<Post> loaded = found.flatMap(project -> this.post(project, event));
        if (loaded.isEmpty()) {
            return;
        }
        final Project project = found.get();
        final Post post = loaded.get();
        final Person actor = accounts.get(event.actor().person());
        final String actorName = (actor == null ? "@" + event.actor().person().value().toString().substring(0, 8)
                : actor.displayName()) + (event.actor().agent() == null ? "" : " (" + event.actor().agent() + ")");
        final Set<String> named = post.body() == null ? Set.of() : Mentions.in(post.body());
        for (final PersonId person : people) {
            if (person.equals(event.actor().person()) || !check.mayRead(person, project, event.proposal())) {
                continue;
            }
            this.notify(id, person, accounts.get(person), chosen.getOrDefault(person, NotificationSettings.DEFAULT),
                    project, post, event, reason(event, person), named, actorName);
        }
    }

    /**
     * Notifies one person of an event.
     *
     * @param id        the event's journal id
     * @param recipient who is told
     * @param account   their account, or {@code null} if there is none
     * @param chosen    what they chose
     * @param project   the project
     * @param post      the post the event is about
     * @param event     the event
     * @param reason    the reason of the event
     * @param named     the names the post mentions, in lower case
     * @param actorName the name of who acted, as a mail shows it
     */
    private void notify(final long id, @NotNull final PersonId recipient, @Nullable final Person account,
                        @NotNull final NotificationSettings chosen, @NotNull final Project project,
                        @NotNull final Post post, @NotNull final DiscussionEvent event,
                        @NotNull final InboxReason reason, @NotNull final Set<String> named,
                        @NotNull final String actorName) {
        final boolean mailNow = switch (chosen.email()) {
            case IMMEDIATE -> true;
            case DAILY -> reason.important() && chosen.importantImmediately();
            case OFF -> false;
        };
        final boolean digest = chosen.email() == EmailMode.DAILY && !mailNow;
        boolean mailed = false;
        final String[] states = this.states(project, event);
        if (mailNow && account != null && account.mailable() && this.worthAMail(account, post, event, named)) {
            final String item = event.proposal() == null ? "#" + event.discussion() + " " + post.title()
                    : project.formatNumber(event.proposal()) + " " + post.title();
            mailed = this.mails.immediate(new Recipient(recipient, Objects.requireNonNull(account.email()), chosen),
                    new Notice(reason, project.key(), project.name(), event.discussion(), event.proposal(),
                            event.post(), item.strip(), event.actor().person(), event.actor().agent(),
                            !reason.postless() || reason == InboxReason.DECISION ? post.visibleBody()
                                    : note(event), states == null ? null : states[0],
                            states == null ? null : states[1], version(event)),
                    actorName, project.id(), id + ":" + recipient.value());
        }
        this.inbox.fold(new Fold(recipient, project.id(), event.discussion(), event.proposal(), event.post(),
                !(event instanceof DiscussionEvent.ConcernResolved), reason, event.actor(), event.at(), digest,
                mailed, states == null ? null : states[0], states == null ? null : states[1], note(event),
                version(event)));
    }

    /**
     * Returns the names of the states an event moves between or asks for, as the project's template names them, which
     * its mail and its entry name instead of a post. A state the template no longer has is named by its key.
     *
     * @param project the project
     * @param event   the event
     * @return the state before and the state after or asked for, or {@code null} for an event about a post
     */
    @Nullable
    private String[] states(@NotNull final Project project, @NotNull final DiscussionEvent event) {
        final String[] keys = keys(event);
        if (keys == null) {
            return null;
        }
        final Optional<TemplateDefinition> template = this.templates.find(project.id(), project.templateVersion());
        final String[] names = new String[keys.length];
        for (int index = 0; index < keys.length; index++) {
            final String key = keys[index];
            if (key == null || event instanceof DiscussionEvent.PositionTaken) {
                // A stance is no state: it stays a code, which the reader's language words.
                names[index] = key;
                continue;
            }
            names[index] = template.flatMap(found -> found.findState(key)).map(StateDefinition::name).orElse(key);
        }
        return names;
    }

    /**
     * Returns the keys of the states an event moves between or asks for.
     *
     * @param event the event
     * @return the state before and the state after or asked for, for a position no state before and the stance code
     *         after, or {@code null} for an event about a post
     */
    @Nullable
    private static String[] keys(@NotNull final DiscussionEvent event) {
        return switch (event) {
            case DiscussionEvent.DecisionMade decided -> new String[] {decided.from(), decided.to()};
            case DiscussionEvent.MoveAsked asked -> new String[] {asked.from(), asked.to()};
            case DiscussionEvent.AskDeclined declined -> new String[] {declined.from(), declined.to()};
            case DiscussionEvent.StateMoved moved -> new String[] {moved.from(), moved.to()};
            case DiscussionEvent.PositionTaken taken -> new String[] {null, taken.stance()};
            default -> null;
        };
    }

    /**
     * Tells whether an event gets a mail of its own: a resolved concern does not, nor does a new post that another
     * event of the same post mails as a mention, a quote or a concern, nor a quote of a post that also mentions the
     * person.
     *
     * @param account the recipient's account
     * @param post    the post
     * @param event   the event
     * @param named   the names the post mentions, in lower case
     * @return {@code true} if the event is mailed
     */
    private boolean worthAMail(@NotNull final Person account, @NotNull final Post post,
                               @NotNull final DiscussionEvent event, @NotNull final Set<String> named) {
        if (event instanceof DiscussionEvent.ConcernResolved) {
            return false;
        }
        final boolean mentioned = named.contains(account.username().toLowerCase(Locale.ROOT));
        if (event instanceof DiscussionEvent.PostCreated) {
            return !post.concern() && !mentioned && !account.id().equals(post.quoted());
        }
        if (event instanceof DiscussionEvent.Quoted) {
            return !mentioned;
        }
        return true;
    }

    /**
     * Makes a person watch what they took part in, unless they have a watch there already.
     *
     * @param person  the person
     * @param project the project
     * @param target  the proposal or topic
     * @param number  its number
     * @param origin  how they took part
     * @param event   the event
     * @param check   the read access
     */
    private void watch(@NotNull final PersonId person, @NotNull final Project project,
                       @NotNull final WatchTarget target, final int number, @NotNull final WatchOrigin origin,
                       @NotNull final DiscussionEvent event, @NotNull final Readers.Check check) {
        this.watch(person, project, target, number, origin, WatchLevel.ALL, event, check);
    }

    /**
     * Watches an item for a person at a level, if the person may read the project.
     *
     * @param person  who watches
     * @param project the project
     * @param target  what kind of item
     * @param number  its number
     * @param origin  why
     * @param level   at which level
     * @param event   the event that makes the person watch
     * @param check   who may read
     */
    private void watch(@NotNull final PersonId person, @NotNull final Project project,
                       @NotNull final WatchTarget target, final int number, @NotNull final WatchOrigin origin,
                       @NotNull final WatchLevel level, @NotNull final DiscussionEvent event,
                       @NotNull final Readers.Check check) {
        if (check.mayRead(person, project, target == WatchTarget.PROPOSAL ? number : null)) {
            this.subscriptions.watchFor(person, project.id(), target, number, origin, level, event.at());
        }
    }

    /**
     * Records a failed expansion: the event waits longer, or is given up after the last attempt.
     *
     * @param id        the event's journal id
     * @param attempts  how often it failed before
     * @param exception the failure
     */
    private void failEvent(final long id, final int attempts, @NotNull final RuntimeException exception) {
        try {
            this.transactions.executeWithoutResult(status -> {
                if (attempts + 1 >= MAX_ATTEMPTS) {
                    LOGGER.warn("Working out who to notify of event {} failed {} times; it is given up", id,
                            MAX_ATTEMPTS, exception);
                    this.database.sql("DELETE FROM notification_event WHERE id = ?").param(id).update();
                } else {
                    LOGGER.debug("Working out who to notify of event {} failed; it is tried again", id, exception);
                    this.database.sql("UPDATE notification_event SET attempts = ?, next_try_at = ?, last_error = ? "
                                    + "WHERE id = ?")
                            .params(attempts + 1, Timestamp.from(this.clock.instant().plus(pause(attempts + 1))),
                                    exception.getClass().getSimpleName(), id)
                            .update();
                }
            });
        } catch (final RuntimeException failure) {
            LOGGER.warn("Recording the failure of event {} failed too; it is tried again", id, failure);
        }
    }

    /**
     * Records a failed delivery: the row waits longer, or is given up after the last attempt.
     *
     * @param due       the row
     * @param exception the failure
     */
    private void failDelivery(@NotNull final Due due, @NotNull final RuntimeException exception) {
        try {
            this.transactions.executeWithoutResult(status -> {
                if (due.attempts() + 1 >= MAX_ATTEMPTS) {
                    LOGGER.warn("Notifying a person of event {} failed {} times; it is given up", due.event(),
                            MAX_ATTEMPTS, exception);
                    this.database.sql("DELETE FROM notification_delivery WHERE event_id = ? AND person_id = ?")
                            .params(due.event(), due.person().value()).update();
                } else {
                    LOGGER.debug("Notifying a person of event {} failed; it is tried again", due.event(), exception);
                    this.database.sql("UPDATE notification_delivery SET attempts = ?, next_try_at = ?, "
                                    + "last_error = ? WHERE event_id = ? AND person_id = ?")
                            .params(due.attempts() + 1,
                                    Timestamp.from(this.clock.instant().plus(pause(due.attempts() + 1))),
                                    exception.getClass().getSimpleName(), due.event(), due.person().value())
                            .update();
                }
            });
        } catch (final RuntimeException failure) {
            LOGGER.warn("Recording a failed notification of event {} failed too", due.event(), failure);
        }
    }

    /**
     * Returns the pause after a number of failures in a row.
     *
     * @param failures the failures, at least 1
     * @return the pause
     */
    @NotNull
    static Duration pause(final int failures) {
        final Duration pause = FIRST_PAUSE.multipliedBy(1L << Math.min(failures - 1, 20));
        return pause.compareTo(LONGEST_PAUSE) > 0 ? LONGEST_PAUSE : pause;
    }

    /**
     * Reads the accounts of several people in one query.
     *
     * @param people the people
     * @return what a delivery needs of each account found
     */
    @NotNull
    private Map<PersonId, Person> accounts(@NotNull final Set<PersonId> people) {
        final Map<PersonId, Person> found = new HashMap<>();
        this.database.sql("SELECT id, username, display_name, email, state FROM account WHERE id = ANY(?::uuid[])")
                .param(people.stream().map(person -> person.value().toString()).toArray(String[]::new))
                .query((row, index) -> new Person(PersonId.of(row.getObject("id", UUID.class)),
                        row.getString("username"), row.getString("display_name"), row.getString("email"),
                        "ACTIVE".equals(row.getString("state"))))
                .list().forEach(person -> found.put(person.id(), person));
        return found;
    }

    /**
     * Returns why a person hears of an event.
     *
     * @param event  the event
     * @param person who is told, or {@code null} for the reason the event has for its followers
     * @return the reason
     */
    @NotNull
    private static InboxReason reason(@NotNull final DiscussionEvent event, @Nullable final PersonId person) {
        return switch (event) {
            case DiscussionEvent.PostCreated created -> InboxReason.ACTIVITY;
            case DiscussionEvent.ConcernRaised raised -> InboxReason.CONCERN;
            case DiscussionEvent.ConcernResolved resolved -> InboxReason.ACTIVITY;
            case DiscussionEvent.Mentioned mentioned -> InboxReason.MENTION;
            case DiscussionEvent.Quoted quoted -> InboxReason.QUOTE;
            case DiscussionEvent.DecisionMade decided -> InboxReason.DECISION;
            case DiscussionEvent.MoveAsked asked -> InboxReason.REQUEST;
            case DiscussionEvent.AskDeclined declined -> InboxReason.DECLINED;
            case DiscussionEvent.StateMoved moved -> person != null && moved.granted().contains(person)
                    ? InboxReason.GRANTED : InboxReason.MOVED;
            case DiscussionEvent.PostAnswered answered -> InboxReason.ANSWERED;
            case DiscussionEvent.PositionTaken taken -> InboxReason.POSITION;
            case DiscussionEvent.VersionPublished published -> InboxReason.VERSION;
        };
    }

    /**
     * Returns the reason or note an event without a post of its own carries, which its entry and mail quote instead
     * of a post.
     *
     * @param event the event
     * @return the note, or {@code null} for none or for an event about a post
     */
    @Nullable
    private static String note(@NotNull final DiscussionEvent event) {
        final String note = switch (event) {
            case DiscussionEvent.MoveAsked asked -> asked.note();
            case DiscussionEvent.AskDeclined declined -> declined.note();
            case DiscussionEvent.StateMoved moved -> moved.note();
            case DiscussionEvent.PostAnswered answered -> answered.note();
            case DiscussionEvent.PositionTaken taken -> taken.note();
            case DiscussionEvent.VersionPublished published -> published.note();
            default -> null;
        };
        return note == null || note.isBlank() ? null : note;
    }

    /**
     * Returns the version an answer or a position names.
     *
     * @param event the event
     * @return the version, or {@code null} for any other event
     */
    @Nullable
    private static Integer version(@NotNull final DiscussionEvent event) {
        return switch (event) {
            case DiscussionEvent.PostAnswered answered -> answered.revision();
            case DiscussionEvent.PositionTaken taken -> taken.revision();
            case DiscussionEvent.VersionPublished published -> published.revision();
            default -> null;
        };
    }

    /**
     * Tells whether a post addressed to a person reaches them, as a mention or an answer does: unless they muted the
     * proposal or topic itself. A muted project does not silence what is addressed to someone.
     *
     * @param counts the watch that covers the person there, or {@code null} for none
     * @return {@code true} if it reaches them
     */
    private static boolean audible(@Nullable final Subscriptions.Covering counts) {
        return counts == null || counts.level() != WatchLevel.NONE || counts.target() == WatchTarget.PROJECT;
    }

    /**
     * Wraps the author of an answered post.
     *
     * @param author the author's id, or {@code null}
     * @return the person, or {@code null}
     */
    @Nullable
    private static PersonId answeredOf(@Nullable final UUID author) {
        return author == null ? null : PersonId.of(author);
    }

    /**
     * Reads the post an event is about.
     *
     * @param project the project
     * @param event   the event
     * @return the post, empty if its discussion does not exist
     */
    @NotNull
    private Optional<Post> post(@NotNull final Project project, @NotNull final DiscussionEvent event) {
        return this.database.sql("SELECT coalesce(d.title, pr.title, '') AS title, po.body, po.concern, "
                        + "po.hidden_at, (po.kind = 'decision' OR EXISTS (SELECT 1 FROM position_post pp "
                        + "WHERE pp.post_id = po.id)) AS reasoned, (SELECT o.author_id FROM post o "
                        + "WHERE o.discussion_id = d.id AND o.seq = po.reply_to) AS answered, "
                        + "qu.author_id AS quoted_author FROM discussion d "
                        + "LEFT JOIN proposal pr ON pr.id = d.proposal_id "
                        + "LEFT JOIN post po ON po.discussion_id = d.id AND po.seq = ? "
                        + "LEFT JOIN post qu ON qu.discussion_id = d.id AND qu.seq = po.quoted_seq "
                        + "WHERE d.project_id = ? AND d.number = ?")
                .params(event.post(), project.id(), event.discussion())
                .query((row, index) -> {
                    final UUID quoted = row.getObject("quoted_author", UUID.class);
                    return new Post(row.getString("title"), row.getString("body"),
                            row.getString("concern") != null, row.getTimestamp("hidden_at") != null,
                            answeredOf(row.getObject("answered", UUID.class)),
                            quoted == null ? null : PersonId.of(quoted), row.getBoolean("reasoned"));
                })
                .optional();
    }

    /**
     * One delivery row.
     *
     * @param event    the event's journal id
     * @param person   who is told
     * @param attempts how often telling them failed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Due(long event, @NotNull PersonId person, int attempts) {
    }

    /**
     * What a delivery needs of an account.
     *
     * @param id          the person
     * @param username    the user name, for mentions
     * @param displayName the name mails show
     * @param email       the address, or {@code null}
     * @param active      whether the account is active
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Person(@NotNull PersonId id, @NotNull String username, @NotNull String displayName,
                          @Nullable String email, boolean active) {

        /**
         * Tells whether mails may go to this account.
         *
         * @return {@code true} if it is active and has an address
         */
        boolean mailable() {
            return this.active && this.email != null && !this.email.isBlank();
        }
    }

    /**
     * What a mail needs of the post an event is about.
     *
     * @param title    the title of the proposal or topic, possibly empty
     * @param body     the post's text, or {@code null} if the post is not found
     * @param concern  whether the post raises a concern
     * @param hidden   whether a moderator hid the post
     * @param answered the author of the post this one answers, or {@code null} if it answers none
     * @param quoted   the author of the earlier post it quotes, or {@code null} if it quotes none
     * @param reasoned whether the post gives the reason of a decision or a position, which its own entry tells
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Post(@NotNull String title, @Nullable String body, boolean concern, boolean hidden,
                        @Nullable PersonId answered, @Nullable PersonId quoted, boolean reasoned) {

        /**
         * Returns the text a mail may quote.
         *
         * @return the text, {@code null} if the post is hidden or not found
         */
        @Nullable
        String visibleBody() {
            return this.hidden ? null : this.body;
        }
    }
}
