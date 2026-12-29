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

package de.splatgames.aether.proposals.server.proposal.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Checks that the API gives the colored code blocks of a draft and a version with the outcome of their check, so an
 * author sees after each save which example does not parse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class CodeCheckApiTest {

    /**
     * The owner of the project, who also writes the proposal.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * An example XINI 1.0 rejects: {@code #feature} is reserved for a later version.
     */
    private static final String FAILING = """
            ```xini
            #xini 1.1
            #feature preview syntax.relative_sections for 0.4
            [.a]
            ```
            """;

    /**
     * The port of the test server.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("a saved draft and its version name the first problem of a failing example, and only of that one")
    void draftAndVersion() throws IOException {
        final ApiClient api = new ApiClient(this.port);
        final String key = ProposalRig.uniqueKey("code");
        assertThat(api.send("POST", "/api/v1/projects", OWNER, Map.of("key", key, "name", "Code", "visibility",
                "public", "numberPrefix", "COD", "numberWidth", 3, "preset", "reviewed")).status()).isEqualTo(201);
        final String proposals = "/api/v1/projects/" + key + "/proposals";
        assertThat(api.send("POST", proposals, OWNER, Map.of("title", "Examples")).status()).isEqualTo(201);

        final Reply saved = api.send("PUT", proposals + "/1/draft", OWNER, Map.of("draftVersion", 1,
                "templateVersion", 1, "title", "Examples", "fields", Map.of(), "sections", Map.of(
                        "summary", FAILING + "\n```xini\n#xini 1\n[a]\nkey = 1\n```\n",
                        "motivation", FAILING.replace("```xini\n", "```xini,ignore\n"),
                        "design", "No code here.")));
        assertThat(saved.status()).as(saved.body().toString()).isEqualTo(200);
        final JsonNode code = saved.body().path("code");
        assertThat(code.has("design")).isFalse();
        final JsonNode failing = code.path("summary").get(0);
        assertThat(failing.path("info").asString()).isEqualTo("xini");
        assertThat(failing.path("checked").asBoolean()).isTrue();
        assertThat(failing.path("problem").path("code").asString()).isEqualTo("XINI0221");
        assertThat(failing.path("problem").path("line").asInt()).isEqualTo(2);
        assertThat(failing.path("spans").size()).isPositive();
        final JsonNode valid = code.path("summary").get(1);
        assertThat(valid.path("checked").asBoolean()).isTrue();
        assertThat(valid.path("problem").isMissingNode() || valid.path("problem").isNull()).isTrue();
        assertThat(valid.path("text").asString()).isEqualTo("#xini 1\n[a]\nkey = 1");
        final JsonNode ignored = code.path("motivation").get(0);
        assertThat(ignored.path("checked").asBoolean()).isFalse();
        assertThat(ignored.path("info").asString()).isEqualTo("xini,ignore");

        final Reply again = api.send("GET", proposals + "/1/draft", OWNER, null);
        assertThat(again.body().path("code")).isEqualTo(code);

        final Reply published = api.send("POST", proposals + "/1/revisions", OWNER, Map.of("draftVersion", 2,
                "message", "First"));
        assertThat(published.status()).as(published.body().toString()).isEqualTo(201);
        final JsonNode summary = published.body().path("sections").get(0);
        assertThat(summary.path("code").size()).isEqualTo(2);
        assertThat(summary.path("code").get(0).path("problem").path("code").asString()).isEqualTo("XINI0221");
        assertThat(summary.path("html").asString()).contains("class=\"code-invalid\"").contains("tok-");
    }
}
