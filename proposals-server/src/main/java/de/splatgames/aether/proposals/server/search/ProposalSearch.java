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


package de.splatgames.aether.proposals.server.search;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.DraftSight;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.search.index.SearchIndex;
import de.splatgames.aether.proposals.server.search.query.Filter;
import de.splatgames.aether.proposals.server.search.query.NumberRange;
import de.splatgames.aether.proposals.server.search.query.QueryException;
import de.splatgames.aether.proposals.server.search.query.QueryParser;
import de.splatgames.aether.proposals.server.search.query.SearchQuery;
import de.splatgames.aether.proposals.server.search.query.SortOrder;
import de.splatgames.aether.proposals.server.search.query.TextTerm;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.GroupDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Searches a project's proposals.
 *
 * <p>A search sees what the list of the project shows: every proposal of a project the reader may read, except a
 * proposal without a published version for a reader who may not see it (see {@link DraftSight}); totals and counts
 * leave such proposals out the same way. Words match the start of words in the title, the
 * number as readers see it, the group, the header fields and the text of the newest version (of the draft before the
 * first version); titles also match words typed with a small mistake. A number alone jumps: the proposal with that
 * number first, then the numbers starting with it. Several filters of one key match any of their values
 * ({@code is:review is:parked}); filters of different keys must all hold.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProposalSearch {

    /**
     * How many results a page holds without a limit.
     */
    public static final int DEFAULT_LIMIT = 50;

    /**
     * How many results a page holds at most.
     */
    public static final int MAX_LIMIT = 100;

    /**
     * How many searches one count request may ask for.
     */
    public static final int MAX_COUNTS = 12;

    /**
     * The furthest a page may start.
     */
    static final int MAX_OFFSET = 100_000;

    /**
     * How many characters of the text a result reads for its snippet.
     */
    private static final int SNIPPET_SOURCE = 20_000;

    /**
     * The shortest word that also matches titles with a small mistake.
     */
    private static final int FUZZY_LENGTH = 4;

    /**
     * How close a word must come to a title word to count as a typo of it, from 0 to 1. The extension's default of
     * 0.6 misses a single dropped letter in a short word ({@code secton}); 0.5 still keeps unrelated words apart.
     */
    private static final String FUZZY_THRESHOLD = "0.5";

    /**
     * Reads the header fields of a result.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Checks that the reader may read the project.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Runs each search in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Creates the search.
     *
     * @param database runs the statements
     * @param lookup   checks that the reader may read the project
     * @param snapshot runs each search in one snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProposalSearch(@NotNull final JdbcClient database,
                          @NotNull final ProposalLookup lookup,
                          @NotNull final ReadSnapshot snapshot) {
        this.database = Objects.requireNonNull(database, "database");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    /**
     * Runs a search.
     *
     * @param actor  who searches, or {@code null} for a visitor
     * @param key    the project key
     * @param text   the search as typed; empty for every proposal
     * @param cursor the cursor a previous page named, or {@code null} for the first page
     * @param limit  how many results the page holds, from 1 to {@value #MAX_LIMIT}
     * @return the page
     * @throws NullPointerException if {@code key} or {@code text} is {@code null}
     * @throws ApiException         {@code 404} if the project is missing or hidden, {@code 400} with type
     *                              {@code query-invalid} if the search is refused, {@code 422} for a cursor no page
     *                              named or a limit out of range
     */
    @NotNull
    public SearchPage search(@Nullable final Actor actor,
                             @NotNull final String key,
                             @NotNull final String text,
                             @Nullable final String cursor,
                             final int limit) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(text, "text");
        if (limit < 1 || limit > MAX_LIMIT) {
            throw ApiException.invalid("A page holds 1 to " + MAX_LIMIT + " results, not " + limit);
        }
        final int offset = offset(cursor);
        return this.snapshot.read(() -> {
            this.fuzzy();
            final Project project = this.lookup.project(actor, key, ProposalAction.READ);
            final TemplateDefinition template = this.lookup.template(project);
            final Plan plan = this.plan(project, template, actor, text);
            return this.run(actor, project, template, plan, offset, limit);
        });
    }

    /**
     * Counts how many proposals several searches find, for the counts beside the views.
     *
     * <p>A search that is refused does not fail the others: its count is {@code null} and its error says why, since a
     * saved view may name a state a later template no longer has.
     *
     * @param actor   who searches, or {@code null} for a visitor
     * @param key     the project key
     * @param queries the searches, at most {@value #MAX_COUNTS}
     * @return one count per search, in the order asked
     * @throws NullPointerException if an argument or a search is {@code null}
     * @throws ApiException         {@code 404} if the project is missing or hidden, {@code 422} for more than
     *                              {@value #MAX_COUNTS} searches
     */
    @NotNull
    @Unmodifiable
    public List<SearchCount> counts(@Nullable final Actor actor,
                                    @NotNull final String key,
                                    @NotNull final List<String> queries) {
        Objects.requireNonNull(key, "key");
        final List<String> asked = List.copyOf(queries);
        if (asked.size() > MAX_COUNTS) {
            throw ApiException.invalid("One request counts at most " + MAX_COUNTS + " searches, not " + asked.size());
        }
        return this.snapshot.read(() -> {
            this.fuzzy();
            final Project project = this.lookup.project(actor, key, ProposalAction.READ);
            final TemplateDefinition template = this.lookup.template(project);
            final List<SearchCount> counts = new ArrayList<>();
            for (final String query : asked) {
                final Plan plan;
                try {
                    plan = this.plan(project, template, actor, query);
                } catch (final ApiException refused) {
                    counts.add(new SearchCount(query, null, refused.getMessage()));
                    continue;
                }
                final Integer count = this.database.sql("SELECT count(*) FROM proposal_search s WHERE "
                                + plan.where())
                        .params(plan.whereParams()).query(Integer.class).single();
                counts.add(new SearchCount(query, count, null));
            }
            return List.copyOf(counts);
        });
    }

    /**
     * Checks a search against a project without running it, as saving a view does.
     *
     * @param actor who searches, or {@code null}
     * @param key   the project key
     * @param text  the search
     * @throws NullPointerException if {@code key} or {@code text} is {@code null}
     * @throws ApiException         {@code 404} if the project is missing or hidden, {@code 400} with type
     *                              {@code query-invalid} if the search is refused
     */
    public void check(@Nullable final Actor actor, @NotNull final String key, @NotNull final String text) {
        this.snapshot.read(() -> {
            final Project project = this.lookup.project(actor, key, ProposalAction.READ);
            return this.plan(project, this.lookup.template(project), actor, text);
        });
    }

    /**
     * Sets how close a typo must come to a title word, for the rest of the current transaction only.
     */
    private void fuzzy() {
        this.database.sql("SELECT set_config('pg_trgm.word_similarity_threshold', ?, true)")
                .param(FUZZY_THRESHOLD).query(String.class).single();
    }

    /**
     * Turns a refused query into the problem the client sees.
     *
     * @param refused the refusal
     * @return the problem: {@code 400} with type {@code query-invalid}, the reason, the key at fault and the range
     */
    @NotNull
    static ApiException problem(@NotNull final QueryException refused) {
        ApiException problem = ApiException.badRequest(ProblemType.QUERY_INVALID, refused.getMessage())
                .with("reason", refused.reason().code())
                .with("start", refused.start())
                .with("end", refused.end());
        if (refused.key() != null) {
            problem = problem.with("key", refused.key());
        }
        return problem;
    }

    /**
     * Reads a cursor.
     *
     * @param cursor the cursor, or {@code null}
     * @return where the page starts
     * @throws ApiException {@code 422} for a cursor no page named
     */
    private static int offset(@Nullable final String cursor) {
        if (cursor == null || cursor.isEmpty()) {
            return 0;
        }
        try {
            final int offset = Integer.parseInt(cursor);
            if (offset >= 1 && offset <= MAX_OFFSET) {
                return offset;
            }
        } catch (final NumberFormatException ignored) {
            // Falls through to the refusal below.
        }
        throw ApiException.invalid("The cursor " + cursor + " is not one a page named");
    }

    /**
     * Parses a search and resolves it against the project.
     *
     * @param project  the project
     * @param template its template
     * @param actor    who searches, or {@code null}
     * @param text     the search
     * @return the plan
     * @throws ApiException {@code 400} with type {@code query-invalid} if the search is refused
     */
    @NotNull
    private Plan plan(@NotNull final Project project,
                      @NotNull final TemplateDefinition template,
                      @Nullable final Actor actor,
                      @NotNull final String text) {
        final Set<String> fieldKeys = template.fields().stream().map(FieldDefinition::key)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        try {
            final SearchQuery query = QueryParser.parse(text, fieldKeys);
            return new Planner(project, template, actor).plan(query);
        } catch (final QueryException refused) {
            throw problem(refused);
        }
    }

    /**
     * Runs a plan.
     *
     * @param actor    who searches, or {@code null} when nobody is signed in
     * @param project  the project
     * @param template its template
     * @param plan     the plan
     * @param offset   where the page starts
     * @param limit    how many results it holds
     * @return the page
     */
    @NotNull
    private SearchPage run(@Nullable final Actor actor,
                           @NotNull final Project project,
                           @NotNull final TemplateDefinition template,
                           @NotNull final Plan plan,
                           final int offset,
                           final int limit) {
        final List<Object> params = new ArrayList<>(plan.selectParams());
        params.addAll(plan.whereParams());
        params.addAll(plan.orderParams());
        params.add(limit + 1);
        params.add(offset);
        final boolean words = !plan.words().isEmpty() || !plan.phrases().isEmpty();
        final String sql = "SELECT s.proposal_id, s.number, s.title, s.state, s.group_key, s.fields::text AS fields, "
                + "s.lead, "
                + "s.authors, s.activity_at, s.decided_at, p.state_entered_at, "
                + (words ? "left(s.body, " + SNIPPET_SOURCE + ")" : "NULL") + " AS body, "
                + plan.select() + " AS rank, count(*) OVER () AS total "
                + "FROM proposal_search s JOIN proposal p ON p.id = s.proposal_id WHERE " + plan.where()
                + " ORDER BY " + plan.order() + " LIMIT ? OFFSET ?";
        final int[] total = {0};
        final List<UUID> ids = new ArrayList<>();
        final List<SearchHit> found = new ArrayList<>(this.database.sql(sql).params(params)
                .query((row, index) -> {
                    total[0] = row.getInt("total");
                    ids.add(row.getObject("proposal_id", UUID.class));
                    return hit(project, template, plan, row);
                }).list());
        final Map<UUID, SearchHit.Talk> talks = this.talks(actor, ids);
        final List<SearchHit> hits = new ArrayList<>(found.size());
        for (int i = 0; i < found.size(); i++) {
            hits.add(found.get(i).withTalk(talks.getOrDefault(ids.get(i), actor == null ? SearchHit.Talk.NONE
                    : new SearchHit.Talk(0, 0, 0))));
        }
        if (hits.isEmpty() && offset > 0) {
            total[0] = this.database.sql("SELECT count(*) FROM proposal_search s WHERE " + plan.where())
                    .params(plan.whereParams()).query(Integer.class).single();
        }
        final boolean more = hits.size() > limit;
        if (more) {
            hits.removeLast();
        }
        return new SearchPage(hits, total[0], more ? Integer.toString(offset + limit) : null, null,
                plan.understood());
    }

    /**
     * Reads how the discussions of found proposals stand, in one query: visible posts, open concerns and, for a
     * signed-in reader, the posts by others after their read marker, the way the discussion itself counts them.
     *
     * @param actor     who searches, or {@code null} when nobody is signed in
     * @param proposals the proposals found
     * @return the state of each proposal's discussion; a proposal without a discussion is missing
     */
    @NotNull
    private Map<UUID, SearchHit.Talk> talks(@Nullable final Actor actor, @NotNull final List<UUID> proposals) {
        if (proposals.isEmpty()) {
            return Map.of();
        }
        final UUID person = actor == null ? null : actor.person().value();
        final Map<UUID, SearchHit.Talk> talks = new HashMap<>();
        this.database.sql("SELECT d.proposal_id, count(p.id) AS posts, "
                        + "count(p.id) FILTER (WHERE p.concern = 'open') AS concerns, "
                        + "count(p.id) FILTER (WHERE p.author_id <> ?::uuid AND p.seq > coalesce(r.last_seq, 0)) "
                        + "AS unread "
                        + "FROM discussion d "
                        + "LEFT JOIN post p ON p.discussion_id = d.id AND p.hidden_at IS NULL "
                        + "LEFT JOIN discussion_read r ON r.discussion_id = d.id AND r.person_id = ?::uuid "
                        + "WHERE d.proposal_id = ANY(?::uuid[]) GROUP BY d.proposal_id, r.last_seq")
                .params(person, person, proposals.stream().map(UUID::toString).toArray(String[]::new))
                .query((row, index) -> Map.entry(row.getObject("proposal_id", UUID.class),
                        new SearchHit.Talk(row.getInt("posts"), row.getInt("concerns"),
                                person == null ? null : row.getInt("unread"))))
                .list().forEach(entry -> talks.put(entry.getKey(), entry.getValue()));
        return talks;
    }

    /**
     * Reads one result.
     *
     * @param project  the project
     * @param template its template
     * @param plan     the plan
     * @param row      the row
     * @return the result
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static SearchHit hit(@NotNull final Project project,
                                 @NotNull final TemplateDefinition template,
                                 @NotNull final Plan plan,
                                 @NotNull final ResultSet row) throws SQLException {
        final int number = row.getInt("number");
        final String title = row.getString("title");
        final String state = row.getString("state");
        final Optional<StateDefinition> definition = template.findState(state);
        final String group = row.getString("group_key");
        final String groupName = group == null ? null : template.groups().stream()
                .filter(candidate -> candidate.key().equals(group)).map(GroupDefinition::name).findFirst()
                .orElse(group);
        final Map<String, String> fields = new LinkedHashMap<>();
        final JsonNode node = JSON.readTree(row.getString("fields"));
        node.properties().forEach(entry -> {
            if (!entry.getValue().asString().isEmpty()) {
                fields.put(entry.getKey(), entry.getValue().asString());
            }
        });
        final Array array = row.getArray("authors");
        final List<PersonId> authors = Arrays.stream((Object[]) array.getArray())
                .map(value -> new PersonId(value instanceof final UUID id ? id : UUID.fromString(value.toString())))
                .toList();
        final Timestamp decided = row.getTimestamp("decided_at");
        final String body = row.getString("body");
        final Snippet snippet = body == null ? null : Snippets.snippet(body, plan.words(), plan.phrases());
        final SearchHit.Match match;
        if (plan.jump() != null) {
            match = number == plan.jump() ? SearchHit.Match.NUMBER : SearchHit.Match.NUMBER_PREFIX;
        } else {
            match = plan.words().isEmpty() && plan.phrases().isEmpty() ? SearchHit.Match.FILTERS
                    : SearchHit.Match.TEXT;
        }
        return new SearchHit(number, project.formatNumber(number), title,
                Snippets.marks(title, plan.words(), plan.phrases()), state,
                definition.map(StateDefinition::name).orElse(state),
                definition.map(StateDefinition::kind).orElse(StateKind.DRAFT), group, groupName, fields, authors,
                row.getTimestamp("activity_at").toInstant(), decided == null ? null : decided.toInstant(),
                row.getTimestamp("state_entered_at").toInstant(), row.getString("lead"), snippet, match,
                SearchHit.Talk.NONE);
    }

    /**
     * A search resolved against a project: the SQL that runs it and what it understood.
     *
     * @param where        the condition
     * @param whereParams  its parameters
     * @param select       the rank expression
     * @param selectParams its parameters
     * @param order        the order
     * @param orderParams  its parameters
     * @param words        the positive words, for marks and snippets
     * @param phrases      the positive phrases, for marks and snippets
     * @param jump         the number jumped to, or {@code null}
     * @param understood   what the search understood
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Plan(@NotNull String where,
                        @NotNull List<Object> whereParams,
                        @NotNull String select,
                        @NotNull List<Object> selectParams,
                        @NotNull String order,
                        @NotNull List<Object> orderParams,
                        @NotNull List<String> words,
                        @NotNull List<String> phrases,
                        @Nullable Integer jump,
                        @NotNull List<Understood> understood) {
    }

    /**
     * Resolves one query against a project.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Planner {

        /**
         * The project.
         */
        @NotNull
        private final Project project;

        /**
         * Its template.
         */
        @NotNull
        private final TemplateDefinition template;

        /**
         * Who searches, or {@code null}.
         */
        @Nullable
        private final Actor actor;

        /**
         * The conditions, joined with {@code AND}.
         */
        @NotNull
        private final List<String> conditions = new ArrayList<>();

        /**
         * Their parameters.
         */
        @NotNull
        private final List<Object> params = new ArrayList<>();

        /**
         * What was understood, with where it started in the query.
         */
        @NotNull
        private final Map<Integer, Understood> understood = new LinkedHashMap<>();

        /**
         * Prepares the resolution.
         *
         * @param project  the project
         * @param template its template
         * @param actor    who searches, or {@code null}
         */
        Planner(@NotNull final Project project,
                @NotNull final TemplateDefinition template,
                @Nullable final Actor actor) {
            this.project = project;
            this.template = template;
            this.actor = actor;
        }

        /**
         * Resolves the query.
         *
         * @param query the parsed query
         * @return the plan
         * @throws QueryException if a value names nothing the project knows
         */
        @NotNull
        Plan plan(@NotNull final SearchQuery query) {
            this.conditions.add("s.project_id = ?");
            this.params.add(this.project.id());
            final DraftSight sight = ProposalSearch.this.lookup.sight(this.actor, this.project);
            this.conditions.add("EXISTS (SELECT 1 FROM proposal sp WHERE sp.id = s.proposal_id AND " + sight.sql("sp")
                    + ")");
            this.params.addAll(sight.params());
            final Map<String, List<Filter>> byKey = new LinkedHashMap<>();
            for (final Filter filter : query.filters()) {
                byKey.computeIfAbsent(filter.key(), key -> new ArrayList<>()).add(filter);
            }
            byKey.forEach(this::filters);
            this.ranges(query);

            final TextTerm jumpTerm = query.jump();
            final boolean jumps = jumpTerm != null && (jumpTerm.prefix() == null
                    || jumpTerm.prefix().equalsIgnoreCase(this.project.numberPrefix()));
            String select = "0";
            final List<Object> selectParams = new ArrayList<>();
            String order;
            final List<Object> orderParams = new ArrayList<>();
            final List<String> words = new ArrayList<>();
            final List<String> phrases = new ArrayList<>();
            Integer jump = null;
            if (jumps) {
                jump = Objects.requireNonNull(jumpTerm.number());
                this.conditions.add("(s.number = ? OR s.number::text LIKE ?)");
                this.params.add(jump);
                this.params.add(jump + "%");
                order = "CASE WHEN s.number = ? THEN 0 ELSE 1 END, length(s.number::text), s.number";
                orderParams.add(jump);
                this.understood.put(jumpTerm.start(), new Understood(Understood.Kind.NUMBER, "number",
                        this.project.formatNumber(jump), false));
            } else {
                final List<String> positive = new ArrayList<>();
                final List<Object> positiveParams = new ArrayList<>();
                for (final TextTerm term : query.text()) {
                    this.understood.put(term.start(), new Understood(term.phrase() ? Understood.Kind.PHRASE
                            : Understood.Kind.WORD, term.phrase() ? "phrase" : "word", term.text(), term.negated()));
                    if (term.text().codePoints().noneMatch(Character::isLetterOrDigit)) {
                        continue;
                    }
                    final String tsquery = term.phrase() ? "phraseto_tsquery('simple', ?)"
                            : "CAST(regexp_replace(plainto_tsquery('simple', ?)::text, '''$', ''':*') AS tsquery)";
                    if (term.negated()) {
                        this.conditions.add("NOT (s.document @@ " + tsquery + ")");
                        this.params.add(term.text());
                        continue;
                    }
                    positive.add(tsquery);
                    positiveParams.add(term.text());
                    if (!term.phrase() && term.text().length() >= FUZZY_LENGTH) {
                        this.conditions.add("(s.document @@ " + tsquery + " OR lower(s.title) %> lower(?))");
                        this.params.add(term.text());
                        this.params.add(term.text());
                    } else {
                        this.conditions.add("s.document @@ " + tsquery);
                        this.params.add(term.text());
                    }
                    (term.phrase() ? phrases : words).add(term.text());
                }
                if (positive.isEmpty()) {
                    order = null;
                } else {
                    select = "ts_rank(s.document, " + String.join(" && ", positive) + ")"
                            + " + word_similarity(lower(?), lower(s.title))";
                    selectParams.addAll(positiveParams);
                    selectParams.add(String.join(" ", positiveParams.stream().map(Object::toString).toList()));
                    order = "rank DESC, s.number DESC";
                }
                if (order == null) {
                    // A search by decision year reads best latest decision first.
                    order = query.filters().stream().anyMatch(filter -> !filter.negated()
                            && "decided".equalsIgnoreCase(filter.key()))
                            ? "s.decided_at DESC NULLS LAST, s.number DESC" : "s.activity_at DESC, s.number DESC";
                }
            }
            final SortOrder sort = query.sort();
            if (sort != null) {
                orderParams.clear();
                order = switch (sort) {
                    case RECENT -> "s.activity_at DESC, s.number DESC";
                    case NUMBER -> "s.number";
                    case DECIDED -> "s.decided_at DESC NULLS LAST, s.number DESC";
                };
                final int at = query.text().size() + query.filters().size() + query.ranges().size();
                this.understood.put(Integer.MAX_VALUE - at, new Understood(Understood.Kind.SORT, "sort",
                        sort.word(), false));
            }
            final List<Understood> parts = this.understood.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey()).map(Map.Entry::getValue).toList();
            return new Plan(String.join(" AND ", this.conditions), List.copyOf(this.params), select,
                    List.copyOf(selectParams), order, List.copyOf(orderParams), List.copyOf(words),
                    List.copyOf(phrases), jump, parts);
        }

        /**
         * Adds the filters of one key: the positive ones match any of their values, the negated ones none.
         *
         * @param key     the key
         * @param filters its filters
         * @throws QueryException if a value names nothing the project knows
         */
        private void filters(@NotNull final String key, @NotNull final List<Filter> filters) {
            final List<String> any = new ArrayList<>();
            final List<Object> anyParams = new ArrayList<>();
            for (final Filter filter : filters) {
                final List<Object> params = new ArrayList<>();
                final String condition = this.condition(filter, params);
                if (filter.negated()) {
                    this.conditions.add("NOT (" + condition + ")");
                    this.params.addAll(params);
                } else {
                    any.add(condition);
                    anyParams.addAll(params);
                }
            }
            if (!any.isEmpty()) {
                this.conditions.add("(" + String.join(" OR ", any) + ")");
                this.params.addAll(anyParams);
            }
        }

        /**
         * Resolves one filter.
         *
         * @param filter the filter
         * @param params where its parameters go
         * @return its condition
         * @throws QueryException if the value names nothing the project knows
         */
        @NotNull
        private String condition(@NotNull final Filter filter, @NotNull final List<Object> params) {
            final String value = filter.value();
            return switch (filter.key()) {
                case "is" -> {
                    final List<StateDefinition> states = this.states(filter);
                    this.note(filter, states.stream().map(StateDefinition::name).collect(Collectors.joining(", ")));
                    states.forEach(state -> params.add(state.key()));
                    yield "s.state IN (" + placeholders(states.size()) + ")";
                }
                case "group" -> {
                    final List<GroupDefinition> groups = this.groups(filter);
                    this.note(filter, groups.stream().map(GroupDefinition::name).collect(Collectors.joining(", ")));
                    groups.forEach(group -> params.add(group.key()));
                    yield "s.group_key IN (" + placeholders(groups.size()) + ")";
                }
                case "by" -> {
                    final Optional<UUID> person = this.person(filter);
                    this.note(filter, value.toLowerCase(Locale.ROOT));
                    if (person.isEmpty()) {
                        yield "FALSE";
                    }
                    params.add(person.get().toString());
                    yield "s.authors @> ARRAY[CAST(? AS uuid)]";
                }
                case "decided" -> {
                    final int dots = value.indexOf("..");
                    final int from = Integer.parseInt(dots < 0 ? value : value.substring(0, dots));
                    final int to = dots < 0 ? from : Integer.parseInt(value.substring(dots + 2));
                    this.note(filter, value);
                    params.add(Timestamp.from(LocalDate.of(from, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant()));
                    params.add(Timestamp.from(LocalDate.of(to + 1, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant()));
                    yield "(s.decided_at >= ? AND s.decided_at < ?)";
                }
                default -> {
                    final FieldDefinition field = this.template.fields().stream()
                            .filter(candidate -> candidate.key().equalsIgnoreCase(filter.key())).findFirst()
                            .orElseThrow(() -> new QueryException("There is no field " + filter.key() + ".",
                                    QueryException.Reason.UNKNOWN_KEY, filter.key(), filter.start(), filter.end()));
                    this.note(filter, value);
                    params.add(field.key());
                    params.add(value);
                    yield "lower(s.fields ->> ?) = lower(?)";
                }
            };
        }

        /**
         * Resolves the states an {@code is:} filter names: a state key, a state name, a kind, {@code open} or
         * {@code decided}, ignoring case.
         *
         * @param filter the filter
         * @return the states, at least one
         * @throws QueryException if the value names no state
         */
        @NotNull
        private List<StateDefinition> states(@NotNull final Filter filter) {
            final String value = filter.value();
            final List<StateDefinition> all = this.template.states();
            final List<Predicate<StateDefinition>> tries = List.of(
                    state -> state.key().equalsIgnoreCase(value),
                    state -> state.name().equalsIgnoreCase(value),
                    state -> state.kind().code().equalsIgnoreCase(value),
                    state -> "decided".equalsIgnoreCase(value) && SearchIndex.decided(state.kind()),
                    state -> "open".equalsIgnoreCase(value) && !SearchIndex.decided(state.kind()));
            for (final Predicate<StateDefinition> attempt : tries) {
                final List<StateDefinition> found = all.stream().filter(attempt).toList();
                if (!found.isEmpty()) {
                    return found;
                }
            }
            throw new QueryException("No state is called " + value + ". States here: " + all.stream()
                    .map(StateDefinition::key).collect(Collectors.joining(", ")) + "; also open and decided.",
                    "is", filter.start(), filter.end());
        }

        /**
         * Resolves the groups a {@code group:} filter names: a key or a name, ignoring case, or else every group
         * whose key or name starts with the value.
         *
         * @param filter the filter
         * @return the groups, at least one
         * @throws QueryException if the value names no group
         */
        @NotNull
        private List<GroupDefinition> groups(@NotNull final Filter filter) {
            final String value = filter.value().toLowerCase(Locale.ROOT);
            final List<GroupDefinition> all = this.template.groups();
            final List<GroupDefinition> exact = all.stream().filter(group -> group.key().equalsIgnoreCase(value)
                    || group.name().equalsIgnoreCase(value)).toList();
            if (!exact.isEmpty()) {
                return exact;
            }
            final List<GroupDefinition> start = all.stream().filter(group -> group.key().toLowerCase(Locale.ROOT)
                    .startsWith(value) || group.name().toLowerCase(Locale.ROOT).startsWith(value)).toList();
            if (!start.isEmpty()) {
                return start;
            }
            throw new QueryException(all.isEmpty() ? "This project has no groups."
                    : "No group is called " + filter.value() + ". Groups here: " + all.stream()
                    .map(GroupDefinition::key).collect(Collectors.joining(", ")) + ".", "group", filter.start(),
                    filter.end());
        }

        /**
         * Resolves the person a {@code by:} filter names.
         *
         * @param filter the filter
         * @return the person's account id, empty if no account has that username
         * @throws QueryException for {@code by:me} without a signed-in reader
         */
        @NotNull
        private Optional<UUID> person(@NotNull final Filter filter) {
            if (filter.value().equalsIgnoreCase("me")) {
                if (this.actor == null) {
                    throw new QueryException("by:me needs you to be signed in.", "by", filter.start(), filter.end());
                }
                return Optional.of(this.actor.person().value());
            }
            final String username = filter.value().startsWith("@") ? filter.value().substring(1) : filter.value();
            return ProposalSearch.this.database.sql("SELECT id FROM account WHERE username = ?")
                    .param(username.toLowerCase(Locale.ROOT)).query(UUID.class).optional();
        }

        /**
         * Adds the ranges: the positive ones match any, the negated ones none.
         *
         * @param query the query
         */
        private void ranges(@NotNull final SearchQuery query) {
            final List<String> any = new ArrayList<>();
            final List<Object> anyParams = new ArrayList<>();
            int index = 0;
            for (final NumberRange range : query.ranges()) {
                final String text = range.from() + ".." + (range.to() == Integer.MAX_VALUE ? "" : range.to());
                this.understood.put(Integer.MAX_VALUE / 2 + index++, new Understood(Understood.Kind.RANGE, "number",
                        range.from() == range.to() ? Integer.toString(range.from()) : text, range.negated()));
                if (range.negated()) {
                    this.conditions.add("NOT (s.number BETWEEN ? AND ?)");
                    this.params.add(range.from());
                    this.params.add(range.to());
                } else {
                    any.add("s.number BETWEEN ? AND ?");
                    anyParams.add(range.from());
                    anyParams.add(range.to());
                }
            }
            if (!any.isEmpty()) {
                this.conditions.add("(" + String.join(" OR ", any) + ")");
                this.params.addAll(anyParams);
            }
        }

        /**
         * Notes a filter as understood.
         *
         * @param filter the filter
         * @param value  what it means
         */
        private void note(@NotNull final Filter filter, @NotNull final String value) {
            this.understood.put(filter.start(), new Understood(Understood.Kind.FILTER, filter.key(), value,
                    filter.negated()));
        }
    }

    /**
     * Returns placeholders for a list of parameters.
     *
     * @param count how many, at least 1
     * @return {@code ?, ?, ?}
     */
    @NotNull
    private static String placeholders(final int count) {
        return String.join(", ", Collections.nCopies(count, "?"));
    }
}
