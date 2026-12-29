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

package de.splatgames.aether.proposals.server.identity.secondfactor;

import de.splatgames.aether.proposals.server.identity.account.Account;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one-time recovery codes of an account, for signing in when the authenticator app is lost.
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>Only a salted PBKDF2 hash of each code is stored; the codes are shown once, when they are made.</li>
 *   <li>A code works once: using it marks its row under the lock of the account's unused codes, so two requests with
 *       the same code cannot both pass.</li>
 *   <li>New codes replace all old ones, used or not.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class RecoveryCodes {

    /**
     * How many codes are made at once.
     */
    public static final int COUNT = 10;

    /**
     * The characters of a code, without the dash in its middle.
     */
    public static final int LENGTH = 10;

    /**
     * The PBKDF2 iterations of a code's hash: a code has 50 random bits, so fewer iterations than a password suffice.
     */
    static final int ITERATIONS = 10_000;

    /**
     * The characters codes are made of: Base32, without letters that look like digits.
     */
    @NotNull
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    /**
     * The source of the codes.
     */
    @NotNull
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Hashes the codes.
     */
    @NotNull
    private final Pbkdf2PasswordEncoder encoder = new Pbkdf2PasswordEncoder("", 16, ITERATIONS,
            Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The clock codes are stamped with.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param jdbc  the database
     * @param clock the clock codes are stamped with
     * @throws NullPointerException if an argument is {@code null}
     */
    public RecoveryCodes(@NotNull final JdbcClient jdbc, @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Makes new codes for an account, replacing its old ones.
     *
     * @param account the account
     * @return the codes in plain text, such as {@code ABCDE-FGH23}; shown once and never stored
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<String> create(@NotNull final Account account) {
        this.clear(account);
        final Instant now = this.clock.instant();
        final List<String> made = new ArrayList<>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            final StringBuilder code = new StringBuilder(LENGTH + 1);
            for (int c = 0; c < LENGTH; c++) {
                if (c == LENGTH / 2) {
                    code.append('-');
                }
                code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            made.add(code.toString());
            this.jdbc.sql("INSERT INTO recovery_code (id, account_id, code_hash, created_at) VALUES (?, ?, ?, ?)")
                    .param(UUID.randomUUID()).param(account.id()).param(this.encoder.encode(normalize(code.toString())))
                    .param(Timestamp.from(now)).update();
        }
        return List.copyOf(made);
    }

    /**
     * Uses up a code if it is one of the account's unused codes.
     *
     * @param account the account
     * @param typed   the code as typed; case, spaces and dashes do not matter
     * @return {@code true} if the code was unused and is now used
     */
    @Transactional
    public boolean use(@NotNull final Account account, @NotNull final String typed) {
        final String code = normalize(Objects.requireNonNull(typed, "typed"));
        if (code.length() != LENGTH || !code.chars().allMatch(c -> ALPHABET.indexOf(c) >= 0)) {
            return false;
        }
        final List<Unused> unused = this.jdbc.sql("SELECT id, code_hash FROM recovery_code WHERE account_id = ? AND "
                        + "used_at IS NULL ORDER BY id FOR UPDATE").param(account.id())
                .query((row, number) -> new Unused(row.getObject(1, UUID.class), row.getString(2))).list();
        for (final Unused stored : unused) {
            if (this.encoder.matches(code, stored.hash())) {
                this.jdbc.sql("UPDATE recovery_code SET used_at = ? WHERE id = ?")
                        .param(Timestamp.from(this.clock.instant())).param(stored.id()).update();
                return true;
            }
        }
        return false;
    }

    /**
     * Counts an account's codes.
     *
     * @param account the account
     * @return how many are left, how many were made and when
     */
    @NotNull
    @Transactional(readOnly = true)
    public Count count(@NotNull final Account account) {
        return this.jdbc.sql("SELECT count(*) FILTER (WHERE used_at IS NULL), count(*), max(created_at) FROM "
                + "recovery_code WHERE account_id = ?").param(account.id()).query((row, number) -> {
                    final Timestamp made = row.getTimestamp(3);
                    return new Count(row.getInt(1), row.getInt(2), made == null ? null : made.toInstant());
                }).single();
    }

    /**
     * Removes all codes of an account.
     *
     * @param account the account
     * @return the number of removed codes
     */
    @Transactional
    public int clear(@NotNull final Account account) {
        return this.jdbc.sql("DELETE FROM recovery_code WHERE account_id = ?").param(account.id()).update();
    }

    /**
     * Brings a typed code into the stored form.
     *
     * @param typed the code as typed
     * @return the code in upper case without spaces and dashes
     */
    @NotNull
    static String normalize(@NotNull final String typed) {
        return typed.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
    }

    /**
     * An unused code.
     *
     * @param id   the row
     * @param hash the code's hash
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Unused(@NotNull UUID id, @NotNull String hash) {
    }

    /**
     * How many codes an account has.
     *
     * @param left      the unused codes
     * @param total     all codes of the last batch
     * @param createdAt when the batch was made, or {@code null} if there is none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Count(int left, int total, @Nullable Instant createdAt) {
    }
}
