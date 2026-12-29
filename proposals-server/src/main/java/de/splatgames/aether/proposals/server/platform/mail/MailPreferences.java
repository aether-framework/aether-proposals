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

package de.splatgames.aether.proposals.server.platform.mail;

import de.splatgames.aether.proposals.server.platform.database.DatabaseTime;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Keeps how each recipient wants notification mails: at once or in a digest.
 *
 * <p>The choice is data, one row per recipient in {@code mail_delivery_mode}, keyed by the address in lower case, so
 * {@code Ada@Example.org} and {@code ada@example.org} share it. A recipient without a row gets
 * {@link DeliveryMode#IMMEDIATE}. The choice applies to mails enqueued after it; mails that already wait keep their
 * way. Transactional mails ignore it.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread. Both methods run in the caller's transaction if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MailOutbox
 */
@Component
public final class MailPreferences {

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Tells the time of a change.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the preferences; Spring instantiates the class while scanning components.
     *
     * @param jdbc  runs the statements
     * @param time  the time of the database, which all servers agree on
     */
    @Autowired
    MailPreferences(@NotNull final JdbcClient jdbc, @NotNull final DatabaseTime time) {
        this(jdbc, time.clock());
    }

    /**
     * Creates the preferences with a given clock.
     *
     * @param jdbc  runs the statements
     * @param clock tells the time of a change
     * @throws NullPointerException if an argument is {@code null}
     */
    public MailPreferences(@NotNull final JdbcClient jdbc, @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns how a recipient wants notification mails.
     *
     * @param recipient the address
     * @return the chosen mode, {@link DeliveryMode#IMMEDIATE} if none was chosen
     * @throws NullPointerException     if {@code recipient} is {@code null}
     * @throws IllegalArgumentException if {@code recipient} is no plain mail address
     */
    @NotNull
    public DeliveryMode mode(@NotNull final String recipient) {
        return this.jdbc.sql("SELECT mode FROM mail_delivery_mode WHERE recipient_key = :key")
                .param("key", key(recipient))
                .query(String.class).optional()
                .map(DeliveryMode::valueOf)
                .orElse(DeliveryMode.IMMEDIATE);
    }

    /**
     * Sets how a recipient wants notification mails, replacing an earlier choice.
     *
     * @param recipient the address
     * @param mode      the mode
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code recipient} is no plain mail address
     */
    public void choose(@NotNull final String recipient, @NotNull final DeliveryMode mode) {
        Objects.requireNonNull(mode, "mode");
        this.jdbc.sql("""
                        INSERT INTO mail_delivery_mode (recipient_key, mode, updated_at) VALUES (:key, :mode, :now)
                        ON CONFLICT (recipient_key)
                        DO UPDATE SET mode = excluded.mode, updated_at = excluded.updated_at""")
                .param("key", key(recipient))
                .param("mode", mode.name())
                .param("now", this.clock.instant().atOffset(ZoneOffset.UTC))
                .update();
    }

    /**
     * Returns the key of an address.
     *
     * @param recipient the address
     * @return the normalized address in lower case
     * @throws NullPointerException     if {@code recipient} is {@code null}
     * @throws IllegalArgumentException if it is no plain mail address
     */
    @NotNull
    private static String key(@NotNull final String recipient) {
        Objects.requireNonNull(recipient, "recipient");
        return MailAddress.key(MailAddress.normalized(recipient).orElseThrow(
                () -> new IllegalArgumentException("the recipient is no plain mail address such as ada@example.org")));
    }
}
