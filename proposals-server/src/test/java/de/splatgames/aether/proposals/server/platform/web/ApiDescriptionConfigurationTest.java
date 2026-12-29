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
package de.splatgames.aether.proposals.server.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ApiDescriptions;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Checks that the API description names the server, how to authenticate and the problem document of every refusal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ApiDescriptionConfigurationTest {

    /**
     * The port of the started server.
     */
    @LocalServerPort
    private int port;

    /**
     * The warm-up that builds the description.
     */
    @Autowired
    private ApiDescriptionWarmup warmup;

    /**
     * The build's properties, the source of the version.
     */
    @Autowired
    private BuildProperties build;

    @Test
    @DisplayName("the description carries title, the build's version, the license and the three security schemes")
    void identity() throws IOException {
        final JsonNode document = this.document();

        assertThat(document.path("info").path("title").asString()).isEqualTo("Aether Proposals API");
        assertThat(document.path("info").path("version").asString()).isEqualTo(this.build.getVersion())
                .isNotEqualTo("v0");
        assertThat(document.path("info").path("license").path("name").asString()).isEqualTo("Apache License 2.0");
        final JsonNode schemes = document.path("components").path("securitySchemes");
        assertThat(schemes.path("session").path("in").asString()).isEqualTo("cookie");
        assertThat(schemes.path("session").path("name").asString()).isEqualTo("SESSION");
        assertThat(schemes.path("csrf").path("in").asString()).isEqualTo("header");
        assertThat(schemes.path("csrf").path("name").asString()).isEqualTo("X-XSRF-TOKEN");
        assertThat(schemes.path("agentToken").path("scheme").asString()).isEqualTo("bearer");
        final JsonNode problem = document.path("components").path("schemas").path("Problem");
        assertThat(problem.path("properties").has("type")).as(problem.toString()).isTrue();
        assertThat(problem.path("properties").has("field")).as(problem.toString()).isTrue();
    }

    @Test
    @DisplayName("every 4xx and 5xx answer is a problem document, and every change names the CSRF header")
    void problemsAndSecurity() throws IOException {
        final JsonNode document = this.document();
        final List<String> withoutProblem = new ArrayList<>();
        final List<String> withoutCsrf = new ArrayList<>();
        int refusals = 0;
        for (final Map.Entry<String, JsonNode> path : document.path("paths").properties()) {
            for (final Map.Entry<String, JsonNode> operation : path.getValue().properties()) {
                final String name = operation.getKey().toUpperCase(Locale.ROOT) + " " + path.getKey();
                for (final Map.Entry<String, JsonNode> response : operation.getValue().path("responses")
                        .properties()) {
                    if (response.getKey().startsWith("4") || response.getKey().startsWith("5")) {
                        refusals++;
                        final String ref = response.getValue().path("content").path("application/problem+json")
                                .path("schema").path("$ref").asString();
                        if (!"#/components/schemas/Problem".equals(ref)) {
                            withoutProblem.add(name + " " + response.getKey());
                        }
                    }
                }
                if (!"get".equals(operation.getKey()) && !path.getKey().equals("/api/v1/unsubscribe")
                        && !operation.getValue().path("security").toString().contains("\"csrf\"")) {
                    withoutCsrf.add(name);
                }
            }
        }
        assertThat(refusals).isGreaterThan(100);
        assertThat(withoutProblem).isEmpty();
        assertThat(withoutCsrf).isEmpty();
        final JsonNode signIn = document.path("paths").path("/api/v1/session").path("post").path("security");
        assertThat(signIn.toString()).contains("{\"csrf\":[]}");
        final JsonNode create = document.path("paths").path("/api/v1/projects").path("post").path("security");
        assertThat(create.toString()).contains("session").contains("csrf");
    }

    /**
     * Reads the description once it is built.
     *
     * @return the description
     * @throws IOException if the request fails
     */
    @NotNull
    private JsonNode document() throws IOException {
        ApiDescriptions.awaitBuilt(this.warmup);
        final Reply reply = new ApiClient(this.port).send("GET", "/api/openapi", null, null);
        assertThat(reply.status()).isEqualTo(200);
        return reply.body();
    }
}
