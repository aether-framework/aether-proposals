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

import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestSecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks that the database remembers which secret key it was set up with, without storing it, and that a server
 * with another key does not start.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SecretKeyCheckTest {

    /**
     * Another valid key: 32 bytes in Base64.
     */
    @NotNull
    private static final String OTHER = "YW5vdGhlciBrZXkgdGhhdCBpcyBub3QgdGhlIHNhbWU=";

    /**
     * The database of the shared server.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The check value the shared server stored at its start, put back after each test.
     */
    private byte[] stored;

    @BeforeEach
    void remember() {
        this.stored = this.value();
    }

    @AfterEach
    void restore() {
        this.jdbc.sql("UPDATE secret_key_check SET check_value = :value WHERE id = 1").param("value", this.stored)
                .update();
    }

    @Test
    @DisplayName("the shared server stored a check value at its start that is neither the key nor contains it")
    void storedAtStart() {
        final byte[] key = Base64.getDecoder().decode(TestSecretKey.VALUE);

        assertThat(this.stored).hasSize(32).isNotEqualTo(key);
        assertThat(new String(this.stored, StandardCharsets.ISO_8859_1))
                .doesNotContain(new String(key, StandardCharsets.ISO_8859_1).substring(0, 8));
        new SecretKeyCheck(this.jdbc, new SecretKeys(TestSecretKey.VALUE)).verify();
        assertThat(this.value()).isEqualTo(this.stored);
    }

    @Test
    @DisplayName("a server with another key does not start, says what to do, and changes nothing")
    void otherKeyRefused() {
        assertThatThrownBy(() -> new SecretKeyCheck(this.jdbc, new SecretKeys(OTHER)).verify())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not the key this database was set up with")
                .hasMessageContaining("PROPOSALS_OLD_SECRET_KEYS");
        assertThat(this.value()).isEqualTo(this.stored);
    }

    @Test
    @DisplayName("with the earlier key among the old keys, the check moves to the new key")
    void rotation() {
        new SecretKeyCheck(this.jdbc, new SecretKeys(OTHER, TestSecretKey.VALUE)).verify();

        assertThat(this.value()).isNotEqualTo(this.stored);
        new SecretKeyCheck(this.jdbc, new SecretKeys(OTHER)).verify();
        assertThatThrownBy(() -> new SecretKeyCheck(this.jdbc, new SecretKeys(TestSecretKey.VALUE)).verify())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("on an empty database the first key is stored")
    void firstStart() {
        this.jdbc.sql("DELETE FROM secret_key_check").update();

        new SecretKeyCheck(this.jdbc, new SecretKeys(OTHER)).verify();

        assertThat(this.value()).hasSize(32).isNotEqualTo(this.stored);
        this.jdbc.sql("DELETE FROM secret_key_check").update();
        new SecretKeyCheck(this.jdbc, new SecretKeys(TestSecretKey.VALUE)).verify();
    }

    /**
     * Reads the stored check value.
     *
     * @return its bytes
     */
    private byte @NotNull [] value() {
        return this.jdbc.sql("SELECT check_value FROM secret_key_check WHERE id = 1")
                .query((row, number) -> row.getBytes(1)).single();
    }
}
