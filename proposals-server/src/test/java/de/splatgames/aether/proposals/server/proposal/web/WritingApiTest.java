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
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Tests the writing aids: the preview of a section text, an author's withdrawal and whether the project view offers
 * the start of a proposal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class WritingApiTest {

    /**
     * The owner of the projects.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The author of the proposals.
     */
    private static final UUID AUTHOR = UUID.randomUUID();

    /**
     * Someone who neither owns a project nor wrote a proposal.
     */
    private static final UUID STRANGER = UUID.randomUUID();

    /**
     * An example that does not parse.
     */
    private static final String FAILING = """
            Some *text*.

            ```xini
            #xini 1.1
            #feature preview syntax.relative_sections for 0.4
            [.a]
            ```
            """;

    /**
     * The port of the shared server.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates a project with the simple preset.
     *
     * @param api        the client
     * @param visibility public or private
     * @return the proposals path of the project
     * @throws IOException if a request fails
     */
    @NotNull
    private static String project(@NotNull final ApiClient api, @NotNull final String visibility) throws IOException {
        final String key = ProposalRig.uniqueKey("write");
        final Reply created = api.send("POST", "/api/v1/projects", OWNER, Map.of("key", key, "name", "Write",
                "visibility", visibility, "numberPrefix", "WRT", "numberWidth", 3, "preset", "simple"));
        assertThat(created.status()).as(created.body().toString()).isEqualTo(201);
        return "/api/v1/projects/" + key;
    }

    @Test
    @DisplayName("a preview renders the text as a version does and names the first problem of a failing example")
    void previewChecksCode() throws IOException {
        final ApiClient api = new ApiClient(this.port);
        final String project = project(api, "public");
        final Reply preview = api.send("POST", project + "/proposals/preview", AUTHOR, Map.of("markdown", FAILING));
        assertThat(preview.status()).as(preview.body().toString()).isEqualTo(200);
        assertThat(preview.body().path("html").asString()).contains("<em>text</em>").contains("tok-");
        final JsonNode block = preview.body().path("code").get(0);
        assertThat(block.path("checked").asBoolean()).isTrue();
        assertThat(block.path("problem").path("code").asString()).isEqualTo("XINI0221");

        final Reply escaped = api.send("POST", project + "/proposals/preview", AUTHOR, Map.of("markdown",
                "<script>alert(1)</script> [x](javascript:alert(1))"));
        assertThat(escaped.status()).isEqualTo(200);
        assertThat(escaped.body().path("html").asString()).doesNotContain("<script>")
                .doesNotContain("href=\"javascript:");
    }

    @Test
    @DisplayName("a preview is refused to nobody, to a stranger of a private project, without text and over the limit")
    void previewRefusals() throws IOException {
        final ApiClient api = new ApiClient(this.port);
        final String open = project(api, "public");
        assertThat(api.send("POST", open + "/proposals/preview", null, Map.of("markdown", "x")).status())
                .isEqualTo(401);
        final String hidden = project(api, "private");
        assertThat(api.send("POST", hidden + "/proposals/preview", STRANGER, Map.of("markdown", "x")).status())
                .isEqualTo(404);
        assertThat(api.send("POST", hidden + "/proposals/preview", OWNER, Map.of("markdown", "x")).status())
                .isEqualTo(200);
        final Reply missing = api.send("POST", open + "/proposals/preview", AUTHOR, new HashMap<String, Object>());
        assertThat(missing.status()).isEqualTo(400);
        final Reply tooLong = api.send("POST", open + "/proposals/preview", AUTHOR, Map.of("markdown",
                "a".repeat(200_001)));
        assertThat(tooLong.status()).isEqualTo(422);
        assertThat(tooLong.body().path("type").asString()).endsWith("section-too-long");
        assertThat(api.send("POST", open + "/proposals/preview", AUTHOR, Map.of("markdown", "a".repeat(200_000)))
                .status()).isEqualTo(200);
    }

    @Test
    @DisplayName("an author withdraws a draft without a decision, and its text stays readable afterwards")
    void authorWithdraws() throws IOException {
        final ApiClient api = new ApiClient(this.port);
        final String proposals = project(api, "public") + "/proposals";
        assertThat(api.send("POST", proposals, AUTHOR, Map.of("title", "Kept text")).status()).isEqualTo(201);
        final Reply saved = api.send("PUT", proposals + "/1/draft", AUTHOR, Map.of("draftVersion", 1,
                "templateVersion", 1, "title", "Kept text", "fields", Map.of(), "sections", Map.of("summary",
                        "Every word stays.")));
        assertThat(saved.status()).as(saved.body().toString()).isEqualTo(200);

        final Reply view = api.send("GET", proposals + "/1", AUTHOR, null);
        boolean offered = false;
        for (final JsonNode option : view.body().path("transitions")) {
            if ("withdrawn".equals(option.path("to").asString())) {
                offered = option.path("allowed").asBoolean();
            }
        }
        assertThat(offered).as("the withdrawal is offered to the author").isTrue();

        final Reply plain = api.send("POST", proposals + "/1/state", AUTHOR, Map.of("from", "draft", "to",
                "withdrawn", "reason", "Superseded"));
        assertThat(plain.status()).as("a plain change still needs a decision").isEqualTo(409);

        final Reply withdrawn = api.send("POST", proposals + "/1/withdrawal", AUTHOR, Map.of("from", "draft", "to",
                "withdrawn", "reason", "Superseded by a better idea"));
        assertThat(withdrawn.status()).as(withdrawn.body().toString()).isEqualTo(200);
        assertThat(withdrawn.body().path("to").asString()).isEqualTo("withdrawn");
        assertThat(withdrawn.body().path("reason").asString()).isEqualTo("Superseded by a better idea");

        final Reply after = api.send("GET", proposals + "/1", OWNER, null);
        assertThat(after.body().path("proposal").path("state").asString()).isEqualTo("withdrawn");
        assertThat(api.send("GET", proposals + "/1", STRANGER, null).status())
                .as("never published, so a reader outside the project does not see it").isEqualTo(404);
        final Reply draft = api.send("GET", proposals + "/1/draft", AUTHOR, null);
        assertThat(draft.body().path("sections").path("summary").asString()).isEqualTo("Every word stays.");
        final Reply frozen = api.send("PUT", proposals + "/1/draft", AUTHOR, Map.of("draftVersion", 2,
                "templateVersion", 1, "title", "Kept text", "fields", Map.of(), "sections", Map.of()));
        assertThat(frozen.status()).as("a withdrawn text is frozen, so nothing clears it").isEqualTo(409);
        final Reply again = api.send("GET", proposals + "/1/draft", AUTHOR, null);
        assertThat(again.body().path("sections").path("summary").asString()).isEqualTo("Every word stays.");
    }

    @Test
    @DisplayName("a withdrawal is refused to others, without a reason, into an open state and from a stale state")
    void withdrawalRefusals() throws IOException {
        final ApiClient api = new ApiClient(this.port);
        final String proposals = project(api, "public") + "/proposals";
        assertThat(api.send("POST", proposals, AUTHOR, Map.of("title", "Contested")).status()).isEqualTo(201);
        final String path = proposals + "/1/withdrawal";

        final Reply owner = api.send("POST", path, OWNER, Map.of("from", "draft", "to", "withdrawn", "reason", "x"));
        assertThat(owner.status()).isEqualTo(403);
        assertThat(owner.body().path("type").asString()).endsWith("not-the-author");
        assertThat(api.send("POST", path, STRANGER, Map.of("from", "draft", "to", "withdrawn", "reason", "x"))
                .status()).as("never published, so a reader outside the project does not see it").isEqualTo(404);
        assertThat(api.send("POST", path, null, Map.of("from", "draft", "to", "withdrawn", "reason", "x"))
                .status()).isEqualTo(401);

        final Reply noReason = api.send("POST", path, AUTHOR, Map.of("from", "draft", "to", "withdrawn"));
        assertThat(noReason.status()).isEqualTo(409);
        assertThat(noReason.body().path("type").asString()).endsWith("transition-refused");
        final Reply open = api.send("POST", path, AUTHOR, Map.of("from", "draft", "to", "review", "reason", "x"));
        assertThat(open.status()).isEqualTo(422);
        final Reply stale = api.send("POST", path, AUTHOR, Map.of("from", "review", "to", "withdrawn", "reason",
                "x"));
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.body().path("type").asString()).endsWith("state-changed");
        assertThat(api.send("POST", path, AUTHOR, Map.of("to", "withdrawn")).status()).isEqualTo(422);

        final Reply unchanged = api.send("GET", proposals + "/1", AUTHOR, null);
        assertThat(unchanged.body().path("proposal").path("state").asString()).isEqualTo("draft");
        final Reply trail = api.send("GET", proposals + "/1/trail", AUTHOR, null);
        assertThat(trail.body().size()).as("no refused withdrawal leaves a trail entry").isEqualTo(1);

        assertThat(api.send("POST", proposals + "/1/revisions", AUTHOR, Map.of("draftVersion", 1, "message", ""))
                .status()).isEqualTo(201);
        assertThat(api.send("POST", path, STRANGER, Map.of("from", "draft", "to", "withdrawn", "reason", "x"))
                .status()).as("published, so a stranger sees it and is refused").isEqualTo(403);
    }

    @Test
    @DisplayName("the project view tells whether the asker may start a proposal")
    void projectOffersCreation() throws IOException {
        final ApiClient api = new ApiClient(this.port);
        final String open = project(api, "public");
        assertThat(api.send("GET", open, null, null).body().path("mayCreateProposal").asBoolean()).isFalse();
        assertThat(api.send("GET", open, STRANGER, null).body().path("mayCreateProposal").asBoolean()).isTrue();
        final String hidden = project(api, "private");
        assertThat(api.send("GET", hidden, OWNER, null).body().path("mayCreateProposal").asBoolean()).isTrue();
        assertThat(api.send("GET", hidden, STRANGER, null).status()).isEqualTo(404);
    }
}
