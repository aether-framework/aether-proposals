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

package de.splatgames.aether.proposals.server.notification.inbox;

import de.splatgames.aether.proposals.server.discussion.read.DiscussionRead;
import de.splatgames.aether.proposals.server.notification.Readers;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.ProjectOpened;
import de.splatgames.aether.proposals.server.project.settings.MemberAdded;
import de.splatgames.aether.proposals.server.project.settings.MemberJoined;
import de.splatgames.aether.proposals.server.project.settings.MemberRoleChanged;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Keeps the inbox of every person.
 *
 * <h2>Folding</h2>
 * A person has one entry per discussion for news about posts. {@link #fold} adds an event to it in one statement:
 * while the entry is unread, the count of new posts grows, the link stays at the first unseen post and the reason
 * becomes the stronger one; once the entry was read, the next event starts it afresh. The last actor is the one of
 * the newest event with the entry's reason, so "Dana decided" never turns into "Max decided" because Max wrote a post
 * afterwards. A post counts once per person, however many events name it (the post and a mention in it) and however
 * often an event is delivered. Events folded at the same time from several threads are all counted: the database
 * serializes the updates of one row. Events may arrive out of order; only the newest names the last actor. An event
 * about an older post (a resolved concern) adds nothing to read: it moves the entry up and may strengthen its reason,
 * nothing else. An event that was mailed at once takes the entry out of the daily digest, which would only repeat it.
 *
 * <h2>News without a post</h2>
 * An ask, a decline, a state move, an answer in a version and a membership never fold into that entry: each kind has
 * an entry of its own per discussion ({@link InboxReason#slot()}), which tells the newest such news with its actor,
 * states and note, and is unread again with every one. An ask's entry is settled when the ask closes
 * ({@link #settle}), not when the person merely opens the proposal; the others are settled by reading the
 * discussion, as posts are.
 *
 * <h2>Growth</h2>
 * What counted a post for an entry is deleted when the entry is read, so it grows only with unread posts; marking
 * an entry unread again starts the next count anew. {@link #forget} deletes entries read long ago.
 *
 * <h2>Reading</h2>
 * Every method that shows or changes entries takes a {@link Readers.Check} and leaves out entries of projects the
 * person may no longer read, so an entry written while the person could read a private project is never shown after
 * they lost access; it reappears if they get access back.
 *
 * <h2>Thread safety</h2>
 * Thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class Inbox {

    /**
     * The most entries one page holds.
     */
    public static final int PAGE_LIMIT = 100;

    /**
     * The rank of a reason in SQL, the order of {@link InboxReason}.
     */
    @NotNull
    private static final String RANK = "CASE %s WHEN 'activity' THEN 0 WHEN 'concern' THEN 1 WHEN 'quote' THEN 2 "
            + "WHEN 'mention' THEN 3 WHEN 'declined' THEN 4 WHEN 'request' THEN 5 ELSE 6 END";

    /**
     * The columns an {@link InboxEntry} is read from.
     */
    @NotNull
    private static final String COLUMNS = "e.id, p.key, p.name, p.number_prefix, p.number_width, e.discussion, "
            + "e.proposal, coalesce(d.title, pr.title, '') AS title, e.reason, e.posts, e.first_post, e.last_post, "
            + "e.last_actor, la.display_name AS actor_name, e.last_agent, e.updated_at, e.read_at, "
            + "CASE WHEN e.slot = 'posts' THEN ans.seq END AS answer, "
            + "CASE WHEN e.slot LIKE 'decided:%' THEN CASE WHEN lp.hidden_at IS NULL THEN lp.body END "
            + "WHEN e.slot LIKE 'position:%' THEN CASE WHEN lp.hidden_at IS NULL THEN e.note END "
            + "WHEN e.slot <> 'posts' THEN e.note "
            + "WHEN e.reason <> 'activity' AND rp.seq IS NOT NULL THEN CASE WHEN rp.hidden_at IS NULL THEN rp.body END "
            + "WHEN ans.seq IS NOT NULL THEN CASE WHEN ans.hidden_at IS NULL THEN ans.body END "
            + "WHEN lp.hidden_at IS NULL THEN lp.body END AS excerpt, e.from_state, e.to_state, e.version, "
            + "(e.slot = 'answered' AND lp.concern IS NOT NULL) AS on_concern";

    /**
     * The tables an {@link InboxEntry} is read from: besides the entry, its project and its discussion, the newest
     * folded post that answers a post of the person, the post that gave the entry its reason, and the newest folded
     * post, for the line the inbox quotes.
     */
    @NotNull
    private static final String TABLES = "notification_entry e JOIN project p ON p.id = e.project_id "
            + "LEFT JOIN discussion d ON d.project_id = e.project_id AND d.number = e.discussion "
            + "LEFT JOIN proposal pr ON pr.project_id = e.project_id AND pr.number = e.proposal "
            + "LEFT JOIN LATERAL (SELECT a.seq, a.body, a.hidden_at FROM post a "
            + "JOIN post q ON q.discussion_id = a.discussion_id AND q.seq = a.reply_to "
            + "WHERE a.discussion_id = d.id AND a.seq BETWEEN e.first_post AND e.last_post "
            + "AND q.author_id = e.person_id AND a.author_id <> e.person_id ORDER BY a.seq DESC LIMIT 1) ans ON true "
            + "LEFT JOIN post lp ON lp.discussion_id = d.id AND lp.seq = e.last_post "
            + "LEFT JOIN post rp ON rp.discussion_id = d.id AND rp.seq = e.reason_post "
            + "LEFT JOIN account la ON la.id = e.last_actor";

    /**
     * The longest excerpt of a post an entry carries, in characters, before the ellipsis.
     */
    private static final int EXCERPT_LENGTH = 160;

    /**
     * The marks that open a Markdown line without being read: a heading, a bullet or a number of a list.
     */
    private static final Pattern LINE_MARK = Pattern.compile("^\\s*(#{1,6}\\s+|[-*+]\\s+|\\d+[.)]\\s+)");

    /**
     * A Markdown link or image: its text is kept, its address dropped.
     */
    private static final Pattern LINK = Pattern.compile("!?\\[([^\\]]*)][(][^)]*[)]");

    /**
     * Emphasis, strike-through and code marks that wrap words: {@code **}, {@code __}, {@code *}, {@code _},
     * {@code ~~} and back ticks. A mark counts only where it touches a word on its inner side and stands apart from
     * letters or digits on its outer side, so {@code snake_case} and {@code 2 * 3} stay as they are.
     */
    private static final Pattern WRAP = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(\\*\\*|__|~~|\\*|_|`)(?=\\S)(.+?)(?<=\\S)\\1(?![\\p{L}\\p{N}])");

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the inbox.
     *
     * @param database the database
     * @throws NullPointerException if {@code database} is {@code null}
     */
    public Inbox(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Folds one event into the person's entry for its discussion, creating the entry if there is none.
     *
     * @param fold the event and the person
     * @return the id of the entry
     * @throws NullPointerException if {@code fold} is {@code null}
     */
    @NotNull
    public UUID fold(@NotNull final Fold fold) {
        Objects.requireNonNull(fold, "fold");
        if (fold.reason().postless()) {
            return this.foldNews(fold);
        }
        int counted = 0;
        if (fold.counted()) {
            counted = this.database.sql("INSERT INTO notification_counted (person_id, project_id, discussion, post) "
                            + "VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(fold.person().value(), fold.project(), fold.discussion(), fold.post()).update();
        }
        final String newer = String.format(RANK, "EXCLUDED.reason") + " > " + String.format(RANK, "e.reason");
        final String insert = "INSERT INTO notification_entry AS e (id, person_id, project_id, discussion, proposal, "
                + "reason, posts, first_post, last_post, reason_post, last_actor, last_agent, created_at, "
                + "updated_at, digest_pending) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (person_id, project_id, discussion, slot) DO UPDATE SET ";
        final String update;
        if (!fold.counted()) {
            // An event about an older post, such as an answered concern: it brings nothing new to read, so it only
            // moves the entry up and may strengthen its reason; read state, posts and link stay as they are.
            update = "reason = CASE WHEN " + newer + " THEN EXCLUDED.reason ELSE e.reason END, "
                    + "reason_post = CASE WHEN " + newer + " THEN EXCLUDED.reason_post ELSE e.reason_post END, "
                    + "updated_at = GREATEST(e.updated_at, EXCLUDED.updated_at)";
        } else {
            final String fresh = "(e.read_at IS NOT NULL OR e.count_restart)";
            final String named = "(" + fresh + " OR " + newer + " OR (EXCLUDED.reason = e.reason "
                    + "AND (EXCLUDED.updated_at, EXCLUDED.last_post) >= (e.updated_at, e.last_post)))";
            update = "reason = CASE WHEN " + fresh + " OR " + newer + " THEN EXCLUDED.reason ELSE e.reason END, "
                    + "posts = CASE WHEN " + fresh + " THEN EXCLUDED.posts ELSE e.posts + EXCLUDED.posts END, "
                    + "first_post = CASE WHEN " + fresh + " THEN EXCLUDED.first_post "
                    + "ELSE LEAST(e.first_post, EXCLUDED.first_post) END, "
                    + "last_post = CASE WHEN " + fresh + " THEN EXCLUDED.last_post "
                    + "ELSE GREATEST(e.last_post, EXCLUDED.last_post) END, "
                    // The last actor is the one of the newest event with the entry's reason: a weaker event never
                    // speaks for a stronger one, and events may arrive out of order.
                    + "last_actor = CASE WHEN " + named + " THEN EXCLUDED.last_actor ELSE e.last_actor END, "
                    + "last_agent = CASE WHEN " + named + " THEN EXCLUDED.last_agent ELSE e.last_agent END, "
                    // The quoted post is the one of that same event, so the line under "mentioned you" is the
                    // mention and not a weaker post written after it.
                    + "reason_post = CASE WHEN " + named + " THEN EXCLUDED.reason_post ELSE e.reason_post END, "
                    + "updated_at = GREATEST(e.updated_at, EXCLUDED.updated_at), "
                    // A mail that went out at once covers the entry, so the digest does not repeat it.
                    + "digest_pending = CASE WHEN ? THEN false WHEN " + fresh + " THEN EXCLUDED.digest_pending "
                    + "ELSE e.digest_pending OR EXCLUDED.digest_pending END, "
                    + "count_restart = false, read_at = NULL";
        }
        final List<Object> params = new ArrayList<>(List.of(UUID.randomUUID(), fold.person().value(), fold.project(),
                fold.discussion()));
        params.add(fold.proposal());
        params.addAll(List.of(fold.reason().code(), counted, fold.post(), fold.post(), fold.post(),
                fold.actor().person().value()));
        params.add(fold.actor().agent());
        params.addAll(List.of(Timestamp.from(fold.at()), Timestamp.from(fold.at()), fold.digest() && !fold.mailed()));
        if (fold.counted()) {
            params.add(fold.mailed());
        }
        return this.database.sql(insert + update + " RETURNING e.id").params(params).query(UUID.class).single();
    }

    /**
     * Writes news without a post into its own entry: the newest such news replaces what the entry said (reason,
     * actor, states, note, version) and makes it unread; news older than what the entry tells, delivered late,
     * changes nothing but leaves an unread entry unread.
     *
     * @param fold the news and the person
     * @return the id of the entry
     */
    @NotNull
    private UUID foldNews(@NotNull final Fold fold) {
        final String newest = "EXCLUDED.updated_at >= e.updated_at";
        final StringBuilder update = new StringBuilder();
        for (final String column : List.of("reason", "first_post", "last_post", "last_actor", "last_agent",
                "from_state", "to_state", "note", "version", "proposal")) {
            update.append(column).append(" = CASE WHEN ").append(newest).append(" THEN EXCLUDED.").append(column)
                    .append(" ELSE e.").append(column).append(" END, ");
        }
        update.append("updated_at = GREATEST(e.updated_at, EXCLUDED.updated_at), ")
                .append("digest_pending = CASE WHEN ").append(newest).append(" THEN EXCLUDED.digest_pending ")
                .append("ELSE e.digest_pending END, ")
                .append("read_at = CASE WHEN ").append(newest).append(" THEN NULL ELSE e.read_at END");
        return this.database.sql("INSERT INTO notification_entry AS e (id, person_id, project_id, discussion, "
                        + "proposal, slot, reason, posts, first_post, last_post, last_actor, last_agent, created_at, "
                        + "updated_at, digest_pending, from_state, to_state, note, version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (person_id, project_id, discussion, slot) DO UPDATE SET " + update
                        + " RETURNING e.id")
                .params(UUID.randomUUID(), fold.person().value(), fold.project(), fold.discussion(), fold.proposal(),
                        slot(fold), fold.reason().code(), fold.post(), fold.post(),
                        fold.actor().person().value(), fold.actor().agent(), Timestamp.from(fold.at()),
                        Timestamp.from(fold.at()), fold.digest() && !fold.mailed(), fold.from(), fold.to(),
                        fold.note(), fold.version())
                .query(UUID.class).single();
    }

    /**
     * Returns the slot of news without a post: a decision's entry is one per outcome, so a later decision never
     * replaces an earlier one's reason; a position's entry is one per person who took it, so a second person's
     * position never hides the first, while a person's changed position replaces what they held; and an accepted
     * invitation's entry is one per newcomer, so a second person joining never hides the first.
     *
     * @param fold the news
     * @return the slot
     */
    @NotNull
    private static String slot(@NotNull final Fold fold) {
        return switch (fold.reason()) {
            case DECISION -> InboxReason.DECIDED + Objects.requireNonNullElse(fold.to(), "");
            case POSITION, JOINED -> fold.reason().slot() + ":" + fold.actor().person().value();
            default -> fold.reason().slot();
        };
    }

    /**
     * Settles everyone's ask entries of a discussion, because the asks they tell of closed: the proposal moved, or
     * the ask was declined. A later ask makes the entry unread again.
     *
     * @param project    the project's id
     * @param discussion the discussion number
     * @param at         when the asks closed; entries of asks made later stay unread
     * @return how many entries were settled
     * @throws NullPointerException if {@code project} or {@code at} is {@code null}
     */
    public int settle(@NotNull final UUID project, final int discussion, @NotNull final Instant at) {
        final Timestamp moment = Timestamp.from(Objects.requireNonNull(at, "at"));
        return this.database.sql("UPDATE notification_entry SET read_at = ?, digest_pending = false "
                        + "WHERE project_id = ? AND discussion = ? AND slot = 'request' AND read_at IS NULL "
                        + "AND updated_at <= ?")
                .params(moment, Objects.requireNonNull(project, "project"), discussion, moment).update();
    }

    /**
     * Returns a page of a person's inbox, the entry with the newest event first, leaving out entries of projects the
     * person may not read now.
     *
     * <p>An entry that gets a new event moves to the top; a person paging while that happens may see it twice or,
     * having passed its new place, on the first page only.
     *
     * @param person the person
     * @param cursor where the page starts, the {@link InboxPage#next()} of the page before, or {@code null}
     * @param limit  the most entries, 1 to {@value #PAGE_LIMIT}
     * @param unread {@code true} for unread entries only
     * @param check  checks read access
     * @return the page
     * @throws NullPointerException     if {@code person} or {@code check} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is out of range or {@code cursor} is not one this method
     *                                  made
     */
    @NotNull
    public InboxPage page(@NotNull final PersonId person, @Nullable final String cursor, final int limit,
                          final boolean unread, @NotNull final Readers.Check check) {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(check, "check");
        if (limit < 1 || limit > PAGE_LIMIT) {
            throw new IllegalArgumentException("the limit is 1 to " + PAGE_LIMIT);
        }
        Position after = cursor == null ? null : Position.parse(cursor);
        final List<InboxEntry> entries = new ArrayList<>();
        while (true) {
            final List<Object> params = new ArrayList<>();
            params.add(person.value());
            if (after != null) {
                params.add(Timestamp.from(after.at()));
                params.add(after.id());
            }
            params.add(limit + 1);
            final List<Row> rows = this.database.sql("SELECT " + COLUMNS + " FROM " + TABLES + " WHERE e.person_id = ? "
                            + (unread ? "AND e.read_at IS NULL " : "")
                            + (after == null ? "" : "AND (e.updated_at, e.id) < (?, ?) ")
                            + "ORDER BY e.updated_at DESC, e.id DESC LIMIT ?")
                    .params(params)
                    .query(Inbox::row).list();
            for (int index = 0; index < rows.size(); index++) {
                final InboxEntry entry = rows.get(index).entry();
                if (check.mayRead(person, entry.project(), entry.proposal())) {
                    entries.add(entry);
                    if (entries.size() == limit) {
                        final boolean more = index < rows.size() - 1;
                        return new InboxPage(entries, more ? new Position(entry.updatedAt(), entry.id()).format()
                                : null);
                    }
                }
            }
            if (rows.size() <= limit) {
                return new InboxPage(entries, null);
            }
            final InboxEntry seen = rows.getLast().entry();
            after = new Position(seen.updatedAt(), seen.id());
        }
    }

    /**
     * Returns one entry of a person, if the person may read its project now.
     *
     * @param person the person
     * @param id     the entry's id
     * @param check  checks read access
     * @return the entry, empty if the person has no such entry or may not read its project
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<InboxEntry> find(@NotNull final PersonId person, @NotNull final UUID id,
                                     @NotNull final Readers.Check check) {
        Objects.requireNonNull(check, "check");
        return this.database.sql("SELECT " + COLUMNS + " FROM " + TABLES + " WHERE e.person_id = ? AND e.id = ?")
                .params(person.value(), Objects.requireNonNull(id, "id"))
                .query(Inbox::row).optional().map(Row::entry)
                .filter(entry -> check.mayRead(person, entry.project(), entry.proposal()));
    }

    /**
     * Counts a person's unread entries about what the person may read now.
     *
     * @param person the person
     * @param check  checks read access
     * @return the number of unread entries
     * @throws NullPointerException if an argument is {@code null}
     */
    public int unread(@NotNull final PersonId person, @NotNull final Readers.Check check) {
        Objects.requireNonNull(check, "check");
        final int[] sum = {0};
        this.database.sql("SELECT p.key, e.proposal, count(*) AS unread "
                        + "FROM notification_entry e JOIN project p ON p.id = e.project_id "
                        + "WHERE e.person_id = ? AND e.read_at IS NULL GROUP BY p.key, e.proposal")
                .param(person.value())
                .query((row, index) -> {
                    final Integer proposal = row.getObject("proposal", Integer.class);
                    if (check.mayRead(person, row.getString("key"), proposal)) {
                        sum[0] += row.getInt("unread");
                    }
                    return Boolean.TRUE;
                }).list();
        return sum[0];
    }

    /**
     * Marks an entry read or unread. A read entry leaves the person's daily digest.
     *
     * @param person the person
     * @param id     the entry's id
     * @param read   {@code true} to mark it read, {@code false} to mark it unread
     * @param at     when
     * @param check  checks read access
     * @return the entry afterwards, empty if the person has no such entry or may not read its project
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public Optional<InboxEntry> mark(@NotNull final PersonId person, @NotNull final UUID id, final boolean read,
                                     @NotNull final Instant at, @NotNull final Readers.Check check) {
        if (this.find(person, id, check).isEmpty()) {
            return Optional.empty();
        }
        if (read) {
            this.database.sql("WITH done AS (UPDATE notification_entry SET read_at = coalesce(read_at, ?), "
                            + "digest_pending = false, count_restart = false WHERE person_id = ? AND id = ? "
                            + "RETURNING person_id, project_id, discussion, slot) "
                            + "DELETE FROM notification_counted c USING done WHERE c.person_id = done.person_id "
                            + "AND c.project_id = done.project_id AND c.discussion = done.discussion "
                            + "AND done.slot = 'posts'")
                    .params(Timestamp.from(Objects.requireNonNull(at, "at")), person.value(), id).update();
        } else {
            this.database.sql("UPDATE notification_entry SET count_restart = count_restart OR read_at IS NOT NULL, "
                            + "read_at = NULL WHERE person_id = ? AND id = ?")
                    .params(person.value(), id).update();
        }
        return this.find(person, id, check);
    }

    /**
     * Deletes the entries read before a moment, with what they counted, so the inbox keeps only what is recent.
     *
     * @param before entries read before this moment go
     * @return how many entries were deleted
     * @throws NullPointerException if {@code before} is {@code null}
     */
    public int forget(@NotNull final Instant before) {
        final int gone = this.database.sql("DELETE FROM notification_entry WHERE read_at < ?")
                .param(Timestamp.from(Objects.requireNonNull(before, "before"))).update();
        this.database.sql("DELETE FROM notification_counted c WHERE NOT EXISTS (SELECT 1 FROM notification_entry e "
                + "WHERE e.person_id = c.person_id AND e.project_id = c.project_id AND e.discussion = c.discussion)")
                .update();
        return gone;
    }

    /**
     * Marks every unread entry of a person read whose newest event happened at or before a moment, so an event that
     * arrives while the person clicks stays unread.
     *
     * @param person the person
     * @param upTo   the moment
     * @return how many entries were marked
     * @throws NullPointerException if an argument is {@code null}
     */
    public int markAllRead(@NotNull final PersonId person, @NotNull final Instant upTo) {
        final Timestamp moment = Timestamp.from(Objects.requireNonNull(upTo, "upTo"));
        return this.database.sql("WITH done AS (UPDATE notification_entry SET read_at = ?, digest_pending = false, "
                        + "count_restart = false WHERE person_id = ? AND read_at IS NULL AND updated_at <= ? "
                        + "RETURNING person_id, project_id, discussion, slot), "
                        + "gone AS (DELETE FROM notification_counted c USING done WHERE c.person_id = done.person_id "
                        + "AND c.project_id = done.project_id AND c.discussion = done.discussion "
                        + "AND done.slot = 'posts') "
                        + "SELECT count(*) FROM done")
                .params(moment, person.value(), moment).query(Integer.class).single();
    }

    /**
     * Marks a person's unread entries of a discussion read once they read the discussion up to its newest post, so
     * opening the post itself settles the inbox as marking the entry does. An entry with a newer post than the one
     * read stays unread. News without a post (a decline, a state move, an answer) is on the page that was read, so
     * its entries are settled too; an ask's entry is not, since the ask still waits for the person
     * ({@link #settle}).
     *
     * @param read the read, published inside the transaction that moved the read marker
     * @throws NullPointerException if {@code read} is {@code null}
     */
    @EventListener
    public void seen(@NotNull final DiscussionRead read) {
        this.database.sql("WITH done AS (UPDATE notification_entry SET read_at = ?, digest_pending = false, "
                        + "count_restart = false WHERE person_id = ? AND project_id = ? AND discussion = ? "
                        + "AND read_at IS NULL AND slot <> 'request' "
                        + "AND CASE WHEN slot = 'posts' THEN last_post <= ? ELSE updated_at <= ? END "
                        + "RETURNING person_id, project_id, discussion, slot) "
                        + "DELETE FROM notification_counted c USING done WHERE c.person_id = done.person_id "
                        + "AND c.project_id = done.project_id AND c.discussion = done.discussion "
                        + "AND done.slot = 'posts'")
                .params(Timestamp.from(read.at()), read.person().value(), read.project(), read.discussion(),
                        read.upTo(), Timestamp.from(read.at()))
                .update();
    }

    /**
     * Writes a new member's entry for the project, so they learn who added them and where they now take part.
     *
     * @param added the new membership, published inside the transaction that wrote it
     * @throws NullPointerException if {@code added} is {@code null}
     */
    @EventListener
    public void joined(@NotNull final MemberAdded added) {
        this.fold(Fold.member(added.person(), added.project(), added.role().code(), added.actor(), added.at()));
    }

    /**
     * Rewrites a member's entry for the project when their role changes, so it names the role they have now and the
     * one they had, and is unread again.
     *
     * @param changed the change, published inside the transaction that wrote it
     * @throws NullPointerException if {@code changed} is {@code null}
     */
    @EventListener
    public void roleChanged(@NotNull final MemberRoleChanged changed) {
        this.fold(Fold.roleChanged(changed.person(), changed.project(), changed.from().code(), changed.to().code(),
                changed.actor(), changed.at()));
    }

    /**
     * Tells whoever sent an invitation that the person joined the project, in an entry of its own per project.
     *
     * @param joined the membership, published inside the transaction that accepted the invitation
     * @throws NullPointerException if {@code joined} is {@code null}
     */
    @EventListener
    public void invitationAccepted(@NotNull final MemberJoined joined) {
        this.fold(Fold.joined(joined.inviter(), joined.project(), joined.role().code(), Actor.person(joined.person()),
                joined.at()));
    }

    /**
     * Settles the person's membership entry of a project once they opened it: the entry only asked them to.
     * A membership written after the project was read stays unread.
     *
     * @param opened who opened which project, and when
     * @throws NullPointerException if {@code opened} is {@code null}
     */
    @EventListener
    public void opened(@NotNull final ProjectOpened opened) {
        this.database.sql("UPDATE notification_entry SET read_at = ?, digest_pending = false WHERE person_id = ? "
                        + "AND project_id = ? AND slot = 'member' AND read_at IS NULL AND updated_at <= ?")
                .params(Timestamp.from(opened.at()), opened.person().value(), opened.project(),
                        Timestamp.from(opened.at()))
                .update();
    }

    /**
     * Returns the people with entries waiting for their daily digest.
     *
     * @return their ids
     */
    @NotNull
    public @Unmodifiable List<PersonId> waitingForDigest() {
        return List.copyOf(this.database.sql("SELECT DISTINCT person_id FROM notification_entry WHERE digest_pending "
                        + "ORDER BY person_id")
                .query((row, index) -> PersonId.of(row.getObject("person_id", UUID.class))).list());
    }

    /**
     * Takes the entries waiting for a person's daily digest: locks them, clears their mark and returns the unread
     * ones of projects the person may read now, newest first. Entries of projects the person cannot read are dropped
     * from the digest, not kept for later.
     *
     * @param person the person
     * @param check  checks read access
     * @return the entries for the digest
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public @Unmodifiable List<InboxEntry> takeDigest(@NotNull final PersonId person,
                                                     @NotNull final Readers.Check check) {
        Objects.requireNonNull(check, "check");
        final List<InboxEntry> waiting = this.database.sql("SELECT " + COLUMNS + " FROM " + TABLES
                        + " WHERE e.person_id = ? AND e.digest_pending ORDER BY e.updated_at DESC, e.id DESC "
                        + "FOR UPDATE OF e")
                .param(person.value()).query(Inbox::row).list().stream().map(Row::entry).toList();
        this.database.sql("UPDATE notification_entry SET digest_pending = false WHERE person_id = ? AND digest_pending")
                .param(person.value()).update();
        return waiting.stream().filter(InboxEntry::unread)
                .filter(entry -> check.mayRead(person, entry.project(), entry.proposal())).toList();
    }

    /**
     * Reads an entry from a row.
     *
     * @param row   the row
     * @param index the row's index
     * @return the entry
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Row row(@NotNull final ResultSet row, final int index) throws SQLException {
        final Integer proposal = row.getObject("proposal", Integer.class);
        final Timestamp read = row.getTimestamp("read_at");
        final String label = proposal == null ? null : row.getString("number_prefix") + "-"
                + String.format(Locale.ROOT, "%0" + row.getInt("number_width") + "d", proposal);
        return new Row(new InboxEntry(row.getObject("id", UUID.class), row.getString("key"), row.getString("name"),
                row.getInt("discussion"), proposal, label, row.getString("title"),
                InboxReason.fromCode(row.getString("reason")), row.getInt("posts"), row.getInt("first_post"),
                row.getInt("last_post"), PersonId.of(row.getObject("last_actor", UUID.class)),
                row.getString("actor_name"), row.getString("last_agent"), row.getTimestamp("updated_at").toInstant(),
                read == null ? null : read.toInstant(), row.getObject("answer", Integer.class) != null,
                excerpt(row.getString("excerpt")), row.getString("from_state"), row.getString("to_state"),
                row.getObject("version", Integer.class), row.getBoolean("on_concern")));
    }

    /**
     * Shortens a post to the line an inbox entry quotes: without the lines it quotes from others, without the
     * Markdown marks a reader never sees, on one line, and cut at a word after {@value #EXCERPT_LENGTH} characters.
     *
     * @param body the post's text, or {@code null} if there is none to quote
     * @return the excerpt, or {@code null} if nothing is left to quote
     */
    @Nullable
    static String excerpt(@Nullable final String body) {
        if (body == null) {
            return null;
        }
        final String joined = body.lines().filter(line -> !line.stripLeading().startsWith(">"))
                .map(line -> LINE_MARK.matcher(line).replaceFirst(""))
                .collect(Collectors.joining(" "));
        String plain = LINK.matcher(joined).replaceAll("$1");
        String before;
        do {
            before = plain;
            plain = WRAP.matcher(plain).replaceAll("$2");
        } while (!plain.equals(before));
        final String text = plain.replaceAll("\\s+", " ").strip();
        if (text.isEmpty()) {
            return null;
        }
        if (text.length() <= EXCERPT_LENGTH) {
            return text;
        }
        final int space = text.lastIndexOf(' ', EXCERPT_LENGTH);
        final int end = space > EXCERPT_LENGTH / 2 ? space : EXCERPT_LENGTH;
        return text.substring(0, end).stripTrailing() + "\u2026";
    }

    /**
     * One row read, before the access check.
     *
     * @param entry the entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@NotNull InboxEntry entry) {
    }

    /**
     * Where a page starts: after the entry with this event time and id.
     *
     * @param at the event time of the last entry on the page before
     * @param id the id of that entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Position(@NotNull Instant at, @NotNull UUID id) {

        /**
         * Writes the position as a cursor.
         *
         * @return the cursor, URL-safe Base64
         */
        @NotNull
        String format() {
            return Base64.getUrlEncoder().withoutPadding().encodeToString((this.at + "|" + this.id)
                    .getBytes(StandardCharsets.UTF_8));
        }

        /**
         * Reads a cursor.
         *
         * @param cursor the cursor
         * @return the position
         * @throws IllegalArgumentException if the cursor was not made by {@link #format()}
         */
        @NotNull
        static Position parse(@NotNull final String cursor) {
            try {
                final String text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
                final int bar = text.indexOf('|');
                if (bar < 0) {
                    throw new IllegalArgumentException("the cursor is not one an inbox page named");
                }
                return new Position(Instant.parse(text.substring(0, bar)), UUID.fromString(text.substring(bar + 1)));
            } catch (final DateTimeParseException exception) {
                throw new IllegalArgumentException("the cursor is not one an inbox page named", exception);
            }
        }
    }
}
