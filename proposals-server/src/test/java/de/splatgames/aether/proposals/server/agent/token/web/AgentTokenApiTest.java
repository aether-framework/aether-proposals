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

package de.splatgames.aether.proposals.server.agent.token.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the token API a signed-in person manages agent tokens with.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentTokenApiTest {

    /**
     * The token API.
     */
    private static final String TOKENS = "/api/v1/agent-tokens";

    /**
     * The bodies the browser's token form sends, written by the web tests' form and read here.
     */
    private static final Path CONTRACT = Path.of("..", "proposals-web", "src", "api", "contract",
            "agent-token-create.json");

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
     * The clock the server reads.
     */
    @Autowired
    private MutableClock clock;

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
    }

    @Test
    @DisplayName("a session whose last sign-in is no longer recent must confirm before it creates a token")
    void staleSessionMustConfirm() {
        final ApiClient browser = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        this.clock.advance(BrowserSession.RECENT.plus(Duration.ofMinutes(1)));
        final Answer refused = browser.post(TOKENS, Map.of("name", "Late", "scope", "write"));
        assertThat(refused.status()).as(refused.body()).isEqualTo(403);
        assertThat(refused.problem()).isEqualTo("confirmation-required");
        assertThat(browser.get(TOKENS).tree().size()).isZero();

        assertThat(browser.post("/api/v1/session/confirmation", Map.of("password", ApiClient.PASSWORD)).status())
                .isEqualTo(200);
        assertThat(browser.post(TOKENS, Map.of("name", "Late", "scope", "write")).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("a person creates a token, sees the secret once, lists it without the secret and revokes it")
    void manage() {
        final ApiClient browser = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        final Answer created = browser.post(TOKENS, Map.of("name", "Claude Code", "scope", "read"));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String secret = created.tree().path("secret").asString();
        final String id = created.tree().path("token").path("id").asString();
        assertThat(secret).startsWith("apt_");
        assertThat(created.tree().path("token").path("scope").asString()).isEqualTo("read");
        assertThat(created.tree().path("token").path("live").asBoolean()).isTrue();

        final Answer listed = browser.get(TOKENS);
        assertThat(listed.status()).isEqualTo(200);
        assertThat(listed.body()).contains(id).contains("Claude Code").doesNotContain(secret);

        assertThat(browser.post(TOKENS, Map.of("name", "claude code", "scope", "write")).problem())
                .isEqualTo("agent-token-name-taken");
        assertThat(browser.post(TOKENS, Map.of("name", "No scope")).problem()).isEqualTo("missing-value");

        final Answer revoked = browser.delete(TOKENS + "/" + id);
        assertThat(revoked.status()).as(revoked.body()).isEqualTo(200);
        final JsonNode after = browser.get(TOKENS).tree();
        assertThat(after.get(0).path("live").asBoolean()).isFalse();
        assertThat(after.get(0).path("revokedAt").isNull()).isFalse();
    }

    @Test
    @DisplayName("nobody signed in, and another person, cannot list, create or revoke a person's tokens")
    void refusesOthers() {
        final ApiClient owner = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        final String id = owner.post(TOKENS, Map.of("name", "Mine", "scope", "write")).tree().path("token")
                .path("id").asString();
        final ApiClient anonymous = new ApiClient(this.port);
        anonymous.get("/api/v1/setup");
        assertThat(anonymous.get(TOKENS).status()).isEqualTo(401);
        assertThat(anonymous.post(TOKENS, Map.of("name", "x", "scope", "read")).status()).isEqualTo(401);
        final ApiClient other = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        assertThat(other.get(TOKENS).body()).doesNotContain(id);
        assertThat(other.delete(TOKENS + "/" + id).status()).isEqualTo(404);
        assertThat(owner.get(TOKENS).tree().get(0).path("live").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("accepts exactly the bodies the browser's token form sends, recorded in the shared contract file")
    void acceptsTheBrowsersBodies() throws IOException {
        final JsonNode contract = JsonMapper.builder().build().readTree(Files.readString(CONTRACT));
        this.clock.advance(Duration.between(this.clock.instant(), Instant.parse(contract.path("now").asString())));
        final ApiClient browser = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        assertThat(contract.path("requests").size()).isPositive();
        for (final JsonNode request : contract.path("requests")) {
            final Answer created = browser.post(TOKENS, request.path("body").toString());
            assertThat(created.status()).as(created.body()).isEqualTo(201);
            assertThat(created.tree().path("token").path("scope").asString())
                    .isEqualTo(request.path("body").path("scope").asString());
            assertThat(Instant.parse(created.tree().path("token").path("expiresAt").asString()))
                    .isEqualTo(Instant.parse(request.path("body").path("expiresAt").asString()));
        }
    }

    @Test
    @DisplayName("a scope in the wrong form is refused with the field and the words it takes, and makes no token")
    void namesTheWrongScope() {
        final ApiClient browser = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        final Answer refused = browser.post(TOKENS, Map.of("name", "Claude on my laptop", "scope", "WRITE"));
        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(refused.tree().path("field").asString()).isEqualTo("scope");
        assertThat(refused.tree().path("allowed").toString()).isEqualTo("[\"read\",\"write\"]");
        assertThat(refused.tree().path("detail").asString()).contains("scope").contains("WRITE")
                .doesNotContain("Exception").doesNotContain("tools.jackson");
        assertThat(browser.get(TOKENS).tree().size()).isZero();

        final Answer number = browser.post(TOKENS, "{\"name\":\"x\",\"scope\":\"read\",\"expiresAt\":{}}");
        assertThat(number.status()).as(number.body()).isEqualTo(400);
        assertThat(number.tree().path("field").asString()).isEqualTo("expiresAt");
        assertThat(browser.post(TOKENS, "{\"name\":").tree().path("field").isMissingNode()).isTrue();
    }

    @Test
    @DisplayName("a refused name or lifetime names its field, so the form can mark it")
    void namesTheRefusedField() {
        final ApiClient browser = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        final Answer longName = browser.post(TOKENS, Map.of("name", "x".repeat(61), "scope", "read"));
        assertThat(longName.status()).as(longName.body()).isEqualTo(422);
        assertThat(longName.tree().path("field").asString()).isEqualTo("name");

        final Answer never = browser.post(TOKENS, Map.of("name", "Forever", "scope", "read", "neverExpires", true));
        assertThat(never.status()).as(never.body()).isEqualTo(422);
        assertThat(never.tree().path("field").asString()).isEqualTo("neverExpires");
        assertThat(never.tree().path("maxLifetimeDays").asInt()).isEqualTo(365);

        final Answer far = browser.post(TOKENS, Map.of("name", "Far", "scope", "read", "expiresAt",
                this.clock.instant().plus(Duration.ofDays(400)).toString()));
        assertThat(far.tree().path("field").asString()).isEqualTo("expiresAt");

        browser.post(TOKENS, Map.of("name", "Twice", "scope", "read"));
        assertThat(browser.post(TOKENS, Map.of("name", "Twice", "scope", "read")).tree().path("field").asString())
                .isEqualTo("name");
        assertThat(browser.get(TOKENS).tree().size()).isOne();
    }
}
