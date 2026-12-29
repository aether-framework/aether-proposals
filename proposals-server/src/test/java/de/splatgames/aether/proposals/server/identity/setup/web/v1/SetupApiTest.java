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

package de.splatgames.aether.proposals.server.identity.setup.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks that the first-run setup works once and never again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SetupApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("once an account exists the setup is not needed and refused, and creates nobody")
    void onlyOnce() {
        ApiClient.administrator(this.port);
        final ApiClient stranger = new ApiClient(this.port);
        assertThat(stranger.get("/api/v1/setup").tree().get("required").booleanValue()).isFalse();
        assertThat(stranger.get("/api/v1/setup").tree().get("publicAddress").isNull())
                .as("a set-up instance tells strangers nothing about its configuration").isTrue();
        final int before = this.accounts();
        final Answer again = stranger.post("/api/v1/setup", Map.of("username", "takeover", "displayName",
                "Takeover", "password", ApiClient.PASSWORD));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.problem()).isEqualTo("setup-done");
        assertThat(stranger.get("/api/v1/session").status()).isEqualTo(401);
        assertThat(this.accounts()).isEqualTo(before);
        assertThat(this.jdbc.sql("SELECT count(*) FROM account WHERE username = 'takeover'").query(Integer.class)
                .single()).isZero();
    }

    /**
     * Counts the accounts.
     *
     * @return the number
     */
    private int accounts() {
        return this.jdbc.sql("SELECT count(*) FROM account").query(Integer.class).single();
    }
}
