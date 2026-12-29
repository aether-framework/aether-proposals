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

package de.splatgames.aether.proposals.server.identity.session.web.v1;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountSessions;
import de.splatgames.aether.proposals.server.identity.account.DelegatedAccess;
import de.splatgames.aether.proposals.server.identity.account.AccountView;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.secondfactor.Passkeys;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.identity.session.SignIn;
import de.splatgames.aether.proposals.server.identity.session.SignInStep;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Signs browsers in and out at {@code /api/v1/session}.
 *
 * <p>A password sign-in answers {@code 200} with the account, or {@code 202} with the second step when the account has
 * an authenticator app or a passkey; the endpoints {@code /totp}, {@code /recovery-code} and {@code /passkey} finish
 * it. Either way the browser gets a new session id. Every answer about the session also sets a fresh CSRF cookie. A
 * failed sign-in answers {@code 401} with the same detail whether the account exists or not; too many failures answer
 * {@code 429} with {@code Retry-After}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Session", description = "Signing a browser in and out.")
@RestController
@RequestMapping(path = "/api/v1/session", produces = MediaType.APPLICATION_JSON_VALUE)
public class SessionController {

    /**
     * The steps of a sign-in.
     */
    @NotNull
    private final SignIn signIn;

    /**
     * Names the signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * The session's sign-in state.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Ends sessions.
     */
    @NotNull
    private final AccountSessions sessions;

