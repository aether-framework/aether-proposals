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
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * A decision gives a reason exactly where the template asks for a note on its move: the simple template records a
 * delivery without one and refuses an acceptance without one, and a refused decision changes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DecisionWithoutReasonTest {

    /**
     * The owner of the project.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * The client.
     */
    private ApiClient api;

    /**
     * The path of the proposal.
     */
    private String proposal;

    /**
     * Creates a project with the simple template and a proposal in review.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void inReview() throws IOException {
        this.api = new ApiClient(this.port);
        final String key = ProposalRig.uniqueKey("why");
        this.expect(201, "POST", "/api/v1/projects", Map.of("key", key, "name", "Reasons", "visibility", "public",
                "numberPrefix", "R", "numberWidth", 2, "preset", "simple"));
        this.proposal = "/api/v1/projects/" + key + "/proposals/1";
        this.expect(201, "POST", "/api/v1/projects/" + key + "/proposals", Map.of("title", "One"));
        this.expect(200, "PUT", this.proposal + "/draft", Map.of("draftVersion", 1, "templateVersion", 1, "title",
                "One", "fields", Map.of(), "sections", Map.of("summary", "S", "motivation", "M", "design", "D")));
        this.expect(201, "POST", this.proposal + "/revisions", Map.of("draftVersion", 2, "message", ""));
        this.expect(200, "POST", this.proposal + "/state", Map.of("from", "draft", "to", "review"));
    }

    @Test
    @DisplayName("an acceptance, whose move asks for a note, is refused without a reason or with a blank one")
    void acceptanceNeedsReason() throws IOException {
        for (final String reason : new String[] {null, "", "   "}) {
            final Reply refused = this.decide("review", "accepted", reason);
            assertThat(refused.status()).as(refused.body().toString()).isEqualTo(409);
            assertThat(refused.body().path("type").asString()).endsWith("transition-refused");
            assertThat(refused.body().toString()).contains("decision-note");
        }
        assertThat(this.state()).isEqualTo("review");
        assertThat(this.decisions().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("a delivery, whose move asks for no note, is recorded without a reason and keeps an empty one")
    void deliveryWithoutReason() throws IOException {
        assertThat(this.decide("review", "accepted", "Agreed.").status()).isEqualTo(201);
        final Reply delivered = this.decide("accepted", "implemented", null);
        assertThat(delivered.status()).as(delivered.body().toString()).isEqualTo(201);
        assertThat(this.state()).isEqualTo("implemented");
        final JsonNode decisions = this.decisions();
        assertThat(decisions.size()).isEqualTo(2);
        final JsonNode last = decisions.get(1);
        assertThat(last.path("to").asString()).isEqualTo("implemented");
        assertThat(last.path("reason").asString()).isEmpty();
        assertThat(decisions.get(0).path("reason").asString()).isEqualTo("Agreed.");
    }

    @Test
    @DisplayName("a delivery still keeps a reason that is given")
    void deliveryWithReason() throws IOException {
        assertThat(this.decide("review", "accepted", "Agreed.").status()).isEqualTo(201);
        assertThat(this.decide("accepted", "implemented", "  Shipped in 2.1.  ").status()).isEqualTo(201);
        assertThat(this.decisions().get(1).path("reason").asString()).isEqualTo("Shipped in 2.1.");
    }

    /**
     * Decides the proposal as the owner.
     *
     * @param from   the state seen
     * @param to     the target state
     * @param reason the reason, or {@code null} to leave it out
     * @return the reply
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply decide(@NotNull final String from, @NotNull final String to, @Nullable final String reason)
            throws IOException {
        final Map<String, Object> body = new HashMap<>(Map.of("from", from, "to", to, "revision", 1));
        if (reason != null) {
            body.put("reason", reason);
        }
        return this.api.send("POST", this.proposal + "/decisions", OWNER, body);
    }

    /**
     * Reads the state of the proposal.
     *
     * @return the state key
     * @throws IOException if the request fails
     */
    @NotNull
    private String state() throws IOException {
        final Reply reply = this.api.send("GET", this.proposal, OWNER, null);
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
        return reply.body().path("proposal").path("state").asString();
    }

    /**
     * Reads the decisions of the proposal, oldest first.
     *
     * @return the decisions
     * @throws IOException if the request fails
     */
    @NotNull
    private JsonNode decisions() throws IOException {
        final Reply reply = this.api.send("GET", this.proposal + "/decisions", OWNER, null);
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
        return reply.body().isArray() ? reply.body() : reply.body().path("decisions");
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
