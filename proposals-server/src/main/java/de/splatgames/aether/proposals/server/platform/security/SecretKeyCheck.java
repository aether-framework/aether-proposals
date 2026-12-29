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

import java.security.MessageDigest;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Makes sure the server's secret key is the one its database was set up with, so a changed key stops the start
 * instead of leaving encrypted data that no longer opens.
 *
 * <p>At the first start it stores a check value in {@code secret_key_check}: an HMAC of a fixed text under a key
 * derived for this purpose, never the key itself. Every later start compares. When the stored value belongs to one of
 * {@code proposals.old-secret-keys}, the key was changed on purpose: the check moves to the current key. Otherwise the
 * start stops with a message that says what to do.
 *
 * <h2>Thread safety</h2>
 * Runs once at start; safe from any thread, and safe when several servers start on one database at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class SecretKeyCheck implements SmartInitializingSingleton {

    /**
     * Notes a change of key.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(SecretKeyCheck.class);

    /**
     * The purpose the check value is derived for.
     */
    @NotNull
    private static final String PURPOSE = "secret key check";

    /**
     * Reads and writes the check value.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The keys to check.
     */
    @NotNull
    private final SecretKeys keys;

    /**
     * Creates the check; Spring instantiates it while scanning components.
     *
     * @param jdbc reads and writes the check value
     * @param keys the keys to check
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecretKeyCheck(@NotNull final JdbcClient jdbc, @NotNull final SecretKeys keys) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.keys = Objects.requireNonNull(keys, "keys");
    }

    /**
     * Checks the key once all beans exist, so the database schema is up to date.
     *
     * @throws IllegalStateException if the key is not the one of the database
     */
    @Override
    public void afterSingletonsInstantiated() {
        this.verify();
    }

    /**
     * Stores the check value at the first start, and compares it at every other.
     *
     * @throws IllegalStateException if the key is neither the one of the database nor was that one given among the
     *                               old keys
     */
    public void verify() {
        final List<byte[]> candidates = this.keys.deriveAll(PURPOSE);
        final byte[] current = candidates.getFirst();
        this.jdbc.sql("""
                        INSERT INTO secret_key_check (id, check_value, checked_at) VALUES (1, :value, :now)
                        ON CONFLICT (id) DO NOTHING""")
                .param("value", current)
                .param("now", Clock.systemUTC().instant().atOffset(ZoneOffset.UTC))
                .update();
        final byte[] stored = this.jdbc.sql("SELECT check_value FROM secret_key_check WHERE id = 1")
                .query((row, number) -> row.getBytes(1)).single();
        if (MessageDigest.isEqual(stored, current)) {
            return;
        }
        for (int index = 1; index < candidates.size(); index++) {
            if (MessageDigest.isEqual(stored, candidates.get(index))) {
                this.jdbc.sql("UPDATE secret_key_check SET check_value = :value, checked_at = :now WHERE id = 1")
                        .param("value", current)
                        .param("now", Clock.systemUTC().instant().atOffset(ZoneOffset.UTC))
                        .update();
                LOGGER.warn("proposals.secret-key was changed; the database now checks against the new key. Keep the "
                        + "earlier key in proposals.old-secret-keys until no mail written with it waits any more.");
                return;
            }
        }
        throw new IllegalStateException("proposals.secret-key (PROPOSALS_SECRET_KEY) is not the key this database was "
                + "set up with, so waiting mails would not open. Give the server its earlier key again; to change the "
                + "key, give the earlier one in proposals.old-secret-keys (PROPOSALS_OLD_SECRET_KEYS).");
    }
}
