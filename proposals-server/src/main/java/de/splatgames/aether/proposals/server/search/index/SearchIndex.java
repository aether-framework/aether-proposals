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


package de.splatgames.aether.proposals.server.search.index;

import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEventRecorder;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.proposal.ProposalChangeListener;
import de.splatgames.aether.proposals.server.proposal.content.ContentCodec;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.GroupDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps the search row of every proposal in step with the proposal.
 *
 * <p>The row is written again in the transaction of every change to the proposal, as a
 * {@link ProposalChangeListener}, so a search never finds a text, a state or an author the proposal no longer has and
 * never misses one it has. A new post in a proposal's discussion moves its last activity forward, as a
 * {@link DiscussionEventRecorder}. Rows missing when the application starts (proposals stored before the index
 * existed) are written once it is ready, each in a transaction that holds the proposal so no change slips between
 * reading and writing.
 *
 * <p>The row holds the newest published version's text, or the draft's while nothing is published: what a reader
 * of the proposal sees first. Its last activity never moves back.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SearchIndex implements ProposalChangeListener, DiscussionEventRecorder {

    /**
     * How many missing rows the start-up pass writes per round.
     */
    private static final int BACKFILL_BATCH = 200;

    /**
     * The log.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(SearchIndex.class);

    /**
     * The kinds of state a decided proposal is in.
     */
    @NotNull
    private static final Set<StateKind> DECIDED = Set.of(StateKind.ACCEPTED, StateKind.DELIVERED, StateKind.CLOSED);

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Reads the project of a proposal.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Reads the template versions.
     */
    @NotNull
    private final TemplateStore templates;

    /**
     * Runs each start-up write in its own transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Creates the index.
     *
     * @param database     runs the statements
     * @param projects     reads the project of a proposal
     * @param templates    reads the template versions
     * @param transactions runs each start-up write in its own transaction
     * @throws NullPointerException if an argument is {@code null}
     */
    public SearchIndex(@NotNull final JdbcClient database,
                       @NotNull final ProjectRepository projects,
                       @NotNull final TemplateStore templates,
                       @NotNull final TransactionTemplate transactions) {
        this.database = Objects.requireNonNull(database, "database");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.templates = Objects.requireNonNull(templates, "templates");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    /**
     * Tells whether a state kind counts as decided.
     *
     * @param kind the kind
     * @return {@code true} for accepted, delivered and closed
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    public static boolean decided(@NotNull final StateKind kind) {
        return DECIDED.contains(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Writes the proposal's search row again, in the transaction that changed it.
     *
     * @param proposal the id of the proposal
     * @param change   what changed
     */
    @Override
    public void changed(@NotNull final UUID proposal, @NotNull final Change change) {
        this.refresh(proposal);
    }

    /**
     * Marks a proposal active when someone posts in its discussion, in the transaction of the post.
     *
     * @param event what happened
     */
    @Override
    public void record(@NotNull final DiscussionEvent event) {
        if (event instanceof final DiscussionEvent.PostCreated post && post.proposal() != null) {
            this.database.sql("UPDATE proposal_search SET activity_at = GREATEST(activity_at, ?) "
                            + "WHERE project_id = (SELECT id FROM project WHERE key = ?) AND number = ?")
                    .params(Timestamp.from(post.at()), post.project(), post.proposal()).update();
        }
    }

    /**
     * Writes the search row of a proposal again from what is stored now, in the caller's transaction.
     *
     * @param proposal the id of the proposal; a proposal that does not exist is left alone
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    public void refresh(@NotNull final UUID proposal) {
        Objects.requireNonNull(proposal, "proposal");
        final Optional<Stored> found = this.database.sql("SELECT pr.key, p.project_id, p.number, p.title, p.state, "
                        + "p.state_entered_at, p.head_revision, p.draft::text AS draft, p.draft_format, "
                        + "p.created_at, p.draft_updated_at, r.content::text AS content, r.format, "
                        + "r.created_at AS published_at FROM proposal p JOIN project pr ON pr.id = p.project_id "
                        + "LEFT JOIN revision r ON r.proposal_id = p.id AND r.number = p.head_revision "
                        + "WHERE p.id = ?")
                .param(proposal)
                .query((row, index) -> {
                    final String content = row.getString("content");
                    final Timestamp published = row.getTimestamp("published_at");
                    return new Stored(row.getString("key"), row.getObject("project_id", UUID.class),
                            row.getInt("number"), row.getString("title"), row.getString("state"),
                            row.getTimestamp("state_entered_at").toInstant(),
                            content != null ? content : row.getString("draft"),
                            content != null ? row.getInt("format") : row.getInt("draft_format"),
                            latest(row.getTimestamp("created_at").toInstant(),
                                    row.getTimestamp("draft_updated_at").toInstant(),
                                    row.getTimestamp("state_entered_at").toInstant(),
                                    published == null ? null : published.toInstant()));
                })
                .optional();
        if (found.isEmpty()) {
            return;
        }
        final Stored stored = found.get();
        final Project project = this.projects.find(stored.projectKey()).orElseThrow();
        final Map<Integer, TemplateDefinition> versions = new HashMap<>();
        final TemplateDefinition template = this.template(project.id(), project.templateVersion(), versions);
        final ProposalContent content = ContentCodec.read(stored.content(), stored.format());

        final ObjectNode fields = JsonNodeFactory.instance.objectNode();
        final StringBuilder header = new StringBuilder();
        content.fields().forEach((key, value) -> {
            final String capped = IndexText.cap(value, 2_000);
            fields.put(key, capped);
            header.append(capped).append(' ');
        });
        final String group = content.group();
        if (group != null) {
            header.append(group).append(' ');
            template.groups().stream().filter(candidate -> candidate.key().equals(group))
                    .map(GroupDefinition::name).findFirst().ifPresent(name -> header.append(name).append(' '));
        }
        final Set<String> order = new LinkedHashSet<>();
        template.sections().stream().map(SectionDefinition::key).forEach(order::add);
        order.addAll(content.sections().keySet());
        final List<String> texts = new ArrayList<>();
        String lead = "";
        for (final String key : order) {
            final String text = content.sections().get(key);
            if (text == null || text.isBlank()) {
                continue;
            }
            final String plain = IndexText.plain(text);
            if (lead.isEmpty() && template.sections().stream().anyMatch(section -> section.key().equals(key))) {
                lead = IndexText.cap(plain, IndexText.LEAD_LENGTH);
            }
            texts.add(plain);
        }
        final String body = IndexText.cap(String.join(" \n ", texts), IndexText.BODY_LENGTH);
        final List<UUID> authors = this.database.sql("SELECT person_id FROM proposal_author WHERE proposal_id = ? "
                        + "ORDER BY added_at, person_id")
                .param(proposal).query(UUID.class).list();
        final Instant decidedAt = this.decidedAt(proposal, project.id(), template, stored, versions);

        this.database.sql("INSERT INTO proposal_search (proposal_id, project_id, number, title, state, group_key, "
                        + "fields, lead, body, authors, activity_at, decided_at, document) "
                        + "VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, CAST(? AS uuid[]), ?, ?, "
                        + "setweight(to_tsvector('simple', ?), 'A') || setweight(to_tsvector('simple', ?), 'B') "
                        + "|| setweight(to_tsvector('simple', ?), 'C')) "
                        + "ON CONFLICT (proposal_id) DO UPDATE SET project_id = EXCLUDED.project_id, "
                        + "number = EXCLUDED.number, title = EXCLUDED.title, state = EXCLUDED.state, "
                        + "group_key = EXCLUDED.group_key, fields = EXCLUDED.fields, lead = EXCLUDED.lead, "
                        + "body = EXCLUDED.body, authors = EXCLUDED.authors, "
                        + "activity_at = GREATEST(proposal_search.activity_at, EXCLUDED.activity_at), "
                        + "decided_at = EXCLUDED.decided_at, document = EXCLUDED.document")
                .params(proposal, project.id(), stored.number(), stored.title(), stored.state(), group,
                        fields.toString(), lead, body,
                        authors.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}")),
                        Timestamp.from(stored.activityAt()), decidedAt == null ? null : Timestamp.from(decidedAt),
                        stored.title() + " " + project.formatNumber(stored.number()), header.toString(), body)
                .update();
    }

    /**
     * Writes the rows missing when the application is ready, in rounds, each proposal in its own transaction.
     *
     * <p>A proposal that fails is logged and skipped; it is tried again at the next start or written at its next
     * change.
     *
     * @return how many rows were written
     */
    @EventListener(ApplicationReadyEvent.class)
    public int backfill() {
        int written = 0;
        final Set<UUID> failed = new LinkedHashSet<>();
        while (true) {
            final List<UUID> missing = this.database.sql("SELECT p.id FROM proposal p WHERE NOT EXISTS "
                            + "(SELECT 1 FROM proposal_search s WHERE s.proposal_id = p.id) ORDER BY p.id LIMIT ?")
                    .param(BACKFILL_BATCH + failed.size()).query(UUID.class).list()
                    .stream().filter(id -> !failed.contains(id)).toList();
            if (missing.isEmpty()) {
                break;
            }
            for (final UUID id : missing) {
                try {
                    this.transactions.executeWithoutResult(status -> {
                        this.database.sql("SELECT id FROM proposal WHERE id = ? FOR SHARE").param(id)
                                .query(UUID.class).optional();
                        this.refresh(id);
                    });
                    written++;
                } catch (final RuntimeException failure) {
                    LOG.warn("The search row of proposal {} could not be written; it is written at its next change",
                            id, failure);
                    failed.add(id);
                }
            }
        }
        if (written > 0) {
            LOG.info("Wrote the search rows of {} proposals", written);
        }
        return written;
    }

    /**
     * Finds when a proposal was decided: the last move into a decided state from one that was not.
     *
     * @param proposal the proposal
     * @param project  its project
     * @param template the project's template now
     * @param stored   what is stored of the proposal
     * @param versions the template versions read so far
     * @return when it was decided, or {@code null} if its state now is not a decided one
     */
    @Nullable
    private Instant decidedAt(@NotNull final UUID proposal,
                              @NotNull final UUID project,
                              @NotNull final TemplateDefinition template,
                              @NotNull final Stored stored,
                              @NotNull final Map<Integer, TemplateDefinition> versions) {
        final boolean now = template.findState(stored.state()).map(StateDefinition::kind)
                .map(SearchIndex::decided).orElse(false);
        if (!now) {
            return null;
        }
        final List<Move> moves = this.database.sql("SELECT from_state, to_state, at, template_version "
                        + "FROM trail_entry WHERE proposal_id = ? AND kind = 'transition' ORDER BY seq DESC")
                .param(proposal)
                .query((row, index) -> new Move(row.getString("from_state"), row.getString("to_state"),
                        row.getTimestamp("at").toInstant(), row.getInt("template_version")))
                .list();
        for (final Move move : moves) {
            final TemplateDefinition then = this.template(project, move.templateVersion(), versions);
            if (this.decidedIn(then, move.to()) && !this.decidedIn(then, move.from())) {
                return move.at();
            }
        }
        return stored.stateEnteredAt();
    }

    /**
     * Tells whether a state of a template version is a decided one.
     *
     * @param template the template version
     * @param state    the state key, or {@code null}
     * @return {@code true} if the state exists there and is decided
     */
    private boolean decidedIn(@NotNull final TemplateDefinition template, @Nullable final String state) {
        return state != null && template.findState(state).map(StateDefinition::kind).map(SearchIndex::decided)
                .orElse(false);
    }

    /**
     * Reads a template version once per refresh.
     *
     * @param project  the project
     * @param version  the version
     * @param versions the versions read so far
     * @return the template version
     */
    @NotNull
    private TemplateDefinition template(@NotNull final UUID project,
                                        final int version,
                                        @NotNull final Map<Integer, TemplateDefinition> versions) {
        return versions.computeIfAbsent(version, number -> this.templates.require(project, number));
    }

    /**
     * Returns the latest of some instants.
     *
     * @param first  the first
     * @param second the second
     * @param third  the third
     * @param fourth the fourth, or {@code null}
     * @return the latest
     */
    @NotNull
    private static Instant latest(@NotNull final Instant first,
                                  @NotNull final Instant second,
                                  @NotNull final Instant third,
                                  @Nullable final Instant fourth) {
        Instant latest = first.isAfter(second) ? first : second;
        latest = latest.isAfter(third) ? latest : third;
        return fourth != null && fourth.isAfter(latest) ? fourth : latest;
    }

    /**
     * What a refresh reads of a proposal.
     *
     * @param projectKey     the key of its project
     * @param projectId      the id of its project
     * @param number         its number
     * @param title          its title
     * @param state          its state key
     * @param stateEnteredAt when it entered the state
     * @param content        the stored text to index
     * @param format         the stored format of that text
     * @param activityAt     its last change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stored(@NotNull String projectKey,
                          @NotNull UUID projectId,
                          int number,
                          @NotNull String title,
                          @NotNull String state,
                          @NotNull Instant stateEnteredAt,
                          @NotNull String content,
                          int format,
                          @NotNull Instant activityAt) {
    }

    /**
     * A move of the trail.
     *
     * @param from            the state left, or {@code null}
     * @param to              the state entered
     * @param at              when
     * @param templateVersion the template version the keys belong to
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Move(@Nullable String from, @NotNull String to, @NotNull Instant at, int templateVersion) {
    }
}
