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
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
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
 * Tests the password reset link an administrator makes for an account, with and without a mail server: who may make
 * it, that it is shown once only when no mail goes out, that the old password holds until the link is used, and that
 * the link works once and expires.
 */
@ServerTest
class AccountResetLinkApiTest {

    /** A new password for the tests. */
    private static final String NEW_PASSWORD = "a-new-password-for-lea-2026";

    /** The port of the running server. */
    @LocalServerPort
    private int port;

    /** The accounts, to make members. */
    @Autowired
    private Accounts accounts;

    /** The clock, moved past the link's lifetime. */
    @Autowired
    private MutableClock clock;

    /** The mailer, switched off for the runs without mail. */
    @Autowired
    private RecordingConfirmationMailer mailer;

    /** The database, to read the security log. */
    @Autowired
    private JdbcClient jdbc;

    /** Signs the administrator in and empties the mailer. */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.mailer.reset();
    }

    /** Puts the mailer and the clock back. */
    @AfterEach
    void tearDown() {
        this.mailer.reset();
        this.clock.reset();
    }

    @Test
    @DisplayName("without mail the administrator gets the reset link once, the old password holds until it is used")
    void withoutMail() {
        this.mailer.available(false);
        final String lea = TestAccounts.member(this.accounts);

        final Instant before = this.clock.instant();
        final Answer made = this.make(ApiClient.administrator(this.port), lea);
        final Instant after = this.clock.instant();

        assertThat(made.status()).as(made.body()).isEqualTo(200);
        assertThat(made.tree().get("mailed").booleanValue()).isFalse();
        assertThat(made.tree().get("account").get("username").stringValue()).isEqualTo(lea);
        assertThat(Instant.parse(made.tree().get("expiresAt").stringValue()))
                .isBetween(before.plus(PasswordLinkPurpose.RESET.lifetime()),
                        after.plus(PasswordLinkPurpose.RESET.lifetime()));
        final URI link = URI.create(made.tree().get("link").stringValue());
        assertThat(link.getPath()).isEqualTo(PasswordLinkPurpose.RESET.page());
        assertThat(this.mailer.to(lea + "@example.org")).isEmpty();
        assertThat(new ApiClient(this.port).signIn(lea, ApiClient.PASSWORD).status())
                .as("the old password holds until the link is used").isEqualTo(200);

        assertThat(this.confirm(link.getFragment(), NEW_PASSWORD).status()).isEqualTo(204);

        assertThat(new ApiClient(this.port).signIn(lea, NEW_PASSWORD).status()).isEqualTo(200);
        assertThat(new ApiClient(this.port).signIn(lea, ApiClient.PASSWORD).status()).isEqualTo(401);
        final Answer again = this.confirm(link.getFragment(), "yet-another-password-2026");
        assertThat(again.status()).as("a link works once").isIn(404, 410);
        assertThat(new ApiClient(this.port).signIn(lea, NEW_PASSWORD).status()).isEqualTo(200);
        assertThat(this.jdbc.sql("SELECT count(*) FROM security_event e JOIN account a ON a.id = e.subject_id "
                        + "WHERE a.username = ? AND e.kind = 'PASSWORD_RESET_LINK_CREATED'")
                .param(lea).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("with mail the link goes to the account's address and is not shown to the administrator")
    void withMail() {
        final String lea = TestAccounts.member(this.accounts);

        final Answer made = this.make(ApiClient.administrator(this.port), lea);

        assertThat(made.status()).as(made.body()).isEqualTo(200);
        assertThat(made.tree().get("mailed").booleanValue()).isTrue();
        assertThat(made.tree().get("link").isNull()).as("a mailed link is not shown").isTrue();
        final ConfirmationMail mail = this.mailer.last(lea + "@example.org").orElseThrow();
        assertThat(mail.kind()).isEqualTo(ConfirmationMail.Kind.RESET_PASSWORD);
        assertThat(this.confirm(mail.link().getFragment(), NEW_PASSWORD).status()).isEqualTo(204);
        assertThat(new ApiClient(this.port).signIn(lea, NEW_PASSWORD).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a new reset link replaces the earlier one, and a link expires after its lifetime")
    void replacedAndExpired() {
        this.mailer.available(false);
        final String lea = TestAccounts.member(this.accounts);
        final ApiClient admin = ApiClient.administrator(this.port);
        final String first = URI.create(this.make(admin, lea).tree().get("link").stringValue()).getFragment();
        final String second = URI.create(this.make(admin, lea).tree().get("link").stringValue()).getFragment();

        assertThat(this.confirm(first, NEW_PASSWORD).status()).as("the earlier link is replaced").isIn(404, 410);
        this.clock.advance(PasswordLinkPurpose.RESET.lifetime().plus(Duration.ofMinutes(1)));
        assertThat(this.confirm(second, NEW_PASSWORD).status()).as("the link expired").isIn(404, 410);
        assertThat(new ApiClient(this.port).signIn(lea, ApiClient.PASSWORD).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("only an administrator who confirmed recently makes a reset link, and only for an active account")
    void whoMay() {
        this.mailer.available(false);
        final String lea = TestAccounts.member(this.accounts);
        final String max = TestAccounts.member(this.accounts);

        final Answer byMember = this.make(new ApiClient(this.port).signIn(max), lea);
        assertThat(byMember.status()).isEqualTo(403);
        assertThat(byMember.body()).doesNotContain("/reset");
        assertThat(this.make(ApiClient.administrator(this.port), "nobody-" + TestAccounts.freshName()).status())
                .isEqualTo(404);

        final ApiClient admin = ApiClient.administrator(this.port);
        final long version = admin.get("/api/v1/accounts/" + lea).tree().get("version").longValue();
        assertThat(admin.patch("/api/v1/accounts/" + lea, Map.of("state", "DISABLED", "version", version)).status())
                .isEqualTo(200);
        final Answer disabled = this.make(admin, lea);
        assertThat(disabled.status()).as(disabled.body()).isEqualTo(409);
        assertThat(disabled.body()).doesNotContain("/reset");

        final ApiClient stale = ApiClient.administrator(this.port);
        this.clock.advance(BrowserSession.RECENT.plus(Duration.ofMinutes(1)));
        final Answer unconfirmed = this.make(stale, max);
        assertThat(unconfirmed.status()).isEqualTo(403);
        assertThat(unconfirmed.problem()).isEqualTo("confirmation-required");
        assertThat(unconfirmed.body()).doesNotContain("/reset");
        assertThat(this.jdbc.sql("SELECT count(*) FROM password_link l JOIN account a ON a.id = l.account_id "
                + "WHERE a.username IN (?, ?)").param(lea).param(max).query(Integer.class).single()).isZero();
    }

    /**
     * Asks for a reset link of an account.
     *
     * @param browser  the asking browser
     * @param username the account
     * @return the answer
     */
    @NotNull
    private Answer make(@NotNull final ApiClient browser, @NotNull final String username) {
        return browser.post("/api/v1/accounts/" + username + "/password-reset-link", null);
    }

    /**
     * Sets a new password with a reset link's token, from a browser of its own.
     *
     * @param token    the token
     * @param password the new password
     * @return the answer
     */
    @NotNull
    private Answer confirm(@NotNull final String token, @NotNull final String password) {
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/setup");
        return browser.post("/api/v1/password-reset/confirmation", Map.of("token", token, "password", password));
    }
}
