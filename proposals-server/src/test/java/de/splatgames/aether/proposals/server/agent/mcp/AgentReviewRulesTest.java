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
import de.splatgames.aether.proposals.server.agent.token.CreatedAgentToken;
import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Checks that an agent meets the review rules the server enforces exactly as a person in the browser does: an
 * author takes no position on their own proposal, a second request for the same move is refused while the first is
 * open, and a decision over a concern an author marked as answered needs no fresh answer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentReviewRulesTest {

    /**
     * The port of the started server.
     */
    @LocalServerPort
    private int port;

    /**
     * The accounts, to make the agent's owner.
     */
    @Autowired
    private Accounts accounts;

    /**
     * The account rows, to look the owner up.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The agent tokens, to give the owner an agent.
     */
    @Autowired
    private AgentTokens tokens;

    /**
     * The person the agent works for; it creates every project and proposal here, so it owns and writes them.
     */
    private Account owner;

    /**
     * The agent's token.
     */
    private CreatedAgentToken token;

    /**
     * Talks to the agent endpoint.
     */
    private McpClient client;

    /**
     * Gives a member an agent that may write.
     */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.owner = this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow();
        this.token = this.tokens.create(this.owner, "Review Bot", AgentTokenScope.WRITE, null);
        this.client = new McpClient(this.port);
    }

    /**
     * Calls a tool and expects it to succeed.
     *
     * @param tool      the tool
     * @param arguments its arguments
     * @return the tool's structured content
     * @throws IOException if the call fails
     */
    @NotNull
    private JsonNode call(@NotNull final String tool, @NotNull final Map<String, ?> arguments) throws IOException {
        final McpClient.Answer answer = this.client.call(this.token.secret(), tool, arguments);
        assertThat(answer.refused()).as(tool + ": " + answer.body()).isFalse();
        return answer.content();
    }

    /**
     * Calls a tool and expects it to be refused.
     *
     * @param tool      the tool
     * @param arguments its arguments
     * @return the refusal
     * @throws IOException if the call fails
     */
    @NotNull
    private McpClient.Answer refused(@NotNull final String tool, @NotNull final Map<String, ?> arguments)
            throws IOException {
        final McpClient.Answer answer = this.client.call(this.token.secret(), tool, arguments);
        assertThat(answer.refused()).as(tool + ": " + answer.body()).isTrue();
        return answer;
    }

    /**
     * Creates a project from a preset with one proposal, written and published once by the agent.
     *
     * @param preset   the preset's name
     * @param fields   the proposal's fields
     * @param sections the proposal's sections, filled as the preset requires for its first step
     * @return the project's key
     * @throws IOException if a call fails
     */
    @NotNull
    private String proposal(@NotNull final String preset,
                            @NotNull final Map<String, ?> fields,
                            @NotNull final Map<String, String> sections) throws IOException {
        final String key = ProposalRig.uniqueKey("rr");
        this.call("project_create", Map.of("body", Map.of("key", key, "name", "Rules", "visibility", "public",
                "numberPrefix", "RR", "numberWidth", 3, "preset", preset)));
        this.call("proposal_create", Map.of("key", key, "body", Map.of("title", "Case rules")));
        this.call("draft_save", Map.of("key", key, "number", 1, "body", Map.of("draftVersion", 1,
                "templateVersion", 1, "title", "Case rules", "fields", fields, "sections", sections)));
        this.call("revision_publish", Map.of("key", key, "number", 1, "body", Map.of("draftVersion", 2,
                "message", "First")));
        return key;
    }

    /**
     * Creates a project from a preset whose sections are summary, motivation and design, with one proposal written
     * and published once by the agent.
     *
     * @param preset the preset's name
     * @return the project's key
     * @throws IOException if a call fails
     */
    @NotNull
    private String proposal(@NotNull final String preset) throws IOException {
        return this.proposal(preset, Map.of(), Map.of("summary", "S", "motivation", "M", "design", "D"));
    }

    /**
     * Returns the items of a tool's list result.
     *
     * @param content the structured content
     * @return the items
     */
    @NotNull
    private static JsonNode items(@NotNull final JsonNode content) {
        return content.has("items") ? content.path("items") : content;
    }

    @Test
    @DisplayName("an agent working for an author takes no position on the proposal, as a draft and in review")
    void noOwnPosition() throws IOException {
        final String key = this.proposal("reviewed");
        final Map<String, Object> position = Map.of("key", key, "number", 1, "revision", 1, "body",
                Map.of("stance", "support"));

        final McpClient.Answer draft = this.refused("position_set", position);
        this.call("proposal_state_change", Map.of("key", key, "number", 1, "body", Map.of("from", "draft", "to",
                "review")));
        final McpClient.Answer review = this.refused("position_set", position);

        for (final McpClient.Answer answer : List.of(draft, review)) {
            assertThat(answer.problem()).as(answer.body().toString()).isEqualTo("own-proposal");
            assertThat(answer.toolStatus()).isEqualTo(403);
        }
        assertThat(items(this.call("position_list", Map.of("key", key, "number", 1, "revision", 1))))
                .as("no position was stored").isEmpty();
    }

    @Test
    @DisplayName("an agent's second request for the same move is refused with ask-open while the first is open")
    void secondAskRefused() throws IOException {
        final String key = this.proposal("staged", Map.of("champion", this.owner.id().toString()),
                Map.of("problem", "Case is unclear.", "sketch", "Lower case."));
        final Map<String, Object> ask = Map.of("key", key, "number", 1, "body", Map.of("from", "stage-0", "to",
                "stage-1", "reason", "Ready"));
        this.call("state_change_ask", ask);

        final McpClient.Answer again = this.refused("state_change_ask", ask);

        assertThat(again.problem()).as(again.body().toString()).isEqualTo("ask-open");
        assertThat(again.toolStatus()).isEqualTo(409);
        assertThat(again.content().path("asked").isInt()).as(again.body().toString()).isTrue();
    }

    @Test
    @DisplayName("an agent deciding over a concern an author marked as answered needs no answer; the note stands")
    void answeredConcernNeedsNoAnswer() throws IOException {
        final String key = this.proposal("simple");
        this.call("proposal_state_change", Map.of("key", key, "number", 1, "body", Map.of("from", "draft", "to",
                "review")));
        final int talk = this.call("proposal_discussion_read", Map.of("key", key, "number", 1)).path("number")
                .asInt();
        final int seq = this.call("post_write", Map.of("key", key, "number", talk, "body", Map.of("body",
                "Unknown attributes?", "concern", true))).path("seq").asInt();
        this.call("post_address", Map.of("key", key, "number", talk, "seq", seq, "body", Map.of("revision", 1,
                "note", "They warn since version 1.")));

        this.call("decision_record", Map.of("key", key, "number", 1, "body", Map.of("from", "review", "to",
                "accepted", "revision", 1, "reason", "Agreed.", "answers", List.of())));

        final JsonNode decision = items(this.call("decision_list", Map.of("key", key, "number", 1))).get(0);
        assertThat(decision.path("answers").size()).as(decision.toString()).isEqualTo(1);
        assertThat(decision.path("answers").get(0).path("post").asInt()).isEqualTo(seq);
        assertThat(decision.path("answers").get(0).path("answer").asString()).isEqualTo("They warn since version 1.");
    }
}
