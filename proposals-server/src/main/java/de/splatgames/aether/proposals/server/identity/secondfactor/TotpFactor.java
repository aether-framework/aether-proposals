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
import de.splatgames.aether.proposals.server.identity.secret.SecretCipher;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The authenticator app of an account: setting it up, checking its codes and removing it.
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>The shared secret is stored sealed by {@link SecretCipher} for the purpose {@code totp:<account id>}: a sealed
 *       secret copied to another account does not open.</li>
 *   <li>A code works once. The step of every accepted code is stored, and a code of that step or an earlier one is
 *       refused; the check holds the row's lock, so two requests with the same code cannot both pass.</li>
 *   <li>A setup is only kept once a code from the app proves the person copied the secret.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class TotpFactor {

    /**
     * The issuer the app shows above the codes.
     */
    @NotNull
    public static final String ISSUER = "Aether Proposals";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Seals the secrets.
     */
    @NotNull
    private final SecretCipher cipher;

    /**
     * Knows the public address, for the label in the app.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The clock codes are checked against.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param jdbc     the database
     * @param cipher   seals the secrets
     * @param settings knows the public address
     * @param clock    the clock codes are checked against
     * @throws NullPointerException if an argument is {@code null}
     */
    public TotpFactor(@NotNull final JdbcClient jdbc,
                      @NotNull final SecretCipher cipher,
                      @NotNull final InstanceSettings settings,
                      @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells whether an account has an authenticator app.
     *
     * @param account the account
     * @return {@code true} if it has one
     */
    @Transactional(readOnly = true)
    public boolean enabled(@NotNull final Account account) {
        return this.since(account).isPresent();
    }

    /**
     * Tells since when an account has its authenticator app.
     *
     * @param account the account
     * @return when it was set up, or empty if it has none
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<Instant> since(@NotNull final Account account) {
        return this.jdbc.sql("SELECT created_at FROM totp_secret WHERE account_id = ?").param(account.id())
                .query((row, number) -> row.getTimestamp(1).toInstant()).optional();
    }

    /**
     * Makes a new secret for an account, to show to the person. Nothing is stored: the caller keeps the sealed secret
     * until {@link #enable(Account, String, String)}.
     *
     * @param account the account
     * @return the secret, the {@code otpauth:} address for a QR code and the sealed secret
     */
    @NotNull
    public Setup newSetup(@NotNull final Account account) {
        final String secret = Totp.base32(Totp.newSecret());
        final String label = ISSUER + ":" + this.settings.publicAddress().map(URI::getHost)
                .map(host -> account.username() + "@" + host).orElse(account.username());
        final String uri = "otpauth://totp/" + encode(label) + "?secret=" + secret + "&issuer=" + encode(ISSUER)
                + "&algorithm=SHA1&digits=" + Totp.DIGITS + "&period=" + Totp.STEP_SECONDS;
        return new Setup(secret, uri, this.cipher.seal(purpose(account), secret));
    }

    /**
     * Stores the authenticator app of a setup once a code from it is right.
     *
     * @param account the account
     * @param sealed  the sealed secret of {@link #newSetup(Account)}
     * @param code    a code the app shows
     * @throws ApiException with status 409 if the account has an app already or the setup belongs to another account,
     *                      422 if the code is not right
     */
    @Transactional
    public void enable(@NotNull final Account account, @NotNull final String sealed, @NotNull final String code) {
        this.jdbc.sql("SELECT id FROM account WHERE id = ? FOR UPDATE").param(account.id()).query(String.class)
                .optional();
        if (this.enabled(account)) {
            throw ApiException.conflict("Your account has an authenticator app already; remove it first to set up "
                    + "another one");
        }
        final String secret;
        try {
            secret = this.cipher.open(purpose(account), sealed);
        } catch (final RuntimeException exception) {
            throw ApiException.conflict("This setup belongs to another account; start the setup again");
        }
        final OptionalLong step = Totp.match(Totp.fromBase32(secret), code, this.clock.instant());
        if (step.isEmpty()) {
            throw ApiException.invalid("That code is not right. Check that the app shows the code for Aether "
                    + "Proposals, and that the time on your phone is correct");
        }
        this.jdbc.sql("INSERT INTO totp_secret (account_id, secret, last_step, created_at) VALUES (?, ?, ?, ?)")
                .param(account.id()).param(sealed).param(step.getAsLong())
                .param(Timestamp.from(this.clock.instant())).update();
    }

    /**
     * Checks a code and, if it is right and new, uses it up.
     *
     * @param account the account
     * @param code    the code as typed
     * @return {@code true} if the code is right and no code of its step or a later one was accepted before
     */
    @Transactional
    public boolean verify(@NotNull final Account account, @NotNull final String code) {
        final Optional<Stored> stored = this.jdbc.sql("SELECT secret, last_step FROM totp_secret WHERE account_id = ? "
                        + "FOR UPDATE").param(account.id())
                .query((row, number) -> new Stored(row.getString(1), row.getLong(2))).optional();
        if (stored.isEmpty()) {
            return false;
        }
        final OptionalLong step = Totp.match(Totp.fromBase32(this.cipher.open(purpose(account),
                stored.get().secret())), Objects.requireNonNull(code, "code"), this.clock.instant());
        if (step.isEmpty() || step.getAsLong() <= stored.get().lastStep()) {
            return false;
        }
        this.jdbc.sql("UPDATE totp_secret SET last_step = ? WHERE account_id = ?").param(step.getAsLong())
                .param(account.id()).update();
        return true;
    }

    /**
     * Removes the authenticator app of an account.
     *
     * @param account the account
     * @return 1 if it had one, else 0
     */
    @Transactional
    public int remove(@NotNull final Account account) {
        return this.jdbc.sql("DELETE FROM totp_secret WHERE account_id = ?").param(account.id()).update();
    }

    /**
     * Returns the purpose a secret is sealed for.
     *
     * @param account the account
     * @return {@code totp:} and the account's id
     */
    @NotNull
    private static String purpose(@NotNull final Account account) {
        return "totp:" + account.id();
    }

    /**
     * Encodes a part of an {@code otpauth:} address, keeping the colon and at sign the apps expect.
     *
     * @param text the text
     * @return the encoded text
     */
    @NotNull
    private static String encode(@NotNull final String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20").replace("%3A", ":")
                .replace("%40", "@");
    }

    /**
     * A stored secret.
     *
     * @param secret   the sealed secret
     * @param lastStep the step of the last accepted code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stored(@NotNull String secret, long lastStep) {
    }

    /**
     * A new secret to show.
     *
     * @param secret the secret in Base32, for typing it in
     * @param uri    the {@code otpauth:} address, for a QR code
     * @param sealed the sealed secret, kept until the setup is confirmed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Setup(@NotNull String secret, @NotNull String uri, @NotNull String sealed) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Setup {
            Objects.requireNonNull(secret, "secret");
            Objects.requireNonNull(uri, "uri");
            Objects.requireNonNull(sealed, "sealed");
        }

        /**
         * Returns the setup without its secret.
         *
         * @return a text that hides the secret
         */
        @NotNull
        @Override
        public String toString() {
            return "Setup[secret hidden]";
        }
    }
}
