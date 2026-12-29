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

/**
 * Checks that an administrator's changes to accounts and invitations, and a first password, need a recent sign-in: a
 * session left open is not enough.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class RecentSignInApiTest {

    /**
     * Longer than a sign-in counts as recent.
     */
    @NotNull
    private static final Duration STALE = BrowserSession.RECENT.plus(Duration.ofMinutes(1));

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private RecordingConfirmationMailer mailer;

    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.mailer.reset();
    }

    @AfterEach
    void tearDown() {
        this.clock.reset();
        this.mailer.reset();
    }

    @Test
    @DisplayName("a stale administrator session can neither change a role or state, create an account, renew a set-up "
            + "link nor invite; a confirmation lets it")
    void staleAdministratorIsAsked() {
        final String member = TestAccounts.member(this.accounts);
        final ApiClient admin = ApiClient.administrator(this.port);
        final String waiting = TestAccounts.freshName();
        assertThat(admin.post("/api/v1/accounts", Map.of("username", waiting, "displayName", waiting, "email",
                waiting + "@example.org", "role", "MEMBER")).status()).isEqualTo(201);
        final long version = admin.get("/api/v1/accounts/" + member).tree().get("version").longValue();
        this.clock.advance(STALE);

        final String created = TestAccounts.freshName();
        assertConfirmationRequired(admin.patch("/api/v1/accounts/" + member, Map.of("role", "ADMINISTRATOR",
                "version", version)));
        assertConfirmationRequired(admin.post("/api/v1/accounts", Map.of("username", created, "displayName",
                created, "email", created + "@example.org", "role", "MEMBER")));
        assertConfirmationRequired(admin.post("/api/v1/accounts/" + waiting + "/set-up-link", null));
        assertConfirmationRequired(admin.post("/api/v1/invitations", Map.of("email", created + "@example.net")));
        assertThat(admin.get("/api/v1/accounts/" + member).tree().get("role").stringValue()).isEqualTo("MEMBER");
        assertThat(admin.get("/api/v1/accounts/" + created).status()).isEqualTo(404);

        assertThat(admin.post("/api/v1/session/confirmation", Map.of("password", ApiClient.PASSWORD)).status())
                .isEqualTo(200);
        assertThat(admin.post("/api/v1/accounts", Map.of("username", created, "displayName", created, "email",
                created + "@example.org", "role", "MEMBER")).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("an account without a password sets its first one only from a recent sign-in")
    void firstPasswordNeedsRecentSignIn() {
        final String name = TestAccounts.freshName();
        assertThat(ApiClient.administrator(this.port).post("/api/v1/accounts", Map.of("username", name,
                "displayName", name, "email", name + "@example.org", "role", "MEMBER")).status()).isEqualTo(201);
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/setup");
        assertThat(browser.post("/api/v1/sign-in/set-up-link", Map.of("token",
                this.mailer.token(name + "@example.org"))).status()).isEqualTo(200);
        this.clock.advance(STALE);

        assertConfirmationRequired(browser.put("/api/v1/account/password", Map.of("newPassword",
                ApiClient.PASSWORD)));
        assertThat(new ApiClient(this.port).signIn(name, ApiClient.PASSWORD).status()).isEqualTo(401);
    }

    /**
     * Asserts that an answer asks for a recent sign-in.
     *
     * @param answer the answer
     */
    private static void assertConfirmationRequired(@NotNull final Answer answer) {
        assertThat(answer.status()).as(answer.body()).isEqualTo(403);
        assertThat(answer.problem()).isEqualTo("confirmation-required");
    }
}
