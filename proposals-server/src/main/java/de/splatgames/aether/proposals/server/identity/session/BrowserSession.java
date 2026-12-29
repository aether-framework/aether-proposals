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
import de.splatgames.aether.proposals.server.identity.account.AccountSessions;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;

/**
 * What the browser's session holds about signing in: the signed-in account, a sign-in that waits for its second
 * factor, when the person last proved it is them, and the state of a ceremony between two requests.
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>A finished sign-in gets a new session id and drops whatever the session held before, so a session id planted
 *       before the sign-in is worth nothing after it.</li>
 *   <li>A sensitive change needs a proof younger than the recent window (by default {@link #RECENT}, set with
 *       {@value #RECENT_PROPERTY}): the sign-in itself or a confirmation.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use; the state lives in the session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class BrowserSession {

    /**
     * How long a sign-in or a confirmation counts as recent for a sensitive change.
     */
    @NotNull
    public static final Duration RECENT = Duration.ofMinutes(15);

    /**
     * The property that changes how long a proof counts as recent; {@link #RECENT} when it is not set.
     */
    @NotNull
    public static final String RECENT_PROPERTY = "proposals.session.recent-confirmation";

    /**
     * The session attribute of a sign-in that waits for its second factor.
     */
    @NotNull
    static final String PENDING = "proposals.signIn.pending";

    /**
     * The session attribute of the time the person last proved it is them.
     */
    @NotNull
    static final String CONFIRMED_AT = "proposals.signIn.confirmedAt";

    /**
     * Stores the signed-in account in the session.
     */
    @NotNull
    private final SecurityContextRepository contexts;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Keeps the CSRF token in its cookie.
     */
    @NotNull
    private final CsrfTokenRepository csrfTokens;

    /**
     * How long a sign-in or a confirmation counts as recent.
     */
    @NotNull
    private final Duration recent;

    /**
     * How long a session lives without a request, as configured: a session kept briefly for a ceremony gets it back
     * when someone signs in in it.
     */
    @NotNull
    private final Duration idle;

    /**
     * Creates the component.
     *
     * @param contexts   stores the signed-in account in the session
     * @param clock      the clock
     * @param csrfTokens keeps the CSRF token in its cookie
     * @param recent     how long a sign-in or a confirmation counts as recent
     * @param idle       how long a session lives without a request
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code recent} or {@code idle} is not positive
     */
    public BrowserSession(@NotNull final SecurityContextRepository contexts,
                          @NotNull final Clock clock,
                          @NotNull final CsrfTokenRepository csrfTokens,
                          @NotNull @Value("${" + RECENT_PROPERTY + ":15m}") final Duration recent,
                          @NotNull @Value("${spring.session.timeout:${server.servlet.session.timeout:30m}}")
                          final Duration idle) {
        this.contexts = Objects.requireNonNull(contexts, "contexts");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.csrfTokens = Objects.requireNonNull(csrfTokens, "csrfTokens");
        this.recent = Objects.requireNonNull(recent, "recent");
        this.idle = Objects.requireNonNull(idle, "idle");
        if (idle.isNegative() || idle.isZero()) {
            throw new IllegalArgumentException("The session timeout must be positive, such as 8h");
        }
        if (recent.isNegative() || recent.isZero()) {
            throw new IllegalArgumentException(RECENT_PROPERTY + " must be positive, such as 15m");
        }
    }

    /**
     * Signs the browser in: a new session id, an empty session, the account in it, the time as a fresh proof, and a
     * new CSRF token.
     *
     * @param account  the account
     * @param request  the request
     * @param response the response
     */
    public void signIn(@NotNull final Account account,
                       @NotNull final HttpServletRequest request,
                       @NotNull final HttpServletResponse response) {
        final HttpSession existing = request.getSession(false);
        if (existing != null) {
            request.changeSessionId();
            final HttpSession session = Objects.requireNonNull(request.getSession(false));
            for (final String name : Collections.list(session.getAttributeNames())) {
                session.removeAttribute(name);
            }
        }
        final SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(account.username(), null,
                AccountUserDetailsService.authorities(account)));
        SecurityContextHolder.setContext(context);
        this.contexts.saveContext(context, request, response);
        request.getSession(true).setAttribute(CONFIRMED_AT, this.clock.instant());
        request.getSession(true).setMaxInactiveInterval(Math.toIntExact(this.idle.toSeconds()));
        final String agent = AccountSessions.userAgentOf(request.getHeader("User-Agent"));
        if (agent != null) {
            request.getSession(true).setAttribute(AccountSessions.USER_AGENT, agent);
        }
        this.rotateCsrf(request, response);
    }

    /**
     * Ends the browser's session.
     *
     * @param request the request
     */
    public void signOut(@NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    /**
     * Records that the signed-in person proved again that it is them.
     *
     * @param request the request
     */
    public void confirmed(@NotNull final HttpServletRequest request) {
        request.getSession(true).setAttribute(CONFIRMED_AT, this.clock.instant());
    }

    /**
     * Tells until when the last proof counts as recent.
     *
     * @param request the request
     * @return the end of the recent window, or empty if there is no proof in this session
     */
    @NotNull
    public Optional<Instant> recentUntil(@NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(CONFIRMED_AT) instanceof final Instant at
                ? Optional.of(at.plus(this.recent)) : Optional.empty();
    }

    /**
     * Refuses a sensitive change unless the person proved recently that it is them.
     *
     * @param request the request
     * @throws ApiException with status 403 and {@link ProblemType#CONFIRMATION_REQUIRED} if the last proof is older
     *                      than the recent window
     */
    public void requireRecent(@NotNull final HttpServletRequest request) {
        final Optional<Instant> until = this.recentUntil(request);
        if (until.isEmpty() || !this.clock.instant().isBefore(until.get())) {
            throw ApiException.forbidden(ProblemType.CONFIRMATION_REQUIRED, "Confirm that it is you first, with "
                    + "your password, a code of your authenticator app or a passkey");
        }
    }

    /**
     * Starts waiting for a second factor, under a new session id and with a new CSRF token.
     *
     * @param pending  the sign-in
     * @param request  the request
     * @param response the response, which carries the new CSRF cookie
     */
    public void startPending(@NotNull final PendingSignIn pending,
                             @NotNull final HttpServletRequest request,
                             @NotNull final HttpServletResponse response) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        request.getSession(true).setAttribute(PENDING, pending);
        request.getSession(true).setMaxInactiveInterval(Math.toIntExact(this.idle.toSeconds()));
        this.rotateCsrf(request, response);
    }

    /**
     * Replaces the browser's CSRF token with a new one, so a token somebody learned before the sign-in step is worth
     * nothing after it.
     *
     * @param request  the request
     * @param response the response, which carries the new cookie
     */
    private void rotateCsrf(@NotNull final HttpServletRequest request, @NotNull final HttpServletResponse response) {
        this.csrfTokens.saveToken(null, request, response);
        final CsrfToken fresh = this.csrfTokens.generateToken(request);
        this.csrfTokens.saveToken(fresh, request, response);
        request.setAttribute(CsrfToken.class.getName(), fresh);
        request.setAttribute(fresh.getParameterName(), fresh);
    }

    /**
     * Returns the sign-in that waits for its second factor.
     *
     * @param request the request
     * @return the sign-in, expired or not, or empty
     */
    @NotNull
    public Optional<PendingSignIn> pending(@NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(PENDING) instanceof final PendingSignIn pending
                ? Optional.of(pending) : Optional.empty();
    }

    /**
     * Replaces or drops the waiting sign-in.
     *
     * @param pending the new state, or {@code null} to drop it
     * @param request the request
     */
    public void updatePending(@Nullable final PendingSignIn pending, @NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        if (session == null) {
            return;
        }
        if (pending == null) {
            session.removeAttribute(PENDING);
        } else {
            session.setAttribute(PENDING, pending);
        }
    }

    /**
     * Keeps a value between two requests of a ceremony.
     *
     * @param request the request
     * @param name    the attribute's name
     * @param value   the value
     */
    public void keep(@NotNull final HttpServletRequest request,
                     @NotNull final String name,
                     @NotNull final Serializable value) {
        request.getSession(true).setAttribute(name, value);
    }

    /**
     * Keeps a value between two requests of a ceremony that someone who is not signed in starts; a session made for it
     * lives only as long as the ceremony may take without a request, so starts that are never finished do not pile up
     * as session rows. Signing in in that session gives it the full lifetime.
     *
     * @param request  the request
     * @param name     the attribute's name
     * @param value    the value
     * @param lifetime how long a session made for this lives without a request; positive
     * @throws IllegalArgumentException if {@code lifetime} is not positive
     */
    public void keepBriefly(@NotNull final HttpServletRequest request,
                            @NotNull final String name,
                            @NotNull final Serializable value,
                            @NotNull final Duration lifetime) {
        if (lifetime.isNegative() || lifetime.isZero()) {
            throw new IllegalArgumentException("A ceremony takes a positive time");
        }
        final boolean made = request.getSession(false) == null;
        final HttpSession session = request.getSession(true);
        session.setAttribute(name, value);
        if (made) {
            session.setMaxInactiveInterval(Math.toIntExact(lifetime.toSeconds()));
        }
    }

    /**
     * Takes a kept value out of the session, so it is used once.
     *
     * @param request the request
     * @param name    the attribute's name
     * @param type    the value's type
     * @param <T>     the value's type
     * @return the value, or empty if none of that type is kept
     */
    @NotNull
    public <T> Optional<T> take(@NotNull final HttpServletRequest request,
                                @NotNull final String name,
                                @NotNull final Class<T> type) {
        final HttpSession session = request.getSession(false);
        if (session == null) {
            return Optional.empty();
        }
        final Object value = session.getAttribute(name);
        session.removeAttribute(name);
        return type.isInstance(value) ? Optional.of(type.cast(value)) : Optional.empty();
    }
}