    /**
     * Reads passkey answers.
     */
    @NotNull
    private final Passkeys passkeys;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the controller.
     *
     * @param signIn   the steps of a sign-in
     * @param current  names the signed-in account
     * @param browser  the session's sign-in state
     * @param sessions ends sessions
     * @param passkeys reads passkey answers
     * @param events   the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public SessionController(@NotNull final SignIn signIn,
                             @NotNull final CurrentAccount current,
                             @NotNull final BrowserSession browser,
                             @NotNull final AccountSessions sessions,
                             @NotNull final Passkeys passkeys,
                             @NotNull final SecurityEvents events) {
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.current = Objects.requireNonNull(current, "current");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Returns the signed-in account, or the second step a sign-in waits for.
     *
     * @param request the request
     * @param csrf    the CSRF token, loaded so its cookie is set
     * @return 200 with the account, 202 with the step
     */
    @NotNull
    @Operation(summary = "Returns the signed-in account", description = "While a sign-in waits for its second step, "
            + "answers 202 with that step instead. Also sets the XSRF-TOKEN cookie.")
    @ApiResponse(responseCode = "200", description = "The signed-in account.",
            content = @Content(schema = @Schema(implementation = AccountView.class)))
    @ApiResponse(responseCode = "202", description = "A sign-in waits for its second step.",
            content = @Content(schema = @Schema(implementation = SignInStep.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping
    public ResponseEntity<Object> current(@NotNull final HttpServletRequest request, @NotNull final CsrfToken csrf) {
        csrf.getToken();
        final Optional<Account> account = this.current.find();
        if (account.isPresent()) {
            return ResponseEntity.ok(this.current.view(account.get()));
        }
        final Optional<SignInStep> step = this.signIn.pending(request);
        if (step.isPresent()) {
            return ResponseEntity.accepted().body(step.get());
        }
        throw ApiException.unauthorized("Nobody is signed in");
    }

    /**
     * Takes the password step of a sign-in.
     *
     * @param body     the login and the password
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so its new cookie is set
     * @return 200 with the account, 202 with the second step
     */
    @NotNull
    @Operation(summary = "Signs a browser in with a password", description = "The login is the username or the "
            + "e-mail address. Starts a session with a new id. When the account has a second factor, the answer is "
            + "202 with the step that is still needed. After a few failed attempts for one account from one address, "
            + "further attempts from there wait, longer with each failure; attempts for the account from elsewhere "
            + "are only slowed down by a few seconds, never locked out. The answer is then 429 with Retry-After.")
    @ApiResponse(responseCode = "200", description = "The signed-in account.",
            content = @Content(schema = @Schema(implementation = AccountView.class)))
    @ApiResponse(responseCode = "202", description = "The password is right; the sign-in waits for its second step.",
            content = @Content(schema = @Schema(implementation = SignInStep.class)))
    @ApiResponse(responseCode = "401", description = "The login or the password is wrong, or the account is "
            + "disabled.")
    @ApiResponse(responseCode = "409", description = "The account's second factor is a passkey, and passkeys cannot "
            + "be checked while the instance has no public address (passkeys-unavailable); nobody is signed in.")
    @ApiResponse(responseCode = "429", description = "Too many failed attempts recently; Retry-After says how many "
            + "seconds to wait.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> password(@NotNull @RequestBody final SessionBodies.PasswordSignIn body,
                                           @NotNull final HttpServletRequest request,
                                           @NotNull final HttpServletResponse response,
                                           @NotNull final CsrfToken csrf) {
        final SignIn.Outcome outcome = this.signIn.password(body.login(), body.password(), request, response);
        csrf.getToken();
        if (outcome.step() != null) {
            return ResponseEntity.accepted().body(outcome.step());
        }
        return ResponseEntity.ok(this.current.view(Objects.requireNonNull(outcome.account())));
    }

    /**
     * Signs the browser out.
     *
     * @param request the request
     * @return 204
     */
    @NotNull
    @Operation(summary = "Signs a browser out", description = "Ends the session; doing it twice changes nothing.")
    @ApiResponse(responseCode = "204", description = "The session is ended.")
    @DeleteMapping
    public ResponseEntity<Void> signOut(@NotNull final HttpServletRequest request) {
        this.signIn.signOut(this.current.find().orElse(null), request);
        return ResponseEntity.noContent().build();
    }

    /**
     * Finishes a sign-in with a code of the authenticator app.
     *
     * @param body     the code
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so its new cookie is set
     * @return the signed-in account
     */
    @NotNull
    @Operation(summary = "Finishes a sign-in with a code of the authenticator app", description = "Each code works "
            + "once. After five wrong codes the sign-in ends and starts over with the password.")
    @ApiResponse(responseCode = "200", description = "The signed-in account.")
    @ApiResponse(responseCode = "401", description = "The code is wrong or was used already.")
    @ApiResponse(responseCode = "409", description = "No sign-in waits for its second step.")
    @ApiResponse(responseCode = "410", description = "The sign-in expired, the account changed, or too many codes "
            + "were wrong; sign in again.")
    @ApiResponse(responseCode = "429", description = "Too many wrong codes recently; Retry-After says how many "
            + "seconds to wait.")
    @PostMapping(path = "/totp", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountView totp(@NotNull @RequestBody final SessionBodies.Code body,
                            @NotNull final HttpServletRequest request,
                            @NotNull final HttpServletResponse response,
                            @NotNull final CsrfToken csrf) {
        final Account account = this.signIn.totp(body.code(), request, response);
        csrf.getToken();
        return this.current.view(account);
    }

    /**
     * Finishes a sign-in with a recovery code.
     *
     * @param body     the recovery code
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so its new cookie is set
     * @return the signed-in account
     */
    @NotNull
    @Operation(summary = "Finishes a sign-in with a recovery code", description = "Each recovery code works once.")
    @ApiResponse(responseCode = "200", description = "The signed-in account.")
    @ApiResponse(responseCode = "401", description = "The code is wrong or was used already.")
    @ApiResponse(responseCode = "409", description = "No sign-in waits for its second step.")
    @ApiResponse(responseCode = "410", description = "The sign-in expired, the account changed, or too many codes "
            + "were wrong; sign in again.")
    @ApiResponse(responseCode = "429", description = "Too many wrong codes recently.")
    @PostMapping(path = "/recovery-code", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountView recoveryCode(@NotNull @RequestBody final SessionBodies.Code body,
                                    @NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final CsrfToken csrf) {
        final Account account = this.signIn.recoveryCode(body.code(), request, response);
        csrf.getToken();
        return this.current.view(account);
    }

    /**
     * Starts a passkey sign-in.
     *
     * @param request the request
     * @return the options for {@code navigator.credentials.get}
     */
    @NotNull
    @Operation(summary = "Starts a passkey sign-in", description = "Without a waiting sign-in, any passkey of this "
            + "instance signs in on its own; with one, only a passkey of that account finishes it. Answers the W3C "
            + "PublicKeyCredentialRequestOptions JSON. A session made for the start lives five minutes without a "
            + "request until someone signs in in it; starts are rated per address and overall.")
    @ApiResponse(responseCode = "200", description = "The options for navigator.credentials.get.")
    @ApiResponse(responseCode = "409", description = "The instance has no public address, which passkeys need.")
    @ApiResponse(responseCode = "429", description = "Too many passkey sign-ins started from this address or from "
            + "everywhere; the Retry-After header says when to try again.")
    @PostMapping(path = "/passkey/options")
    public JsonNode passkeyOptions(@NotNull final HttpServletRequest request) {
        return this.signIn.passkeyOptions(request);
    }

    /**
     * Finishes a passkey sign-in.
     *
     * @param body     the browser's answer, the W3C {@code PublicKeyCredential} JSON
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so its new cookie is set
     * @return the signed-in account
     */
    @NotNull
    @Operation(summary = "Finishes a passkey sign-in", description = "The body is the W3C PublicKeyCredential JSON "
            + "of navigator.credentials.get.")
    @ApiResponse(responseCode = "200", description = "The signed-in account.")
    @ApiResponse(responseCode = "401", description = "The passkey is unknown, does not check out, belongs to another "
            + "account than the waiting sign-in, or its account is disabled.")
    @ApiResponse(responseCode = "409", description = "No passkey sign-in was started.")
    @ApiResponse(responseCode = "429", description = "Too many failed sign-ins from this address recently.")
    @PostMapping(path = "/passkey", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountView passkey(@NotNull @RequestBody final String body,
                               @NotNull final HttpServletRequest request,
                               @NotNull final HttpServletResponse response,
                               @NotNull final CsrfToken csrf) {
        final Account account = this.signIn.passkey(this.passkeys.read(body), request, response);
        csrf.getToken();
        return this.current.view(account);
    }

    /**
     * Confirms that it is still the signed-in person, before a sensitive change.
     *
     * @param body    the password or a code
     * @param request the request
     * @return until when sensitive changes are allowed
     */
    @NotNull
    @Operation(summary = "Confirms that it is still you", description = "Sensitive changes, such as second factors "
            + "and connected providers, need a sign-in or a confirmation from the last 15 minutes. Send the password "
            + "or a code of the authenticator app.")
    @ApiResponse(responseCode = "200", description = "Confirmed; the answer says until when.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in, or the password or code is wrong.")
    @ApiResponse(responseCode = "422", description = "Neither a password nor a code was sent.")
    @ApiResponse(responseCode = "429", description = "Too many wrong attempts recently.")
    @PostMapping(path = "/confirmation", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SessionBodies.Confirmed confirm(@NotNull @RequestBody final SessionBodies.Confirmation body,
                                           @NotNull final HttpServletRequest request) {
        this.signIn.confirm(this.current.requireAllowingSetup(), body.password(), body.code(), request);
        return this.confirmed(request);
    }

    /**
     * Starts a confirmation with a passkey.
     *
     * @param request the request
     * @return the options for {@code navigator.credentials.get}
     */
    @NotNull
    @Operation(summary = "Starts a confirmation with a passkey", description = "Answers the W3C "
            + "PublicKeyCredentialRequestOptions JSON, limited to the account's passkeys.")
    @ApiResponse(responseCode = "200", description = "The options for navigator.credentials.get.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "409", description = "The instance has no public address, which passkeys need.")
    @PostMapping(path = "/confirmation/passkey/options")
    public JsonNode confirmOptions(@NotNull final HttpServletRequest request) {
        return this.signIn.confirmOptions(this.current.requireAllowingSetup(), request);
    }

    /**
     * Finishes a confirmation with a passkey.
     *
     * @param body    the browser's answer
     * @param request the request
     * @return until when sensitive changes are allowed
     */
    @NotNull
    @Operation(summary = "Finishes a confirmation with a passkey", description = "The body is the W3C "
            + "PublicKeyCredential JSON of navigator.credentials.get.")
    @ApiResponse(responseCode = "200", description = "Confirmed; the answer says until when.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in, or the passkey does not check out or "
            + "belongs to another account.")
    @ApiResponse(responseCode = "409", description = "No confirmation was started.")
    @PostMapping(path = "/confirmation/passkey", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SessionBodies.Confirmed confirmPasskey(@NotNull @RequestBody final String body,
                                                  @NotNull final HttpServletRequest request) {
        this.signIn.confirmPasskey(this.current.requireAllowingSetup(), this.passkeys.read(body), request);
        return this.confirmed(request);
    }

    /**
     * Ends every other session of the signed-in account and every delegated access, such as agent tokens, in one
     * transaction.
     *
     * @param request the request
     * @return how many sessions were ended
     */
    @NotNull
    @Operation(summary = "Signs out everywhere else", description = "Ends every session of the account except this "
            + "one, and revokes every agent token of the account.")
    @ApiResponse(responseCode = "200", description = "How many sessions were ended.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account must first set a sign-in method "
            + "(sign-in-method-required) or a second factor (second-factor-required).")
    @DeleteMapping(path = "/others")
    @Transactional
    public SessionBodies.Ended endOthers(@NotNull final HttpServletRequest request) {
        final Account account = this.current.require();
        final int ended = this.sessions.endOthers(account.username(), request.getSession(true).getId());
        this.sessions.revokeDelegated(account, DelegatedAccess.Reason.SESSIONS_ENDED);
        this.events.event(SecurityEventKind.SESSIONS_ENDED).self(account).detail("count", ended).record();
        return new SessionBodies.Ended(ended);
    }

    /**
     * Ends one other session of the signed-in account, picked by its handle from the list.
     *
     * @param id      the session's handle
     * @param request the request, whose own session is never ended here
     * @return no content
     */
    @NotNull
    @Operation(summary = "Signs out one other browser", description = "Ends the session the handle from "
            + "/api/v1/session/list names. Agent tokens stay; signing out everywhere else revokes them.")
    @ApiResponse(responseCode = "204", description = "The session has ended.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account must first set a sign-in method "
            + "(sign-in-method-required) or a second factor (second-factor-required).")
    @ApiResponse(responseCode = "404", description = "The account has no session with this handle, perhaps because it "
            + "ended already.")
    @ApiResponse(responseCode = "409", description = "The handle names this browser's own session; sign out with "
            + "DELETE /api/v1/session instead.")
    @DeleteMapping(path = "/list/{id}")
    @Transactional
    public ResponseEntity<Void> endOne(@NotNull @Parameter(description = "The session's handle from the list.")
                                       @PathVariable final String id,
                                       @NotNull final HttpServletRequest request) {
        final Account account = this.current.require();
        if (!this.sessions.endOne(account.username(), id, request.getSession(true).getId())) {
            throw ApiException.notFound("This account has no session with this handle; it may have ended already");
        }
        this.events.event(SecurityEventKind.SESSIONS_ENDED).self(account).detail("count", 1).record();
        return ResponseEntity.noContent().build();
    }

    /**
     * Lists the sessions of the signed-in account.
     *
     * @param request the request, whose session is marked as the current one
     * @return the sessions
     */
    @NotNull
    @Operation(summary = "Lists the account's sessions", description = "Every browser where the account is signed in, "
            + "the most recently used first, with the asking one marked. Agent tokens are listed at "
            + "/api/v1/agent-tokens.")
    @ApiResponse(responseCode = "200", description = "The sessions.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account must first set a sign-in method "
            + "(sign-in-method-required) or a second factor (second-factor-required).")
    @GetMapping(path = "/list")
    public SessionBodies.SessionList list(@NotNull final HttpServletRequest request) {
        final Account account = this.current.require();
        return new SessionBodies.SessionList(this.sessions.list(account.username(), request.getSession(true).getId())
                .stream()
                .map(entry -> new SessionBodies.ListedSession(entry.handle(), entry.current(), entry.createdAt(),
                        entry.lastActiveAt(), entry.expiresAt(), entry.userAgent()))
                .toList());
    }

    /**
     * Answers a confirmation.
     *
     * @param request the request
     * @return until when sensitive changes are allowed
     */
    @NotNull
    private SessionBodies.Confirmed confirmed(@NotNull final HttpServletRequest request) {
        return new SessionBodies.Confirmed(this.browser.recentUntil(request)
                .orElseThrow(() -> new IllegalStateException("A confirmation was just stored")));
    }
}
