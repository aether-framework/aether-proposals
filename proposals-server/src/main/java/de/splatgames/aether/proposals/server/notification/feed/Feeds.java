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

package de.splatgames.aether.proposals.server.notification.feed;

import de.splatgames.aether.proposals.server.notification.NotificationLinks;
import de.splatgames.aether.proposals.server.notification.Readers;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.DraftSight;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Builds the Atom feeds of projects and proposals.
 *
 * <p>A project's feed has an entry per proposal, updated with every step of its trail, and an entry per decision; a
 * proposal's feed has an entry per step of its trail, per later version and per decision. A step that a decision made
 * appears once, as the decision, which carries the reason. Every entry names the person who did what it tells, and
 * every title reads "label: what happened", such as "XIP-0004: Review → Accepted (decision)"; a project's feed names
 * the proposal by its title too. Both hold the newest {@value #LIMIT} entries. States are named as the
 * project's template names them now, so a reader sees "Returned for revision → Review", never the keys.
 * Entry ids are URNs made from database ids, so they never change; a hidden decision post keeps its entry without its
 * text.
 *
 * <p>A feed is built only for a reader who may read the project at that moment: anybody for a public project, the
 * owner of a personal feed key for a project that person may read. Otherwise the feed does not exist.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class Feeds {

    /**
     * The most entries a feed holds.
     */
    public static final int LIMIT = 50;

    /**
     * The start of every id.
     */
    @NotNull
    private static final String URN = "urn:aether-proposals:";

    /**
     * The column that names who did what an entry tells, from the account joined as {@code a} and the row whose actor
     * marker is read: the person's name, followed by "via" and the agent's name when an agent acted for them, so a
     * reader of the feed sees an agent's work as such.
     */
    @NotNull
    private static final String AUTHOR = "CASE WHEN %1$s.actor_kind = 'agent' THEN a.display_name || ' via ' "
            + "|| coalesce(nullif(%1$s.agent, ''), 'an agent') ELSE a.display_name END AS author ";

    /**
     * The read access.
     */
    @NotNull
    private final Readers readers;

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * The templates, for the names of states.
     */
    @NotNull
    private final TemplateStore templates;

    /**
     * Creates the feeds.
     *
     * @param readers   the read access
     * @param database  the database
     * @param templates the templates, for the names of states
     * @throws NullPointerException if an argument is {@code null}
     */
    public Feeds(@NotNull final Readers readers, @NotNull final JdbcClient database,
                 @NotNull final TemplateStore templates) {
        this.readers = Objects.requireNonNull(readers, "readers");
        this.database = Objects.requireNonNull(database, "database");
        this.templates = Objects.requireNonNull(templates, "templates");
    }

    /**
     * Builds a project's feed.
     *
     * @param key    the project key
     * @param reader the owner of the feed key the feed is fetched with, or {@code null} for the public feed
     * @param base   the instance's address, for the links
     * @param self   the feed's own address
     * @return the feed, empty if there is no such project or the reader may not read it
     * @throws NullPointerException if a reference argument other than {@code reader} is {@code null}
     */
    @NotNull
    public Optional<byte[]> project(@NotNull final String key, @Nullable final PersonId reader,
                                    @NotNull final URI base, @NotNull final String self) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(self, "self");
        final Readers.Check check = this.readers.check();
        return this.readable(check, key, reader).map(project -> {
            final UnaryOperator<String> name = this.stateNames(project);
            final DraftSight sight = check.sight(reader, project);
            final List<Object> params = new ArrayList<>();
            params.add(project.id());
            params.addAll(sight.params());
            params.add(LIMIT);
            final List<AtomFeed.Entry> entries = new ArrayList<>();
            entries.addAll(this.database.sql("SELECT p.id, p.number, p.title, p.state, p.created_at, "
                            + "greatest(p.created_at, p.state_entered_at, coalesce((SELECT max(t.at) "
                            + "FROM trail_entry t "
                            + "WHERE t.proposal_id = p.id), p.created_at)) AS updated, a.display_name AS author "
                            + "FROM proposal p LEFT JOIN account a ON a.id = p.created_by "
                            + "WHERE p.project_id = ? AND " + sight.sql("p")
                            + " ORDER BY updated DESC, p.number DESC LIMIT ?")
                    .params(params)
                    .query((row, index) -> new AtomFeed.Entry(URN + "proposal:" + row.getObject("id", UUID.class),
                            project.formatNumber(row.getInt("number")) + " " + row.getString("title"),
                            row.getTimestamp("updated").toInstant(), row.getTimestamp("created_at").toInstant(),
                            NotificationLinks.absolute(base, NotificationLinks.proposal(project.key(),
                                    row.getInt("number"))), row.getString("author"),
                            "State: " + name.apply(row.getString("state"))))
                    .list());
            entries.addAll(this.decisions(project, null, base, true, sight));
            return AtomFeed.write(new AtomFeed.Head(URN + "project:" + project.id(), project.name(),
                    updated(entries, project.createdAt()), project.name(), self,
                    NotificationLinks.absolute(base, NotificationLinks.project(project.key()))), newest(entries));
        });
    }

    /**
     * Builds a proposal's feed.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param reader the owner of the feed key the feed is fetched with, or {@code null} for the public feed
     * @param base   the instance's address, for the links
     * @param self   the feed's own address
     * @return the feed, empty if there is no such project or proposal or the reader may not read it
     * @throws NullPointerException if a reference argument other than {@code reader} is {@code null}
     */
    @NotNull
    public Optional<byte[]> proposal(@NotNull final String key, final int number, @Nullable final PersonId reader,
                                     @NotNull final URI base, @NotNull final String self) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(self, "self");
        final Readers.Check check = this.readers.check();
        return this.readable(check, key, reader).flatMap(project -> this.database.sql("SELECT p.id, p.title, "
                        + "p.created_at FROM proposal p WHERE p.project_id = ? AND p.number = ? AND "
                        + check.sight(reader, project).sql("p"))
                .params(this.withSight(List.of(project.id(), number), check.sight(reader, project)))
                .query((row, index) -> new Found(row.getObject("id", UUID.class), row.getString("title"),
                        row.getTimestamp("created_at").toInstant()))
                .optional()
                .map(proposal -> {
                    final String link = NotificationLinks.absolute(base, NotificationLinks.proposal(project.key(),
                            number));
                    final String label = project.formatNumber(number);
                    final UnaryOperator<String> name = this.stateNames(project);
                    // A step a decision made is told by the decision's entry, which carries the reason; its post
                    // also hides the reason from the feed when a moderator hides it.
                    final List<AtomFeed.Entry> entries = new ArrayList<>(this.database.sql("SELECT t.seq, t.kind, "
                                    + "t.at, t.from_state, t.to_state, t.reason, " + AUTHOR.formatted("t")
                                    + "FROM trail_entry t LEFT JOIN account a ON a.id = t.actor_id "
                                    + "WHERE t.proposal_id = ? AND NOT EXISTS (SELECT 1 FROM decision d "
                                    + "WHERE d.proposal_id = t.proposal_id AND d.trail_seq = t.seq) "
                                    + "ORDER BY t.seq DESC LIMIT ?")
                            .params(proposal.id(), LIMIT)
                            .query((row, index) -> trail(row, proposal.id(), label, link, name))
                            .list());
                    // The first version is told by the step that created the proposal; every later one is news.
                    entries.addAll(this.database.sql("SELECT r.number, r.message, r.created_at, "
                                    + AUTHOR.formatted("r") + "FROM revision r LEFT JOIN account a "
                                    + "ON a.id = r.author_id WHERE r.proposal_id = ? AND r.number > 1 "
                                    + "ORDER BY r.number DESC LIMIT ?")
                            .params(proposal.id(), LIMIT)
                            .query((row, index) -> version(row, proposal.id(), label, link))
                            .list());
                    entries.addAll(this.decisions(project, proposal.id(), base, false, DraftSight.everything()));
                    return AtomFeed.write(new AtomFeed.Head(URN + "proposal:" + proposal.id() + ":feed",
                            label + " " + proposal.title(), updated(entries, proposal.createdAt()), project.name(),
                            self, link), newest(entries));
                }));
    }

    /**
     * Returns a project if the reader may read it now.
     *
     * @param check  the read access of this feed
     * @param key    the project key
     * @param reader the owner of a feed key, or {@code null} for anybody
     * @return the project, empty if it is missing or not readable
     */
    @NotNull
    private Optional<Project> readable(@NotNull final Readers.Check check, @NotNull final String key,
                                       @Nullable final PersonId reader) {
        return check.project(Objects.requireNonNull(key, "key")).filter(project -> reader == null
                ? check.anybodyMayRead(project) : check.mayRead(reader, project));
    }

    /**
     * Reads the decisions of a project or of one proposal.
     *
     * @param project  the project
     * @param proposal the proposal's id, or {@code null} for every decision of the project
     * @param base     the instance's address
     * @param titled   whether an entry names the item by its title too, as in a feed of many items
     * @param sight    which proposals without a published version the reader sees; decisions on the others are
     *                 left out
     * @return the entries, newest first
     */
    @NotNull
    private List<AtomFeed.Entry> decisions(@NotNull final Project project, @Nullable final UUID proposal,
                                           @NotNull final URI base, final boolean titled,
                                           @NotNull final DraftSight sight) {
        final UnaryOperator<String> name = this.stateNames(project);
        final List<Object> params = new ArrayList<>();
        params.add(project.id());
        if (proposal != null) {
            params.add(proposal);
        }
        params.addAll(sight.params());
        params.add(LIMIT);
        return this.database.sql("SELECT po.id, po.seq, po.body, po.created_at, po.edited_at, po.hidden_at, "
                        + "d.number AS discussion, coalesce(d.title, pr.title, '') AS title, pr.number AS proposal, "
                        + "t.from_state, t.to_state, " + AUTHOR.formatted("po")
                        + "FROM post po JOIN discussion d ON d.id = po.discussion_id "
                        + "LEFT JOIN account a ON a.id = po.author_id "
                        + "LEFT JOIN proposal pr ON pr.id = d.proposal_id "
                        + "LEFT JOIN decision dc ON dc.discussion_id = po.discussion_id AND dc.post_seq = po.seq "
                        + "LEFT JOIN trail_entry t ON t.proposal_id = dc.proposal_id AND t.seq = dc.trail_seq "
                        + "WHERE d.project_id = ? AND po.kind = 'decision' "
                        + (proposal == null ? "" : "AND d.proposal_id = ? ")
                        + "AND (pr.id IS NULL OR " + sight.sql("pr") + ") "
                        + "ORDER BY po.created_at DESC, po.id DESC LIMIT ?")
                .params(params)
                .query((row, index) -> {
                    final Integer number = row.getObject("proposal", Integer.class);
                    final int discussion = row.getInt("discussion");
                    final String label = number == null ? "#" + discussion : project.formatNumber(number);
                    final String item = titled || number == null ? (label + " " + row.getString("title")).strip()
                            : label;
                    final Instant created = row.getTimestamp("created_at").toInstant();
                    final Instant hidden = instant(row, "hidden_at");
                    final Instant edited = instant(row, "edited_at");
                    Instant updated = created;
                    if (edited != null && edited.isAfter(updated)) {
                        updated = edited;
                    }
                    if (hidden != null && hidden.isAfter(updated)) {
                        updated = hidden;
                    }
                    final String to = row.getString("to_state");
                    final String from = row.getString("from_state");
                    final String step = to == null ? "decision"
                            : (from == null ? "" : name.apply(from) + " → ") + name.apply(to) + " (decision)";
                    return new AtomFeed.Entry(URN + "decision:" + row.getObject("id", UUID.class),
                            item + ": " + step, updated, created,
                            NotificationLinks.absolute(base, NotificationLinks.post(project.key(), discussion,
                                    number, row.getInt("seq"))), row.getString("author"),
                            hidden == null ? row.getString("body") : null);
                })
                .list();
    }

    /**
     * Returns how the project's current template names states: a state it no longer has is named by its key.
     *
     * @param project the project
     * @return the names by key
     */
    @NotNull
    private UnaryOperator<String> stateNames(@NotNull final Project project) {
        final Optional<TemplateDefinition> template = this.templates.find(project.id(), project.templateVersion());
        return key -> key == null ? "" : template.flatMap(found -> found.findState(key)).map(StateDefinition::name)
                .orElse(key);
    }

    /**
     * Reads one step of a proposal's trail that no decision made; a decision's step is the decision's entry.
     *
     * @param row      the row
     * @param proposal the proposal's id
     * @param label    the proposal's label
     * @param link     the address of the proposal's page
     * @param name     names a state by its key
     * @return the entry
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static AtomFeed.Entry trail(@NotNull final ResultSet row, @NotNull final UUID proposal,
                                        @NotNull final String label, @NotNull final String link,
                                        @NotNull final UnaryOperator<String> name) throws SQLException {
        final String to = name.apply(row.getString("to_state"));
        final String from = row.getString("from_state");
        final String title = switch (row.getString("kind")) {
            case "created" -> label + ": created in " + to;
            case "transition" -> label + ": " + (from == null ? "" : name.apply(from) + " → ") + to;
            case "renamed" -> label + ": renamed";
            case "asked" -> label + ": move to " + to + " asked for";
            case "ask-declined" -> label + ": request for " + to + " declined";
            default -> label + ": " + to;
        };
        final Instant at = row.getTimestamp("at").toInstant();
        return new AtomFeed.Entry(URN + "proposal:" + proposal + ":trail:" + row.getInt("seq"), title, at, at, link,
                row.getString("author"), row.getString("reason"));
    }

    /**
     * Reads one later version of a proposal: its number and what changed, by the person who wrote it.
     *
     * @param row      the row
     * @param proposal the proposal's id
     * @param label    the proposal's label
     * @param link     the address of the proposal's page
     * @return the entry
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static AtomFeed.Entry version(@NotNull final ResultSet row, @NotNull final UUID proposal,
                                          @NotNull final String label, @NotNull final String link)
            throws SQLException {
        final String message = row.getString("message").strip();
        final Instant at = row.getTimestamp("created_at").toInstant();
        return new AtomFeed.Entry(URN + "proposal:" + proposal + ":version:" + row.getInt("number"),
                label + ": Version " + row.getInt("number") + (message.isEmpty() ? "" : " · " + message), at, at,
                link, row.getString("author"), null);
    }

    /**
     * Reads a nullable time.
     *
     * @param row    the row
     * @param column the column
     * @return the time, or {@code null}
     * @throws SQLException if the column cannot be read
     */
    @Nullable
    private static Instant instant(@NotNull final ResultSet row, @NotNull final String column) throws SQLException {
        final Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    /**
     * Returns the newest entries.
     *
     * @param entries the entries
     * @return at most {@value #LIMIT}, newest first
     */
    @NotNull
    private static List<AtomFeed.Entry> newest(@NotNull final List<AtomFeed.Entry> entries) {
        return entries.stream().sorted(Comparator.comparing(AtomFeed.Entry::updated).reversed()
                .thenComparing(AtomFeed.Entry::id)).limit(LIMIT).toList();
    }

    /**
     * Returns when a feed last changed.
     *
     * @param entries  its entries
     * @param fallback the time for a feed without entries
     * @return the newest update
     */
    @NotNull
    private static Instant updated(@NotNull final List<AtomFeed.Entry> entries, @NotNull final Instant fallback) {
        return entries.stream().map(AtomFeed.Entry::updated).max(Comparator.naturalOrder()).orElse(fallback);
    }

    /**
     * A proposal found.
     *
     * @param id        its id
     * @param title     its title
     * @param createdAt when it was created
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Found(@NotNull UUID id, @NotNull String title, @NotNull Instant createdAt) {
    }

    /**
     * Appends the values of a sight's condition to the values before it.
     *
     * @param before the values before the condition
     * @param sight  the sight
     * @return all values in order
     */
    @NotNull
    private List<Object> withSight(@NotNull final List<Object> before, @NotNull final DraftSight sight) {
        final List<Object> all = new ArrayList<>(before);
        all.addAll(sight.params());
        return all;
    }
}
