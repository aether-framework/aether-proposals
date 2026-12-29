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

package de.splatgames.aether.proposals.server.identity.account.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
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
 * Tests how an administrator changes another account's e-mail address, which on a server without mail is the only
 * way to fix one: the version check, the refusals that name the field, the address's owner, the links that stop, and
 * that nobody else may do it.
 */
@ServerTest
class AccountEmailAdminApiTest {

    /** The port of the running server. */
    @LocalServerPort
    private int port;

    /** The accounts, to make members. */
    @Autowired
    private Accounts accounts;

    /** The clock, moved past the recent sign-in. */
    @Autowired
    private MutableClock clock;

    /** The mailer, switched off as on a server without mail. */
    @Autowired
    private RecordingConfirmationMailer mailer;

    /** The database, to read links and the security log. */
    @Autowired
    private JdbcClient jdbc;

    /** Signs the administrator in, without mail. */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.mailer.reset();
        this.mailer.available(false);
    }

    /** Puts the mailer and the clock back. */
    @AfterEach
    void tearDown() {
        this.mailer.reset();
        this.clock.reset();
    }

    @Test
    @DisplayName("an administrator fixes a typo in an address; the person signs in with the new one, not the old")
    void fixesTheAddress() {
        final String max = TestAccounts.member(this.accounts);
        final ApiClient admin = ApiClient.administrator(this.port);
        final long version = this.version(admin, max);

        final Answer changed = admin.put("/api/v1/accounts/" + max + "/email",
                Map.of("email", "Max.Becker@Example.test", "version", version));

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.tree().get("email").stringValue()).isEqualTo("max.becker@example.test");
        assertThat(changed.tree().get("version").longValue()).isGreaterThan(version);
        assertThat(new ApiClient(this.port).signIn("max.becker@example.test", ApiClient.PASSWORD).status())
                .isEqualTo(200);
        assertThat(new ApiClient(this.port).signIn(max + "@example.org", ApiClient.PASSWORD).status())
                .isEqualTo(401);
        assertThat(this.jdbc.sql("SELECT count(*) FROM security_event e JOIN account a ON a.id = e.subject_id "
                        + "WHERE a.username = ? AND e.kind = 'EMAIL_CHANGED' AND e.actor_id IS NOT NULL "
                        + "AND e.actor_id <> e.subject_id")
                .param(max).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("a stale version, a taken address and a broken address are refused at the field, and nothing changes")
    void refusals() {
        final String max = TestAccounts.member(this.accounts);
        final String lea = TestAccounts.member(this.accounts);
        final ApiClient admin = ApiClient.administrator(this.port);
        final long version = this.version(admin, max);

        final Answer stale = admin.put("/api/v1/accounts/" + max + "/email",
                Map.of("email", "fresh-" + max + "@example.test", "version", version - 1));
        assertThat(stale.status()).as(stale.body()).isEqualTo(409);
        assertThat(stale.problem()).isEqualTo("version-conflict");

        final Answer taken = admin.put("/api/v1/accounts/" + max + "/email",
                Map.of("email", lea + "@example.org", "version", version));
        assertThat(taken.status()).as(taken.body()).isEqualTo(409);
        assertThat(taken.problem()).isEqualTo("email-taken");
        assertThat(taken.tree().get("field").stringValue()).isEqualTo("email");

        final Answer broken = admin.put("/api/v1/accounts/" + max + "/email",
                Map.of("email", "not an address", "version", version));
        assertThat(broken.status()).as(broken.body()).isEqualTo(422);
        assertThat(broken.tree().get("field").stringValue()).isEqualTo("email");

        assertThat(admin.get("/api/v1/accounts/" + max).tree().get("email").stringValue())
                .isEqualTo(max + "@example.org");
        assertThat(this.version(admin, max)).isEqualTo(version);
    }

    @Test
    @DisplayName("links that went to the old address stop working when an administrator changes it")
    void oldLinksStop() {
        final String max = TestAccounts.member(this.accounts);
        final ApiClient admin = ApiClient.administrator(this.port);
        final String link = admin.post("/api/v1/accounts/" + max + "/password-reset-link", null).tree().get("link")
                .stringValue();

        assertThat(admin.put("/api/v1/accounts/" + max + "/email", Map.of("email", "new-" + max + "@example.test",
                "version", this.version(admin, max))).status()).isEqualTo(200);

        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/setup");
        assertThat(browser.post("/api/v1/password-reset/confirmation", Map.of("token",
                link.substring(link.indexOf('#') + 1), "password", "a-new-password-for-max-2026")).status())
                .isIn(404, 410);
        assertThat(new ApiClient(this.port).signIn(max, ApiClient.PASSWORD).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("only an administrator who confirmed recently changes another account's address")
    void whoMay() {
        final String max = TestAccounts.member(this.accounts);
        final String lea = TestAccounts.member(this.accounts);
        final long version = this.version(ApiClient.administrator(this.port), max);

        final Answer byMember = new ApiClient(this.port).signIn(lea).put("/api/v1/accounts/" + max + "/email",
                Map.of("email", "taken-over@example.test", "version", version));
        assertThat(byMember.status()).isEqualTo(403);

        final ApiClient stale = ApiClient.administrator(this.port);
        this.clock.advance(BrowserSession.RECENT.plus(Duration.ofMinutes(1)));
        final Answer unconfirmed = stale.put("/api/v1/accounts/" + max + "/email",
                Map.of("email", "taken-over@example.test", "version", version));
        assertThat(unconfirmed.status()).isEqualTo(403);
        assertThat(unconfirmed.problem()).isEqualTo("confirmation-required");
        assertThat(this.jdbc.sql("SELECT email FROM account WHERE username = ?").param(max).query(String.class)
                .single()).isEqualTo(max + "@example.org");
        assertThat(this.jdbc.sql("SELECT count(*) FROM account WHERE email = ?").param("taken-over@example.test")
                .query(Integer.class).single()).isZero();
    }

    /**
     * Reads an account's version.
     *
     * @param admin    the administrator's browser
     * @param username the account
     * @return the version
     */
    private long version(@NotNull final ApiClient admin, @NotNull final String username) {
        return admin.get("/api/v1/accounts/" + username).tree().get("version").longValue();
    }
}
