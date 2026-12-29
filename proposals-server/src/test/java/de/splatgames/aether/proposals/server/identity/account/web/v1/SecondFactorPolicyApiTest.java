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
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.SecondFactorPolicy;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import de.splatgames.aether.proposals.server.testing.TestTotp;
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
 * Checks the instance rule on second factors: who it covers, what an account it covers may do before it sets one up,
 * and that neither the rule nor the removal of a factor can lock an administrator out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SecondFactorPolicyApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private SignInThrottle throttle;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.throttle.clear();
    }

    @AfterEach
    void tearDown() {
        // The shared administrator of the other tests has no second factor; the rule must not outlive this test.
        this.jdbc.sql("DELETE FROM instance_setting WHERE name = ?").param(SecondFactorPolicy.SETTING).update();
        this.clock.reset();
    }

    @Test
    @DisplayName("by default no second factor is required")
    void offByDefault() {
        final ApiClient member = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));

        assertThat(member.get("/api/v1/account").tree().get("required").isEmpty()).isTrue();
        assertThat(member.get("/api/v1/account/security-events").status()).isEqualTo(200);
        assertThat(ApiClient.administrator(this.port).get("/api/v1/instance-settings").tree()
                .get("secondFactorRequired").stringValue()).isEqualTo("OFF");
    }

    @Test
    @DisplayName("required for everyone: a member without one is signed in, but may only set one up")
    void everyone() {
        this.policy(SecondFactorPolicy.EVERYONE);
        final String username = TestAccounts.member(this.accounts);
        final ApiClient member = new ApiClient(this.port);

        final Answer signedIn = member.signIn(username, ApiClient.PASSWORD);

        assertThat(signedIn.status()).isEqualTo(200);
        assertThat(signedIn.tree().get("required").toString()).isEqualTo("[\"second-factor\"]");
        assertThat(member.get("/api/v1/session").tree().get("required").toString()).contains("second-factor");
        final Answer refused = member.get("/api/v1/account/security-events");
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.problem()).isEqualTo("second-factor-required");
        assertThat(member.patch("/api/v1/account", Map.of("displayName", "Elsewhere")).problem())
                .isEqualTo("second-factor-required");
        final Answer shared = ApiClient.administrator(this.port).get("/api/v1/invitations");
        assertThat(shared.problem()).as("the administrator without one is held too")
                .isEqualTo("second-factor-required");

        TestTotp.enable(member, this.clock);

        assertThat(member.get("/api/v1/session").tree().get("required").isEmpty()).isTrue();
        assertThat(member.get("/api/v1/account/security-events").status()).isEqualTo(200);
    }

    @Test
    @DisplayName("required for administrators: members go on as before, administrators without one are held")
    void administrators() {
        this.policy(SecondFactorPolicy.ADMINISTRATORS);

        final ApiClient member = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        assertThat(member.get("/api/v1/account").tree().get("required").isEmpty()).isTrue();
        assertThat(member.get("/api/v1/account/security-events").status()).isEqualTo(200);

        final Answer held = ApiClient.administrator(this.port).get("/api/v1/invitations");
        assertThat(held.status()).isEqualTo(403);
        assertThat(held.problem()).isEqualTo("second-factor-required");
    }

    @Test
    @DisplayName("an administrator without a second factor cannot set a rule that covers them")
    void noSelfLockout() {
        final Answer refused = ApiClient.administrator(this.port).patch("/api/v1/instance-settings",
                Map.of("secondFactorRequired", "ADMINISTRATORS"));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.problem()).isEqualTo("second-factor-required");
        assertThat(ApiClient.administrator(this.port).get("/api/v1/instance-settings").tree()
                .get("secondFactorRequired").stringValue()).isEqualTo("OFF");
    }

    @Test
    @DisplayName("while the rule covers an account, its last second factor cannot be removed")
    void lastFactorStays() {
        final ApiClient member = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        TestTotp.enable(member, this.clock);
        this.policy(SecondFactorPolicy.EVERYONE);

        final Answer refused = member.delete("/api/v1/account/second-factors/totp");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.problem()).isEqualTo("second-factor-required");
        assertThat(member.get("/api/v1/account/second-factors").tree().get("totpSince").isNull()).isFalse();
    }

    /**
     * Sets the rule as an administrator who has a second factor.
     *
     * @param policy the rule
     */
    private void policy(@NotNull final SecondFactorPolicy policy) {
        final ApiClient administrator = new ApiClient(this.port).signIn(TestAccounts.make(this.accounts,
                InstanceRole.ADMINISTRATOR));
        TestTotp.enable(administrator, this.clock);
        final Answer changed = administrator.patch("/api/v1/instance-settings", Map.of("secondFactorRequired",
                policy.name()));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.tree().get("secondFactorRequired").stringValue()).isEqualTo(policy.name());
    }
}
