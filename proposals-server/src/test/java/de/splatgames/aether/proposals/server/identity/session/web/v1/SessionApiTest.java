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

package de.splatgames.aether.proposals.server.identity.session.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Checks signing in and out with a password: the session, the refusals, the throttle, CSRF and the security log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SessionApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void resetClock() {
        this.clock.reset();
    }

    @Test
    @DisplayName("a password sign-in opens a session under a new session id, and signing out ends it")
    void signInAndOut() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/session");
        final String before = browser.cookie("SESSION");

        assertThat(browser.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(200);
        assertThat(browser.cookie("SESSION")).isNotNull().isNotEqualTo(before);
        assertThat(browser.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(member);
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(200);

        assertThat(browser.delete("/api/v1/session").status()).isEqualTo(204);
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(401);
        assertThat(this.kinds(member)).contains("SIGN_IN_SUCCEEDED", "SIGNED_OUT");
    }

    @Test
    @DisplayName("the e-mail address works as the login too, in any case")
    void signInWithEmail() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);

        assertThat(new ApiClient(this.port).signIn(member.toUpperCase(Locale.ROOT) + "@EXAMPLE.ORG", ApiClient.PASSWORD)
                .status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a wrong password and an unknown login get the same 401, and the failure is logged")
    void wrongPasswordLooksLikeUnknownLogin() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);

        final Answer wrong = new ApiClient(this.port).signIn(member, "not the password at all");
        final Answer unknown = new ApiClient(this.port).signIn(TestAccounts.freshName(), "not the password at all");

        assertThat(wrong.status()).isEqualTo(401);
        assertThat(unknown.status()).isEqualTo(401);
        assertThat(wrong.tree().get("detail")).isEqualTo(unknown.tree().get("detail"));
        assertThat(this.jdbc.sql("SELECT count(*) FROM security_event WHERE kind = 'SIGN_IN_FAILED' AND "
                + "subject_username = ?").param(member).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("after five wrong passwords even the right one waits, and works again once the wait is over")
    void throttles() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        for (int attempt = 0; attempt < SignInThrottle.FREE_PAIR_FAILURES; attempt++) {
            assertThat(new ApiClient(this.port).signIn(member, "wrong password " + attempt).status()).isEqualTo(401);
        }

        final Answer held = new ApiClient(this.port).signIn(member, ApiClient.PASSWORD);
        assertThat(held.status()).as(held.body()).isEqualTo(429);
        assertThat(this.kinds(member)).contains("SIGN_IN_THROTTLED").doesNotContain("SIGN_IN_SUCCEEDED");

        this.clock.advance(SignInThrottle.ACCOUNT_SLOWDOWN.plus(Duration.ofSeconds(1)));
        assertThat(new ApiClient(this.port).signIn(member, ApiClient.PASSWORD).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("without trusted proxies a forwarded address is ignored: guesses still count for the real address")
    void forwardedAddressIgnoredByDefault() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        for (int attempt = 0; attempt < SignInThrottle.FREE_PAIR_FAILURES + 2; attempt++) {
            // Past every wait of the attempt before.
            this.clock.advance(Duration.ofSeconds(10));
            final Answer wrong = new ApiClient(this.port).header("X-Forwarded-For", "203.0.113." + attempt)
                    .signIn(member, "wrong password " + attempt);
            assertThat(wrong.status()).as(wrong.body()).isEqualTo(401);
        }
        // Seven failures from one address and account wait four seconds, the account's own slowdown two.
        this.clock.advance(Duration.ofSeconds(3));

        final Answer held = new ApiClient(this.port).header("X-Forwarded-For", "198.51.100.1")
                .signIn(member, ApiClient.PASSWORD);

        assertThat(held.status()).as(held.body()).isEqualTo(429);
    }

    @Test
    @DisplayName("signing in gives the browser a new CSRF token")
    void signInRotatesCsrf() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        final String before = browser.cookie("XSRF-TOKEN");
        assertThat(before).isNotNull();

        assertThat(browser.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(200);

        assertThat(browser.cookie("XSRF-TOKEN")).isNotNull().isNotEqualTo(before);
    }

    @Test
    @DisplayName("a request without the CSRF header is refused and signs nobody in")
    void needsCsrf() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/session");

        final Answer forged = browser.withoutCsrf().post("/api/v1/session", Map.of("login", member, "password",
                ApiClient.PASSWORD));

        assertThat(forged.status()).isEqualTo(403);
        assertThat(forged.contentType()).isEqualTo("application/problem+json");
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(401);
    }

    @Test
    @DisplayName("an API address that exists answers 401 to a caller who is not signed in")
    void apiNeedsSignIn() {
        final Answer answer = new ApiClient(this.port).get("/api/v1/accounts");

        assertThat(answer.status()).isEqualTo(401);
        assertThat(answer.contentType()).isEqualTo("application/problem+json");
    }

    @Test
    @DisplayName("a member is no administrator: the account list and the settings answer 403")
    void memberIsNoAdministrator() {
        ApiClient.administrator(this.port);
        final ApiClient member = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));

        assertThat(member.get("/api/v1/accounts").status()).isEqualTo(403);
        assertThat(member.get("/api/v1/instance-settings").status()).isEqualTo(403);
        assertThat(member.get("/api/v1/security-events").status()).isEqualTo(403);
        assertThat(member.get("/api/v1/account/security-events").status()).isEqualTo(200);
    }

    @Test
    @DisplayName("changing the password needs the current one, ends the other sessions and keeps this one")
    void passwordChange() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient here = new ApiClient(this.port).signIn(member);
        final ApiClient elsewhere = new ApiClient(this.port).signIn(member);

        final Answer wrong = here.put("/api/v1/account/password", Map.of("currentPassword", "not the password",
                "newPassword", "a new long password"));
        assertThat(wrong.status()).isEqualTo(403);
        assertThat(wrong.problem()).isEqualTo("wrong-password");
        assertThat(elsewhere.get("/api/v1/account").status()).isEqualTo(200);

        assertThat(here.put("/api/v1/account/password", Map.of("currentPassword", ApiClient.PASSWORD,
                "newPassword", "a new long password")).status()).isEqualTo(204);

        assertThat(here.get("/api/v1/account").status()).isEqualTo(200);
        assertThat(elsewhere.get("/api/v1/account").status()).isEqualTo(401);
        assertThat(new ApiClient(this.port).signIn(member, ApiClient.PASSWORD).status()).isEqualTo(401);
        assertThat(new ApiClient(this.port).signIn(member, "a new long password").status()).isEqualTo(200);
    }

    @Test
    @DisplayName("ending the other sessions keeps this one")
    void endOthers() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient here = new ApiClient(this.port).signIn(member);
        final ApiClient elsewhere = new ApiClient(this.port).signIn(member);

        final Answer ended = here.delete("/api/v1/session/others");

        assertThat(ended.status()).isEqualTo(200);
        assertThat(ended.tree().get("ended").intValue()).isEqualTo(1);
        assertThat(here.get("/api/v1/account").status()).isEqualTo(200);
        assertThat(elsewhere.get("/api/v1/account").status()).isEqualTo(401);
    }

    @Test
    @DisplayName("the session list shows every browser of the account, marks this one and names no session id")
    void list() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient here = new ApiClient(this.port).signIn(member);
        final ApiClient elsewhere = new ApiClient(this.port).signIn(member);
        new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));

        final Answer listed = here.get("/api/v1/session/list");

        assertThat(listed.status()).isEqualTo(200);
        final List<Boolean> current = new ArrayList<>();
        for (final JsonNode session : listed.tree().get("sessions")) {
            current.add(session.get("current").booleanValue());
            assertThat(session.properties().stream().map(Map.Entry::getKey))
                    .containsExactlyInAnyOrder("id", "current", "createdAt", "lastActiveAt", "expiresAt", "userAgent");
            assertThat(Instant.parse(session.get("expiresAt").asString()))
                    .isAfter(Instant.parse(session.get("lastActiveAt").asString()));
        }
        assertThat(current).as("only this account's two sessions").containsExactlyInAnyOrder(true, false);

        here.delete("/api/v1/session/others");
        assertThat(here.get("/api/v1/session/list").tree().get("sessions").size()).isEqualTo(1);
        assertThat(elsewhere.get("/api/v1/session/list").status()).isEqualTo(401);
        assertThat(new ApiClient(this.port).get("/api/v1/session/list").status()).isEqualTo(401);
    }

    /**
     * Returns the kinds of the security events about an account.
     *
     * @param username the account
     * @return the kinds, oldest first
     */
    @NotNull
    private List<String> kinds(@NotNull final String username) {
        return this.jdbc.sql("SELECT kind FROM security_event WHERE subject_username = ? ORDER BY id")
                .param(username).query(String.class).list();
    }
}
