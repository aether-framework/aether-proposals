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

import de.splatgames.aether.proposals.server.platform.web.ApiDescriptionWarmup;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ApiDescriptions;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

/**
 * Holds the agent tools against the published API description: every documented operation is a tool, or the catalog
 * says why an agent must not have it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentInventoryTest {

    /**
     * The HTTP methods an API description can list for an operation.
     */
    @NotNull
    private static final Set<String> METHODS = Set.of("get", "put", "post", "delete", "patch");

    /**
     * The package of the application's own controllers; the API description tool's controllers are not operations
     * of the API.
     */
    @NotNull
    private static final String OWN = "de.splatgames.aether.proposals.server.";

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Knows the controller method behind every operation.
     */
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mapping;

    /**
     * The warm-up that builds the description of the API; awaited so the request is served from the cache.
     */
    @Autowired
    private ApiDescriptionWarmup warmup;

    /**
     * The tools the endpoint serves.
     */
    @Autowired
    private AgentTools tools;

    /**
     * Collects the operations of the application's own controllers.
     *
     * @return the controller method of each operation, by HTTP method and path; an operation that accepts any HTTP
     * method is listed as {@code ANY <path>}
     */
    @NotNull
    private Map<String, HandlerMethod> handlers() {
        final Map<String, HandlerMethod> handlers = new HashMap<>();
        this.mapping.getHandlerMethods().forEach((info, handler) -> {
            if (!handler.getBeanType().getName().startsWith(OWN)) {
                return;
            }
            assertThat(info.getPathPatternsCondition()).as(handler.toString()).isNotNull();
            final Set<String> methods = info.getMethodsCondition().getMethods().isEmpty() ? Set.of("ANY")
                    : info.getMethodsCondition().getMethods().stream().map(Enum::name).collect(Collectors.toSet());
            info.getPathPatternsCondition().getPatternValues().forEach(path -> methods.forEach(method -> handlers
                    .put(method + " " + path.replaceAll("\\{([^}:]+):[^}]*}", "{$1}"), handler)));
        });
        return handlers;
    }

    @Test
    @DisplayName("the guidance leads an agent to the tool it needs next, and names only tools that exist")
    void guidanceLeadsOn() {
        final Map<String, String> guidance = new HashMap<>();
        AgentToolCatalog.tools().forEach(entry -> guidance.put(entry.name(), entry.guidance()));
        assertThat(guidance.get("draft_read")).contains("template_read");
        assertThat(guidance.get("proposal_create")).contains("template_read");
        assertThat(guidance.get("project_read")).contains("people_name");
        assertThat(guidance.get("proposal_state_change")).contains("state_change_ask");
        guidance.forEach((name, text) -> {
            if (text == null) {
                return;
            }
            final Matcher named = Pattern.compile("\\b[a-z]+(?:_[a-z]+)+\\b")
                    .matcher(text);
            while (named.find()) {
                assertThat(guidance).as(name + " names " + named.group()).containsKey(named.group());
            }
        });
    }

    @Test
    @DisplayName("every controller method is in the API description and has a tool or a reason of its own for none")
    void everyOperationIsCovered() throws IOException {
        ApiDescriptions.awaitBuilt(this.warmup);
        final Reply openapi = new ApiClient(this.port).send("GET", "/api/openapi", null, null);
        assertThat(openapi.status()).isEqualTo(200);
        final Set<String> described = new HashSet<>();
        for (final Map.Entry<String, JsonNode> path : openapi.body().path("paths").properties()) {
            for (final Map.Entry<String, JsonNode> operation : path.getValue().properties()) {
                if (METHODS.contains(operation.getKey())) {
                    described.add(operation.getKey().toUpperCase(Locale.ROOT) + " " + path.getKey());
                }
            }
        }
        final Map<String, HandlerMethod> handlers = this.handlers();
        final List<String> undescribed = new ArrayList<>();
        final List<String> uncovered = new ArrayList<>();
        final List<String> both = new ArrayList<>();
        final Set<String> tools = new HashSet<>();
        final Set<String> excluded = new HashSet<>();
        handlers.forEach((name, handler) -> {
            if (!described.contains(name)) {
                undescribed.add(name);
            }
            final Optional<AgentToolCatalog.Entry> tool = AgentToolCatalog.toolFor(handler.getMethod());
            final Optional<String> reason = AgentToolCatalog.exclusionFor(handler.getMethod())
                    .filter(text -> !text.isBlank());
            tool.ifPresent(entry -> tools.add(entry.name()));
            reason.ifPresent(text -> excluded.add(handler.getBeanType().getName() + "#"
                    + handler.getMethod().getName()));
            if (tool.isPresent() && reason.isPresent()) {
                both.add(name);
            } else if (tool.isEmpty() && reason.isEmpty()) {
                uncovered.add(name + " (" + handler.getBeanType().getSimpleName() + "#"
                        + handler.getMethod().getName() + ")");
            }
        });
        final Set<String> unknown = new HashSet<>(described);
        unknown.removeAll(handlers.keySet());
        final Set<String> staleExclusions = new HashSet<>(AgentToolCatalog.excludedMethods());
        staleExclusions.removeAll(excluded);
        assertThat(undescribed).as("controller methods missing from the API description").isEmpty();
        assertThat(unknown).as("described operations without a controller method").isEmpty();
        assertThat(uncovered).as("controller methods without a tool or a reason").isEmpty();
        assertThat(both).as("controller methods with a tool and a reason for having none").isEmpty();
        assertThat(staleExclusions).as("exclusions that name no controller method").isEmpty();
        assertThat(tools).as("tools whose controller method is no operation").containsExactlyInAnyOrderElementsOf(
                AgentToolCatalog.tools().stream().map(AgentToolCatalog.Entry::name).toList());
        tools.forEach(name -> assertThat(this.tools.find(name)).as(name).isPresent());
    }
}
