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

package de.splatgames.aether.proposals.server.identity.registration;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountRules;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.NewAccount;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Self-registration with e-mail confirmation.
 *
 * <h2>Flow</h2>
 * <ol>
 *   <li>{@link #register} checks the values, stores a pending registration with a hashed password and the hash of a
 *       secret token, and mails the link {@code <public address>/confirm-registration#<token>}. The answer is the same
 *       for every address; an address that has an account already gets a mail saying so instead of a link.</li>
 *   <li>{@link #confirm} opens the link: the account is created with the confirmed address, and the browser is signed
 *       in by the caller.</li>
 * </ol>
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>An unconfirmed address holds no account and no username.</li>
 *   <li>A token works once and only until it expires ({@link #LIFETIME}); a newer registration for the same address
 *       replaces the older one, so the last mail sent is the one that works.</li>
 *   <li>One address names at most one account, also when two registrations for it are confirmed at the same time: the
 *       database's unique constraint decides, and the loser gets {@code 409}.</li>
 *   <li>A confirmation that is refused, for example because the username was taken meanwhile, leaves the registration
 *       unused, so the person can confirm again with another username.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Registrations {

    /**
     * How long a confirmation link works.
     */
    @NotNull
    public static final Duration LIFETIME = Duration.ofHours(24);

    /**
     * The path of the page that opens a confirmation link, below the public address; the token follows after
     * {@code #}, so it never reaches a server log or a {@code Referer}.
     */
    @NotNull
    public static final String CONFIRM_PATH = "/confirm-registration";

    /**
     * The path of the sign-in page, below the public address.
     */
    @NotNull
    public static final String SIGN_IN_PATH = "/sign-in";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The accounts, read.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * Creates the accounts.
     */
    @NotNull
    private final Accounts accounts;

    /**
     * Hashes the passwords of pending registrations.
     */
    @NotNull
    private final PasswordEncoder encoder;

    /**
     * Knows the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The mode and the mailer.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * Holds back floods from one address.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param jdbc         the database
     * @param rows         the accounts, read
     * @param accounts     creates the accounts
     * @param encoder      hashes the passwords of pending registrations
     * @param settings     knows the public address
     * @param registration the mode and the mailer
     * @param throttle     holds back floods from one address
     * @param events       the security log
     * @param clock        the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public Registrations(@NotNull final JdbcClient jdbc,
                         @NotNull final AccountRows rows,
                         @NotNull final Accounts accounts,
                         @NotNull final PasswordEncoder encoder,
                         @NotNull final InstanceSettings settings,
                         @NotNull final RegistrationSettings registration,
                         @NotNull final SignInThrottle throttle,
                         @NotNull final SecurityEvents events,
                         @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Stores a registration and mails its confirmation link.
     *
     * @param request what the person sent
     * @param address the client's address, for the throttle
     * @throws ApiException with status 403 and {@link ProblemType#REGISTRATION_CLOSED} if self-registration is off,
     *                      409 with {@link ProblemType#MAIL_UNAVAILABLE} or
     *                      {@link ProblemType#PUBLIC_ADDRESS_MISSING} if the instance cannot send the link, 409 with
     *                      {@link ProblemType#USERNAME_TAKEN} if an account has the username, 422 if a value breaks a
     *                      rule, 429 after too many registrations from the address
     */
    @Transactional
    public void register(@NotNull final Request request, @Nullable final String address) {
        Objects.requireNonNull(request, "request");
        if (this.registration.mode() != RegistrationMode.OPEN) {
            throw ApiException.forbidden(ProblemType.REGISTRATION_CLOSED, "This instance takes no registrations; "
                    + "ask an administrator for an invitation");
        }
        final ConfirmationMailer mailer = this.registration.requireMailer();
        final URI base = this.settings.requirePublicAddress("Confirmation links");
        final String email = AccountRules.requireEmail(request.email());
        final String username = AccountRules.requireUsername(request.username());
        final String displayName = AccountRules.requireDisplayName(request.displayName() == null
                || request.displayName().isBlank() ? username : request.displayName());
        final String password = AccountRules.requirePassword(request.password(), username);
        final Duration wait = this.throttle.request("registration", address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many registrations from here; try again in "
                    + SignInThrottle.words(wait), wait);
        }
        // The username is checked before anything depends on the address, so a taken username gets the same answer
        // whether or not the address has an account.
        if (this.rows.usernameTaken(username)) {
            throw ApiException.conflict(ProblemType.USERNAME_TAKEN, "The username " + username + " is taken; choose "
                    + "another one");
        }
        // Hashed before anything depends on the address, so the answer takes as long whether or not it has an account.
        final String passwordHash = this.encoder.encode(password);
        this.lockAddress(email);
        final Instant now = this.clock.instant();
        final Optional<Account> existing = this.rows.findByEmail(email);
        if (existing.isPresent()) {
            mailer.send(new ConfirmationMail(ConfirmationMail.Kind.ACCOUNT_EXISTS, email,
                    URI.create(base + SIGN_IN_PATH), now, request.language()));
            this.events.event(SecurityEventKind.REGISTRATION_REQUESTED).subject(existing.get())
                    .detail("existing", true).record();
            return;
        }
        this.jdbc.sql("DELETE FROM registration WHERE email = ? AND used_at IS NULL").param(email).update();
        final String token = LinkTokens.newToken();
        final Instant expires = now.plus(LIFETIME);
        this.jdbc.sql("INSERT INTO registration (id, email, username, display_name, password_hash, token_hash, "
                        + "created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .param(UUID.randomUUID()).param(email).param(username).param(displayName)
                .param(passwordHash).param(LinkTokens.hash(token)).param(Timestamp.from(now))
                .param(Timestamp.from(expires)).update();
        mailer.send(new ConfirmationMail(ConfirmationMail.Kind.CONFIRM_REGISTRATION, email,
                URI.create(base + CONFIRM_PATH + "#" + token), expires, request.language()));
        this.events.event(SecurityEventKind.REGISTRATION_REQUESTED).detail("existing", false).record();
    }

    /**
     * Confirms a registration: creates its account.
     *
     * <p>The link proves the address, the password proves the person: only who chose the password at the registration
     * can confirm it, so a link that reaches somebody else, or an address somebody registered in another person's
     * name, never signs anybody in.
     *
     * @param token    the token of the link
     * @param username another username than the registered one, after it was taken meanwhile; {@code null} to keep it
     * @param password the password chosen at the registration
     * @param address  the client's address, for the throttle
     * @return the new account
     * @throws ApiException with status 403 and {@link ProblemType#WRONG_PASSWORD} if the password is not the one chosen
     *                      at the registration (the link keeps working), 429 after too many confirmations from the
     *                      client, 403 with {@link ProblemType#REGISTRATION_CLOSED} if self-registration was turned
     *                      off meanwhile, 404 with {@link ProblemType#LINK_UNKNOWN}, 410 with
     *                      {@link ProblemType#LINK_USED} or {@link ProblemType#LINK_EXPIRED} for a link that does not
     *                      work, 409 with {@link ProblemType#USERNAME_TAKEN} or {@link ProblemType#EMAIL_TAKEN} if the
     *                      username or the address got an account meanwhile
     */
    @NotNull
    @Transactional
    public Account confirm(@Nullable final String token,
                           @Nullable final String username,
                           @Nullable final String password,
                           @Nullable final String address) {
        final Duration wait = this.throttle.request("registration-confirmation", address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many confirmations from here; try again in "
                    + SignInThrottle.words(wait), wait);
        }
        final Pending pending = this.jdbc.sql("SELECT id, email, username, display_name, password_hash, expires_at, "
                        + "used_at FROM registration WHERE token_hash = ? FOR UPDATE").param(LinkTokens.hash(token))
                .query((row, number) -> new Pending(row.getObject("id", UUID.class), row.getString("email"),
                        row.getString("username"), row.getString("display_name"), row.getString("password_hash"),
                        row.getTimestamp("expires_at").toInstant(), row.getTimestamp("used_at") != null))
                .optional().orElseThrow(() -> ApiException.notFound(ProblemType.LINK_UNKNOWN, "This confirmation "
                        + "link is not known; it may be cut off, or a newer registration replaced it"));
        if (pending.used()) {
            throw ApiException.gone(ProblemType.LINK_USED, "This confirmation link was used already; sign in");
        }
        if (!this.clock.instant().isBefore(pending.expiresAt())) {
            throw ApiException.gone(ProblemType.LINK_EXPIRED, "This confirmation link has expired; register again");
        }
        if (password == null || !this.encoder.matches(password, pending.passwordHash())) {
            throw ApiException.forbidden(ProblemType.WRONG_PASSWORD, "Enter the password you chose when you "
                    + "registered");
        }
        if (this.registration.mode() != RegistrationMode.OPEN) {
            throw ApiException.forbidden(ProblemType.REGISTRATION_CLOSED, "This instance takes no registrations "
                    + "any more; ask an administrator for an invitation");
        }
        final String chosen = username == null || username.isBlank() ? pending.username()
                : username.strip().toLowerCase(Locale.ROOT);
        final Account account = this.accounts.create(new NewAccount(chosen, pending.displayName(), pending.email(),
                null, pending.passwordHash(), InstanceRole.MEMBER, "registration"));
        final int used = this.jdbc.sql("UPDATE registration SET used_at = ? WHERE id = ? AND used_at IS NULL")
                .param(Timestamp.from(this.clock.instant())).param(pending.id()).update();
        if (used != 1) {
            throw new IllegalStateException("The locked registration " + pending.id() + " was used meanwhile");
        }
        return account;
    }

    /**
     * Serializes the registrations of one address until the transaction ends.
     *
     * @param email the address
     */
    private void lockAddress(@NotNull final String email) {
        this.jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param("registration:" + email)
                .query((row, number) -> Boolean.TRUE).single();
    }

    /**
     * What a person sends to register.
     *
     * @param email       the address to confirm
     * @param username    the username
     * @param displayName the display name, or {@code null} for the username
     * @param password    the password
     * @param language    the language of the mail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Request(@Nullable String email,
                          @Nullable String username,
                          @Nullable String displayName,
                          @Nullable String password,
                          @NotNull Locale language) {

        /**
         * Checks the language.
         *
         * @throws NullPointerException if {@code language} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Request {
            Objects.requireNonNull(language, "language");
        }

        /**
         * Returns the request without the password.
         *
         * @return the address and the username
         */
        @NotNull
        @Override
        public String toString() {
            return "Registrations.Request[" + this.email + ", " + this.username + "]";
        }
    }

    /**
     * A stored registration.
     *
     * @param id           the row
     * @param email        the address
     * @param username     the username
     * @param displayName  the display name
     * @param passwordHash the hashed password
     * @param expiresAt    when the link expires
     * @param used         whether it was confirmed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pending(@NotNull UUID id,
                           @NotNull String email,
                           @NotNull String username,
                           @NotNull String displayName,
                           @NotNull String passwordHash,
                           @NotNull Instant expiresAt,
                           boolean used) {
    }
}
