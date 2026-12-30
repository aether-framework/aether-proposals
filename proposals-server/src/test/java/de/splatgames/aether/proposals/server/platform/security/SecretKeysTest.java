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
import static org.assertj.core.api.Assertions.catchThrowable;

import de.splatgames.aether.proposals.server.testing.TestSecretKey;
import java.util.Base64;
import java.util.Random;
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

    /**
     * How every message about a malformed key ends.
     */
    @NotNull
    private static final String HOW = "Make one with \"openssl rand -base64 32\".";

    /**
     * A valid key of 44 characters whose standard alphabet holds both {@code +} and {@code /}.
     */
    @NotNull
    private static final String KEY = key(7);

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
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("proposals.secret-key is not Base64: ").hasMessageEndingWith(HOW);
        // 31 bytes.
        assertThatThrownBy(() -> new SecretKeys("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZQ=="))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at least 32 bytes")
                .hasMessageNotContaining("MDEy");
        assertThatThrownBy(() -> new SecretKeys(TestSecretKey.VALUE, OTHER + ",no*pe!"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("entry 2 of proposals.old-secret-keys is not Base64: ")
                .hasMessageContaining("it has 6 characters").hasMessageContaining("outside Base64 at positions 3, 6")
                .hasMessageEndingWith(HOW).hasMessageNotContaining("*");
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

    /**
     * Makes a valid key of 32 bytes in standard Base64 that holds {@code +} and {@code /}.
     *
     * @param seed the seed of its bytes
     * @return the key, 44 characters
     */
    @NotNull
    private static String key(final long seed) {
        final Random random = new Random(seed);
        while (true) {
            final byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            final String key = Base64.getEncoder().encodeToString(bytes);
            if (key.indexOf('+') >= 0 && key.indexOf('/') >= 0) {
                return key;
            }
        }
    }

    /**
     * Returns the message a malformed key is refused with, after checking that it ends with how to make a key and
     * quotes no part of it.
     *
     * @param configured the key as configured
     * @return the message
     */
    @NotNull
    private static String refusal(@NotNull final String configured) {
        final String message = message(configured);
        final String visible = configured.replaceAll("[\\s\\p{Z}\\p{C}]", "");
        for (int index = 0; index + 5 <= visible.length(); index++) {
            assertThat(message).as("no five characters of the key in a row").doesNotContain(
                    visible.substring(index, index + 5));
        }
        for (int index = 0; index < visible.length(); index++) {
            final char character = visible.charAt(index);
            if ((!Character.isLetterOrDigit(character) && "+/-_=\"'".indexOf(character) < 0)
                    || character > 127) {
                assertThat(message).as("no character outside Base64 shown").doesNotContain(String.valueOf(character));
            }
        }
        return message;
    }

    /**
     * Returns the message a malformed key is refused with, after checking that it ends with how to make a key.
     *
     * @param configured the key as configured
     * @return the message
     */
    @NotNull
    private static String message(@NotNull final String configured) {
        final Throwable thrown = catchThrowable(() -> new SecretKeys(configured));
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
        final String message = thrown.getMessage();
        assertThat(message).endsWith(HOW);
        return message;
    }

    /**
     * Puts a text into a key in place of the character at a position.
     *
     * @param key      the key
     * @param position the position, counted from 1
     * @param text     what stands there instead
     * @return the changed key
     */
    @NotNull
    private static String at(@NotNull final String key, final int position, @NotNull final String text) {
        return key.substring(0, position - 1) + text + key.substring(position);
    }

    @Test
    @DisplayName("a key that is far too short and holds a space says its length, the expected one and the space")
    void shortWithSpace() {
        assertThat(message("base64 32")).isEqualTo("proposals.secret-key is not Base64: it has 9 characters, a key "
                + "made with \"openssl rand -base64 32\" has 44; it holds a space at position 7. " + HOW);
    }

    @Test
    @DisplayName("one matching pair of surrounding quotes is dropped and the key accepted; unmatched quotes are not")
    void quotes() {
        final byte[] plain = new SecretKeys(KEY).derive("mail values");

        assertThat(new SecretKeys("\"" + KEY + "\"").derive("mail values")).isEqualTo(plain);
        assertThat(new SecretKeys(" '" + KEY + "'\n").derive("mail values")).isEqualTo(plain);
        assertThat(new SecretKeys(OTHER, "\"" + KEY + "\"").deriveAll("mail values").get(1)).isEqualTo(plain);
        assertThat(refusal("\"" + KEY + "'")).contains("46 characters").contains("outside Base64 at positions 1, 46");
        assertThat(refusal("\"\"" + KEY + "\"\"")).contains("outside Base64 at positions 2, 47");
    }

    @Test
    @DisplayName("whitespace and invisible characters inside the key are named by kind and position")
    void invisibleCharacters() {
        assertThat(refusal(at(KEY, 12, "\u00A0"))).isEqualTo("proposals.secret-key is not Base64: it holds a "
                + "no-break space at position 12. " + HOW);
        assertThat(refusal(at(KEY, 3, "\t"))).contains("a tab at position 3");
        assertThat(refusal(KEY.substring(0, 20) + "\u200B" + KEY.substring(20)))
                .contains("45 characters").contains("a zero-width space at position 21");
        assertThat(refusal(at(KEY, 5, "\uFEFF"))).contains("a byte order mark at position 5");
        assertThat(refusal(at(KEY, 6, "\u00AD"))).contains("an invisible character (U+00AD) at position 6");
        assertThat(refusal(at(KEY, 7, "\u2003"))).contains("a space character (U+2003) at position 7");
        assertThat(refusal(" " + at(KEY, 12, "\u00A0"))).as("counted in the value as configured")
                .contains("a no-break space at position 13");
    }

    @Test
    @DisplayName("characters outside Base64 are named by position only, never shown")
    void outsideCharacters() {
        final String message = refusal(at(at(KEY, 5, "*"), 30, "\u00E4"));
        assertThat(message).isEqualTo("proposals.secret-key is not Base64: it has a character outside Base64 at "
                + "positions 5, 30. " + HOW).doesNotContain("\u00E4");
        String many = KEY;
        for (int position = 1; position <= 7; position++) {
            many = at(many, position, "!");
        }
        assertThat(refusal(many)).contains("positions 1, 2, 3, 4, 5 and 2 more");
    }

    @Test
    @DisplayName("the URL-safe alphabet is named as such")
    void urlSafe() {
        final String url = KEY.replace('+', '-').replace('/', '_');
        assertThat(refusal(url)).contains("URL-safe alphabet (- or _ at position").contains("standard Base64 with "
                + "+ and /").doesNotContain("outside Base64");
    }

    @Test
    @DisplayName("a length that leaves one character over, padding that does not fit and = inside are named")
    void lengthAndPadding() {
        assertThat(refusal(KEY.substring(0, 41))).isEqualTo("proposals.secret-key is not Base64: it has 41 "
                + "characters, a key made with \"openssl rand -base64 32\" has 44; its 41 characters before any "
                + "padding leave one over, so one is missing or one too many. " + HOW);
        assertThat(refusal(KEY.substring(0, 43) + "==")).contains("its padding of 2 = does not fit its length; "
                + "Base64 ends with at most 1 of them");
        assertThat(refusal(at(KEY, 20, "="))).contains("the padding sign = inside, at position 20");
        assertThat(new SecretKeys(KEY.substring(0, 43)).derive("x")).as("missing padding is accepted")
                .isEqualTo(new SecretKeys(KEY).derive("x"));
    }

    @Test
    @DisplayName("a key of too few bytes says how many it gives and how long a made one is")
    void tooFewBytes() {
        assertThat(refusal(KEY.substring(0, 40))).isEqualTo("proposals.secret-key needs at least 32 bytes: its 40 "
                + "characters give 30, a key made with \"openssl rand -base64 32\" has 44 characters. " + HOW);
    }

    @Test
    @DisplayName("seeded random damage to keys never puts five key characters in a row, or a character outside "
            + "Base64, into the message")
    void neverQuotes() {
        final Random random = new Random(20261230L);
        final String[] damage = {" ", "\u00A0", "*", "-", "_", "=", "\"", "\u200B", "\u00E9", "%"};
        for (int run = 0; run < 500; run++) {
            String key = key(run);
            final int count = 1 + random.nextInt(3);
            for (int hit = 0; hit < count; hit++) {
                key = at(key, 2 + random.nextInt(key.length() - 2), damage[random.nextInt(damage.length)]);
            }
            if (random.nextBoolean()) {
                key = key.substring(0, 10 + random.nextInt(key.length() - 10));
            }
            final String damaged = key;
            final Throwable thrown = catchThrowable(() -> new SecretKeys(damaged));
            if (thrown != null) {
                refusal(damaged);
            }
        }
    }
}
