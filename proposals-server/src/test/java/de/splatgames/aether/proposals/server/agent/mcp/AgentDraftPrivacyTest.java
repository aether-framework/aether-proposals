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
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.proposal.DraftScene;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Walks the whole tool catalog and every resource as the agent of an outsider: a signed-in person a public project
 * does not name, who watches it. No tool and no resource may show the agent a word of a proposal that was never
 * published or of a draft over a published version, and a hidden proposal is refused exactly as a missing one.
 *
 * <p>Seeded like the REST walk: each seed draws the project's proposals anew. The token may only read, so every tool
 * can be called with every number without changing anything. The number of seeds comes from
 * {@code proposals.seeds}: a number, or {@code all} for {@value #ALL_SEEDS} seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentDraftPrivacyTest {

    /**
     * The seeds of a normal build.
     */
    private static final int DEFAULT_SEEDS = 2;

    /**
     * The seeds of the long run.
     */
    private static final int ALL_SEEDS = 20;

    /**
     * The arguments that name the item a tool works on, filled from the scene.
     */
    @NotNull
    private static final Set<String> NAMED = Set.of("project", "key", "number", "target", "q", "query", "limit");

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * Finds accounts by username.
     */
    @Autowired
    private AccountRows rows;

    /**
     * Creates the token.
     */
    @Autowired
    private AgentTokens tokens;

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

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("no tool and no resource shows an outsider's agent an unpublished word")
    void nothingUnpublishedLeaks(final long seed) throws IOException {
        final DraftScene scene = new DraftScene(this.port, this.accounts, this.rows, seed);
        final String secret = this.tokens.create(this.rows.findByUsername(scene.outsiderName()).orElseThrow(),
                "Walker", AgentTokenScope.READ, null).secret();
        final Map<Integer, String> hidden = scene.secretsHiddenFrom(scene.outsider());
        assertThat(hidden).isNotEmpty();
        final McpClient client = new McpClient(this.port);
        final JsonNode tools = client.rpc(secret, "tools/list", Map.of()).result().path("tools");
        assertThat(tools.size()).isEqualTo(AgentToolCatalog.tools().size());
        final List<String> words = List.copyOf(hidden.values());
        for (final JsonNode tool : tools) {
            final String name = tool.path("name").asString();
            for (int number = 1; number <= scene.missing(); number++) {
                for (final String word : List.of(words.get(number % words.size()), "")) {
                    final Map<String, Object> arguments = arguments(tool.path("inputSchema"), scene, number, word);
                    final McpClient.Answer answer = client.call(secret, name, arguments);
                    // The text content repeats the structured content, which is read without the search's echo.
                    final String text = answer.content().isMissingNode() ? answer.body().toString()
                            : DraftScene.withoutEcho(answer.content().toString());
                    for (final Map.Entry<Integer, String> entry : hidden.entrySet()) {
                        assertThat(text).as("%s %s shows the unpublished text of proposal %d",
                                name, arguments, entry.getKey()).doesNotContain(entry.getValue());
                    }
                }
            }
        }
        final JsonNode resources = client.rpc(secret, "resources/list", Map.of()).result().path("resources");
        for (final JsonNode resource : resources) {
            final String read = client.rpc(secret, "resources/read", Map.of("uri", resource.path("uri").asString()))
                    .body().toString();
            for (final String word : words) {
                assertThat(read).as(resource.path("uri").asString()).doesNotContain(word);
            }
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an outsider's agent is refused a hidden proposal exactly as a missing one")
    void hiddenIsMissing(final long seed) throws IOException {
        final DraftScene scene = new DraftScene(this.port, this.accounts, this.rows, seed);
        final String secret = this.tokens.create(this.rows.findByUsername(scene.outsiderName()).orElseThrow(),
                "Walker", AgentTokenScope.READ, null).secret();
        final McpClient client = new McpClient(this.port);
        final int missing = scene.far();
        final List<Integer> seen = scene.seen(scene.outsider());
        final Map<String, JsonNode> schemas = new LinkedHashMap<>();
        for (final JsonNode tool : client.rpc(secret, "tools/list", Map.of()).result().path("tools")) {
            schemas.put(tool.path("name").asString(), tool.path("inputSchema"));
        }
        for (final String tool : List.of("proposal_read", "draft_read", "revision_list", "trail_read",
                "proposal_discussion_read", "position_list", "proposal_seen_read")) {
            for (final DraftScene.Item item : scene.items()) {
                if (seen.contains(item.number())) {
                    continue;
                }
                final McpClient.Answer hidden = client.call(secret, tool, arguments(schemas.get(tool), scene,
                        item.number(), ""));
                final McpClient.Answer absent = client.call(secret, tool, arguments(schemas.get(tool), scene,
                        missing, ""));
                assertThat(hidden.refused()).as(tool).isTrue();
                assertThat(hidden.content().path("status").asInt()).as(tool).isEqualTo(404);
                assertThat(hidden.content().toString()).as(tool)
                        .isEqualTo(scene.asIf(absent.content().toString(), item.number()));
            }
        }
    }

    /**
     * Fills a tool's arguments from its input schema: the project, the number, the search word, and a plain value
     * for every other required argument.
     *
     * @param schema the tool's input schema
     * @param scene  the scene
     * @param number the number for proposal and discussion numbers
     * @param word   the search word
     * @return the arguments
     */
    @NotNull
    private static Map<String, Object> arguments(@NotNull final JsonNode schema, @NotNull final DraftScene scene,
                                                 final int number, @NotNull final String word) {
        final Map<String, Object> arguments = new LinkedHashMap<>();
        final JsonNode properties = schema.path("properties");
        final Set<String> required = new HashSet<>();
        schema.path("required").forEach(entry -> required.add(entry.asString()));
        for (final String name : properties.propertyNames()) {
            final JsonNode property = properties.path(name);
            final Object value = switch (name) {
                case "project", "key" -> scene.key();
                case "number" -> number;
                case "target" -> "proposal";
                case "q", "query" -> word;
                case "limit" -> 100;
                default -> required.contains(name) ? plain(property) : null;
            };
            if (value != null && (NAMED.contains(name) || required.contains(name))) {
                arguments.put(name, "array".equals(property.path("type").asString()) ? List.of(value) : value);
            }
        }
        return arguments;
    }

    /**
     * Returns a plain value of a schema's type.
     *
     * @param property the property's schema
     * @return the value, {@code null} if the type is unknown
     */
    @Nullable
    private static Object plain(@NotNull final JsonNode property) {
        return switch (property.path("type").asString("")) {
            case "integer", "number" -> 1;
            case "boolean" -> false;
            case "object" -> Map.of();
            case "array" -> List.of();
            default -> "1";
        };
    }
}
