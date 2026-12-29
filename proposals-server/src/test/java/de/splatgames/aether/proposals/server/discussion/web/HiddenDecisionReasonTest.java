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

package de.splatgames.aether.proposals.server.discussion.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Checks that the reason of a hidden decision stays with its author and the moderators: neither the trail nor the
 * list of decisions shows it to anybody else, while both still tell that a decision was taken.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class HiddenDecisionReasonTest {

    /**
     * The reason the decider wrote, which a moderator then hid.
     */
    private static final String SECRET = "Secret reasoning that a moderator hid.";

    /**
     * The owner of the project, who decided.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * Hides the decision post the way only an operator can.
     */
    @Autowired
    private JdbcClient database;

    /**
     * The client.
     */
    private ApiClient api;

    /**
     * The path of the decided proposal.
     */
    private String proposal;

    /**
     * Creates a public project, accepts a proposal in it and hides the decision post.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void decided() throws IOException {
        this.api = new ApiClient(this.port);
        final String key = ProposalRig.uniqueKey("hid");
        this.expect(201, "POST", "/api/v1/projects", Map.of("key", key, "name", "Hidden", "visibility", "public",
                "numberPrefix", "H", "numberWidth", 2, "preset", "simple"));
        this.proposal = "/api/v1/projects/" + key + "/proposals/1";
        this.expect(201, "POST", "/api/v1/projects/" + key + "/proposals", Map.of("title", "One"));
        this.expect(200, "PUT", this.proposal + "/draft", Map.of("draftVersion", 1, "templateVersion", 1, "title",
                "One", "fields", Map.of(), "sections", Map.of("summary", "S", "motivation", "M", "design", "D")));
        this.expect(201, "POST", this.proposal + "/revisions", Map.of("draftVersion", 2, "message", ""));
        this.expect(200, "POST", this.proposal + "/state", Map.of("from", "draft", "to", "review"));
        this.expect(201, "POST", this.proposal + "/decisions", Map.of("from", "review", "to", "accepted",
                "revision", 1, "reason", SECRET));
        this.database.sql("UPDATE post SET hidden_at = now(), hidden_by = ?, hidden_reason = 'Leaked.' "
                + "WHERE kind = 'decision' AND discussion_id IN (SELECT d.id FROM discussion d JOIN project p "
                + "ON p.id = d.project_id WHERE p.key = ?)").params(List.of(OWNER, key)).update();
    }

    @Test
    @DisplayName("the trail keeps the decision but not its hidden reason for readers who are no moderators")
    void trail() throws IOException {
        for (final UUID reader : new UUID[] {null, UUID.randomUUID()}) {
            final Reply trail = this.api.send("GET", this.proposal + "/trail", reader, null);
            assertThat(trail.status()).isEqualTo(200);
            assertThat(trail.body().toString()).doesNotContain(SECRET);
            final JsonNode decided = last(trail.body());
            assertThat(decided.path("to").asString()).isEqualTo("accepted");
            assertThat(decided.path("reason").asString()).isEmpty();
            assertThat(decided.path("reasonHidden").asBoolean()).isTrue();
        }
        final JsonNode own = last(this.api.send("GET", this.proposal + "/trail", OWNER, null).body());
        assertThat(own.path("reason").asString()).isEqualTo(SECRET);
        assertThat(own.path("reasonHidden").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("the list of decisions keeps the decision but not its hidden reason and answers for other readers")
    void decisions() throws IOException {
        for (final UUID reader : new UUID[] {null, UUID.randomUUID()}) {
            final Reply decisions = this.api.send("GET", this.proposal + "/decisions", reader, null);
            assertThat(decisions.status()).as(decisions.body().toString()).isEqualTo(200);
            assertThat(decisions.body().toString()).doesNotContain(SECRET);
            final JsonNode decided = last(decisions.body());
            assertThat(decided.path("to").asString()).isEqualTo("accepted");
            assertThat(decided.path("reason").isNull()).isTrue();
            assertThat(decided.path("hidden").asBoolean()).isTrue();
            assertThat(decided.path("answers").isEmpty()).isTrue();
        }
        final JsonNode own = last(this.api.send("GET", this.proposal + "/decisions", OWNER, null).body());
        assertThat(own.path("reason").asString()).isEqualTo(SECRET);
        assertThat(own.path("hidden").asBoolean()).isTrue();
    }

    /**
     * Returns the last element of a list, or of a list under {@code decisions} or {@code items}.
     *
     * @param body the body
     * @return the last element
     */
    @NotNull
    private static JsonNode last(@NotNull final JsonNode body) {
        final JsonNode list = body.isArray() ? body : body.path("decisions");
        assertThat(list.isEmpty()).as(body.toString()).isFalse();
        return list.get(list.size() - 1);
    }

    /**
     * Sends a request as the owner and expects a status.
     *
     * @param status the expected status
     * @param method the method
     * @param path   the path
     * @param body   the body, or {@code null}
     * @throws IOException if the request fails
     */
    private void expect(final int status, @NotNull final String method, @NotNull final String path,
                        @Nullable final Object body) throws IOException {
        final Reply reply = this.api.send(method, path, OWNER, body);
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(status);
    }
}
