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

package de.splatgames.aether.proposals.server.identity.secondfactor.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.secondfactor.RecoveryCodes;
import de.splatgames.aether.proposals.server.identity.secondfactor.Totp;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.identity.session.SignIn;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Checks the authenticator app and the recovery codes: setting them up, the second sign-in step, replayed and wrong
 * codes, and the recent sign-in that changes need.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SecondFactorApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private SignInThrottle throttle;

    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
    }

    @AfterEach
    void resetClock() {
        this.clock.reset();
    }

    @Test
    @DisplayName("a wrong code keeps the setup, the right one turns the app on and answers ten recovery codes")
    void enable() {
        final ApiClient browser = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        final String secret = browser.post("/api/v1/account/second-factors/totp", null).tree().get("secret")
                .stringValue();

        final Answer wrong = browser.put("/api/v1/account/second-factors/totp", Map.of("code",
                this.wrongCode(secret)));
        assertThat(wrong.status()).isEqualTo(422);

        final Answer enabled = browser.put("/api/v1/account/second-factors/totp", Map.of("code", this.code(secret)));
        assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
        assertThat(enabled.tree().get("codes")).hasSize(RecoveryCodes.COUNT);
        final JsonNode overview = browser.get("/api/v1/account/second-factors").tree();
        assertThat(overview.get("totpSince").isNull()).isFalse();
        assertThat(overview.get("recoveryCodesLeft").intValue()).isEqualTo(RecoveryCodes.COUNT);

        assertThat(browser.post("/api/v1/account/second-factors/totp", null).status()).isEqualTo(409);
    }

    @Test
    @DisplayName("with the app on, the password only opens the second step, and a code finishes the sign-in")
    void secondStep() {
        final String member = TestAccounts.member(this.accounts);
        final String secret = this.enableTotp(member).secret();
        this.clock.advance(Duration.ofSeconds(Totp.STEP_SECONDS));
        final ApiClient browser = new ApiClient(this.port);

        final Answer first = browser.signIn(member, ApiClient.PASSWORD);
        assertThat(first.status()).isEqualTo(202);
        assertThat(first.tree().get("methods").toString()).contains("totp", "recovery-code");
        assertThat(browser.get("/api/v1/session").status()).isEqualTo(202);
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(401);

        assertThat(browser.post("/api/v1/session/totp", Map.of("code", this.code(secret))).status()).isEqualTo(200);
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(200);
    }

    @Test
    @DisplayName("the password step and the second step each give the browser a new CSRF token")
    void stepsRotateCsrf() {
        final String member = TestAccounts.member(this.accounts);
        final String secret = this.enableTotp(member).secret();
        this.clock.advance(Duration.ofSeconds(Totp.STEP_SECONDS));
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        final String before = browser.cookie("XSRF-TOKEN");

        assertThat(browser.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(202);
        final String pending = browser.cookie("XSRF-TOKEN");
        assertThat(pending).isNotNull().isNotEqualTo(before);

        assertThat(browser.post("/api/v1/session/totp", Map.of("code", this.code(secret))).status()).isEqualTo(200);
        assertThat(browser.cookie("XSRF-TOKEN")).isNotNull().isNotEqualTo(pending);
    }

    @Test
    @DisplayName("a code works once: the same code in a second sign-in is refused, also the one that turned it on")
    void replayedCodeIsRefused() {
        final String member = TestAccounts.member(this.accounts);
        final Enabled enabled = this.enableTotp(member);

        final ApiClient replay = new ApiClient(this.port);
        assertThat(replay.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(202);
        assertThat(replay.post("/api/v1/session/totp", Map.of("code", enabled.usedCode())).status())
                .isEqualTo(401);

        this.clock.advance(Duration.ofSeconds(Totp.STEP_SECONDS));
        final String fresh = this.code(enabled.secret());
        final ApiClient first = new ApiClient(this.port);
        assertThat(first.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(202);
        assertThat(first.post("/api/v1/session/totp", Map.of("code", fresh)).status()).isEqualTo(200);
        final ApiClient second = new ApiClient(this.port);
        assertThat(second.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(202);
        assertThat(second.post("/api/v1/session/totp", Map.of("code", fresh)).status()).isEqualTo(401);
        assertThat(second.get("/api/v1/account").status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a recovery code works once and is counted off")
    void recoveryCodeOnce() {
        final String member = TestAccounts.member(this.accounts);
        final String code = this.enableTotp(member).recoveryCodes().getFirst();

        final ApiClient first = new ApiClient(this.port);
        assertThat(first.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(202);
        assertThat(first.post("/api/v1/session/recovery-code", Map.of("code", code)).status()).isEqualTo(200);
        assertThat(first.get("/api/v1/account/second-factors").tree().get("recoveryCodesLeft").intValue())
                .isEqualTo(RecoveryCodes.COUNT - 1);

        final ApiClient again = new ApiClient(this.port);
        assertThat(again.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(202);
        assertThat(again.post("/api/v1/session/recovery-code", Map.of("code", code)).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("after five wrong codes the waiting sign-in ends, and even the right code needs a new sign-in")
    void wrongCodesEndTheSignIn() {
        final String member = TestAccounts.member(this.accounts);
        final String secret = this.enableTotp(member).secret();
        this.clock.advance(Duration.ofSeconds(Totp.STEP_SECONDS));
        final ApiClient browser = new ApiClient(this.port);
        assertThat(browser.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(202);

        Answer last = null;
        for (int attempt = 0; attempt < SignIn.MAX_FAILURES; attempt++) {
            last = browser.post("/api/v1/session/totp", Map.of("code", this.wrongCode(secret)));
        }
        assertThat(last).isNotNull();
        assertThat(last.status()).isEqualTo(410);
        assertThat(last.problem()).isEqualTo("sign-in-expired");

        this.throttle.clear();
        final Answer late = browser.post("/api/v1/session/totp", Map.of("code", this.code(secret)));
        assertThat(late.status()).isIn(409, 410);
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a wait for authenticator codes holds back neither a recovery code nor another account")
    void codeWaitBlocksNothingElse() {
        final String member = TestAccounts.member(this.accounts);
        final Enabled enabled = this.enableTotp(member);
        final String other = TestAccounts.member(this.accounts);
        final String otherSecret = this.enableTotp(other).secret();
        this.clock.advance(Duration.ofSeconds(Totp.STEP_SECONDS));

        ApiClient browser = new ApiClient(this.port);
        Answer last = null;
        for (int attempt = 0; attempt <= SignInThrottle.FREE_SECOND_FACTOR_FAILURES; attempt++) {
            if (attempt % SignIn.MAX_FAILURES == 0) {
                browser = new ApiClient(this.port);
                assertThat(browser.signIn(member, ApiClient.PASSWORD).status()).isEqualTo(202);
            }
            last = browser.post("/api/v1/session/totp", Map.of("code", this.wrongCode(enabled.secret())));
        }
        assertThat(last).isNotNull();
        assertThat(last.status()).as(last.body()).isEqualTo(429);

        final Answer recovery = browser.post("/api/v1/session/recovery-code",
                Map.of("code", enabled.recoveryCodes().getFirst()));
        assertThat(recovery.status()).as(recovery.body()).isEqualTo(200);

        final ApiClient another = new ApiClient(this.port);
        assertThat(another.signIn(other, ApiClient.PASSWORD).status()).isEqualTo(202);
        assertThat(another.post("/api/v1/session/totp", Map.of("code", this.code(otherSecret))).status())
                .isEqualTo(200);
    }

    @Test
    @DisplayName("turning the app off needs a recent sign-in; a confirmation with password and code gives one")
    void removeNeedsRecentSignIn() {
        final String member = TestAccounts.member(this.accounts);
        final Enabled enabled = this.enableTotp(member);
        this.clock.advance(BrowserSession.RECENT.plus(Duration.ofMinutes(1)));

        final Answer stale = enabled.browser().delete("/api/v1/account/second-factors/totp");
        assertThat(stale.status()).isEqualTo(403);
        assertThat(stale.problem()).isEqualTo("confirmation-required");

        assertThat(enabled.browser().post("/api/v1/session/confirmation", Map.of("password", "not the password",
                "code", this.code(enabled.secret()))).status()).isEqualTo(401);
        final Answer confirmed = enabled.browser().post("/api/v1/session/confirmation", Map.of("password",
                ApiClient.PASSWORD, "code", this.code(enabled.secret())));
        assertThat(confirmed.status()).as(confirmed.body()).isEqualTo(200);

        assertThat(enabled.browser().delete("/api/v1/account/second-factors/totp").status()).isEqualTo(204);
        final JsonNode overview = enabled.browser().get("/api/v1/account/second-factors").tree();
        assertThat(overview.get("totpSince").isNull()).isTrue();
        assertThat(overview.get("recoveryCodesLeft").intValue()).isZero();
        assertThat(new ApiClient(this.port).signIn(member, ApiClient.PASSWORD).status()).isEqualTo(200);
    }

    /**
     * Signs an account in and turns its app on.
     *
     * @param username the account
     * @return the browser, the secret, the code that turned it on and the recovery codes
     */
    @NotNull
    private Enabled enableTotp(@NotNull final String username) {
        final ApiClient browser = new ApiClient(this.port).signIn(username);
        final String secret = browser.post("/api/v1/account/second-factors/totp", null).tree().get("secret")
                .stringValue();
        final String code = this.code(secret);
        final Answer enabled = browser.put("/api/v1/account/second-factors/totp", Map.of("code", code));
        assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
        final List<String> codes = new ArrayList<>();
        enabled.tree().get("codes").forEach(node -> codes.add(node.stringValue()));
        return new Enabled(browser, secret, code, codes);
    }

    /**
     * Returns the code an app shows now, on the server's clock.
     *
     * @param secret the secret in Base32
     * @return the code
     */
    @NotNull
    private String code(@NotNull final String secret) {
        return Totp.code(Totp.fromBase32(secret), Totp.step(this.clock.instant()));
    }

    /**
     * Returns a code that matches no step around now.
     *
     * @param secret the secret in Base32
     * @return a wrong code
     */
    @NotNull
    private String wrongCode(@NotNull final String secret) {
        final byte[] bytes = Totp.fromBase32(secret);
        final long now = Totp.step(this.clock.instant());
        for (int candidate = 0; ; candidate++) {
            final String code = String.format("%06d", candidate);
            boolean matches = false;
            for (long step = now - Totp.DRIFT_STEPS; step <= now + Totp.DRIFT_STEPS; step++) {
                matches |= Totp.code(bytes, step).equals(code);
            }
            if (!matches) {
                return code;
            }
        }
    }

    /**
     * An account with the app on.
     *
     * @param browser       the signed-in browser that turned it on
     * @param secret        the secret in Base32
     * @param usedCode      the code that turned it on
     * @param recoveryCodes the recovery codes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Enabled(@NotNull ApiClient browser,
                           @NotNull String secret,
                           @NotNull String usedCode,
                           @NotNull List<String> recoveryCodes) {
    }
}
