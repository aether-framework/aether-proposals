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
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.template.TemplateCodec;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Tests the agent endpoint over HTTP: who gets in, what a token's scope allows, and how an agent's writes are marked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
@ExtendWith(OutputCaptureExtension.class)
class AgentEndpointTest {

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
     * Creates and revokes the tokens.
     */
    @Autowired
    private AgentTokens tokens;

    /**
     * The clock the server reads.
     */
    @Autowired
    private MutableClock clock;

    /**
     * Reads the database directly.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Counts tokens that do not work; cleared after each test so that refusals do not add up across tests.
     */
    @Autowired
    private SignInThrottle throttle;

    /**
     * Runs the instance setup first, as it is refused once any account exists.
     */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
    }

    /**
     * Puts the clock back.
     */
    @AfterEach
    void tearDown() {
        this.clock.reset();
        this.throttle.clear();
    }

    /**
     * Creates a fresh member.
     *
     * @return the account
     */
    @NotNull
    private Account member() {
        return this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow();
    }

    /**
     * Creates a public project through the agent.
     *
     * @param client the client
     * @param secret the token
     * @return the project key
     * @throws IOException if a request fails
     */
    @NotNull
    private static String project(@NotNull final McpClient client, @NotNull final String secret) throws IOException {
        final String key = ProposalRig.uniqueKey("ag");
        final McpClient.Answer created = client.call(secret, "project_create", Map.of("body", Map.of("key", key,
                "name", "Agents", "visibility", "public", "numberPrefix", "AG", "numberWidth", 3, "preset",
                "reviewed")));
        assertThat(created.refused()).as(created.body().toString()).isFalse();
        return key;
    }

    @Test
    @DisplayName("the endpoint introduces itself and lists a described tool for every catalog entry")
    void listsTools() throws IOException {
        final String secret = this.tokens.create(this.member(), "Lister", AgentTokenScope.READ, null).secret();
        final McpClient client = new McpClient(this.port);
        final McpClient.Answer hello = client.rpc(secret, "initialize", Map.of("protocolVersion", "2025-06-18",
                "capabilities", Map.of(), "clientInfo", Map.of("name", "test", "version", "1")));
        assertThat(hello.status()).isEqualTo(200);
        assertThat(hello.result().path("serverInfo").path("name").asString()).isEqualTo("aether-proposals");
        assertThat(hello.result().path("capabilities").has("tools")).isTrue();
        assertThat(hello.result().path("capabilities").has("resources")).isTrue();
        final JsonNode tools = client.rpc(secret, "tools/list", Map.of()).result().path("tools");
        assertThat(tools.size()).isEqualTo(AgentToolCatalog.tools().size());
        for (final JsonNode tool : tools) {
            assertThat(tool.path("description").asString()).as(tool.path("name").asString()).hasSizeGreaterThan(40);
            assertThat(tool.path("inputSchema").path("type").asString()).isEqualTo("object");
        }
    }

    @Test
    @DisplayName("no token, a wrong token, a revoked and an expired token are refused at once")
    void refusesDeadTokens() throws IOException {
        final Account owner = this.member();
        final McpClient client = new McpClient(this.port);
        final CreatedAgentToken revoked = this.tokens.create(owner, "Revoked", AgentTokenScope.WRITE, null);
        final CreatedAgentToken expiring = this.tokens.create(owner, "Expiring", AgentTokenScope.WRITE,
                this.clock.instant().plus(Duration.ofHours(1)));
        assertThat(client.call(revoked.secret(), "preset_list", Map.of()).status()).isEqualTo(200);
        assertThat(client.call(expiring.secret(), "preset_list", Map.of()).status()).isEqualTo(200);

        final McpClient.Answer none = client.call(null, "preset_list", Map.of());
        assertThat(none.status()).isEqualTo(401);
        assertThat(none.authenticate()).contains("Bearer").contains("invalid_token");
        assertThat(client.call("apt_not-a-token", "preset_list", Map.of()).status()).isEqualTo(401);
        assertThat(client.call(revoked.secret() + "x", "preset_list", Map.of()).status()).isEqualTo(401);

        this.tokens.revoke(owner, revoked.token().id());
        assertThat(client.call(revoked.secret(), "preset_list", Map.of()).status()).isEqualTo(401);

        this.clock.advance(Duration.ofHours(1));
        assertThat(client.call(expiring.secret(), "preset_list", Map.of()).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a read token reads but every writing tool is refused before anything changes")
    void readTokenCannotWrite() throws IOException {
        final Account owner = this.member();
        final McpClient client = new McpClient(this.port);
        final String writer = this.tokens.create(owner, "Writer", AgentTokenScope.WRITE, null).secret();
        final String reader = this.tokens.create(owner, "Reader", AgentTokenScope.READ, null).secret();
        final String key = project(client, writer);

        final McpClient.Answer read = client.call(reader, "project_read", Map.of("key", key));
        assertThat(read.refused()).as(read.body().toString()).isFalse();
        assertThat(read.content().toString()).contains(key);

        final McpClient.Answer write = client.call(reader, "proposal_create", Map.of("key", key, "body",
                Map.of("title", "Not allowed")));
        assertThat(write.refused()).isTrue();
        assertThat(write.problem()).isEqualTo("agent-read-only");
        assertThat(write.toolStatus()).isEqualTo(403);
        final McpClient.Answer page = client.call(reader, "proposal_list", Map.of("key", key));
        assertThat(page.content().toString()).doesNotContain("Not allowed");
    }

    @Test
    @DisplayName("a read token previews text and template changes, and the list marks both as reading only")
    void readTokenComputesWithoutSaving() throws IOException {
        final Account owner = this.member();
        final McpClient client = new McpClient(this.port);
        final String writer = this.tokens.create(owner, "Writer", AgentTokenScope.WRITE, null).secret();
        final String reader = this.tokens.create(owner, "Reader", AgentTokenScope.READ, null).secret();
        final String key = project(client, writer);

        final McpClient.Answer preview = client.call(reader, "markdown_preview", Map.of("key", key, "body",
                Map.of("markdown", "Some *text*")));
        assertThat(preview.refused()).as(preview.body().toString()).isFalse();
        assertThat(preview.content().toString()).contains("<em>text</em>");
        final McpClient.Answer impact = client.call(reader, "template_impact", Map.of("key", key, "body", Map.of(
                "baseVersion", 1, "definition", McpClient.JSON.readTree(TemplateCodec.write(
                        Preset.REVIEWED.definition())), "changes", List.of())));
        assertThat(impact.refused()).as(impact.body().toString()).isFalse();

        final JsonNode tools = client.rpc(reader, "tools/list", Map.of()).result().path("tools");
        for (final JsonNode tool : tools) {
            final String name = tool.path("name").asString();
            final JsonNode hints = tool.path("annotations");
            switch (name) {
                case "markdown_preview", "template_impact", "project_read" -> {
                    assertThat(hints.path("readOnlyHint").asBoolean()).as(name).isTrue();
                    assertThat(hints.path("destructiveHint").asBoolean()).as(name).isFalse();
                    assertThat(tool.path("description").asString()).as(name).endsWith("Reads only.");
                }
                case "project_archive", "post_hide", "proposal_withdraw", "template_publish", "exchange_import",
                     "member_role_change", "inbox_mark_all_read", "decision_record", "project_delete" -> {
                    assertThat(hints.path("readOnlyHint").asBoolean()).as(name).isFalse();
                    assertThat(hints.path("destructiveHint").asBoolean()).as(name).isTrue();
                }
                case "draft_save", "post_write" -> {
                    assertThat(hints.path("readOnlyHint").asBoolean()).as(name).isFalse();
                    assertThat(hints.path("destructiveHint").asBoolean()).as(name).isFalse();
                }
                default -> {
                    // Every other tool is held by the catalog's own rule.
                }
            }
        }
    }

    @Test
    @DisplayName("the agent of a reader in a public project reads, and is refused starting, posting and opening topics")
    void readerAgentOnlyReads() throws IOException {
        final Account owner = this.member();
        final Account reader = this.member();
        final McpClient client = new McpClient(this.port);
        final String writer = this.tokens.create(owner, "Owner bot", AgentTokenScope.WRITE, null).secret();
        final String readerBot = this.tokens.create(reader, "Reader bot", AgentTokenScope.WRITE, null).secret();
        final String key = project(client, writer);
        final McpClient.Answer added = client.call(writer, "member_add", Map.of("key", key, "body",
                Map.of("login", reader.username(), "role", "reader")));
        assertThat(added.refused()).as(added.body().toString()).isFalse();
        final McpClient.Answer topic = client.call(writer, "topic_open", Map.of("key", key, "body",
                Map.of("title", "Naming", "body", "Which case?")));
        assertThat(topic.refused()).as(topic.body().toString()).isFalse();
        final int number = topic.content().path("number").asInt();

        final McpClient.Answer read = client.call(readerBot, "discussion_read", Map.of("key", key, "number", number));
        assertThat(read.refused()).as(read.body().toString()).isFalse();
        assertThat(read.content().path("mayPost").asBoolean()).isFalse();
        final McpClient.Answer start = client.call(readerBot, "proposal_create", Map.of("key", key, "body",
                Map.of("title", "Reader here")));
        assertThat(start.toolStatus()).as(start.body().toString()).isEqualTo(403);
        final McpClient.Answer post = client.call(readerBot, "post_write", Map.of("key", key, "number", number,
                "body", Map.of("body", "Reader here: can I post?")));
        assertThat(post.toolStatus()).as(post.body().toString()).isEqualTo(403);
        final McpClient.Answer open = client.call(readerBot, "topic_open", Map.of("key", key, "body",
                Map.of("title", "Mine", "body", "Hi")));
        assertThat(open.toolStatus()).as(open.body().toString()).isEqualTo(403);
        assertThat(client.call(writer, "proposal_list", Map.of("key", key)).content().toString())
                .doesNotContain("Reader here");
        assertThat(client.call(writer, "post_list", Map.of("key", key, "number", number)).content().toString())
                .doesNotContain("can I post");
    }

    @Test
    @DisplayName("a call that leaves out an argument, names an unknown one or sends a wrong type is a bad request")
    void refusesBadArguments() throws IOException {
        final McpClient client = new McpClient(this.port);
        final String secret = this.tokens.create(this.member(), "Sloppy", AgentTokenScope.WRITE, null).secret();
        final String key = project(client, secret);
        final McpClient.Answer missing = client.call(secret, "position_set", Map.of("key", key, "number", 1,
                "body", Map.of("stance", "support")));
        assertThat(missing.status()).isEqualTo(200);
        assertThat(missing.refused()).as(missing.body().toString()).isTrue();
        assertThat(missing.toolStatus()).isEqualTo(400);
        final McpClient.Answer unknown = client.call(secret, "project_read", Map.of("key", key, "extra", 1));
        assertThat(unknown.toolStatus()).as(unknown.body().toString()).isEqualTo(400);
        final McpClient.Answer wrong = client.call(secret, "proposal_read", Map.of("key", key, "number", "one"));
        assertThat(wrong.toolStatus()).as(wrong.body().toString()).isEqualTo(400);
        final McpClient.Answer noTool = client.call(secret, "no_such_tool", Map.of());
        assertThat(noTool.body().path("error").isMissingNode() && !noTool.refused()).isFalse();
    }

    @Test
    @DisplayName("an agent's writes carry its token name in the trail, on posts and on positions")
    void marksAgentActions() throws IOException {
        final Account owner = this.member();
        final McpClient client = new McpClient(this.port);
        final String secret = this.tokens.create(owner, "Drafting Bot", AgentTokenScope.WRITE, null).secret();
        final String key = project(client, secret);
        assertThat(client.call(secret, "proposal_create", Map.of("key", key, "body", Map.of("title", "By agent")))
                .refused()).isFalse();
        final McpClient.Answer saved = client.call(secret, "draft_save", Map.of("key", key, "number", 1, "body",
                Map.of("draftVersion", 1, "templateVersion", 1, "title", "By agent", "fields", Map.of(),
                        "sections", Map.of("summary", "S", "motivation", "M", "design", "D"))));
        assertThat(saved.refused()).as(saved.body().toString()).isFalse();
        final McpClient.Answer stale = client.call(secret, "draft_save", Map.of("key", key, "number", 1, "body",
                Map.of("draftVersion", 1, "templateVersion", 1, "title", "Stale", "fields", Map.of(),
                        "sections", Map.of())));
        assertThat(stale.problem()).isEqualTo("version-conflict");
        final McpClient.Answer published = client.call(secret, "revision_publish", Map.of("key", key, "number", 1,
                "body", Map.of("draftVersion", 2, "message", "First")));
        assertThat(published.refused()).as(published.body().toString()).isFalse();
        assertThat(published.content().path("author").path("kind").asString()).isEqualTo("agent");
        assertThat(published.content().path("author").path("agent").asString()).isEqualTo("Drafting Bot");

        final McpClient.Answer moved = client.call(secret, "proposal_state_change", Map.of("key", key, "number", 1,
                "body", Map.of("from", "draft", "to", "review")));
        assertThat(moved.refused()).as(moved.body().toString()).isFalse();
        final JsonNode trail = client.call(secret, "trail_read", Map.of("key", key, "number", 1)).content()
                .path("items");
        assertThat(trail.size()).isPositive();
        for (final JsonNode entry : trail) {
            assertThat(entry.path("actor").path("kind").asString()).as(entry.toString()).isEqualTo("agent");
            assertThat(entry.path("actor").path("agent").asString()).isEqualTo("Drafting Bot");
            assertThat(entry.path("actor").path("person").asString()).isEqualTo(owner.id().toString());
        }
    }

    @Test
    @DisplayName("neither the secret nor its hash reaches the log, and the database holds only the hash")
    void keepsTokensOutOfLogs(@NotNull final CapturedOutput output) throws IOException {
        final Account owner = this.member();
        final CreatedAgentToken created = this.tokens.create(owner, "Quiet", AgentTokenScope.READ, null);
        final McpClient client = new McpClient(this.port);
        client.call(created.secret(), "proposal_create", Map.of("key", "nope", "body", Map.of("title", "x")));
        client.call(created.secret(), "project_read", Map.of("key", "missing-" + owner.id()));
        client.call(created.secret() + "broken", "preset_list", Map.of());
        assertThat(created.toString()).doesNotContain(created.secret());
        final String hash = this.database.sql("SELECT token_hash FROM agent_token WHERE id = ?")
                .param(created.token().id()).query(String.class).single();
        assertThat(hash).isNotEqualTo(created.secret()).doesNotContain(created.secret().substring(4));
        assertThat(output.getAll()).doesNotContain(created.secret()).doesNotContain(hash)
                .doesNotContain(created.secret().substring(4));
    }

    @Test
    @DisplayName("a proposal's text and a discussion are readable as resources, and a hidden one is not found")
    void readsResources() throws IOException {
        final Account owner = this.member();
        final McpClient client = new McpClient(this.port);
        final String secret = this.tokens.create(owner, "Resources", AgentTokenScope.WRITE, null).secret();
        final String key = project(client, secret);
        client.call(secret, "proposal_create", Map.of("key", key, "body", Map.of("title", "Readable")));
        final JsonNode templates = client.rpc(secret, "resources/templates/list", Map.of()).result()
                .path("resourceTemplates");
        assertThat(templates.toString()).contains("proposals://{key}/proposals/{number}");
        final McpClient.Answer text = client.rpc(secret, "resources/read",
                Map.of("uri", "proposals://" + key + "/proposals/1"));
        assertThat(text.result().path("contents").get(0).path("text").asString()).contains("Readable");
        final McpClient.Answer thread = client.rpc(secret, "resources/read",
                Map.of("uri", "proposals://" + key + "/proposals/1/discussion"));
        assertThat(thread.result().path("contents").size()).as(thread.body().toString()).isEqualTo(1);

        final String stranger = this.tokens.create(this.member(), "Stranger", AgentTokenScope.READ, null).secret();
        final String hidden = ProposalRig.uniqueKey("hd");
        client.call(secret, "project_create", Map.of("body", Map.of("key", hidden, "name", "Hidden", "visibility",
                "private", "numberPrefix", "HD", "numberWidth", 3, "preset", "reviewed")));
        client.call(secret, "proposal_create", Map.of("key", hidden, "body", Map.of("title", "Secret")));
        final McpClient.Answer refused = client.rpc(stranger, "resources/read",
                Map.of("uri", "proposals://" + hidden + "/proposals/1"));
        assertThat(refused.body().path("error").isMissingNode()).as(refused.body().toString()).isFalse();
        assertThat(refused.body().toString()).doesNotContain("Secret");
    }

    @Test
    @DisplayName("an agent watches, reads its inbox, sets its person's mail and manages the feed key")
    void managesNotifications() throws IOException {
        final String secret = this.tokens.create(this.member(), "Watcher", AgentTokenScope.WRITE, null).secret();
        final String reader = this.tokens.create(this.member(), "Reader", AgentTokenScope.READ, null).secret();
        final McpClient client = new McpClient(this.port);
        final String key = project(client, secret);
        final Map<String, Object> item = Map.of("project", key, "target", "project", "number", 0);
        final McpClient.Answer watched = client.call(secret, "watch_set", Map.of("project", key, "target",
                "project", "number", 0, "body", Map.of("level", "important")));
        assertThat(watched.refused()).as(watched.body().toString()).isFalse();
        final McpClient.Answer read = client.call(secret, "watch_read", item);
        assertThat(read.content().path("watching").asBoolean()).as(read.body().toString()).isTrue();
        assertThat(read.content().path("level").asString()).isEqualTo("important");
        assertThat(client.call(secret, "watch_list", Map.of()).result().toString()).contains(key);
        assertThat(client.call(secret, "watch_remove", item).refused()).isFalse();
        assertThat(client.call(secret, "watch_read", item).content().path("watching").asBoolean()).isFalse();

        final McpClient.Answer unread = client.call(secret, "inbox_unread_count", Map.of());
        assertThat(unread.content().has("unread")).as(unread.body().toString()).isTrue();
        assertThat(client.call(secret, "inbox_list", Map.of()).refused()).isFalse();
        assertThat(client.call(secret, "inbox_mark_all_read", Map.of()).refused()).isFalse();
        assertThat(client.call(secret, "inbox_unread_count", Map.of()).content().path("unread").asInt())
                .isZero();

        final McpClient.Answer changed = client.call(secret, "mail_settings_change", Map.of("body", Map.of(
                "email", "daily", "importantImmediately", true, "language", "de")));
        assertThat(changed.refused()).as(changed.body().toString()).isFalse();
        assertThat(client.call(secret, "mail_settings_read", Map.of()).content().path("email").asString())
                .isEqualTo("daily");

        assertThat(client.call(secret, "feed_key_read", Map.of()).refused()).isFalse();
        assertThat(client.call(secret, "feed_key_revoke", Map.of()).refused()).isFalse();

        assertThat(client.call(reader, "watch_set", Map.of("project", key, "target", "project", "number", 0,
                "body", Map.of("level", "all"))).refused()).isTrue();
        assertThat(client.call(reader, "inbox_unread_count", Map.of()).refused()).isFalse();
    }

    @Test
    @DisplayName("a browser page of another origin cannot call the endpoint; the instance's own origin and clients "
            + "without an origin can")
    void checksOrigin() throws IOException {
        final String secret = this.tokens.create(this.member(), "Origins", AgentTokenScope.READ, null).secret();
        assertThat(new McpClient(this.port).call(secret, "preset_list", Map.of()).status()).isEqualTo(200);
        assertThat(new McpClient(this.port, ApiClient.origin(this.port)).call(secret, "preset_list", Map.of())
                .status()).isEqualTo(200);
        final McpClient.Answer foreign = new McpClient(this.port, "https://evil.example").call(secret,
                "preset_list", Map.of());
        assertThat(foreign.status()).as(foreign.body().toString()).isEqualTo(403);
        assertThat(new McpClient(this.port, "http://localhost:1").call(secret, "preset_list", Map.of()).status())
                .isEqualTo(403);
    }

    @Test
    @DisplayName("an address that keeps presenting tokens that do not work has to wait, and the log says so once")
    void throttlesGuessing() throws IOException {
        this.throttle.clear();
        final String secret = this.tokens.create(this.member(), "Patient", AgentTokenScope.READ, null).secret();
        final McpClient client = new McpClient(this.port);
        assertThat(client.call(null, "preset_list", Map.of()).status()).isEqualTo(401);
        for (int i = 1; i < SignInThrottle.FREE_AGENT_TOKEN_FAILURES; i++) {
            assertThat(client.call(secret + i, "preset_list", Map.of()).status()).isEqualTo(401);
            assertThat(client.call(secret, "preset_list", Map.of()).status()).isEqualTo(200);
        }
        assertThat(client.call(secret + "last", "preset_list", Map.of()).status()).isEqualTo(401);
        final long before = this.throttled();
        final McpClient.Answer waiting = client.call(secret, "preset_list", Map.of());
        assertThat(waiting.status()).as(waiting.body().toString()).isEqualTo(429);
        assertThat(waiting.body().toString()).doesNotContain(secret);
        assertThat(client.call(secret + "x", "preset_list", Map.of()).status()).isEqualTo(429);
        assertThat(this.throttled()).isEqualTo(before + 1);
        this.clock.advance(SignInThrottle.MAX_ADDRESS_WAIT.plusSeconds(1));
        assertThat(client.call(secret, "preset_list", Map.of()).status()).isEqualTo(200);
    }

    /**
     * Counts the throttling entries for agent tokens in the security log.
     *
     * @return the count
     */
    private long throttled() {
        return this.database.sql("SELECT count(*) FROM security_event WHERE kind = 'SIGN_IN_THROTTLED' "
                + "AND details::jsonb ->> 'method' = 'agent-token'").query(Long.class).single();
    }
}
