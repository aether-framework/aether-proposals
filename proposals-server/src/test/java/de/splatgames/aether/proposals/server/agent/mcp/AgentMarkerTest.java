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
import de.splatgames.aether.proposals.server.exchange.ExchangeRig;
import de.splatgames.aether.proposals.server.exchange.XiniExchange;
import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormatCodec;
import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.template.TemplateCodec;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that every write an agent makes is marked with the agent's name and the id of the token it presented, and
 * that the read tools give the mark back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentMarkerTest {

    /**
     * Turns the definitions of the test helpers into tool arguments.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The name of the token every test presents.
     */
    private static final String AGENT = "Marking Bot";

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates the accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * Reads the accounts back.
     */
    @Autowired
    private AccountRows rows;

    /**
     * Creates the tokens.
     */
    @Autowired
    private AgentTokens tokens;

    /**
     * The person the agent works for.
     */
    private Account owner;

    /**
     * The token the agent presents.
     */
    private CreatedAgentToken token;

    /**
     * The agent endpoint.
     */
    private McpClient client;

    /**
     * Runs the instance setup, then creates the owner and the agent's token.
     */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.owner = this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow();
        this.token = this.tokens.create(this.owner, AGENT, AgentTokenScope.WRITE, null);
        this.client = new McpClient(this.port);
    }

    /**
     * Calls a tool that must succeed.
     *
     * @param tool      the tool
     * @param arguments its arguments
     * @return the structured content of the answer
     * @throws IOException if the request fails
     */
    @NotNull
    private JsonNode call(@NotNull final String tool, @NotNull final Map<String, ?> arguments) throws IOException {
        final McpClient.Answer answer = this.client.call(this.token.secret(), tool, arguments);
        assertThat(answer.refused()).as(tool + ": " + answer.body()).isFalse();
        return answer.content();
    }

    /**
     * Checks that an actor object names the owner's agent and its token.
     *
     * @param actor the actor as a view shows it
     * @param what  what the actor did, for the failure message
     */
    private void assertAgent(@NotNull final JsonNode actor, @NotNull final String what) {
        assertThat(actor.path("kind").asString()).as(what + ": " + actor).isEqualTo("agent");
        assertThat(actor.path("person").asString()).as(what).isEqualTo(this.owner.id().toString());
        assertThat(actor.path("agent").asString()).as(what).isEqualTo(AGENT);
        assertThat(actor.path("token").asString()).as(what).isEqualTo(this.token.token().id().toString());
    }

    /**
     * Creates a project through the agent with the preset that reviews proposals.
     *
     * @return the project key
     * @throws IOException if a request fails
     */
    @NotNull
    private String reviewedProject() throws IOException {
        final String key = ProposalRig.uniqueKey("mk");
        this.call("project_create", Map.of("body", Map.of("key", key, "name", "Marks", "visibility", "public",
                "numberPrefix", "MK", "numberWidth", 3, "preset", "reviewed")));
        return key;
    }

    @Test
    @DisplayName("creating a project, publishing its template and setting its deciders carry the agent's mark")
    void marksProjectSettings() throws IOException {
        final String key = ProposalRig.uniqueKey("mk");
        final JsonNode template = JSON.readTree(TemplateCodec.write(XiniExchange.template()));
        this.call("project_create", Map.of("body", Map.of("key", key, "name", "XINI", "visibility", "public",
                "numberPrefix", "XIP", "numberWidth", 4, "template", template)));
        final JsonNode created = this.call("project_read", Map.of("key", key));
        this.assertAgent(created.path("createdBy"), "project_create");
        assertThat(created.path("lastDeciderChange").isNull() || created.path("lastDeciderChange").isMissingNode())
                .as(created.toString()).isTrue();

        this.call("template_publish", Map.of("key", key, "body", Map.of("baseVersion", 1, "definition",
                template)));
        final JsonNode published = this.call("template_read", Map.of("key", key));
        assertThat(published.path("version").asInt()).isEqualTo(2);
        this.assertAgent(published.path("publishedBy"), "template_publish");
        final JsonNode first = this.call("template_version_read", Map.of("key", key, "version", 1));
        this.assertAgent(first.path("publishedBy"), "project_create's template");

        this.call("deciders_set", Map.of("key", key, "body", Map.of("deciders", List.of(this.owner.id()))));
        final JsonNode decided = this.call("project_read", Map.of("key", key));
        this.assertAgent(decided.path("lastDeciderChange").path("by"), "deciders_set");
        assertThat(decided.path("lastDeciderChange").path("deciders").get(0).asString())
                .isEqualTo(this.owner.id().toString());
    }

    @Test
    @DisplayName("storing the exchange format and importing an archive carry the agent's mark")
    void marksExchange() throws IOException {
        final String key = ProposalRig.uniqueKey("mk");
        final JsonNode template = JSON.readTree(TemplateCodec.write(XiniExchange.template()));
        this.call("project_create", Map.of("body", Map.of("key", key, "name", "XINI", "visibility", "public",
                "numberPrefix", "XIP", "numberWidth", 4, "template", template)));
        final JsonNode derived = this.call("exchange_format_read", Map.of("key", key));
        assertThat(derived.path("storedBy").isNull() || derived.path("storedBy").isMissingNode())
                .as(derived.toString()).isTrue();
        this.call("exchange_format_save", Map.of("key", key, "body",
                JSON.readTree(ExchangeFormatCodec.write(XiniExchange.format()))));
        this.assertAgent(this.call("exchange_format_read", Map.of("key", key)).path("storedBy"),
                "exchange_format_save");

        final String archive = Base64.getEncoder().encodeToString(ExchangeRig.zip(XiniExchange.files()));
        final JsonNode report = this.call("exchange_import", Map.of("key", key, "body", archive));
        assertThat(report.path("applied").asBoolean()).as(report.toString()).isTrue();
        final JsonNode trail = this.call("trail_read", Map.of("key", key, "number", 1)).path("items");
        assertThat(trail.size()).as(trail.toString()).isPositive();
        for (final JsonNode entry : trail) {
            this.assertAgent(entry.path("actor"), "exchange_import trail");
        }
        final JsonNode revision = this.call("revision_read", Map.of("key", key, "number", 1, "revision", 1));
        this.assertAgent(revision.path("author"), "exchange_import revision");
    }

    @Test
    @DisplayName("resolving a topic, marking a concern answered and resolving it carry the agent's mark")
    void marksDiscussion() throws IOException {
        final String key = this.reviewedProject();
        this.call("topic_open", Map.of("key", key, "body", Map.of("title", "Naming", "body", "Which case?")));
        final JsonNode topics = this.call("topic_list", Map.of("key", key)).path("items");
        final int topic = topics.get(0).path("number").asInt();
        this.assertAgent(topics.get(0).path("createdBy"), "topic_open");
        this.call("topic_resolve", Map.of("key", key, "number", topic, "body", Map.of("resolved", true, "note",
                "Lower case.")));
        final JsonNode resolved = this.call("discussion_read", Map.of("key", key, "number", topic));
        this.assertAgent(resolved.path("resolution").path("by"), "topic_resolve");
        final JsonNode lines = this.call("topic_resolution_list", Map.of("key", key, "number", topic));
        final JsonNode line = lines.has("items") ? lines.path("items").get(0) : lines.get(0);
        this.assertAgent(line.path("by"), "topic_resolve line");

        this.call("proposal_create", Map.of("key", key, "body", Map.of("title", "Case rules")));
        this.call("draft_save", Map.of("key", key, "number", 1, "body", Map.of("draftVersion", 1,
                "templateVersion", 1, "title", "Case rules", "fields", Map.of(), "sections", Map.of("summary", "S",
                        "motivation", "M", "design", "D"))));
        this.call("revision_publish", Map.of("key", key, "number", 1, "body", Map.of("draftVersion", 2,
                "message", "First")));
        this.call("proposal_state_change", Map.of("key", key, "number", 1, "body", Map.of("from", "draft", "to",
                "review")));
        final int talk = this.call("proposal_discussion_read", Map.of("key", key, "number", 1)).path("number")
                .asInt();
        final JsonNode concern = this.call("post_write", Map.of("key", key, "number", talk, "body", Map.of("body",
                "Unclear.", "concern", true)));
        final int seq = concern.path("seq").asInt();
        this.assertAgent(concern.path("author"), "post_write");
        this.call("post_address", Map.of("key", key, "number", talk, "seq", seq, "body", Map.of("revision", 1,
                "note", "See the design.")));
        final JsonNode settled = this.call("concern_resolve", Map.of("key", key, "number", talk, "seq", seq,
                "body", Map.of("revision", 1, "note", "Clear now.")));
        this.assertAgent(settled.path("addressed").path("by"), "post_address");
        this.assertAgent(settled.path("concern").path("by"), "concern_resolve");
        final JsonNode history = this.call("post_history", Map.of("key", key, "number", talk, "seq", seq));
        this.assertAgent(history.path("addressed").get(0).path("by"), "post_address history");
        this.assertAgent(history.path("versions").get(0).path("actor"), "post_write history");
        this.assertAgent(this.call("post_read", Map.of("key", key, "number", talk, "seq", seq))
                .path("concern").path("by"), "concern_resolve read back");
    }

    @Test
    @DisplayName("the feed names the agent beside the person for the steps, versions and decisions it made")
    void marksFeed() throws IOException {
        final String key = this.reviewedProject();
        this.call("proposal_create", Map.of("key", key, "body", Map.of("title", "Feed rules")));
        for (int version = 1; version <= 2; version++) {
            this.call("draft_save", Map.of("key", key, "number", 1, "body", Map.of("draftVersion", version,
                    "templateVersion", 1, "title", "Feed rules", "fields", Map.of(), "sections", Map.of("summary",
                            "S" + version, "motivation", "M", "design", "D"))));
            this.call("revision_publish", Map.of("key", key, "number", 1, "body", Map.of("draftVersion",
                    version + 1, "message", "Version " + version)));
        }
        final String name = this.owner.displayName();
        final ApiClient.Answer proposal = new ApiClient(this.port).get("/api/v1/projects/" + key
                + "/proposals/1/feed.atom");
        assertThat(proposal.status()).isEqualTo(200);
        assertThat(proposal.body()).contains("<name>" + name + " via " + AGENT + "</name>")
                .doesNotContain("<name>" + name + "</name>");
    }

    @Test
    @DisplayName("an agent cannot create a feed key, over the agent endpoint or with its token over the API")
    void cannotMintFeedKey() throws IOException {
        final McpClient.Answer listed = this.client.rpc(this.token.secret(), "tools/list", Map.of());
        assertThat(listed.body().toString()).contains("feed_key_read").doesNotContain("feed_key_create");
        final McpClient.Answer minted = this.client.call(this.token.secret(), "feed_key_create", Map.of());
        assertThat(minted.body().has("error") || minted.refused()).as(minted.body().toString()).isTrue();
        assertThat(minted.body().toString()).doesNotContain("\"key\"");
        final ApiClient.Answer bearer = new ApiClient(this.port).header("Authorization", "Bearer "
                + this.token.secret()).post("/api/v1/notifications/feed-key", null);
        assertThat(bearer.status()).as(bearer.body()).isIn(401, 403);
    }
}
