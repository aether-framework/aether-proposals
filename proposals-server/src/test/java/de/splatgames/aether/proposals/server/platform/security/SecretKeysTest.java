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

package de.splatgames.aether.proposals.server.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.testing.TestSecretKey;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks when the server's secret key is required and how keys are derived from it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SecretKeysTest {

    /**
     * Another valid key: 32 bytes in Base64.
     */
    @NotNull
    private static final String OTHER = "YW5vdGhlciBrZXkgdGhhdCBpcyBub3QgdGhlIHNhbWU=";

    @Test
    @DisplayName("no server starts without the key, on any machine, and the message says how to make one")
    void alwaysRequired() {
        for (final String missing : new String[] {"", "  ", "\n"}) {
            assertThatThrownBy(() -> new SecretKeys(missing, ""))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("PROPOSALS_SECRET_KEY")
                    .hasMessageContaining("openssl rand -base64 32");
            assertThatThrownBy(() -> new SecretKeys(missing)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    @DisplayName("a key that is no Base64 or shorter than 32 bytes stops the start, without quoting it")
    void malformed() {
        assertThatThrownBy(() -> new SecretKeys("not base64 at all!"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("proposals.secret-key is not Base64");
        // 31 bytes.
        assertThatThrownBy(() -> new SecretKeys("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZQ=="))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at least 32 bytes")
                .hasMessageNotContaining("MDEy");
        assertThatThrownBy(() -> new SecretKeys(TestSecretKey.VALUE, OTHER + ",no*pe!"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("entry 2 of proposals.old-secret-keys is not Base64");
    }

    @Test
    @DisplayName("one key gives the same key per purpose on every start, and unrelated keys for other purposes")
    void derive() {
        final SecretKeys keys = new SecretKeys(TestSecretKey.VALUE);
        final SecretKeys again = new SecretKeys(" " + TestSecretKey.VALUE + "\n", "");

        assertThat(keys.derive("mail values")).hasSize(32).isEqualTo(again.derive("mail values"))
                .isNotEqualTo(keys.derive("mail value"));
        assertThat(new SecretKeys(OTHER).derive("mail values")).isNotEqualTo(keys.derive("mail values"));
    }

    @Test
    @DisplayName("old keys are offered for reading after the current one; writing always uses the current one")
    void oldKeys() {
        final SecretKeys rotated = new SecretKeys(OTHER, " " + TestSecretKey.VALUE + " ,, ");
        final byte[] before = new SecretKeys(TestSecretKey.VALUE).derive("mail values");

        assertThat(rotated.derive("mail values")).isEqualTo(new SecretKeys(OTHER).derive("mail values"));
        assertThat(rotated.deriveAll("mail values")).hasSize(2);
        assertThat(rotated.deriveAll("mail values").get(0)).isEqualTo(rotated.derive("mail values"));
        assertThat(rotated.deriveAll("mail values").get(1)).isEqualTo(before);
        assertThat(new SecretKeys(TestSecretKey.VALUE).deriveAll("x")).hasSize(1);
    }
}
