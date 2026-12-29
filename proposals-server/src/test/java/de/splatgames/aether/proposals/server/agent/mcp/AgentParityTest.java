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

package de.splatgames.aether.proposals.server.agent.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.agent.token.AgentTokenScope;
import de.splatgames.aether.proposals.server.agent.token.AgentTokens;
import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.template.TemplateCodec;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import de.splatgames.aether.proposals.server.testing.TestActors;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Compares an agent with its person, write for write: random sequences drawn from every writing tool run over REST
 * as two people in one project and over the agent endpoint as the agents of two other people in a twin project. One
 * of the two is the project's owner, the other an outsider. Every call must be allowed or refused alike, a refusal
 * with the same status and problem type, and after every allowed call the affected resources read back the same in
 * both projects once ids, times and the agent's mark are set aside.
 *
 * <p>The number of seeds comes from {@code proposals.seeds}: a number, or {@code all} for {@value #ALL_SEEDS} seeds
 * of {@value #ALL_STEPS} calls each instead of {@value #STEPS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentParityTest {

    /**
     * The seeds of a normal build.
     */
    private static final int DEFAULT_SEEDS = 3;

    /**
     * The seeds of the long run.
     */
    private static final int ALL_SEEDS = 200;

    /**
     * The calls of one sequence in a normal build.
     */
    private static final int STEPS = 16;

    /**
     * The calls of one sequence in the long run.
     */
    private static final int ALL_STEPS = 40;

    /**
     * Writes and reads the JSON of the tool arguments and the read-backs.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Any id, to be set aside when read-backs are compared.
     */
    private static final Pattern ID = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /**
     * Any instant, to be set aside when read-backs are compared.
     */
    private static final Pattern TIME = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z");

    /**
     * A path variable in a route pattern.
     */
    private static final Pattern VARIABLE = Pattern.compile("\\{([^}:]+)(:[^}]*)?}");

    /**
     * The people of both sides by port, made once: signing in takes long, and every sequence works in projects of
     * its own, so the people can be shared.
     */
    private static final Map<Integer, List<Cast>> CASTS = new HashMap<>();

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates the accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * Reads the accounts back.
     */
    @Autowired
    private AccountRows rows;

    /**
     * Creates the tokens.
     */
    @Autowired
    private AgentTokens tokens;

    /**
     * The clock the server reads, for the end dates of review rounds.
     */
    @Autowired
    private MutableClock clock;

    /**
     * Counts sign-ins; cleared before each sequence, so that the four sign-ins of the first never meet a limit.
     */
    @Autowired
    private SignInThrottle throttle;

    /**
     * Knows the HTTP method and path of every controller method.
     */
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mapping;

    /**
     * Returns the seeds to run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    /**
     * Runs the instance setup first, as it is refused once any account exists, and forgets earlier sign-ins.
     */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.throttle.clear();
    }

    /**
     * Creates a fresh member.
     *
     * @return the account
     */
    @NotNull
    private Account member() {
        return this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow();
    }

    /**
     * Returns the route of every tool.
     *
     * @return the HTTP method and path pattern by tool name
     */
    @NotNull
    private Map<String, Route> routes() {
        final Map<String, Route> routes = new HashMap<>();
        for (final Map.Entry<RequestMappingInfo, HandlerMethod> handler : this.mapping.getHandlerMethods()
                .entrySet()) {
            AgentToolCatalog.toolFor(handler.getValue().getMethod()).ifPresent(entry -> {
                final RequestMappingInfo info = handler.getKey();
                final String method = info.getMethodsCondition().getMethods().iterator().next().name();
                final String path = Objects.requireNonNull(info.getPathPatternsCondition()).getPatternValues()
                        .iterator().next();
                routes.put(entry.name(), new Route(method, path));
            });
        }
        return routes;
    }

    @Test
    @DisplayName("the sequences draw every writing tool of the catalog")
    void drawsEveryWritingTool() {
        final Set<String> writing = this.routes().entrySet().stream()
                .filter(route -> !route.getValue().method().equals("GET")).map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));
        final Set<String> drawn = new TreeSet<>();
        final Random random = new Random(0);
        for (int draw = 0; draw < 5_000; draw++) {
            drawn.add(Step.random(random, LocalDate.of(2026, 12, 26)).tool());
        }
        assertThat(drawn).isEqualTo(writing);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an agent is allowed and refused exactly what its person is, and leaves the same state behind")
    void sameRights(final long seed) throws IOException {
        final Random random = new Random(seed);
        final Map<String, Route> routes = this.routes();
        final boolean open = random.nextBoolean();
        final Twin people = this.twin(false, open);
        final Twin agents = this.twin(true, open);
        final LocalDate today = LocalDate.ofInstant(this.clock.instant(), ZoneOffset.UTC);
        final List<String> steps = new ArrayList<>();
        final int length = "all".equals(System.getProperty("proposals.seeds")) ? ALL_STEPS : STEPS;
        for (int step = 0; step < length; step++) {
            final int who = random.nextInt(2);
            final Step call = Step.random(random, today);
            final Reply asPerson = people.send(routes, call, who);
            final Reply asAgent = agents.send(routes, call, who);
            steps.add((who == 0 ? "owner " : "outsider ") + call + " -> " + asPerson.status() + " / "
                    + asAgent.status());
            final String story = String.join("\n", steps);
            final boolean allowed = asPerson.status() < 300;
            assertThat(asAgent.status() < 300).as(story + "\n" + asPerson.body() + "\n" + asAgent.body())
                    .isEqualTo(allowed);
            if (!allowed) {
                assertThat(asAgent.status()).as(story).isEqualTo(asPerson.status());
                assertThat(asAgent.problem()).as(story).isEqualTo(asPerson.problem());
                continue;
            }
            for (final Read read : call.reads()) {
                final Reply restState = people.send(routes, read.asStep(), who);
                final Reply agentState = agents.send(routes, read.asStep(), who);
                assertThat(agents.normalize(agentState)).as(story + "\nread back " + read)
                        .isEqualTo(people.normalize(restState));
            }
        }
    }

    /**
     * Creates one side of the comparison: its owner and outsider, and a fresh project the owner creates.
     *
     * @param agent whether the side calls the agent endpoint with tokens of its people
     * @param open  whether the project is public
     * @return the side
     * @throws IOException if a request fails
     */
    @NotNull
    private Twin twin(final boolean agent, final boolean open) throws IOException {
        final Cast cast = CASTS.computeIfAbsent(this.port, port -> List.of(this.cast(false), this.cast(true)))
                .get(agent ? 1 : 0);
        final Twin twin = new Twin(this.port, cast.browsers(), new McpClient(this.port), agent, cast.people(),
                cast.logins(), cast.secrets(), ProposalRig.uniqueKey("tw"), ProposalRig.uniqueKey("tx"));
        final Reply created = twin.send(this.routes(), new Step("project_create", Map.of("body", Map.of("key",
                "$key", "name", "Twin", "visibility", open ? "public" : "private", "numberPrefix", "TW",
                "numberWidth", 3, "preset", "reviewed")), List.of()), 0);
        assertThat(created.status()).as(created.body().toString()).isLessThan(300);
        return twin;
    }

    /**
     * Makes the people of one side: an owner and an outsider, each signed in, with a token on the agent side.
     *
     * @param agent whether the side calls the agent endpoint
     * @return the people
     */
    @NotNull
    private Cast cast(final boolean agent) {
        final List<Account> people = List.of(this.member(), this.member());
        final List<String> secrets = new ArrayList<>();
        if (agent) {
            for (final Account person : people) {
                secrets.add(this.tokens.create(person, "Twin", AgentTokenScope.WRITE, null).secret());
            }
        }
        return new Cast(people.stream().map(Account::id).toList(), people.stream().map(Account::username).toList(),
                secrets, people.stream()
                .map(person -> new ApiClient(this.port).signIn(person.username())).toList());
    }

    /**
     * The people of one side.
     *
     * @param people   the ids of the owner and the outsider
     * @param logins   their usernames
     * @param secrets  their tokens, empty for the REST side
     * @param browsers their signed-in browsers
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Cast(@NotNull List<UUID> people, @NotNull List<String> logins, @NotNull List<String> secrets,
                        @NotNull List<ApiClient> browsers) {
    }

    /**
     * The HTTP method and path pattern of a tool's REST twin.
     *
     * @param method the HTTP method
     * @param path   the path pattern, such as {@code /api/v1/projects/{key}/proposals/{number}}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Route(@NotNull String method, @NotNull String path) {
    }

    /**
     * A read that shows what a write changed.
     *
     * @param tool the reading tool
     * @param args its arguments, with the placeholders of {@link Twin#resolve(Object)}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Read(@NotNull String tool, @NotNull Map<String, Object> args) {

        /**
         * Returns the read as a step without reads of its own.
         *
         * @return the step
         */
        @NotNull
        Step asStep() {
            return new Step(this.tool, this.args, List.of());
        }

        /**
         * Describes the read for a failure message.
         *
         * @return the tool and its arguments
         */
        @NotNull
        @Override
        public String toString() {
            return this.tool + " " + this.args;
        }
    }

    /**
     * One call, as a tool with its arguments, and the reads that show its effect.
     *
     * @param tool  the tool's name
     * @param args  its arguments, with the placeholders of {@link Twin#resolve(Object)}
     * @param reads what to read back after it is allowed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Step(@NotNull String tool, @NotNull Map<String, Object> args, @NotNull List<Read> reads) {

        /**
         * Picks a random call among every writing tool.
         *
         * @param random the random source
         * @param today  the server's date, for the end dates of review rounds
         * @return the call
         */
        @NotNull
        @SuppressWarnings("checkstyle:MethodLength")
        static Step random(@NotNull final Random random, @NotNull final LocalDate today) {
            final int number = random.nextInt(4) == 0 ? 2 : 1;
            final int revision = 1 + random.nextInt(2);
            final int talk = 1 + random.nextInt(4);
            final int seq = 1 + random.nextInt(3);
            final Map<String, Object> proposal = Map.of("key", "$key", "number", number);
            final Map<String, Object> discussion = Map.of("key", "$key", "number", talk);
            final Map<String, Object> post = Map.of("key", "$key", "number", talk, "seq", seq);
            final List<Read> proposalState = List.of(new Read("proposal_read", proposal),
                    new Read("trail_read", proposal), new Read("revision_list", proposal));
            final List<Read> postState = List.of(new Read("post_history", post),
                    new Read("discussion_read", discussion));
            final Map<String, Object> watched = random.nextBoolean()
                    ? Map.of("project", "$key", "target", "project", "number", 0)
                    : Map.of("project", "$key", "target", "proposal", "number", number);
            final String[] states = {"draft", "review", "accepted", "rejected", "withdrawn"};
            return switch (random.nextInt(38)) {
                case 0 -> new Step("project_create", Map.of("body", Map.of("key", "$key2", "name", "Second",
                        "visibility", "public", "numberPrefix", "TX", "numberWidth", 3, "preset", "simple")),
                        List.of(new Read("project_read", Map.of("key", "$key2"))));
                case 1 -> new Step("template_publish", Map.of("key", "$key", "body", Map.of("baseVersion",
                        1 + random.nextInt(2), "definition", "$template")), List.of(new Read("template_read",
                        Map.of("key", "$key")), new Read("project_read", Map.of("key", "$key"))));
                case 2 -> new Step("deciders_set", Map.of("key", "$key", "body", Map.of("deciders",
                        List.of(List.of("$owner"), List.of("$outsider"), List.of("$owner", "$outsider"), List.of())
                                .get(random.nextInt(4)))), List.of(new Read("project_read", Map.of("key", "$key"))));
                case 3, 4, 32 -> new Step("proposal_create", Map.of("key", "$key", "body", Map.of("title",
                        "Twin " + random.nextInt(9))), List.of(new Read("proposal_list", Map.of("key", "$key"))));
                case 5 -> new Step("draft_save", with(proposal, "body", Map.of("draftVersion",
                        1 + random.nextInt(3), "templateVersion", 1, "title", "Saved", "fields", Map.of(),
                        "sections", Map.of("summary", "S", "motivation", "M", "design", "D"))),
                        List.of(new Read("draft_read", proposal), new Read("proposal_read", proposal)));
                case 6, 33 -> new Step("revision_publish", with(proposal, "body", Map.of("draftVersion",
                        1 + random.nextInt(3), "message", "Version")), proposalState);
                case 7 -> switch (random.nextInt(4)) {
                    case 0, 1 -> new Step("proposal_state_change", with(proposal, "body", Map.of("from",
                            states[random.nextInt(2)], "to", states[1 + random.nextInt(4)])), proposalState);
                    case 2 -> new Step("proposal_withdraw", with(proposal, "body", Map.of("from",
                            states[random.nextInt(2)], "to", states[random.nextInt(2) == 0 ? 4 : 1], "reason",
                            "Superseded")), proposalState);
                    default -> new Step("markdown_preview", Map.of("key", "$key", "body", Map.of("markdown",
                            random.nextBoolean() ? "Some *text*" : "```xini\n[.a]\n```")), List.of());
                };
                case 8 -> random.nextInt(3) == 0
                        ? new Step("state_change_ask_decline", with(proposal, "body", Map.of("to",
                        states[2 + random.nextInt(3)], "reason", "Not yet")), List.of(new Read("proposal_read",
                        proposal), new Read("trail_read", proposal)))
                        : new Step("state_change_ask", with(proposal, "body", Map.of("from", states[1], "to",
                        states[2 + random.nextInt(3)], "reason", "Ready")), List.of(new Read("proposal_read",
                        proposal), new Read("proposal_discussion_read", proposal)));
                case 9 -> new Step("position_set", Map.of("key", "$key", "number", number, "revision", revision,
                        "body", Map.of("stance", random.nextBoolean() ? "objection" : "support")),
                        List.of(new Read("position_list", Map.of("key", "$key", "number", number, "revision",
                                revision))));
                case 10 -> new Step("position_withdraw", Map.of("key", "$key", "number", number, "revision",
                        revision), List.of(new Read("position_list", Map.of("key", "$key", "number", number,
                        "revision", revision))));
                case 11 -> new Step("review_extend", Map.of("key", "$key", "number", number, "round",
                        2 + random.nextInt(2), "body", Map.of("endsOn", today.plusDays(14 + random.nextInt(3))
                                .toString(), "reason", "Later round")),
                        List.of(new Read("review_list", proposal), new Read("proposal_read", proposal)));
                case 12 -> new Step("review_extend", Map.of("key", "$key", "number", number, "round", 1, "body",
                        Map.of("endsOn", today.plusDays(20 + random.nextInt(3)).toString(), "reason", "More time")),
                        List.of(new Read("review_list", proposal)));
                case 13 -> new Step("decision_record", with(proposal, "body", Map.of("from", states[1], "to",
                        states[2 + random.nextInt(2)], "revision", revision, "reason", "Decided", "answers",
                        List.of())), List.of(new Read("decision_list", proposal), new Read("proposal_read",
                        proposal)));
                case 14, 15 -> new Step("topic_open", Map.of("key", "$key", "body", Map.of("title", "Topic",
                        "body", "Opening")), List.of(new Read("topic_list", Map.of("key", "$key"))));
                case 16 -> new Step("topic_resolve", with(discussion, "body", Map.of("resolved",
                        random.nextBoolean(), "note", "Settled")), List.of(new Read("discussion_read", discussion),
                        new Read("topic_resolution_list", discussion)));
                case 17 -> new Step("topic_promote", with(discussion, "body", Map.of("title", "Promoted")),
                        List.of(new Read("discussion_read", discussion), new Read("proposal_list",
                                Map.of("key", "$key"))));
                case 18, 19 -> new Step("post_write", with(discussion, "body", Map.of("body", "Reply",
                        "concern", random.nextInt(3) == 0)), List.of(new Read("post_list", discussion)));
                case 20 -> new Step("post_edit", with(post, "body", Map.of("body", "Edited", "version",
                        1 + random.nextInt(2))), postState);
                case 21 -> new Step("post_hide", with(post, "body", Map.of("reason", "Off topic")), postState);
                case 22 -> new Step("post_restore", with(post, "body", Map.of("reason", "Fine")), postState);
                case 23 -> random.nextBoolean()
                        ? new Step("concern_resolve", with(post, "body", Map.of("revision", revision, "note",
                        "Clear now")), postState)
                        : new Step("concern_reopen", post, postState);
                case 24 -> new Step("post_address", with(post, "body", Map.of("revision", revision, "note",
                        "See the design")), postState);
                case 25 -> random.nextBoolean()
                        ? new Step("mark_read", with(discussion, "body", Map.of("upTo", seq)),
                        List.of(new Read("read_marker", discussion)))
                        : new Step("proposal_seen_mark", with(proposal, "body", Map.of("version", revision)),
                        List.of(new Read("proposal_seen_read", proposal)));
                case 26 -> new Step("exchange_format_save", Map.of("key", "$key", "body", "$format"),
                        List.of(new Read("exchange_format_read", Map.of("key", "$key"))));
                case 27 -> new Step("exchange_import", Map.of("key", "$key", "dryRun", random.nextBoolean(),
                        "body", "$archive"), List.of(new Read("proposal_list", Map.of("key", "$key"))));
                case 28 -> new Step("watch_set", with(watched, "body", Map.of("level", random.nextBoolean()
                        ? "all" : "important")), List.of(new Read("watch_read", watched)));
                case 29 -> new Step("watch_remove", watched, List.of(new Read("watch_read", watched)));
                case 30 -> switch (random.nextInt(3)) {
                    case 0 -> new Step("inbox_mark_read", Map.of("id", new UUID(random.nextLong(),
                            random.nextLong()).toString()), List.of());
                    case 1 -> new Step("inbox_mark_unread", Map.of("id", new UUID(random.nextLong(),
                            random.nextLong()).toString()), List.of());
                    default -> new Step("inbox_mark_all_read", Map.of(), List.of());
                };
                case 34 -> {
                    final List<Read> views = List.of(new Read("view_list", Map.of("key", "$key")));
                    final String name = List.of("Review", "review", "Mine").get(random.nextInt(3));
                    final String query = List.of("is:review", "by:me", "status:open").get(random.nextInt(3));
                    yield random.nextBoolean()
                            ? new Step("view_create", Map.of("key", "$key", "body", Map.of("name", name, "query",
                            query)), views)
                            : new Step("view_change", Map.of("key", "$key", "number", 1 + random.nextInt(3), "body",
                            Map.of("name", name, "version", 1 + random.nextInt(2))), views);
                }
                case 35 -> {
                    final List<Read> views = List.of(new Read("view_list", Map.of("key", "$key")));
                    final List<Integer> numbers = new ArrayList<>(List.of(1, 2, 3));
                    Collections.shuffle(numbers, random);
                    yield random.nextBoolean()
                            ? new Step("view_delete", Map.of("key", "$key", "number", 1 + random.nextInt(3)), views)
                            : new Step("view_order", Map.of("key", "$key", "body", Map.of("numbers",
                            numbers.subList(0, random.nextInt(4)))), views);
                }
                case 36 -> {
                    final Map<String, Object> project = Map.of("key", "$key");
                    final List<Read> settings = List.of(new Read("project_settings_read", project),
                            new Read("project_read", project));
                    yield switch (random.nextInt(4)) {
                        case 0 -> new Step("project_settings_change", Map.of("key", "$key", "body", Map.of("name",
                                "Renamed " + random.nextInt(3), "description", random.nextBoolean() ? "" : "About")),
                                settings);
                        case 1 -> new Step("project_archive", Map.of("key", "$key", "body", Map.of("archived",
                                random.nextInt(3) == 0)), settings);
                        case 2 -> new Step("project_delete", Map.of("key", "$key2", "confirm",
                                random.nextBoolean() ? "$key2" : "wrong"), List.of(new Read("project_read",
                                Map.of("key", "$key2"))));
                        default -> new Step("template_impact", Map.of("key", "$key", "body", Map.of("baseVersion",
                                1 + random.nextInt(2), "definition", "$template", "changes", List.of())), settings);
                    };
                }
                case 37 -> {
                    final List<Read> members = List.of(new Read("member_list", Map.of("key", "$key")),
                            new Read("project_read", Map.of("key", "$key")));
                    final Map<String, Object> outsider = Map.of("key", "$key", "person", "$outsider");
                    final List<Read> invited = List.of(new Read("project_invitation_list", Map.of("key", "$key")));
                    // Inviting someone without an account uses an administrator right, which an agent never has.
                    yield switch (random.nextInt(4)) {
                        case 3 -> new Step("project_invitation_withdraw", Map.of("key", "$key", "id",
                                new UUID(random.nextLong(), random.nextLong()).toString()), invited);
                        case 0 -> new Step("member_add", Map.of("key", "$key", "body", Map.of("login",
                                "$outsiderLogin", "role", random.nextBoolean() ? "reader" : "member")), members);
                        case 1 -> new Step("member_role_change", with(outsider, "body", Map.of("role",
                                random.nextBoolean() ? "reader" : "member")), members);
                        default -> new Step("member_remove", outsider, members);
                    };
                }
                default -> random.nextBoolean()
                        ? new Step("mail_settings_change", Map.of("body", Map.of("email",
                        List.of("immediate", "daily", "off").get(random.nextInt(3)), "importantImmediately",
                        random.nextBoolean(), "language", random.nextBoolean() ? "de" : "en")),
                        List.of(new Read("mail_settings_read", Map.of())))
                        : new Step("feed_key_revoke", Map.of(), List.of(new Read("feed_key_read", Map.of())));
            };
        }

        /**
         * Returns arguments with one more entry.
         *
         * @param args  the arguments
         * @param name  the new entry's name
         * @param value its value
         * @return a copy with the entry
         */
        @NotNull
        private static Map<String, Object> with(@NotNull final Map<String, Object> args,
                                                @NotNull final String name,
                                                @NotNull final Object value) {
            final Map<String, Object> copy = new LinkedHashMap<>(args);
            copy.put(name, value);
            return copy;
        }

        /**
         * Describes the call for a failure message.
         *
         * @return the tool and its arguments
         */
        @NotNull
        @Override
        public String toString() {
            return this.tool + " " + this.args;
        }
    }

    /**
     * One side of the comparison: its people, its project, and whether it calls REST or the agent endpoint.
     *
     * @param port     the server's port
     * @param browsers the signed-in browsers of the owner and the outsider, which read back on both sides
     * @param mcp      the agent endpoint client
     * @param agent    whether calls go to the agent endpoint
     * @param people   the owner and the outsider
     * @param logins   the usernames of the owner and the outsider
     * @param secrets  the tokens of the owner and the outsider, empty for the REST side
     * @param key      the project's key
     * @param key2     the key of the project a call may create
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Twin(int port, @NotNull List<ApiClient> browsers, @NotNull McpClient mcp, boolean agent,
                        @NotNull List<UUID> people, @NotNull List<String> logins, @NotNull List<String> secrets,
                        @NotNull String key,
                        @NotNull String key2) {

        /**
         * Sends a call as one of the side's people, to REST or to the agent endpoint.
         *
         * @param routes the route of every tool
         * @param step   the call
         * @param who    0 for the owner, 1 for the outsider
         * @return the status and body; for the agent endpoint the tool's status and its content or problem
         * @throws IOException if a request fails
         */
        @NotNull
        Reply send(@NotNull final Map<String, Route> routes, @NotNull final Step step, final int who)
                throws IOException {
            @SuppressWarnings("unchecked")
            final Map<String, Object> args = (Map<String, Object>) this.resolve(step.args());
            final byte[] archive = "$archive".equals(step.args().get("body")) ? this.export(routes) : null;
            if (this.agent && isWrite(routes, step.tool())) {
                if (archive != null) {
                    args.put("body", Base64.getEncoder().encodeToString(archive));
                }
                final McpClient.Answer answer = this.mcp.call(this.secrets.get(who), step.tool(), args);
                assertThat(answer.status()).as(answer.body().toString()).isEqualTo(200);
                return answer.refused() ? new Reply(answer.toolStatus(), problemOf(answer))
                        : new Reply(200, answer.content());
            }
            final Route route = Objects.requireNonNull(routes.get(step.tool()), step.tool());
            final Map<String, Object> rest = new LinkedHashMap<>(args);
            final Object body = rest.remove("body");
            final StringBuilder path = new StringBuilder();
            final Matcher variables = VARIABLE.matcher(route.path());
            while (variables.find()) {
                variables.appendReplacement(path, Matcher.quoteReplacement(String.valueOf(
                        Objects.requireNonNull(rest.remove(variables.group(1)), variables.group(1)))));
            }
            variables.appendTail(path);
            final String query = rest.entrySet().stream().map(entry -> entry.getKey() + "=" + URLEncoder.encode(
                    String.valueOf(entry.getValue()), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
            final String target = path + (query.isEmpty() ? "" : "?" + query);
            if (archive != null) {
                return this.zip(target, this.people.get(who), archive);
            }
            return this.browsers.get(who).send(route.method(), target, null, body);
        }

        /**
         * Tells whether a tool writes.
         *
         * @param routes the route of every tool
         * @param tool   the tool
         * @return whether its REST twin is no GET
         */
        private static boolean isWrite(@NotNull final Map<String, Route> routes, @NotNull final String tool) {
            final Route route = routes.get(tool);
            return route != null && !route.method().equals("GET");
        }

        /**
         * Returns a refused tool call as the problem document REST would answer.
         *
         * @param answer the refused answer
         * @return a body whose type ends in the problem
         */
        @NotNull
        private static JsonNode problemOf(@NotNull final McpClient.Answer answer) {
            final ObjectNode problem = JSON.createObjectNode();
            problem.put("type", "problem:" + answer.problem());
            return problem;
        }

        /**
         * Exports the side's project over REST as its owner.
         *
         * @param routes the route of every tool
         * @return the archive, or an empty array if the export is refused
         * @throws IOException if the request fails
         */
        @NotNull
        private byte[] export(@NotNull final Map<String, Route> routes) throws IOException {
            final String path = routes.get("exchange_export").path().replace("{key}", this.key);
            final HttpResponse<byte[]> response = this.http(HttpRequest.newBuilder(this.uri(path))
                    .header(TestActors.PERSON, this.people.getFirst().toString())
                    .header("Accept", "application/zip, application/problem+json").GET());
            return response.statusCode() == 200 ? response.body() : new byte[0];
        }

        /**
         * Sends an archive over REST.
         *
         * @param target  the path with its query
         * @param person  who sends it
         * @param archive the archive
         * @return the status and body
         * @throws IOException if the request fails
         */
        @NotNull
        private Reply zip(@NotNull final String target, @NotNull final UUID person, @NotNull final byte[] archive)
                throws IOException {
            final ApiClient browser = this.browsers.get(this.people.indexOf(person));
            if (browser.cookie("XSRF-TOKEN") == null) {
                browser.get("/api/v1/registration");
            }
            final String csrf = Objects.requireNonNull(browser.cookie("XSRF-TOKEN"));
            final HttpResponse<byte[]> response = this.http(HttpRequest.newBuilder(this.uri(target))
                    .header(TestActors.PERSON, person.toString())
                    .header("Accept", "application/json, application/problem+json")
                    .header("Cookie", "XSRF-TOKEN=" + csrf).header("X-XSRF-TOKEN", csrf)
                    .header("Content-Type", "application/zip")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(archive)));
            final byte[] body = response.body();
            return new Reply(response.statusCode(), body.length == 0 ? JSON.missingNode() : JSON.readTree(body));
        }

        /**
         * Returns the address of a path on the server.
         *
         * @param path the path with its query
         * @return the address
         */
        @NotNull
        private URI uri(@NotNull final String path) {
            return URI.create(ApiClient.origin(this.port) + path);
        }

        /**
         * Sends a request and reads the answer as bytes.
         *
         * @param request the request
         * @return the response
         * @throws IOException if the request fails
         */
        @NotNull
        private HttpResponse<byte[]> http(@NotNull final HttpRequest.Builder request) throws IOException {
            try (HttpClient client = HttpClient.newHttpClient()) {
                return client.send(request.timeout(Duration.ofSeconds(10)).build(),
                        HttpResponse.BodyHandlers.ofByteArray());
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("the request was interrupted", exception);
            }
        }

        /**
         * Puts the side's values in place of the placeholders: {@code $key} and {@code $key2} for the project
         * keys, {@code $owner} and {@code $outsider} for the people's ids, {@code $outsiderLogin} for the outsider's
     * username, {@code $template} for a template
         * definition and {@code $format} for the format the project derives. {@code $archive} stays, as only the
         * sender knows how to pass it.
         *
         * @param value the value, a map, a list or a plain value
         * @return the value with the placeholders replaced, maps and lists copied
         * @throws IOException if the derived format cannot be read
         */
        @Nullable
        Object resolve(@Nullable final Object value) throws IOException {
            if (value instanceof Map<?, ?> map) {
                final Map<String, Object> copy = new LinkedHashMap<>();
                for (final Map.Entry<?, ?> entry : map.entrySet()) {
                    copy.put(String.valueOf(entry.getKey()), this.resolve(entry.getValue()));
                }
                return copy;
            }
            if (value instanceof List<?> list) {
                final List<Object> copy = new ArrayList<>();
                for (final Object item : list) {
                    copy.add(this.resolve(item));
                }
                return copy;
            }
            if (!(value instanceof String text)) {
                return value;
            }
            return switch (text) {
                case "$key" -> this.key;
                case "$key2" -> this.key2;
                case "$owner" -> this.people.getFirst().toString();
                case "$outsider" -> this.people.getLast().toString();
                case "$outsiderLogin" -> this.logins.getLast();
                case "$template" -> JSON.readTree(TemplateCodec.write(Preset.REVIEWED.definition()));
                case "$format" -> {
                    final Reply format = this.browsers.getFirst().send("GET", "/api/v1/projects/" + this.key
                            + "/exchange/format", null, null);
                    yield format.body().path("format");
                }
                default -> text;
            };
        }

        /**
         * Returns a read-back with everything set aside that differs between the sides by design: the people's
         * ids and the project keys become placeholders, other ids and instants become markers, and the agent's
         * mark on actors is dropped.
         *
         * @param reply the read-back
         * @return the status and the normalized body
         */
        @NotNull
        String normalize(@NotNull final Reply reply) {
            String text = reply.body().toString()
                    .replace(this.key2, "$key2").replace(this.key, "$key")
                    .replace(this.people.getFirst().toString(), "$owner")
                    .replace(this.people.getLast().toString(), "$outsider")
                    .replace(this.logins.getFirst(), "$ownerLogin").replace(this.logins.getLast(), "$outsiderLogin");
            text = TIME.matcher(ID.matcher(text).replaceAll("<id>")).replaceAll("<time>");
            final JsonNode tree = JSON.readTree(text);
            strip(tree);
            return reply.status() + " " + tree;
        }

        /**
         * Drops the agent's mark from every actor in a tree, and the values that are secrets or cursors, and puts a
         * project's deciders in one order: the server lists them by their ids, which differ between the sides, so
         * the same deciders could otherwise come back in either order.
         *
         * @param node the tree, changed in place
         */
        private static void strip(@NotNull final JsonNode node) {
            if (node instanceof ObjectNode object) {
                final String kind = object.path("kind").asString("");
                if (object.has("person") && (kind.equals("person") || kind.equals("agent"))) {
                    object.remove(List.of("kind", "agent", "token"));
                }
                for (final String name : List.of("nextCursor", "next", "feedUrl", "url")) {
                    if (object.path(name).isString()) {
                        object.put(name, "<value>");
                    }
                }
                if (object.path("key").isString() && !object.path("key").asString().startsWith("$key")) {
                    object.put("key", "<secret>");
                }
                if (object.has("numberPrefix") && object.path("deciders") instanceof ArrayNode deciders) {
                    final List<String> sorted = new ArrayList<>();
                    deciders.forEach(decider -> sorted.add(decider.asString()));
                    Collections.sort(sorted);
                    deciders.removeAll();
                    sorted.forEach(deciders::add);
                }
            }
            final Iterator<JsonNode> children = node.iterator();
            while (children.hasNext()) {
                strip(children.next());
            }
        }
    }
}
