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


package de.splatgames.aether.proposals.server.agent.access;

import de.splatgames.aether.proposals.server.agent.token.AgentCredential;
import de.splatgames.aether.proposals.server.agent.token.AgentTokens;
import de.splatgames.aether.proposals.server.identity.account.AccountRequirement;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Accepts an agent token from the {@code Authorization: Bearer} header and makes the request the token's agent acting
 * for its person.
 *
 * <p>A request without a token, or with one that is unknown, revoked or expired, or whose person's account is
 * disabled, is answered with {@code 401} and a problem document of type {@code agent-token-invalid}, before anything
 * else runs. A person who still has to set up a sign-in method or a second factor the instance requires gets
 * {@code 403}, with the same problem the browser gets: their agent may act no more than they may.
 *
 * <p>The filter never writes the token anywhere; the authentication it sets keeps only the token's id.
 *
 * <p>Thread safety: stateless; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentBearerFilter extends OncePerRequestFilter {

    /**
     * The realm named in {@code WWW-Authenticate}.
     */
    @NotNull
    public static final String CHALLENGE = "Bearer realm=\"aether-proposals\"";

    /**
     * Writes problem documents.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Checks tokens.
     */
    @NotNull
    private final AgentTokens tokens;

    /**
     * Tells what an account still has to set up.
     */
    @NotNull
    private final CurrentAccount accounts;

    /**
     * Slows down an address that keeps presenting tokens that do not work.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * Logs the first refusal of a throttled address.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the filter.
     *
     * @param tokens   checks tokens
     * @param accounts tells what an account still has to set up
     * @param throttle slows down an address that keeps presenting tokens that do not work
     * @param events   logs the first refusal of a throttled address
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentBearerFilter(@NotNull final AgentTokens tokens, @NotNull final CurrentAccount accounts,
                             @NotNull final SignInThrottle throttle, @NotNull final SecurityEvents events) {
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Checks the token and either answers the request with a refusal or passes it on as the agent.
     *
     * <p>An address that presented {@link SignInThrottle#FREE_AGENT_TOKEN_FAILURES} tokens that do not work has to
     * wait, with {@code 429 Too Many Requests}, even with a live token; the first refusal of each minute goes
     * to the security log.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the chain
     * @throws ServletException if a later filter fails
     * @throws IOException      if the response cannot be written
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        final String address = request.getRemoteAddr();
        final Duration wait = this.throttle.agentTokenWait(address);
        if (!wait.isZero()) {
            final long seconds = Math.max(1, wait.plusMillis(999).toSeconds());
            if (this.throttle.firstRefusal("agent-token", null, address)) {
                this.events.event(SecurityEventKind.SIGN_IN_THROTTLED).detail("method", "agent-token")
                        .detail("retryAfterSeconds", seconds).recordAlone();
            }
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
            write(request, response, HttpStatus.TOO_MANY_REQUESTS, "about:blank", "Too Many Requests",
                    "Too many tokens that do not work came from here; try again in " + SignInThrottle.words(wait)
                            + ".");
            return;
        }
        final String token = bearer(request);
        final Optional<AgentCredential> credential = this.tokens.authenticate(token);
        if (credential.isEmpty()) {
            if (token != null) {
                this.throttle.agentTokenFailed(address);
            }
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, CHALLENGE + ", error=\"invalid_token\"");
            write(request, response, HttpStatus.UNAUTHORIZED, ProblemType.AGENT_TOKEN_INVALID.uri().toString(),
                    ProblemType.AGENT_TOKEN_INVALID.title(), "Send a live agent "
                    + "token as \"Authorization: Bearer <token>\"; this one is missing, unknown, revoked or expired, "
                    + "or its person can no longer sign in. The person creates tokens in their account settings.");
            return;
        }
        final List<AccountRequirement> open = this.accounts.requirements(credential.get().account());
        if (!open.isEmpty()) {
            write(request, response, HttpStatus.FORBIDDEN, open.getFirst().problem().uri().toString(),
                    open.getFirst().problem().title(), open.getFirst().advice());
            return;
        }
        final SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new AgentAuthentication(credential.get()));
        SecurityContextHolder.setContext(context);
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * Reads the bearer token of a request.
     *
     * @param request the request
     * @return the token, or {@code null} if the request has none
     */
    @Nullable
    static String bearer(@NotNull final HttpServletRequest request) {
        final String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || header.length() < 7 || !header.substring(0, 7).toLowerCase(Locale.ROOT)
                .equals("bearer ")) {
            return null;
        }
        final String token = header.substring(7).strip();
        return token.isEmpty() ? null : token;
    }

    /**
     * Writes a problem document.
     *
     * @param request  the request
     * @param response the response
     * @param status   the status
     * @param type     the problem type's address
     * @param title    the problem type's title
     * @param detail   what to do
     * @throws IOException if the response cannot be written
     */
    private static void write(@NotNull final HttpServletRequest request,
                              @NotNull final HttpServletResponse response,
                              @NotNull final HttpStatus status,
                              @NotNull final String type,
                              @NotNull final String title,
                              @NotNull final String detail) throws IOException {
        final Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", type);
        problem.put("title", title);
        problem.put("status", status.value());
        problem.put("detail", detail);
        problem.put("instance", request.getRequestURI());
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        response.getOutputStream().write(MAPPER.writeValueAsBytes(problem));
    }
}
