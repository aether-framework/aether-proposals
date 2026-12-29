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

package de.splatgames.aether.proposals.server.identity.setup;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.NewAccount;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The first run of an instance: creating its first administrator, and naming the instance and choosing how new
 * accounts come about in the same step.
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>The setup works only while the instance has no account. Two setups at the same time cannot both succeed: the
 *       setup holds the lock {@value InstanceSettings#SETUP_LOCK} from its check to its commit.</li>
 *   <li>The setup always needs a token, so nobody who merely finds a fresh instance on the network can take it over:
 *       the value of {@value #TOKEN_PROPERTY}, or, when that is empty, a token the server draws at start and writes
 *       to its log once, while it waits for its setup. A drawn token holds for this start only. Guesses are throttled
 *       per address, and a set-up instance answers before the token is checked.</li>
 *   <li>The setup is one transaction: the administrator, the public address, the instance's name and the registration
 *       mode are stored together or not at all. A value that breaks a rule leaves the instance waiting for its
 *       setup.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Setup {

    /**
     * The property with the token a setup needs, if any.
     */
    @NotNull
    public static final String TOKEN_PROPERTY = "proposals.setup.token";

    /**
     * The random bytes of a drawn token.
     */
    private static final int DRAWN_TOKEN_BYTES = 24;

    /**
     * The log the start warning goes to.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(Setup.class);

    /**
     * The accounts, read.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * Creates the administrator.
     */
    @NotNull
    private final Accounts accounts;

    /**
     * Holds the lock and stores the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Throttles guesses of the token.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * Tells whether the chosen registration mode can work, which opening it to anyone needs mail for.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * The token a setup needs: the configured one, or one drawn at start.
     */
    @NotNull
    private final String token;

    /**
     * {@code true} if {@link #token} was drawn at start because none is configured.
     */
    private final boolean drawn;

    /**
     * The clock the administrator's first sign-in is stamped with.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param rows     the accounts, read
     * @param accounts creates the administrator
     * @param settings holds the lock and stores the public address
     * @param events   the security log
     * @param throttle     throttles guesses of the token
     * @param registration tells whether the chosen registration mode can work
     * @param clock        stamps the administrator's first sign-in, which the setup is
     * @param token        the token a setup needs, or empty to draw one at start
     * @throws NullPointerException if an argument is {@code null}
     */
    public Setup(@NotNull final AccountRows rows,
                 @NotNull final Accounts accounts,
                 @NotNull final InstanceSettings settings,
                 @NotNull final SecurityEvents events,
                 @NotNull final SignInThrottle throttle,
                 @NotNull final RegistrationSettings registration,
                 @NotNull final Clock clock,
                 @NotNull @Value("${" + TOKEN_PROPERTY + ":}") final String token) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.clock = Objects.requireNonNull(clock, "clock");
        final String configured = Objects.requireNonNull(token, "token").strip();
        this.drawn = configured.isEmpty();
        this.token = this.drawn ? drawToken() : configured;
    }

    /**
     * Draws a token for a server without a configured one.
     *
     * @return {@value #DRAWN_TOKEN_BYTES} random bytes, Base64url without padding
     */
    @NotNull
    private static String drawToken() {
        final byte[] bytes = new byte[DRAWN_TOKEN_BYTES];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Tells whether the instance still needs its setup.
     *
     * @return {@code true} while there is no account
     */
    @Transactional(readOnly = true)
    public boolean required() {
        return !this.rows.any();
    }

    /**
     * Tells whether a setup needs a token. It always does; the answer stays part of the setup's status so clients
     * need not assume it.
     *
     * @return {@code true}
     */
    public boolean tokenRequired() {
        return true;
    }

    /**
     * Tells whether the token was drawn at start, so the person setting up finds it in the server's log instead of in
     * {@code PROPOSALS_SETUP_TOKEN}.
     *
     * @return {@code true} if no token is configured
     */
    public boolean tokenDrawn() {
        return this.drawn;
    }

    /**
     * Creates the first administrator and stores the public address, the instance's name and the registration mode
     * that the request names.
     *
     * <p>A set-up instance says so before the token is looked at, so the answer tells nothing about the token once it
     * no longer matters. Setups that need a token are throttled per address, so the token cannot be guessed.
     *
     * @param request what the setup sends
     * @param client  the client's address, or {@code null} if unknown
     * @return the administrator
     * @throws ApiException with status 403 if the token is missing or wrong, 409 with {@link ProblemType#SETUP_DONE}
     *                      if the instance has an account already, 409 with {@link ProblemType#MAIL_UNAVAILABLE}
     *                      if it opens registration to anyone while the instance cannot send mail, 422 if a value
     *                      breaks a rule, 429 during a wait
     */
    @NotNull
    @Transactional
    public Account run(@NotNull final Request request, @Nullable final String client) {
        Objects.requireNonNull(request, "request");
        if (this.rows.any()) {
            throw ApiException.conflict(ProblemType.SETUP_DONE, "The instance is set up already; sign in instead");
        }
        final Duration wait = this.throttle.request("setup", client);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many setups from here; try again in "
                    + SignInThrottle.words(wait), wait);
        }
        if (request.token() == null || !MessageDigest.isEqual(this.token.getBytes(StandardCharsets.UTF_8),
                request.token().strip().getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.forbidden(this.drawn
                    ? "The setup token is missing or wrong; the server wrote it to its log at start"
                    : "The setup token is missing or wrong; it is the value of PROPOSALS_SETUP_TOKEN on the server");
        }
        if (request.registrationMode() != null) {
            this.registration.requireMailFor(request.registrationMode());
        }
        final String address = request.publicAddress() == null || request.publicAddress().isBlank() ? null
                : InstanceSettings.normalizeAddress(request.publicAddress());
        final String name = request.instanceName() == null ? "" : InstanceName.normalize(request.instanceName());
        this.settings.lock(InstanceSettings.SETUP_LOCK);
        if (this.rows.any()) {
            throw ApiException.conflict(ProblemType.SETUP_DONE, "The instance is set up already; sign in instead");
        }
        final String username = Objects.requireNonNullElse(request.username(), "");
        final Account administrator = this.accounts.create(new NewAccount(username,
                request.displayName() == null || request.displayName().isBlank() ? username : request.displayName(),
                request.email(), Objects.requireNonNullElse(request.password(), ""), null,
                InstanceRole.ADMINISTRATOR, "setup"));
        // The setup signs the administrator in, so it counts as the first sign-in.
        this.rows.recordSignIn(administrator.id(), this.clock.instant());
        if (address != null) {
            this.settings.set(InstanceSettings.PUBLIC_ADDRESS, address, administrator.id());
        }
        if (!name.isEmpty()) {
            this.settings.set(InstanceName.SETTING, name, administrator.id());
        }
        if (request.registrationMode() != null) {
            this.settings.set(RegistrationSettings.MODE, request.registrationMode().name(), administrator.id());
        }
        this.events.event(SecurityEventKind.SETUP_COMPLETED).self(administrator).detail("publicAddress", address)
                .detail("instanceName", name.isEmpty() ? null : name)
                .detail("registrationMode", request.registrationMode()).record();
        return administrator;
    }

    /**
     * Returns the line to log at start that carries the drawn setup token.
     *
     * @return the line, if the instance waits for its setup and no setup token is configured
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<String> startWarning() {
        if (!this.drawn || !this.required()) {
            return Optional.empty();
        }
        return Optional.of("This instance waits for its setup. Open it in the browser and enter this setup token: "
                + this.token + " (it holds until the server stops; set PROPOSALS_SETUP_TOKEN to choose your own).");
    }

    /**
     * Logs {@link #startWarning()} once the server is ready.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warnAtStart() {
        this.startWarning().ifPresent(LOG::warn);
    }

    /**
     * What a setup sends.
     *
     * @param username         the administrator's username
     * @param displayName      the administrator's display name, or {@code null} for the username
     * @param email            the administrator's e-mail address, or {@code null}
     * @param password         the administrator's password
     * @param publicAddress    the address people open the instance at, or {@code null} to set it later
     * @param token            the setup token, if the server asks for one
     * @param instanceName     the instance's name, or {@code null} or blank to leave it unnamed
     * @param registrationMode how new accounts come about, or {@code null} to keep the default (closed)
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Request(@Nullable String username,
                          @Nullable String displayName,
                          @Nullable String email,
                          @Nullable String password,
                          @Nullable String publicAddress,
                          @Nullable String token,
                          @Nullable String instanceName,
                          @Nullable RegistrationMode registrationMode) {

        /**
         * Creates a request that leaves the instance unnamed and the registration mode at its default.
         *
         * @param username      the administrator's username
         * @param displayName   the administrator's display name, or {@code null} for the username
         * @param email         the administrator's e-mail address, or {@code null}
         * @param password      the administrator's password
         * @param publicAddress the address people open the instance at, or {@code null} to set it later
         * @param token         the setup token, if the server asks for one
         */
        public Request(@Nullable final String username,
                       @Nullable final String displayName,
                       @Nullable final String email,
                       @Nullable final String password,
                       @Nullable final String publicAddress,
                       @Nullable final String token) {
            this(username, displayName, email, password, publicAddress, token, null, null);
        }

        /**
         * Returns the request without the password and the token.
         *
         * @return the username and the address
         */
        @NotNull
        @Override
        public String toString() {
            return "Setup.Request[" + this.username + ", " + this.publicAddress + "]";
        }
    }
}
