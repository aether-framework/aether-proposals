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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the edges of request bodies and lists over HTTP: a left-out or null value is refused and changes nothing,
 * the proposal list comes in pages that never skip or repeat, positions show whether they are carried over, and a
 * template change never strands a draft value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class RequestEdgesTest {

    /**
     * The owner of the project.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * Someone who reads and takes positions.
     */
    private static final UUID GUEST = UUID.randomUUID();

    /**
     * The port of the test server.
     */
    @LocalServerPort
    private int port;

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
        this.key = ProposalRig.uniqueKey("edge");
        final Reply created = this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key", this.key, "name", "Edges",
                "visibility", "public", "numberPrefix", "EDG", "numberWidth", 3, "preset", "reviewed"));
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

    /**
     * Sends a JSON text as it is.
     *
     * @param method the method
     * @param path   the path
     * @param json   the body
     * @return the response
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply raw(@NotNull final String method, @NotNull final String path, @NotNull final String json)
            throws IOException {
        return this.api.sendRaw(method, path, OWNER, json.getBytes(StandardCharsets.UTF_8), false);
    }

    /**
     * Returns the {@code missing} member of a refusal.
     *
     * @param reply the refusal
     * @return the paths it names
     */
    @NotNull
    private static List<String> missing(@NotNull final Reply reply) {
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(400);
        assertThat(reply.problem()).isEqualTo("missing-value");
        final List<String> paths = new ArrayList<>();
        reply.body().path("missing").forEach(path -> paths.add(path.asString()));
        return paths;
    }

    /**
     * Creates a proposal and saves its draft with every required section and a target release.
     *
     * @param title  the title
     * @param target the target release
     * @throws IOException if a request fails
     */
    private void proposal(@NotNull final String title, @NotNull final String target) throws IOException {
        final Reply created = this.api.send("POST", this.proposals(), OWNER, Map.of("title", title));
        assertThat(created.status()).as(created.body().toString()).isEqualTo(201);
        final int number = created.body().path("proposal").path("number").asInt();
        final Reply saved = this.api.send("PUT", this.proposals() + "/" + number + "/draft", OWNER, Map.of(
                "draftVersion", 1, "templateVersion", 1, "title", title, "fields", Map.of("target", target),
                "sections", Map.of("summary", "Short", "motivation", "Why", "design", "How")));
        assertThat(saved.status()).as(saved.body().toString()).isEqualTo(200);
    }

    @Test
    @DisplayName("a save without sections or fields is refused and the saved text stays")
    void leftOutPartsAreRefused() throws IOException {
        this.proposal("Keep my text", "0.2.0");

        final Reply titleOnly = this.api.send("PUT", this.proposals() + "/1/draft", OWNER, Map.of("draftVersion", 2,
                "templateVersion", 1, "title", "Only a title"));
        assertThat(missing(titleOnly)).containsExactly("fields", "sections");

        final Reply noTitle = this.api.send("PUT", this.proposals() + "/1/draft", OWNER, Map.of("draftVersion", 2,
                "templateVersion", 1, "fields", Map.of(), "sections", Map.of()));
        assertThat(missing(noTitle)).containsExactly("title");

        final JsonNode draft = this.api.send("GET", this.proposals() + "/1/draft", OWNER, null).body();
        assertThat(draft.path("draftVersion").asLong()).isEqualTo(2);
        assertThat(draft.path("title").asString()).isEqualTo("Keep my text");
        assertThat(draft.path("sections").path("design").asString()).isEqualTo("How");
        assertThat(draft.path("fields").path("target").asString()).isEqualTo("0.2.0");
    }

    @Test
    @DisplayName("a null inside a body is a problem document, never a server error")
    void nullsAreRefused() throws IOException {
        this.proposal("Nulls", "0.2.0");

        assertThat(missing(this.raw("PUT", this.proposals() + "/1/draft", "{\"draftVersion\":2,\"templateVersion\":1,"
                + "\"title\":\"Nulls\",\"fields\":{\"target\":null},\"sections\":{\"summary\":null}}")))
                .containsExactly("fields.target", "sections.summary");
        assertThat(missing(this.raw("PUT", this.proposals() + "/1/draft", "{\"draftVersion\":2,\"templateVersion\":1,"
                + "\"title\":null,\"fields\":null,\"sections\":{}}"))).containsExactly("title", "fields");
        assertThat(missing(this.raw("POST", this.proposals(), "{\"title\":null}"))).containsExactly("title");
        assertThat(missing(this.raw("POST", "/api/v1/projects",
                "{\"key\":null,\"name\":\"N\",\"visibility\":\"public\","
                + "\"numberPrefix\":\"N\",\"numberWidth\":3,\"preset\":\"simple\",\"deciders\":[null]}")))
                .containsExactly("key", "deciders[0]");
        assertThat(missing(this.raw("PUT", "/api/v1/projects/" + this.key + "/deciders", "{\"deciders\":[null]}")))
                .containsExactly("deciders[0]");
        assertThat(missing(this.raw("PUT", "/api/v1/projects/" + this.key + "/deciders", "{}")))
                .containsExactly("deciders");
        final JsonNode definition = this.api.send("GET", "/api/v1/projects/" + this.key + "/template", OWNER, null)
                .body().path("definition");
        assertThat(missing(this.raw("PUT", "/api/v1/projects/" + this.key + "/template", "{\"baseVersion\":1,"
                + "\"definition\":" + definition + ",\"changes\":[null]}"))).containsExactly("changes[0]");

        final JsonNode draft = this.api.send("GET", this.proposals() + "/1/draft", OWNER, null).body();
        assertThat(draft.path("draftVersion").asLong()).isEqualTo(2);
        assertThat(draft.path("sections").path("summary").asString()).isEqualTo("Short");
    }

    @Test
    @DisplayName("the list comes in pages with a cursor and a next link, never skipping or repeating a proposal")
    void pages() throws IOException {
        for (int index = 1; index <= 5; index++) {
            assertThat(this.api.send("POST", this.proposals(), OWNER, Map.of("title", "P" + index)).status())
                    .isEqualTo(201);
        }
        final List<Integer> seen = new ArrayList<>();
        assertThat(this.api.send("GET", this.proposals() + "?limit=2", GUEST, null).body().path("items").size())
                .as("nothing is published, so a reader outside the project sees none").isZero();
        Reply page = this.api.send("GET", this.proposals() + "?limit=2", OWNER, null);
        assertThat(page.body().path("nextCursor").asString()).isEqualTo("4");
        assertThat(page.body().path("next").asString()).isEqualTo("/api/v1/projects/" + this.key
                + "/proposals?limit=2&cursor=4");
        page.body().path("items").forEach(item -> seen.add(item.path("number").asInt()));
        assertThat(this.api.send("POST", this.proposals(), OWNER, Map.of("title", "Late")).status()).isEqualTo(201);
        int pages = 1;
        while (!page.body().path("next").isNull()) {
            page = this.api.send("GET", page.body().path("next").asString(), OWNER, null);
            assertThat(page.status()).isEqualTo(200);
            page.body().path("items").forEach(item -> seen.add(item.path("number").asInt()));
            pages++;
        }
        assertThat(seen).containsExactly(5, 4, 3, 2, 1);
        assertThat(pages).isEqualTo(3);
        assertThat(page.body().has("nextCursor")).isTrue();
        assertThat(page.body().get("nextCursor").isNull()).isTrue();
        assertThat(page.body().get("next").isNull()).isTrue();

        assertThat(this.api.send("GET", this.proposals() + "?limit=6", OWNER, null).body().path("items")
                .size()).isEqualTo(6);
        for (final String bad : List.of("?limit=0", "?limit=201", "?cursor=abc", "?cursor=0")) {
            final Reply refused = this.api.send("GET", this.proposals() + bad, GUEST, null);
            assertThat(refused.status()).as(bad).isEqualTo(422);
        }
    }

    @Test
    @DisplayName("positions on a later version show the version they were taken on and that they are carried")
    void carriedPositions() throws IOException {
        this.proposal("Carried", "0.2.0");
        assertThat(this.api.send("POST", this.proposals() + "/1/revisions", OWNER, Map.of("draftVersion", 2,
                "message", "")).status()).isEqualTo(201);
        assertThat(this.api.send("PUT", this.proposals() + "/1/revisions/1/positions/mine", GUEST,
                Map.of("stance", "objection")).status()).isEqualTo(200);
        assertThat(this.api.send("PUT", this.proposals() + "/1/draft", OWNER, Map.of("draftVersion", 2,
                "templateVersion", 1, "title", "Carried", "fields", Map.of("target", "0.2.0"), "sections",
                Map.of("summary", "Shorter", "motivation", "Why", "design", "How"))).status()).isEqualTo(200);
        assertThat(this.api.send("POST", this.proposals() + "/1/revisions", OWNER, Map.of("draftVersion", 3,
                "message", "")).status()).isEqualTo(201);

        final JsonNode onTwo = this.api.send("GET", this.proposals() + "/1/revisions/2/positions", null, null).body();
        assertThat(onTwo.size()).isEqualTo(1);
        assertThat(onTwo.get(0).path("revision").asInt()).isEqualTo(1);
        assertThat(onTwo.get(0).path("carried").asBoolean()).isTrue();
        assertThat(onTwo.get(0).path("stance").asString()).isEqualTo("objection");
        final JsonNode onOne = this.api.send("GET", this.proposals() + "/1/revisions/1/positions", null, null).body();
        assertThat(onOne.get(0).path("carried").asBoolean()).isFalse();

        final Reply old = this.api.send("DELETE", this.proposals() + "/1/revisions/1/positions/mine", GUEST, null);
        assertThat(old.status()).isEqualTo(409);
        assertThat(old.problem()).isEqualTo("not-newest-version");
        assertThat(this.api.send("DELETE", this.proposals() + "/1/revisions/2/positions/mine", GUEST, null).status())
                .isEqualTo(204);
        assertThat(this.api.send("GET", this.proposals() + "/1/revisions/2/positions", null, null).body().size())
                .isZero();
    }

    @Test
    @DisplayName("a template change that refuses draft values names them, and retire-invalid-values moves exactly "
            + "those to the retired part")
    void narrowedField() throws IOException {
        this.proposal("Old target", "0.2.0");
        this.proposal("Fitting target", "1.0");
        final ObjectNode definition = (ObjectNode) this.api.send("GET", "/api/v1/projects/" + this.key + "/template",
                OWNER, null).body().path("definition");
        final ObjectNode target = (ObjectNode) definition.path("fields").get(0);
        assertThat(target.path("key").asString()).isEqualTo("target");
        target.put("type", "choice");
        final ArrayNode choices = target.putArray("choices");
        choices.add("1.0");
        choices.add("2.0");

        final Reply refused = this.api.send("PUT", "/api/v1/projects/" + this.key + "/template", OWNER,
                Map.of("baseVersion", 1, "definition", definition));
        assertThat(refused.status()).as(refused.body().toString()).isEqualTo(422);
        assertThat(refused.problem()).isEqualTo("values-invalidated");
        assertThat(refused.body().path("fields").toString()).isEqualTo("[\"target\"]");
        assertThat(refused.body().path("proposals").toString()).isEqualTo("[\"EDG-001\"]");
        assertThat(this.api.send("GET", "/api/v1/projects/" + this.key + "/template", OWNER, null).body()
                .path("version").asInt()).isEqualTo(1);

        final Reply needless = this.api.send("PUT", "/api/v1/projects/" + this.key + "/template", OWNER,
                Map.of("baseVersion", 1, "definition", this.api.send("GET", "/api/v1/projects/" + this.key
                        + "/template", OWNER, null).body().path("definition"), "changes", List.of(Map.of(
                        "kind", "retire-invalid-values", "from", "target"))));
        assertThat(needless.status()).isEqualTo(422);
        assertThat(needless.problem()).isEqualTo("template-invalid");

        final Reply published = this.api.send("PUT", "/api/v1/projects/" + this.key + "/template", OWNER,
                Map.of("baseVersion", 1, "definition", definition, "changes", List.of(Map.of(
                        "kind", "retire-invalid-values", "from", "target"))));
        assertThat(published.status()).as(published.body().toString()).isEqualTo(200);

        final JsonNode moved = this.api.send("GET", this.proposals() + "/1/draft", OWNER, null).body();
        assertThat(moved.path("templateVersion").asInt()).isEqualTo(2);
        assertThat(moved.path("fields").has("target")).isFalse();
        assertThat(moved.path("retired").path("fields").path("target").asString()).isEqualTo("0.2.0");
        final JsonNode kept = this.api.send("GET", this.proposals() + "/2/draft", OWNER, null).body();
        assertThat(kept.path("fields").path("target").asString()).isEqualTo("1.0");
        assertThat(kept.path("retired").path("fields").size()).isZero();

        final Reply resaved = this.api.send("PUT", this.proposals() + "/1/draft", OWNER, Map.of("draftVersion", 2,
                "templateVersion", 2, "title", "Old target", "fields", Map.of("target", "2.0"), "sections",
                Map.of("summary", "Short", "motivation", "Why", "design", "How")));
        assertThat(resaved.status()).as(resaved.body().toString()).isEqualTo(200);
    }
}
