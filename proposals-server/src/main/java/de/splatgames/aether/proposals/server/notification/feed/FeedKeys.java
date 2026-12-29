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

package de.splatgames.aether.proposals.server.notification.feed;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.DelegatedAccess;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Keeps the personal feed keys: the secret part of the feed addresses through which a person reads private projects
 * in a feed reader.
 *
 * <p>A person has at most one key. It is shown once, when it is made; the database holds only its SHA-256 hash, so a
 * copy of the database opens no feed. Making a new key replaces the old one, and revoking deletes it: every address
 * with the old key answers 404 from then on.
 *
 * <p>A key is delegated access like an agent token: whoever holds a copy reads what its owner reads. So every step that
 * cleans up after a possible takeover (a password reset or change, ending all other sessions, disabling the account)
 * deletes it through {@link #revokeAll}, and the owner makes a new one afterwards.
 *
 * <p>Thread-safe; every method is one statement in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class FeedKeys implements DelegatedAccess {

    /**
     * How many random bytes a key has.
     */
    private static final int LENGTH = 32;

    /**
     * Makes the keys.
     */
    @NotNull
    private final SecureRandom random = new SecureRandom();

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * The security log, which records a key ended by a takeover cleanup.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the store.
     *
     * @param database the database
     * @param events   the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public FeedKeys(@NotNull final JdbcClient database, @NotNull final SecurityEvents events) {
        this.database = Objects.requireNonNull(database, "database");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Makes a new key for a person, replacing the old one.
     *
     * @param person the person
     * @param at     when
     * @return the key, URL-safe Base64; it is not stored and cannot be shown again
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public String regenerate(@NotNull final PersonId person, @NotNull final Instant at) {
        final byte[] bytes = new byte[LENGTH];
        this.random.nextBytes(bytes);
        final String key = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        this.database.sql("INSERT INTO notification_feed_key (person_id, key_hash, created_at) VALUES (?, ?, ?) "
                        + "ON CONFLICT (person_id) DO UPDATE SET key_hash = EXCLUDED.key_hash, "
                        + "created_at = EXCLUDED.created_at")
                .params(person.value(), hash(key), Timestamp.from(Objects.requireNonNull(at, "at"))).update();
        return key;
    }

    /**
     * Revokes a person's key.
     *
     * @param person the person
     * @return {@code true} if the person had a key
     * @throws NullPointerException if {@code person} is {@code null}
     */
    public boolean revoke(@NotNull final PersonId person) {
        return this.database.sql("DELETE FROM notification_feed_key WHERE person_id = ?").param(person.value())
                .update() > 0;
    }

    /**
     * Revokes the key of an account after a step that cleans up a possible takeover, and logs it with the reason. Runs
     * in the caller's transaction.
     *
     * @param account the account
     * @param reason  why, for the security log
     * @return {@code 1} if the account had a key, else {@code 0}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public int revokeAll(@NotNull final Account account, @NotNull final Reason reason) {
        Objects.requireNonNull(reason, "reason");
        if (!this.revoke(PersonId.of(Objects.requireNonNull(account, "account").id()))) {
            return 0;
        }
        this.events.event(SecurityEventKind.FEED_KEY_REVOKED).subject(account).detail("reason", reason.code())
                .record();
        return 1;
    }

    /**
     * Returns when a person's key was made.
     *
     * @param person the person
     * @return the moment, empty if the person has no key
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @NotNull
    public Optional<Instant> createdAt(@NotNull final PersonId person) {
        return this.database.sql("SELECT created_at FROM notification_feed_key WHERE person_id = ?")
                .param(person.value()).query((row, index) -> row.getTimestamp("created_at").toInstant()).optional();
    }

    /**
     * Returns the person a key belongs to.
     *
     * @param key the key from a feed address, or {@code null}
     * @return the person, empty if no person has this key
     */
    @NotNull
    public Optional<PersonId> owner(@Nullable final String key) {
        if (key == null || key.isEmpty() || key.length() > 2 * LENGTH) {
            return Optional.empty();
        }
        return this.database.sql("SELECT person_id FROM notification_feed_key WHERE key_hash = ?").param(hash(key))
                .query((row, index) -> PersonId.of(row.getObject("person_id", UUID.class))).optional();
    }

    /**
     * Hashes a key for storing and looking up.
     *
     * @param key the key
     * @return its SHA-256 hash
     */
    @NotNull
    private static byte[] hash(@NotNull final String key) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is missing from the Java runtime", exception);
        }
    }
}
