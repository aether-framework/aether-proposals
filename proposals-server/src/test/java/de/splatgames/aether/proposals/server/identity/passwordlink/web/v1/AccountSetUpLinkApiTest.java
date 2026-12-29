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

package de.splatgames.aether.proposals.server.identity.passwordlink.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.passwordlink.PasswordLinkPurpose;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks accounts an administrator creates: the one-time set-up link, what the account may do before it has a way to
 * sign in, single use and expiry of the link, and who may create accounts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AccountSetUpLinkApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private RecordingConfirmationMailer mailer;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.mailer.reset();
    }

    @AfterEach
    void tearDown() {
        this.mailer.reset();
        this.clock.reset();
    }

    @Test
    @DisplayName("a created account gets a set-up link by mail, signs in with it once and must then set a password")
    void createAndSetUp() {
        final String name = TestAccounts.freshName();
        final Answer created = this.create(name, name + "@example.org");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.tree().get("mailed").booleanValue()).isTrue();
        assertThat(created.tree().get("link").isNull()).as("a mailed link is not shown").isTrue();
        final ConfirmationMail mail = this.mailer.last(name + "@example.org").orElseThrow();
        assertThat(mail.kind()).isEqualTo(ConfirmationMail.Kind.SET_UP_ACCOUNT);
        final String token = mail.link().getFragment();

        final ApiClient browser = new ApiClient(this.port);
        final Answer signedIn = this.redeem(browser, token);
        assertThat(signedIn.status()).as(signedIn.body()).isEqualTo(200);
        assertThat(signedIn.tree().get("required").toString()).isEqualTo("[\"sign-in-method\"]");
        final Answer held = browser.get("/api/v1/account/security-events");
        assertThat(held.status()).isEqualTo(403);
        assertThat(held.problem()).isEqualTo("sign-in-method-required");

        assertThat(browser.put("/api/v1/account/password", Map.of("newPassword", ApiClient.PASSWORD)).status())
                .isEqualTo(204);
        assertThat(browser.get("/api/v1/account").tree().get("required").isEmpty()).isTrue();
        assertThat(browser.get("/api/v1/account/security-events").status()).isEqualTo(200);
        assertThat(new ApiClient(this.port).signIn(name, ApiClient.PASSWORD).status()).isEqualTo(200);

        final Answer again = this.redeem(new ApiClient(this.port), token);
        assertThat(again.status()).isEqualTo(410);
        assertThat(again.problem()).isEqualTo("link-used");
    }

    @Test
    @DisplayName("a set-up link refuses to sign in once the account has a password, even if never used")
    void refusedAfterAccountHasMethod() {
        final String name = TestAccounts.freshName();
        assertThat(this.create(name, name + "@example.org").status()).isEqualTo(201);
        final String token = this.mailer.token(name + "@example.org");
        final ApiClient first = new ApiClient(this.port);
        this.redeem(first, token);
        assertThat(first.put("/api/v1/account/password", Map.of("newPassword", ApiClient.PASSWORD)).status())
                .isEqualTo(204);
        this.jdbc.sql("UPDATE password_link SET used_at = NULL WHERE account_id = (SELECT id FROM account WHERE "
                + "username = ?)").param(name).update();

        final Answer refused = this.redeem(new ApiClient(this.port), token);

        assertThat(refused.status()).isEqualTo(410);
        assertThat(refused.problem()).isEqualTo("link-used");
    }

    @Test
    @DisplayName("a set-up link expires after a week, and a renewed one replaces the old one")
    void expiryAndRenewal() {
        final String name = TestAccounts.freshName();
        assertThat(this.create(name, name + "@example.org").status()).isEqualTo(201);
        final String old = this.mailer.token(name + "@example.org");
        this.clock.advance(PasswordLinkPurpose.SET_UP.lifetime().plus(Duration.ofMinutes(1)));
        final Answer late = this.redeem(new ApiClient(this.port), old);
        assertThat(late.status()).isEqualTo(410);
        assertThat(late.problem()).isEqualTo("link-expired");

        final Answer renewed = ApiClient.administrator(this.port).post("/api/v1/accounts/" + name + "/set-up-link",
                null);
        assertThat(renewed.status()).as(renewed.body()).isEqualTo(200);
        final String fresh = this.mailer.token(name + "@example.org");

        assertThat(fresh).isNotEqualTo(old);
        assertThat(this.redeem(new ApiClient(this.port), old).status()).isIn(404, 410);
        assertThat(this.redeem(new ApiClient(this.port), fresh).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("without a mail server the administrator gets the link to pass on")
    void withoutMail() {
        this.mailer.available(false);
        final String name = TestAccounts.freshName();

        final Answer created = this.create(name, name + "@example.org");

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.tree().get("mailed").booleanValue()).isFalse();
        assertThat(this.mailer.to(name + "@example.org")).isEmpty();
        final String token = URI.create(created.tree().get("link").stringValue()).getFragment();
        assertThat(this.redeem(new ApiClient(this.port), token).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("only administrators create accounts or renew links, and a link is no renewal for a used account")
    void whoMay() {
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port).signIn(member);
        final String name = TestAccounts.freshName();

        assertThat(browser.post("/api/v1/accounts", Map.of("username", name, "displayName", name, "email",
                name + "@example.org", "role", "MEMBER")).status()).isEqualTo(403);
        assertThat(this.jdbc.sql("SELECT count(*) FROM account WHERE username = ?").param(name).query(Integer.class)
                .single()).isZero();
        assertThat(ApiClient.administrator(this.port).post("/api/v1/accounts/" + member + "/set-up-link", null)
                .status()).as("the member has a password").isEqualTo(409);
    }

    /**
     * Creates an account as the administrator.
     *
     * @param name  the username and display name
     * @param email the address
     * @return the answer
     */
    @NotNull
    private Answer create(@NotNull final String name, @NotNull final String email) {
        return ApiClient.administrator(this.port).post("/api/v1/accounts", Map.of("username", name, "displayName",
                name, "email", email, "role", "MEMBER"));
    }

    /**
     * Signs a browser in with a set-up link.
     *
     * @param browser the browser
     * @param token   the token
     * @return the answer
     */
    @NotNull
    private Answer redeem(@NotNull final ApiClient browser, @NotNull final String token) {
        browser.get("/api/v1/setup");
        return browser.post("/api/v1/sign-in/set-up-link", Map.of("token", token));
    }
}
