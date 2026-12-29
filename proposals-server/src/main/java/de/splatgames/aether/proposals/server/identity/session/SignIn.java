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

package de.splatgames.aether.proposals.server.identity.session;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.secondfactor.Passkeys;
import de.splatgames.aether.proposals.server.identity.secondfactor.RecoveryCodes;
import de.splatgames.aether.proposals.server.identity.secondfactor.TotpFactor;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.throttle.Rate;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * The steps of signing a browser in, and confirming later that it is still the same person.
 *
 * <h2>Steps</h2>
 * <ol>
 *   <li>The first step: a password ({@link #password}), a passkey on its own ({@link #passkey}), or a sign-in
 *       provider, which calls {@link #afterFirstStep}.</li>
 *   <li>An account with an authenticator app or a passkey then needs its second factor within
 *       {@link #STEP_LIFETIME}: a code of the app ({@link #totp}), a recovery code ({@link #recoveryCode}) or a
 *       passkey of the account. A passkey as first step is complete on its own: it requires user verification.</li>
 *   <li>The finished sign-in gets a new session ({@link BrowserSession#signIn}).</li>
 * </ol>
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>A refusal never tells whether the account exists, is disabled or has no password.</li>
 *   <li>Every failure counts in {@link SignInThrottle}; a wait is answered with {@code 429} and {@code Retry-After},
 *       without checking the secret. Only a finished sign-in clears counts.</li>
 *   <li>A waiting sign-in ends after {@value #MAX_FAILURES} wrong second factors, after {@link #STEP_LIFETIME}, or
 *       when the account's password changes or the account is disabled meanwhile.</li>
 *   <li>Every success and failure is in the security log; failures are logged in a transaction of their own, so
 *       they stay when the request is refused.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class SignIn {

    /**
     * How long a sign-in waits for its second factor.
     */
    @NotNull
    public static final Duration STEP_LIFETIME = Duration.ofMinutes(5);

    /**
     * The wrong second factors after which a waiting sign-in ends.
     */
    public static final int MAX_FAILURES = 5;

    /**
     * How often passkey sign-ins may be started, each of which keeps its options in a session: 60 at speed per
     * address, then one every 20 seconds; 600 at speed from everywhere, then ten a second. A session made for a start
     * lives {@link #STEP_LIFETIME} without a request, so unfinished starts leave few rows.
     */
    @NotNull
    public static final Rate PASSKEY_STARTS = new Rate("passkey-start", 60, Duration.ofSeconds(20), 600,
            Duration.ofMillis(100));

    /**
     * The session attribute of the options of a passkey sign-in.
     */
    @NotNull
    private static final String SIGN_IN_OPTIONS = "proposals.signIn.passkeyOptions";

    /**
     * The session attribute of the options of a passkey confirmation.
     */
    @NotNull
    private static final String CONFIRM_OPTIONS = "proposals.signIn.confirmOptions";

    /**
     * Checks passwords against the accounts.
     */
    @NotNull
    private final AuthenticationManager authentication;

    /**
     * Checks a password directly, for a confirmation.
     */
    @NotNull
    private final PasswordEncoder encoder;

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows accounts;

    /**
     * The authenticator apps.
     */
    @NotNull
    private final TotpFactor totp;

    /**
     * The recovery codes.
     */
    @NotNull
    private final RecoveryCodes codes;

    /**
     * The passkeys.
     */
    @NotNull
    private final Passkeys passkeys;

    /**
     * The session's sign-in state.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Slows down guessing.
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
     * @param authentication checks passwords against the accounts
     * @param encoder        checks a password directly
     * @param accounts       the accounts
     * @param totp           the authenticator apps
     * @param codes          the recovery codes
     * @param passkeys       the passkeys
     * @param browser        the session's sign-in state
     * @param throttle       slows down guessing
     * @param events         the security log
     * @param clock          the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public SignIn(@NotNull final AuthenticationManager authentication,
                  @NotNull final PasswordEncoder encoder,
                  @NotNull final AccountRows accounts,
                  @NotNull final TotpFactor totp,
                  @NotNull final RecoveryCodes codes,
                  @NotNull final Passkeys passkeys,
                  @NotNull final BrowserSession browser,
                  @NotNull final SignInThrottle throttle,
                  @NotNull final SecurityEvents events,
                  @NotNull final Clock clock) {
        this.authentication = Objects.requireNonNull(authentication, "authentication");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.totp = Objects.requireNonNull(totp, "totp");
        this.codes = Objects.requireNonNull(codes, "codes");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Takes the password step.
     *
     * @param login    the username or the e-mail address
     * @param password the password
     * @param request  the request
     * @param response the response
     * @return the signed-in account, or the second step it waits for
     * @throws ApiException with status 401 if the login or the password is wrong or the account is disabled, 429
     *                      during a wait
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public Outcome password(@Nullable final String login,
                            @Nullable final String password,
                            @NotNull final HttpServletRequest request,
                            @NotNull final HttpServletResponse response) {
        final String name = Objects.requireNonNullElse(login, "").strip();
        final String address = request.getRemoteAddr();
        final Account known = name.isEmpty() ? null : this.accounts.findByLogin(name).orElse(null);
        final String key = known == null ? name : known.username();
        final Duration wait = this.throttle.wait(key, address);
        if (!wait.isZero()) {
            if (this.throttle.firstRefusal("password", key, address)) {
                this.events.event(SecurityEventKind.SIGN_IN_THROTTLED).subject(known).detail("method", "password")
                        .detail("retryAfterSeconds", Math.max(1, wait.plusMillis(999).toSeconds())).recordAlone();
            }
            throw ApiException.tooManyRequests("Too many failed sign-ins; try again in "
                    + SignInThrottle.words(wait), wait);
        }
        try {
            this.authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(name,
                    Objects.requireNonNullElse(password, "")));
        } catch (final AuthenticationException exception) {
            this.throttle.failed(key, address);
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(known).detail("method", "password")
                    .recordAlone();
            throw ApiException.unauthorized("The username or the password is wrong, or the account is disabled");
        }
        final Account account = this.accounts.findByLogin(name)
                .orElseThrow(() -> ApiException.unauthorized("The account no longer exists"));
        final Optional<SignInStep> step = this.afterFirstStep(account, PendingSignIn.PASSWORD, null, request,
                response);
        return new Outcome(step.isPresent() ? null : account, step.orElse(null));
    }

    /**
     * Continues after a first step: signs in at once, or waits for the second factor.
     *
     * @param account  the account whose first step passed
     * @param first    {@link PendingSignIn#PASSWORD} or {@link PendingSignIn#PROVIDER}
     * @param provider the provider's key for a provider sign-in, else {@code null}
     * @param request  the request
     * @param response the response
     * @return the second step, or empty if the browser is signed in now
     * @throws ApiException with status 409 and {@link ProblemType#PASSKEYS_UNAVAILABLE} if the account's only second
     *                      factor is a passkey and passkeys cannot be checked
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public Optional<SignInStep> afterFirstStep(@NotNull final Account account,
                                               @NotNull final String first,
                                               @Nullable final String provider,
                                               @NotNull final HttpServletRequest request,
                                               @NotNull final HttpServletResponse response) {
        final List<String> methods = this.methods(account);
        if (methods.isEmpty()) {
            if (this.passkeys.count(account) > 0) {
                // Fail closed: a second factor that cannot be checked is never skipped.
                this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(account).detail("method", first)
                        .detail("reason", "passkeys-unavailable").record();
                throw ApiException.conflict(ProblemType.PASSKEYS_UNAVAILABLE, "This account signs in with a passkey "
                        + "as its second step, and passkeys cannot be checked while the instance has no public "
                        + "address; ask an administrator to set PROPOSALS_PUBLIC_ADDRESS");
            }
            this.finish(account, first, provider, request, response);
            return Optional.empty();
        }
        final PendingSignIn pending = new PendingSignIn(account.id(), account.username(), fingerprint(account), first,
                provider, this.clock.instant().plus(STEP_LIFETIME), 0);
        this.browser.startPending(pending, request, response);
        this.events.event(SecurityEventKind.SIGN_IN_SECOND_STEP).self(account).detail("method", first)
                .detail("provider", provider).record();
        return Optional.of(new SignInStep(methods, account.username(), account.displayName(), pending.expiresAt()));
    }

    /**
     * Signs the browser in to an account it just created, through a confirmation or an invitation link: a new account
     * has no second factor, and the link proved the address.
     *
     * @param account  the new account
     * @param method   how it was created, for the security log
     * @param request  the request
     * @param response the response
     */
    @Transactional
    public void newAccount(@NotNull final Account account,
                           @NotNull final String method,
                           @NotNull final HttpServletRequest request,
                           @NotNull final HttpServletResponse response) {
        this.finish(account, method, null, request, response);
    }

    /**
     * Returns the second step the browser's session waits for.
     *
     * @param request the request
     * @return the step, or empty if none waits or it expired
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<SignInStep> pending(@NotNull final HttpServletRequest request) {
        return this.browser.pending(request).filter(pending -> this.clock.instant().isBefore(pending.expiresAt()))
                .flatMap(pending -> this.accounts.findById(pending.accountId()).map(account -> new SignInStep(
                        this.methods(account), account.username(), account.displayName(), pending.expiresAt())));
    }

    /**
     * Takes the second step with a code of the authenticator app.
     *
     * @param code     the code
     * @param request  the request
     * @param response the response
     * @return the signed-in account
     * @throws ApiException with status 401 if the code is wrong or used, 409 if no sign-in waits, 410 with
     *                      {@link ProblemType#SIGN_IN_EXPIRED} if it expired or ended, 429 during a wait
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public Account totp(@Nullable final String code,
                        @NotNull final HttpServletRequest request,
                        @NotNull final HttpServletResponse response) {
        final PendingSignIn pending = this.requirePending(request);
        final Account account = this.account(pending, request);
        this.requireNoWait(pending, request, "totp", account);
        if (code == null || !this.totp.verify(account, code)) {
            throw this.failed(pending, account, "totp", request, "That code is not right, or it was used already. "
                    + "Use the code your app shows now");
        }
        this.finish(account, pending.first() + "+totp", pending.provider(), request, response);
        return account;
    }

    /**
     * Takes the second step with a recovery code.
     *
     * @param code     the recovery code
     * @param request  the request
     * @param response the response
     * @return the signed-in account
     * @throws ApiException with status 401 if the code is wrong or used, 409 if no sign-in waits, 410 with
     *                      {@link ProblemType#SIGN_IN_EXPIRED} if it expired or ended, 429 during a wait
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public Account recoveryCode(@Nullable final String code,
                                @NotNull final HttpServletRequest request,
                                @NotNull final HttpServletResponse response) {
        final PendingSignIn pending = this.requirePending(request);
        final Account account = this.account(pending, request);
        this.requireNoWait(pending, request, "recovery-code", account);
        if (code == null || !this.codes.use(account, code)) {
            throw this.failed(pending, account, "recovery-code", request, "That recovery code is not right, or it "
                    + "was used already");
        }
        this.finish(account, pending.first() + "+recovery-code", pending.provider(), request, response);
        this.events.event(SecurityEventKind.RECOVERY_CODE_USED).self(account)
                .detail("left", this.codes.count(account).left()).record();
        return account;
    }

    /**
     * Starts a passkey sign-in: as the first step when no sign-in waits, else as the second factor of the waiting one.
     *
     * @param request the request
     * @return the options for {@code navigator.credentials.get}
     * @throws ApiException with status 409 if the instance has no public address, 429 if too many passkey sign-ins
     *                      were started from the address or from everywhere
     */
    @NotNull
    @Transactional(readOnly = true)
    public JsonNode passkeyOptions(@NotNull final HttpServletRequest request) {
        final Duration wait = this.throttle.spend(PASSKEY_STARTS, request.getRemoteAddr());
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many passkey sign-ins started from here; try again in "
                    + SignInThrottle.words(wait), wait);
        }
        final Optional<PendingSignIn> pending = this.livePending(request);
        final Account account = pending.isEmpty() ? null : this.account(pending.get(), request);
        final PublicKeyCredentialRequestOptions options = this.passkeys.requestOptions(account);
        this.browser.keepBriefly(request, SIGN_IN_OPTIONS, options, STEP_LIFETIME);
        return this.passkeys.toJson(options);
    }

    /**
     * Finishes a passkey sign-in.
     *
     * @param body     the browser's answer
     * @param request  the request
     * @param response the response
     * @return the signed-in account
     * @throws ApiException with status 401 if the passkey is unknown, does not check out, belongs to another account
     *                      than the waiting sign-in, or its account is disabled; 409 if no passkey sign-in was
     *                      started; 429 during a wait
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public Account passkey(@NotNull final JsonNode body,
                           @NotNull final HttpServletRequest request,
                           @NotNull final HttpServletResponse response) {
        final String address = request.getRemoteAddr();
        final Duration wait = this.throttle.passkeyWait(address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many failed passkey sign-ins from here; try again in "
                    + SignInThrottle.words(wait), wait);
        }
        final PublicKeyCredentialRequestOptions options = this.browser.take(request, SIGN_IN_OPTIONS,
                PublicKeyCredentialRequestOptions.class).orElseThrow(() -> ApiException.conflict("Start the passkey "
                        + "sign-in again"));
        final Optional<PendingSignIn> pending = this.livePending(request);
        final Account account;
        try {
            account = this.passkeys.authenticate(options, body);
        } catch (final ApiException refused) {
            this.throttle.passkeyFailed(address);
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).detail("method", "passkey").recordAlone();
            throw refused;
        }
        if (pending.isPresent() && !pending.get().accountId().equals(account.id())) {
            this.throttle.passkeyFailed(address);
            throw ApiException.unauthorized("This passkey belongs to another account; use one of yours");
        }
        if (!account.active()) {
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(account).detail("method", "passkey")
                    .recordAlone();
            throw ApiException.unauthorized("The username or the password is wrong, or the account is disabled");
        }
        if (pending.isPresent()) {
            this.account(pending.get(), request);
        }
        this.finish(account, pending.map(waiting -> waiting.first() + "+passkey").orElse("passkey"),
                pending.map(PendingSignIn::provider).orElse(null), request, response);
        return account;
    }

    /**
     * Confirms that the signed-in person is still who signed in, with the password or a code of the authenticator
     * app, before a sensitive change.
     *
     * @param account  the signed-in account
     * @param password the password, or {@code null}
     * @param code     a code of the authenticator app, or {@code null}
     * @param request  the request
     * @throws ApiException with status 401 if the password or code is wrong, 422 if neither is sent, 429 during a wait
     */
    @Transactional(noRollbackFor = ApiException.class)
    public void confirm(@NotNull final Account account,
                        @Nullable final String password,
                        @Nullable final String code,
                        @NotNull final HttpServletRequest request) {
        final String address = request.getRemoteAddr();
        final Duration wait = this.throttle.wait(account.username(), address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many wrong attempts; try again in " + SignInThrottle.words(wait),
                    wait);
        }
        final String method;
        if (password != null && !password.isEmpty()) {
            if (account.passwordHash() == null || !this.encoder.matches(password, account.passwordHash())) {
                throw this.confirmFailed(account, address, "password", "That password is not right");
            }
            method = "password";
        } else if (code != null && !code.isBlank()) {
            final Duration codeWait = this.throttle.secondFactorAttempt(account.username(), "totp");
            if (!codeWait.isZero()) {
                throw ApiException.tooManyRequests("Too many wrong codes; try again in "
                        + SignInThrottle.words(codeWait), codeWait);
            }
            if (!this.totp.verify(account, code)) {
                throw this.confirmFailed(account, address, "totp", "That code is not right, or it was used already");
            }
            method = "totp";
        } else {
            throw ApiException.invalid("Send your password or a code of your authenticator app");
        }
        this.throttle.succeeded(account.username(), address);
        this.browser.confirmed(request);
        this.events.event(SecurityEventKind.SIGN_IN_CONFIRMED).self(account).detail("method", method).record();
    }

    /**
     * Starts a confirmation with a passkey.
     *
     * @param account the signed-in account
     * @param request the request
     * @return the options for {@code navigator.credentials.get}
     */
    @NotNull
    @Transactional(readOnly = true)
    public JsonNode confirmOptions(@NotNull final Account account, @NotNull final HttpServletRequest request) {
        final PublicKeyCredentialRequestOptions options = this.passkeys.requestOptions(account);
        this.browser.keep(request, CONFIRM_OPTIONS, options);
        return this.passkeys.toJson(options);
    }

    /**
     * Finishes a confirmation with a passkey.
     *
     * @param account the signed-in account
     * @param body    the browser's answer
     * @param request the request
     * @throws ApiException with status 401 if the passkey is unknown, does not check out or belongs to another
     *                      account; 409 if no confirmation was started
     */
    @Transactional(noRollbackFor = ApiException.class)
    public void confirmPasskey(@NotNull final Account account,
                               @NotNull final JsonNode body,
                               @NotNull final HttpServletRequest request) {
        final PublicKeyCredentialRequestOptions options = this.browser.take(request, CONFIRM_OPTIONS,
                PublicKeyCredentialRequestOptions.class).orElseThrow(() -> ApiException.conflict("Start the "
                        + "confirmation again"));
        final Account owner;
        try {
            owner = this.passkeys.authenticate(options, body);
        } catch (final ApiException refused) {
            this.throttle.passkeyFailed(request.getRemoteAddr());
            throw refused;
        }
        if (!owner.id().equals(account.id())) {
            this.throttle.passkeyFailed(request.getRemoteAddr());
            throw ApiException.unauthorized("This passkey belongs to another account; use one of yours");
        }
        this.browser.confirmed(request);
        this.events.event(SecurityEventKind.SIGN_IN_CONFIRMED).self(account).detail("method", "passkey").record();
    }

    /**
     * Signs the browser out.
     *
     * @param account the signed-in account, or {@code null} if nobody is signed in
     * @param request the request
     */
    @Transactional
    public void signOut(@Nullable final Account account, @NotNull final HttpServletRequest request) {
        this.browser.signOut(request);
        if (account != null) {
            this.events.event(SecurityEventKind.SIGNED_OUT).self(account).record();
        }
    }

    /**
     * Returns the second factors an account can use.
     *
     * @param account the account
     * @return {@code totp} and {@code recovery-code} with an authenticator app, {@code passkey} with a passkey; empty
     *         if the account has no second factor
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<String> methods(@NotNull final Account account) {
        final List<String> methods = new ArrayList<>(3);
        if (this.totp.enabled(account)) {
            methods.add("totp");
            methods.add("recovery-code");
        }
        if (this.passkeys.available() && this.passkeys.count(account) > 0) {
            methods.add("passkey");
        }
        return List.copyOf(methods);
    }

    /**
     * Signs the browser in and records it.
     *
     * @param account  the account
     * @param method   how, for the log
     * @param provider the provider's key, or {@code null}
     * @param request  the request
     * @param response the response
     */
    private void finish(@NotNull final Account account,
                        @NotNull final String method,
                        @Nullable final String provider,
                        @NotNull final HttpServletRequest request,
                        @NotNull final HttpServletResponse response) {
        this.browser.signIn(account, request, response);
        this.throttle.succeeded(account.username(), request.getRemoteAddr());
        this.accounts.recordSignIn(account.id(), this.clock.instant());
        this.events.event(SecurityEventKind.SIGN_IN_SUCCEEDED).self(account).detail("method", method)
                .detail("provider", provider).record();
    }

    /**
     * Returns the waiting sign-in if it has not expired, dropping an expired one.
     *
     * @param request the request
     * @return the sign-in, or empty
     */
    @NotNull
    private Optional<PendingSignIn> livePending(@NotNull final HttpServletRequest request) {
        final Optional<PendingSignIn> pending = this.browser.pending(request);
        if (pending.isPresent() && !this.clock.instant().isBefore(pending.get().expiresAt())) {
            this.browser.updatePending(null, request);
            return Optional.empty();
        }
        return pending;
    }

    /**
     * Returns the waiting sign-in or refuses the request.
     *
     * @param request the request
     * @return the sign-in, not expired
     * @throws ApiException with status 409 if none waits, 410 if it expired
     */
    @NotNull
    private PendingSignIn requirePending(@NotNull final HttpServletRequest request) {
        final PendingSignIn pending = this.browser.pending(request).orElseThrow(() -> ApiException.conflict(
                "No sign-in waits for this step; sign in with your password first"));
        if (!this.clock.instant().isBefore(pending.expiresAt())) {
            this.browser.updatePending(null, request);
            throw ApiException.gone(ProblemType.SIGN_IN_EXPIRED, "The sign-in took too long; sign in again");
        }
        return pending;
    }

    /**
     * Reads the account of a waiting sign-in and checks it did not change meanwhile.
     *
     * @param pending the sign-in
     * @param request the request
     * @return the account
     * @throws ApiException with status 410 if the sign-in expired, or the account was disabled or got another password
     */
    @NotNull
    private Account account(@NotNull final PendingSignIn pending, @NotNull final HttpServletRequest request) {
        if (!this.clock.instant().isBefore(pending.expiresAt())) {
            this.browser.updatePending(null, request);
            throw ApiException.gone(ProblemType.SIGN_IN_EXPIRED, "The sign-in took too long; sign in again");
        }
        final Optional<Account> account = this.accounts.findById(pending.accountId()).filter(Account::active)
                .filter(found -> fingerprint(found).equals(pending.fingerprint()));
        if (account.isEmpty()) {
            this.browser.updatePending(null, request);
            throw ApiException.gone(ProblemType.SIGN_IN_EXPIRED, "The account changed while signing in; sign in "
                    + "again");
        }
        return account.get();
    }

    /**
     * Refuses a second factor during a wait of its method, and counts the attempt otherwise.
     *
     * @param pending the sign-in
     * @param request the request
     * @param method  the second factor, counted on its own and named in the log
     * @param account the account
     * @throws ApiException with status 429 during a wait
     */
    private void requireNoWait(@NotNull final PendingSignIn pending,
                               @NotNull final HttpServletRequest request,
                               @NotNull final String method,
                               @NotNull final Account account) {
        // Only the method's own count: a wait for one second factor never holds back another, nor the password.
        final Duration wait = this.throttle.secondFactorAttempt(pending.username(), method);
        if (!wait.isZero()) {
            if (this.throttle.firstRefusal(method, pending.username(), request.getRemoteAddr())) {
                this.events.event(SecurityEventKind.SIGN_IN_THROTTLED).subject(account).detail("method", method)
                        .detail("retryAfterSeconds", Math.max(1, wait.plusMillis(999).toSeconds())).record();
            }
            throw ApiException.tooManyRequests("Too many wrong codes; try again in " + SignInThrottle.words(wait),
                    wait);
        }
    }

    /**
     * Counts and logs a wrong second factor and returns the refusal.
     *
     * @param pending the sign-in
     * @param account the account
     * @param method  the second factor
     * @param request the request
     * @param detail  the refusal's sentence
     * @return the refusal: 401, or 410 once the sign-in ends
     */
    @NotNull
    private ApiException failed(@NotNull final PendingSignIn pending,
                                @NotNull final Account account,
                                @NotNull final String method,
                                @NotNull final HttpServletRequest request,
                                @NotNull final String detail) {
        // The attempt was counted for the method before its code was checked.
        // In the caller's transaction, which commits on the refusal: a transaction of its own would take a second
        // connection while this one may hold the lock on the account's codes.
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(account).detail("method", method).record();
        final PendingSignIn next = pending.failed();
        if (next.failures() >= MAX_FAILURES) {
            this.browser.updatePending(null, request);
            return ApiException.gone(ProblemType.SIGN_IN_EXPIRED, "Too many wrong codes; sign in again");
        }
        this.browser.updatePending(next, request);
        return ApiException.unauthorized(detail);
    }

    /**
     * Counts and logs a failed confirmation and returns the refusal.
     *
     * @param account the account
     * @param address the client's address
     * @param method  how it tried
     * @param detail  the refusal's sentence
     * @return the refusal, 401
     */
    @NotNull
    private ApiException confirmFailed(@NotNull final Account account,
                                       @Nullable final String address,
                                       @NotNull final String method,
                                       @NotNull final String detail) {
        if ("password".equals(method)) {
            // A code was counted for its method before it was checked.
            this.throttle.failed(account.username(), address);
        }
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(account).detail("method", method)
                .detail("purpose", "confirm").record();
        return ApiException.unauthorized(detail);
    }

    /**
     * Returns a digest of an account's password hash, to notice a changed password during a sign-in.
     *
     * @param account the account
     * @return the SHA-256 of the hash in hex, or {@code -} for an account without a password
     */
    @NotNull
    static String fingerprint(@NotNull final Account account) {
        final String hash = account.passwordHash();
        if (hash == null) {
            return "-";
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(hash.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", exception);
        }
    }

    /**
     * The outcome of a first step: exactly one of the two is set.
     *
     * @param account the signed-in account, or {@code null} if a second step waits
     * @param step    the second step, or {@code null} if the browser is signed in
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Outcome(@Nullable Account account, @Nullable SignInStep step) {

        /**
         * Checks that exactly one component is set.
         *
         * @throws IllegalArgumentException if both or neither are set
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Outcome {
            if ((account == null) == (step == null)) {
                throw new IllegalArgumentException("Exactly one of account and step is set");
            }
        }
    }
}
