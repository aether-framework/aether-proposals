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
import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.SecondFactorPolicy;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.notification.feed.FeedKeys;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import de.splatgames.aether.proposals.server.testing.TestTotp;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Tests that the steps a person takes after a takeover also end every agent token of the account: a password reset,
 * a password change, signing out everywhere else and an administrator disabling the account.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentTokenTakeoverTest {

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
     * Creates the feed keys, which end together with the tokens.
     */
    @Autowired
    private FeedKeys feedKeys;

    /**
     * Catches the reset links.
     */
    @Autowired
    private RecordingConfirmationMailer mailer;

    /**
     * Reads the security log.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Counts tokens that do not work; cleared after each test so that refusals do not add up across tests.
     */
    @Autowired
    private SignInThrottle throttle;

    /**
     * The server's clock, which the second-factor codes follow.
     */
    @Autowired
    private MutableClock clock;

    /**
     * The feed key {@link #twoTokens} made last.
     */
    @Nullable
    private String feedKey;

    /**
     * Runs the instance setup first, as it is refused once any account exists.
     */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.mailer.reset();
    }

    /**
     * Forgets the caught mails, the throttle's counts and the second-factor rule, and puts the clock back.
     */
    @AfterEach
    void tearDown() {
        this.mailer.reset();
        this.throttle.clear();
        // The shared administrator of the other tests has no second factor; the rule must not outlive a test.
        this.database.sql("DELETE FROM instance_setting WHERE name = ?").param(SecondFactorPolicy.SETTING).update();
        this.clock.reset();
    }

    /**
     * Gives an account two working tokens, a read and a write token, and a feed key.
     *
     * @param username the account
     * @return the two secrets, both proven to work
     * @throws IOException if a request fails
     */
    @NotNull
    private List<String> twoTokens(@NotNull final String username) throws IOException {
        final Account owner = this.rows.findByUsername(username).orElseThrow();
        this.feedKey = this.feedKeys.regenerate(PersonId.of(owner.id()), this.clock.instant());
        assertThat(this.feedKeys.owner(this.feedKey)).contains(PersonId.of(owner.id()));
        final List<String> secrets = List.of(
                this.tokens.create(owner, "Reader", AgentTokenScope.READ, null).secret(),
                this.tokens.create(owner, "Writer", AgentTokenScope.WRITE, null).secret());
        for (final String secret : secrets) {
            assertThat(new McpClient(this.port).call(secret, "preset_list", Map.of()).status()).isEqualTo(200);
        }
        return secrets;
    }

    /**
     * Asserts that every token and the feed key are refused and that each revocation is in the security log with its
     * reason.
     *
     * @param username the account
     * @param secrets  the tokens
     * @param reason   the reason the log names
     * @throws IOException if a request fails
     */
    private void assertDead(@NotNull final String username, @NotNull final List<String> secrets,
                            @NotNull final String reason) throws IOException {
        for (final String secret : secrets) {
            assertThat(new McpClient(this.port).call(secret, "preset_list", Map.of()).status()).isEqualTo(401);
        }
        final Account owner = this.rows.findByUsername(username).orElseThrow();
        assertThat(this.tokens.list(owner)).allSatisfy(token -> assertThat(token.revokedAt()).isNotNull());
        final List<String> reasons = this.database.sql("SELECT details::jsonb ->> 'reason' FROM security_event "
                        + "WHERE kind = 'AGENT_TOKEN_REVOKED' AND subject_id = ?")
                .param(owner.id()).query(String.class).list();
        assertThat(reasons).hasSize(secrets.size()).containsOnly(reason);
        assertThat(this.feedKeys.owner(this.feedKey)).isEmpty();
        assertThat(this.feedKeys.createdAt(PersonId.of(owner.id()))).isEmpty();
        assertThat(this.database.sql("SELECT details::jsonb ->> 'reason' FROM security_event "
                        + "WHERE kind = 'FEED_KEY_REVOKED' AND subject_id = ?")
                .param(owner.id()).query(String.class).list()).containsExactly(reason);
    }

    @Test
    @DisplayName("a password reset revokes every token of the account")
    void passwordReset() throws IOException {
        final String member = TestAccounts.member(this.accounts);
        final List<String> secrets = this.twoTokens(member);
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/setup");
        assertThat(browser.post("/api/v1/password-reset", Map.of("email", member + "@example.org")).status())
                .isLessThan(300);
        this.mailer.await(member + "@example.org", 1, Duration.ofSeconds(5));
        final String token = this.mailer.token(member + "@example.org");
        assertThat(browser.post("/api/v1/password-reset/confirmation", Map.of("token", token, "password",
                "a brand new password")).status()).isLessThan(300);
        this.assertDead(member, secrets, "password-reset");
    }

    @Test
    @DisplayName("a password change revokes every token of the account")
    void passwordChange() throws IOException {
        final String member = TestAccounts.member(this.accounts);
        final List<String> secrets = this.twoTokens(member);
        final ApiClient browser = new ApiClient(this.port).signIn(member);
        assertThat(browser.put("/api/v1/account/password", Map.of("currentPassword", ApiClient.PASSWORD,
                "newPassword", "a brand new password")).status()).isLessThan(300);
        this.assertDead(member, secrets, "password-changed");
    }

    @Test
    @DisplayName("signing out everywhere else revokes every token of the account")
    void endOtherSessions() throws IOException {
        final String member = TestAccounts.member(this.accounts);
        final List<String> secrets = this.twoTokens(member);
        final ApiClient browser = new ApiClient(this.port).signIn(member);
        assertThat(browser.delete("/api/v1/session/others").status()).isEqualTo(200);
        this.assertDead(member, secrets, "sessions-ended");
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(200);
    }

    @Test
    @DisplayName("disabling an account revokes its tokens, and enabling it again leaves them dead")
    void disableThenEnable() throws IOException {
        final String member = TestAccounts.member(this.accounts);
        final List<String> secrets = this.twoTokens(member);
        final ApiClient admin = ApiClient.administrator(this.port);
        final long version = admin.get("/api/v1/accounts/" + member).tree().get("version").longValue();
        assertThat(admin.patch("/api/v1/accounts/" + member, Map.of("state", "DISABLED", "version", version))
                .status()).isEqualTo(200);
        this.assertDead(member, secrets, "account-disabled");
        final long disabled = admin.get("/api/v1/accounts/" + member).tree().get("version").longValue();
        assertThat(admin.patch("/api/v1/accounts/" + member, Map.of("state", "ACTIVE", "version", disabled))
                .status()).isEqualTo(200);
        this.assertDead(member, secrets, "account-disabled");
    }

    @Test
    @DisplayName("once a second-factor rule covers the person, their tokens are refused until they set one up")
    void secondFactorRuleHoldsTokens() throws IOException {
        final String member = TestAccounts.member(this.accounts);
        final List<String> secrets = this.twoTokens(member);
        final ApiClient administrator = new ApiClient(this.port).signIn(TestAccounts.make(this.accounts,
                InstanceRole.ADMINISTRATOR));
        TestTotp.enable(administrator, this.clock);
        assertThat(administrator.patch("/api/v1/instance-settings", Map.of("secondFactorRequired",
                SecondFactorPolicy.EVERYONE.name())).status()).isEqualTo(200);
        for (final String secret : secrets) {
            final McpClient.Answer held = new McpClient(this.port).call(secret, "preset_list", Map.of());
            assertThat(held.status()).as(held.body().toString()).isEqualTo(403);
            assertThat(held.body().path("type").asString()).endsWith("second-factor-required");
        }
        TestTotp.enable(new ApiClient(this.port).signIn(member), this.clock);
        for (final String secret : secrets) {
            assertThat(new McpClient(this.port).call(secret, "preset_list", Map.of()).status()).isEqualTo(200);
        }
    }
}
