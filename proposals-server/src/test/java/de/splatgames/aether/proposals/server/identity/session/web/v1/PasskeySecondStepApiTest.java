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
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks that a passkey as second factor fails closed: when passkeys cannot be checked, the sign-in is refused, never
 * finished without the second step.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PasskeySecondStepApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private InstanceSettings settings;

    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("an account with a passkey is refused, not signed in, while passkeys cannot be checked")
    void refusedWithoutPublicAddress() {
        ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        this.addPasskey(member);
        final ApiClient browser = new ApiClient(this.port);
        try {
            this.settings.set(InstanceSettings.PUBLIC_ADDRESS, "", null);

            final Answer refused = browser.signIn(member, ApiClient.PASSWORD);

            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.problem()).isEqualTo("passkeys-unavailable");
            assertThat(browser.get("/api/v1/account").status()).isEqualTo(401);
        } finally {
            this.settings.set(InstanceSettings.PUBLIC_ADDRESS, ApiClient.origin(this.port), null);
        }

        final Answer step = new ApiClient(this.port).signIn(member, ApiClient.PASSWORD);
        assertThat(step.status()).as(step.body()).isEqualTo(202);
        assertThat(step.tree().get("methods").toString()).isEqualTo("[\"passkey\"]");
    }

    /**
     * Stores a passkey for an account directly, as a registration would.
     *
     * @param username the account
     */
    private void addPasskey(@NotNull final String username) {
        final String entity = base64("entity " + username);
        final Timestamp now = Timestamp.from(Instant.now());
        this.jdbc.sql("INSERT INTO user_entities (id, name, display_name) VALUES (?, ?, ?)").param(entity)
                .param(username).param(username).update();
        this.jdbc.sql("INSERT INTO user_credentials (credential_id, user_entity_user_id, public_key, signature_count, "
                        + "uv_initialized, backup_eligible, authenticator_transports, public_key_credential_type, "
                        + "backup_state, created, last_used, label) VALUES (?, ?, ?, 0, TRUE, FALSE, '', "
                        + "'public-key', FALSE, ?, ?, 'Test key')")
                .param(base64("credential " + username)).param(entity).param(new byte[] {1, 2, 3}).param(now)
                .param(now).update();
    }

    /**
     * Encodes text as WebAuthn ids are stored: URL-safe Base64 without padding.
     *
     * @param text the text
     * @return the encoded bytes
     */
    @NotNull
    private static String base64(@NotNull final String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}
