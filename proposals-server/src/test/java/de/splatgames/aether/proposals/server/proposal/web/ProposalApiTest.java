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

import de.splatgames.aether.proposals.server.platform.web.ApiDescriptionWarmup;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ApiDescriptions;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Walks the proposal API over HTTP with the server's real permissions: projects, drafts with stale saves, versions,
 * diffs, state changes with refusals, positions, the trail, private projects and the API description.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProposalApiTest {

    /**
     * The owner of the project.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * Someone who writes a proposal.
     */
    private static final UUID WRITER = UUID.randomUUID();

    /**
     * Someone who only reads and takes positions.
     */
    private static final UUID GUEST = UUID.randomUUID();

    /**
     * The port of the test server.
     */
    @LocalServerPort
    private int port;

    /**
     * The warm-up that builds the description of the API; awaited so the request is served from the cache.
     */
    @Autowired
    private ApiDescriptionWarmup warmup;

    /**
     * Talks to the server.
     */
    private ApiClient api;

    /**
     * The key of this test's project.
     */
    private String key;

    /**
     * Creates the client and a public project under the Reviewed preset.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void project() throws IOException {
        this.api = new ApiClient(this.port);
        this.key = ProposalRig.uniqueKey("api");
        final Reply created = this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key", this.key, "name", "API",
                "visibility", "public", "numberPrefix", "API", "numberWidth", 3, "preset", "reviewed"));
        assertThat(created.status()).as(created.body().toString()).isEqualTo(201);
    }

    /**
     * Returns the path of the proposals.
     *
     * @return the path
     */
    @NotNull
    private String proposals() {
        return "/api/v1/projects/" + this.key + "/proposals";
    }

    @Test
    @DisplayName("a proposal goes from creation through a stale save, a version and a refused decision")
    void walk() throws IOException {
        final Reply created = this.api.send("POST", this.proposals(), WRITER, Map.of("title", "Typed sections"));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.body().path("proposal").path("displayNumber").asString()).isEqualTo("API-001");
        assertThat(created.body().path("roles").toString()).contains("author");

        assertThat(this.api.send("GET", this.proposals() + "/1/draft", GUEST, null).status())
                .as("nothing is published yet, so only members and authors see it").isEqualTo(404);
        final Reply draft = this.api.send("GET", this.proposals() + "/1/draft", OWNER, null);
        assertThat(draft.body().path("draftVersion").asLong()).isEqualTo(1);

        final Map<String, Object> edit = Map.of("draftVersion", 1, "templateVersion", 1, "title", "Typed sections",
                "fields", Map.of(), "sections", Map.of("summary", "Short <script>alert(1)</script>",
                        "motivation", "Why", "design", "How"));
        final Reply saved = this.api.send("PUT", this.proposals() + "/1/draft", WRITER, edit);
        assertThat(saved.status()).isEqualTo(200);
        assertThat(saved.body().path("draftVersion").asLong()).isEqualTo(2);

        final Reply stale = this.api.send("PUT", this.proposals() + "/1/draft", WRITER, edit);
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.problem()).isEqualTo("version-conflict");
        assertThat(stale.body().path("currentVersion").asLong()).isEqualTo(2);

        final Reply missing = this.api.send("PUT", this.proposals() + "/1/draft", WRITER, Map.of("title", "x"));
        assertThat(missing.status()).isEqualTo(428);

        final Map<String, Object> takeover = Map.of("draftVersion", 2, "templateVersion", 1, "title", "Taken over",
                "fields", Map.of(), "sections", Map.of());
        assertThat(this.api.send("PUT", this.proposals() + "/1/draft", GUEST, takeover).status())
                .as("a proposal nobody may see yet").isEqualTo(404);

        final Reply published = this.api.send("POST", this.proposals() + "/1/revisions", WRITER,
                Map.of("draftVersion", 2, "message", "First"));
        assertThat(published.status()).as(published.body().toString()).isEqualTo(201);
        final JsonNode summary = published.body().path("sections").get(0);
        assertThat(summary.path("key").asString()).isEqualTo("summary");
        assertThat(summary.path("html").asString()).contains("&lt;script&gt;").doesNotContain("<script");

        final Reply foreign = this.api.send("PUT", this.proposals() + "/1/draft", GUEST, takeover);
        assertThat(foreign.status()).isEqualTo(403);

        assertThat(this.api.send("GET", this.proposals() + "/1/revisions", null, null).body().size()).isEqualTo(1);
        assertThat(this.api.send("GET", this.proposals() + "/1/revisions/9", null, null).status()).isEqualTo(404);
        assertThat(this.api.send("GET", this.proposals() + "/1/diff?from=1&to=1", null, null).status())
                .isEqualTo(422);

        final Reply review = this.api.send("POST", this.proposals() + "/1/state", WRITER, Map.of("from", "draft",
                "to", "review"));
        assertThat(review.status()).as(review.body().toString()).isEqualTo(200);
        assertThat(review.body().path("to").asString()).isEqualTo("review");

        final Reply objection = this.api.send("PUT", this.proposals() + "/1/revisions/1/positions/mine", GUEST,
                Map.of("stance", "objection"));
        assertThat(objection.status()).isEqualTo(200);

        final Reply accept = this.api.send("POST", this.proposals() + "/1/state", WRITER, Map.of("from", "review",
                "to", "accepted"));
        assertThat(accept.status()).isEqualTo(409);
        assertThat(accept.problem()).isEqualTo("transition-refused");
        final List<String> reasons = new ArrayList<>();
        accept.body().path("refusals").forEach(refusal -> reasons.add(refusal.path("reason").asString()));
        assertThat(reasons).containsExactly("role", "decision-note", "open-objections", "review-period");

        final Reply stateMoved = this.api.send("POST", this.proposals() + "/1/state", OWNER, Map.of("from", "draft",
                "to", "review"));
        assertThat(stateMoved.problem()).isEqualTo("state-changed");

        final Reply reject = this.api.send("POST", this.proposals() + "/1/state", OWNER, Map.of("from", "review",
                "to", "rejected", "reason", "Not now."));
        assertThat(reject.status()).as(reject.body().toString()).isEqualTo(409);
        assertThat(reject.problem()).isEqualTo("decision-required");
        assertThat(reject.body().path("decisions").asString()).endsWith("/proposals/1/decisions");

        final Reply read = this.api.send("GET", this.proposals() + "/1", OWNER, null);
        assertThat(read.body().path("proposal").path("state").asString()).isEqualTo("review");
        assertThat(read.body().path("transitions").size()).isEqualTo(5);

        final Reply trail = this.api.send("GET", this.proposals() + "/1/trail", null, null);
        assertThat(trail.body().size()).isEqualTo(2);
        assertThat(trail.body().get(1).path("actor").path("person").asString()).isEqualTo(WRITER.toString());

        assertThat(this.api.send("GET", this.proposals() + "/1/revisions/1/positions", null, null).body().size())
                .isEqualTo(1);
        assertThat(this.api.send("DELETE", this.proposals() + "/1/revisions/1/positions/mine", GUEST, null).status())
                .isEqualTo(204);
        final Reply page = this.api.send("GET", this.proposals(), null, null);
        assertThat(page.body().path("items").size()).isEqualTo(1);
        assertThat(page.body().has("next")).as(page.body().toString()).isTrue();
        assertThat(page.body().get("next").isNull()).as(page.body().toString()).isTrue();
    }

    @Test
    @DisplayName("writes need a sign-in")
    void signIn() throws IOException {
        final Reply anonymous = this.api.send("POST", this.proposals(), null, Map.of("title", "Nobody"));
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymous.body().path("detail").asString()).isNotEmpty();
    }

    @Test
    @DisplayName("a private project is invisible to others and answers its owner")
    void privateProject() throws IOException {
        final String hidden = ProposalRig.uniqueKey("hidden");
        assertThat(this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key", hidden, "name", "Hidden",
                "visibility", "private", "numberPrefix", "H", "numberWidth", 2, "preset", "simple")).status())
                .isEqualTo(201);

        assertThat(this.api.send("GET", "/api/v1/projects/" + hidden, GUEST, null).status()).isEqualTo(404);
        assertThat(this.api.send("GET", "/api/v1/projects/" + hidden + "/proposals", null, null).status())
                .isEqualTo(404);
        assertThat(this.api.send("POST", "/api/v1/projects/" + hidden + "/proposals", GUEST, Map.of("title", "x"))
                .status()).isEqualTo(404);
        assertThat(this.api.send("GET", "/api/v1/projects/" + hidden, OWNER, null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("invalid projects are refused with every problem")
    void invalidProject() throws IOException {
        final Reply both = this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key", "Bad Key", "name", "x",
                "visibility", "public", "numberPrefix", "x", "numberWidth", 0, "preset", "simple"));
        assertThat(both.status()).isEqualTo(422);
        assertThat(both.body().path("problems").size()).isEqualTo(3);

        final Reply template = this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key",
                ProposalRig.uniqueKey("bad"), "name", "x", "visibility", "public", "numberPrefix", "B",
                "numberWidth", 2, "template", Map.of("name", "Empty", "states", List.of())));
        assertThat(template.status()).isEqualTo(422);
        assertThat(template.problem()).isEqualTo("template-invalid");
    }

    @Test
    @DisplayName("the API description documents every proposal operation with a summary and a description")
    void described() throws IOException {
        ApiDescriptions.awaitBuilt(this.warmup);
        final Reply openapi = this.api.send("GET", "/api/openapi", null, null);
        assertThat(openapi.status()).isEqualTo(200);
        final JsonNode paths = openapi.body().path("paths");
        assertThat(paths.has("/api/v1/projects/{key}/proposals/{number}/draft")).isTrue();
        assertThat(paths.has("/api/v1/projects/{key}/proposals/{number}/diff")).isTrue();
        final List<String> undocumented = new ArrayList<>();
        paths.properties().forEach(path -> {
            if (path.getKey().startsWith("/api/v1/projects") || path.getKey().equals("/api/v1/presets")) {
                path.getValue().properties().forEach(operation -> {
                    if (operation.getValue().path("summary").asString("").isEmpty()
                            || operation.getValue().path("description").asString("").isEmpty()) {
                        undocumented.add(operation.getKey() + " " + path.getKey());
                    }
                });
            }
        });
        assertThat(undocumented).isEmpty();
    }
}
