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

package de.splatgames.aether.proposals.server.identity.secret;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.platform.security.SecretKeys;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks sealing and opening of account secrets under the server's secret keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretCipherTest {

    /**
     * An obviously fake key of 32 bytes.
     */
    private static final String KEY_A = key('a');

    /**
     * Another obviously fake key of 32 bytes.
     */
    private static final String KEY_B = key('b');

    @Test
    @DisplayName("a sealed secret opens for its purpose only, and never shows the secret")
    void purposeBound() {
        final SecretCipher cipher = new SecretCipher(new SecretKeys(KEY_A));
        final String sealed = cipher.seal("totp:1", "a secret");
        assertThat(sealed).startsWith("v1.").doesNotContain("a secret");
        assertThat(cipher.seal("totp:1", "a secret")).as("a fresh nonce each time").isNotEqualTo(sealed);
        assertThat(cipher.open("totp:1", sealed)).isEqualTo("a secret");
        assertThatThrownBy(() -> cipher.open("totp:2", sealed)).isInstanceOf(IllegalStateException.class);
        final String altered = sealed.substring(0, sealed.length() - 2) + (sealed.endsWith("A") ? "BB" : "AA");
        assertThatThrownBy(() -> cipher.open("totp:1", altered)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.open("totp:1", "v0.xyz")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("after a change of key, values of the old key still open while it is listed as old")
    void oldKeys() {
        final String sealed = new SecretCipher(new SecretKeys(KEY_A)).seal("provider", "client secret");
        assertThatThrownBy(() -> new SecretCipher(new SecretKeys(KEY_B)).open("provider", sealed))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PROPOSALS_OLD_SECRET_KEYS");
        final SecretCipher rotated = new SecretCipher(new SecretKeys(KEY_B, KEY_A));
        assertThat(rotated.open("provider", sealed)).isEqualTo("client secret");
        final String resealed = rotated.seal("provider", "client secret");
        assertThat(new SecretCipher(new SecretKeys(KEY_B)).open("provider", resealed))
                .as("new values use the current key").isEqualTo("client secret");
    }

    @Test
    @DisplayName("the account secrets' key differs from the key of any other purpose")
    void ownDerivation() {
        final SecretKeys keys = new SecretKeys(KEY_A);
        assertThat(keys.derive(SecretCipher.DERIVATION)).isNotEqualTo(keys.derive("mail values"));
    }

    /**
     * Makes a fake key of one repeated byte.
     *
     * @param fill the byte
     * @return the key in Base64
     */
    @NotNull
    private static String key(final char fill) {
        final byte[] bytes = new byte[32];
        java.util.Arrays.fill(bytes, (byte) fill);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
