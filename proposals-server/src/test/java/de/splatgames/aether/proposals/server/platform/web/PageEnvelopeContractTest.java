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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Checks from the API description that every paged list has the same shape: the parameter {@code cursor} in, the
 * members {@code items}, {@code nextCursor} and {@code next} out, and no second way to page.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PageEnvelopeContractTest {

    /**
     * The members every page carries.
     */
    private static final Set<String> ENVELOPE = Set.of("items", "nextCursor", "next");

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

    @Test
    @DisplayName("every operation with a cursor answers with items, nextCursor and next; none pages another way")
    void onePageShape() throws IOException {
        ApiDescriptions.awaitBuilt(this.warmup);
        final Reply reply = new ApiClient(this.port).send("GET", "/api/openapi", null, null);
        assertThat(reply.status()).isEqualTo(200);
        final JsonNode document = reply.body();
        final List<String> paged = new ArrayList<>();
        final List<String> wrongShape = new ArrayList<>();
        final List<String> otherParameter = new ArrayList<>();
        for (final Map.Entry<String, JsonNode> path : document.path("paths").properties()) {
            final JsonNode get = path.getValue().path("get");
            if (get.isMissingNode()) {
                continue;
            }
            boolean cursor = false;
            for (final JsonNode parameter : get.path("parameters")) {
                final String name = parameter.path("name").asString();
                cursor |= "cursor".equals(name) && "query".equals(parameter.path("in").asString());
                if ("after".equals(name) || "before".equals(name)) {
                    otherParameter.add(path.getKey() + " " + name);
                }
            }
            if (!cursor) {
                continue;
            }
            paged.add(path.getKey());
            final JsonNode schema = resolve(document, get.path("responses").path("200").path("content")
                    .path("application/json").path("schema"));
            final Set<String> members = new HashSet<>();
            schema.path("properties").propertyNames().forEach(members::add);
            if (!members.containsAll(ENVELOPE)) {
                wrongShape.add(path.getKey() + " " + members);
            }
        }
        assertThat(paged).contains("/api/v1/projects", "/api/v1/projects/{key}/proposals",
                "/api/v1/notifications/inbox", "/api/v1/projects/{key}/proposals/search", "/api/v1/accounts",
                "/api/v1/security-events", "/api/v1/account/security-events");
        assertThat(wrongShape).isEmpty();
        assertThat(otherParameter).isEmpty();
    }

    /**
     * Follows a reference to a schema of the components.
     *
     * @param document the description
     * @param schema   the schema, possibly a reference
     * @return the schema referred to
     */
    @NotNull
    private static JsonNode resolve(@NotNull final JsonNode document, @NotNull final JsonNode schema) {
        final String ref = schema.path("$ref").asString("");
        if (ref.isEmpty()) {
            return schema;
        }
        return document.path("components").path("schemas").path(ref.substring(ref.lastIndexOf('/') + 1));
    }
}
