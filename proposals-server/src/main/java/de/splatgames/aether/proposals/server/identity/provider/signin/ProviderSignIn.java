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

package de.splatgames.aether.proposals.server.identity.provider.signin;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.provider.DatabaseClientRegistrationRepository;
import de.splatgames.aether.proposals.server.identity.provider.ProviderHttp;
import de.splatgames.aether.proposals.server.identity.provider.ProviderRows;
import de.splatgames.aether.proposals.server.identity.provider.ProviderType;
import de.splatgames.aether.proposals.server.identity.provider.SignInProvider;
import de.splatgames.aether.proposals.server.identity.registration.Invitations;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.identity.session.PendingSignIn;
import de.splatgames.aether.proposals.server.identity.session.SignIn;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationProvider;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/**
 * Signs people in and connects accounts through the sign-in providers, with the authorization code flow.
 *
 * <h2>The flow</h2>
 * {@link #start} makes the authorization request (with a state, PKCE and, for OpenID Connect, a nonce), keeps it in
 * the browser's session and answers where to send the browser. The provider sends the browser back to the callback,
 * where {@link #finish} takes the kept request out (so it is used once), checks the state, the provider, the issuer
 * the answer names and any error, exchanges the code for tokens, checks the ID token (signature, issuer, audience,
 * expiry, nonce) or reads GitHub's user API, and acts on the intent. {@link #finish} never throws for a bad answer:
 * it answers the page to send the browser to, with the provider's key and a {@link ProviderRefusal.Reason} code.
 *
 * <h2>Intents</h2>
 * <ul>
 *   <li>{@link Intent#SIGN_IN}: signs in to the connected account, or to a new one where that is allowed; a second
 *       factor of the account is asked afterwards as for a password.</li>
 *   <li>{@link Intent#CONNECT}: connects the identity to the account that started, and only if the browser is still
 *       signed in as that account when the provider sends it back. A browser that is not signed in cannot start a
 *       connection.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProviderSignIn {

    /**
     * The address below which the providers' sign-ins start.
     */
    @NotNull
    public static final String BASE = "/api/v1/sign-in/providers";

    /**
     * The page sign-ins come back to.
     */
    @NotNull
    public static final String SIGN_IN_PAGE = "/sign-in";

    /**
     * The page connections come back to.
     */
    @NotNull
    public static final String ACCOUNT_PAGE = "/account";

    /**
     * The session attribute of the kept authorization request.
     */
    @NotNull
    private static final String AUTHORIZATION = "proposals.provider.authorization";

    /**
     * The request attribute with the intent.
     */
    @NotNull
    private static final String INTENT = "proposals.intent";

    /**
     * The request attribute with the account that started a connection.
     */
    @NotNull
    private static final String ACCOUNT = "proposals.account";

    /**
     * The attribute of the authorization request with the id of the invitation being accepted.
     */
    @NotNull
    private static final String INVITATION = "proposals.invitation";

    /**
     * The providers.
     */
    @NotNull
    private final ProviderRows providers;

    /**
     * Makes the client registrations.
     */
    @NotNull
    private final DatabaseClientRegistrationRepository registrations;

    /**
     * Checks ID tokens.
     */
    @NotNull
    private final ProviderTokens tokens;

    /**
     * Talks to the providers.
     */
    @NotNull
    private final ProviderHttp http;

    /**
     * Finds and connects accounts.
     */
    @NotNull
    private final ProviderAccounts accounts;

    /**
     * Signs browsers in.
     */
    @NotNull
    private final SignIn signIn;

    /**
     * Keeps the authorization request.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Knows who is signed in.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Knows the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Checks invitations accepted through a provider, and names the page their people land on.
     */
    @NotNull
    private final Invitations invitations;

    /**
     * Creates the service.
     *
     * @param providers     the providers
     * @param registrations makes the client registrations
     * @param tokens        checks ID tokens
     * @param http          talks to the providers
     * @param accounts      finds and connects accounts
     * @param signIn        signs browsers in
     * @param browser       keeps the authorization request
     * @param current       knows who is signed in
     * @param settings      knows the public address
     * @param events        the security log
     * @param invitations   checks invitations accepted through a provider
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ProviderSignIn(@NotNull final ProviderRows providers,
                          @NotNull final DatabaseClientRegistrationRepository registrations,
                          @NotNull final ProviderTokens tokens,
                          @NotNull final ProviderHttp http,
                          @NotNull final ProviderAccounts accounts,
                          @NotNull final SignIn signIn,
                          @NotNull final BrowserSession browser,
                          @NotNull final CurrentAccount current,
                          @NotNull final InstanceSettings settings,
                          @NotNull final SecurityEvents events,
                          @NotNull final Invitations invitations) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.registrations = Objects.requireNonNull(registrations, "registrations");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.http = Objects.requireNonNull(http, "http");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.current = Objects.requireNonNull(current, "current");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.invitations = Objects.requireNonNull(invitations, "invitations");
    }

    /**
     * Starts accepting an invitation through a provider: checks the invitation and the provider, and answers the
     * provider's address. The flow carries the invitation's id, never its token.
     *
     * @param key     the provider's key
     * @param token   the token from the invitation link
     * @param request the request, whose session keeps the flow
     * @return the address to send the browser to
     * @throws ApiException with status 404 if there is no such provider or the invitation is not known, 409 if the
     *                      provider is turned off or the instance has no public address, 403 if registration is closed,
     *                      410 if the invitation was used, withdrawn or has expired
     */
    @NotNull
    public URI startInvitation(@NotNull final String key,
                               @Nullable final String token,
                               @NotNull final HttpServletRequest request) {
        final UUID invitation = this.invitations.check(token);
        return this.start(key, Intent.JOIN, null, invitation, request);
    }

    /**
     * Starts a sign-in or a connection.
     *
     * @param key     the provider's key
     * @param intent  what the flow is for
     * @param account the signed-in account for {@link Intent#CONNECT}, else {@code null}
     * @param request the request
     * @return where to send the browser
     * @throws ApiException             with status 404 if there is no such provider, 409 if it is turned off or the
     *                                  instance has no public address
     * @throws IllegalArgumentException for {@link Intent#JOIN}, which {@link #startInvitation} starts, or for
     *                                  {@link Intent#CONNECT} without an account
     */
    @NotNull
    public URI start(@NotNull final String key,
                     @NotNull final Intent intent,
                     @Nullable final Account account,
                     @NotNull final HttpServletRequest request) {
        return this.start(key, intent, account, null, request);
    }

    /**
     * Starts a flow of any intent.
     *
     * @param key        the provider's key
     * @param intent     what the flow is for
     * @param account    the signed-in account for {@link Intent#CONNECT}, else {@code null}
     * @param invitation the invitation's id for {@link Intent#JOIN}, else {@code null}
     * @param request    the request, whose session keeps the flow
     * @return the address to send the browser to
     * @throws ApiException with status 404 if there is no such provider, 409 if it is turned off or the instance has
     *                      no public address
     * @throws IllegalArgumentException if the intent lacks its account or invitation
     */
    @NotNull
    private URI start(@NotNull final String key,
                      @NotNull final Intent intent,
                      @Nullable final Account account,
                      @Nullable final UUID invitation,
                      @NotNull final HttpServletRequest request) {
        if (intent == Intent.CONNECT && account == null) {
            throw new IllegalArgumentException("A connection needs the signed-in account");
        }
        if (intent == Intent.JOIN && invitation == null) {
            throw new IllegalArgumentException("An acceptance needs the invitation");
        }
        final SignInProvider provider = this.providers.findByKey(key)
                .orElseThrow(() -> ApiException.notFound("There is no sign-in provider " + key));
        if (!provider.enabled()) {
            throw ApiException.conflict(provider.label() + " is turned off for signing in");
        }
        this.settings.requirePublicAddress("Signing in through a provider");
        final DefaultOAuth2AuthorizationRequestResolver resolver = new DefaultOAuth2AuthorizationRequestResolver(
                this.registrations, BASE);
        resolver.setAuthorizationRequestCustomizer(builder -> builder.attributes(attributes -> {
            attributes.put(INTENT, intent.name());
            if (account != null) {
                attributes.put(ACCOUNT, account.id().toString());
            }
            if (invitation != null) {
                attributes.put(INVITATION, invitation.toString());
            }
        }));
        final OAuth2AuthorizationRequest authorization = Objects.requireNonNull(resolver.resolve(request, key));
        this.browser.keep(request, AUTHORIZATION, authorization);
        return URI.create(authorization.getAuthorizationRequestUri());
    }

    /**
     * Finishes a sign-in or a connection when the provider sends the browser back.
     *
     * @param key      the provider's key from the callback address
     * @param request  the request with the provider's answer
     * @param response the response, for the session cookie
     * @return the page to send the browser to, with {@code provider} and {@code problem} parameters on a refusal
     */
    @NotNull
    public String finish(@NotNull final String key,
                         @NotNull final HttpServletRequest request,
                         @NotNull final HttpServletResponse response) {
        final OAuth2AuthorizationRequest authorization = this.take(request);
        if (authorization == null) {
            // Anybody can call this address; without a flow of this browser there is nothing to log.
            return problem(SIGN_IN_PAGE, key, ProviderRefusal.Reason.EXPIRED);
        }
        final Intent intent = Intent.valueOf(Objects.requireNonNull((String) authorization.getAttribute(INTENT)));
        final String page = intent == Intent.CONNECT ? ACCOUNT_PAGE : SIGN_IN_PAGE;
        try {
            if (!key.equals(authorization.getAttribute(OAuth2ParameterNames.REGISTRATION_ID))) {
                throw this.failed(key, "The answer came back to another provider's address");
            }
            final SignInProvider provider = this.providers.findByKey(key)
                    .orElseThrow(() -> this.failed(key, "The provider is gone"));
            if (!provider.enabled()) {
                throw new ProviderRefusal(ProviderRefusal.Reason.OFF, "The provider is turned off");
            }
            if (intent == Intent.CONNECT) {
                // Checked before the provider is asked, and again by the connection's own lookup below.
                this.starter(authorization);
            }
            final ProviderClaims claims = this.authenticate(provider, authorization, request);
            return switch (intent) {
                case SIGN_IN -> {
                    final Account account = this.accounts.signIn(provider, claims);
                    yield this.afterFirstStep(account, key, request, response);
                }
                case CONNECT -> {
                    this.accounts.connect(this.starter(authorization), provider, claims);
                    yield ACCOUNT_PAGE + "?connected=" + encode(key);
                }
                case JOIN -> {
                    final UUID invitation = UUID.fromString(Objects.requireNonNull(
                            (String) authorization.getAttribute(INVITATION)));
                    final Account account = this.accounts.join(provider, claims, invitation);
                    final String next = this.afterFirstStep(account, key, request, response);
                    // A person invited into a project lands in it, as after accepting with a password.
                    yield next.equals("/") ? this.invitations.landing(invitation) : next;
                }
            };
        } catch (final ProviderRefusal refusal) {
            return problem(page, key, refusal.reason());
        }
    }

    /**
     * Signs the browser in after the provider vouched for the account, or starts its second step.
     *
     * @param account  the account
     * @param key      the provider's key
     * @param request  the request
     * @param response the response
     * @return the page to send the browser to: the start page, or the second step
     * @throws ProviderRefusal with {@link ProviderRefusal.Reason#PASSKEYS_UNAVAILABLE} if the account's second factor
     *                         cannot be checked
     */
    @NotNull
    private String afterFirstStep(@NotNull final Account account,
                                  @NotNull final String key,
                                  @NotNull final HttpServletRequest request,
                                  @NotNull final HttpServletResponse response) {
        final boolean waits;
        try {
            waits = this.signIn.afterFirstStep(account, PendingSignIn.PROVIDER, key, request, response).isPresent();
        } catch (final ApiException refused) {
            if (refused.type() == ProblemType.PASSKEYS_UNAVAILABLE) {
                throw new ProviderRefusal(ProviderRefusal.Reason.PASSKEYS_UNAVAILABLE, refused.getMessage());
            }
            throw refused;
        }
        return waits ? SIGN_IN_PAGE + "?provider=" + encode(key) + "&step=second-factor" : "/";
    }

    /**
     * Takes the kept authorization request out of the session if the answer's state matches it.
     *
     * @param request the request
     * @return the request, or {@code null} if none is kept or the state differs
     */
    @Nullable
    private OAuth2AuthorizationRequest take(@NotNull final HttpServletRequest request) {
        final String state = request.getParameter(OAuth2ParameterNames.STATE);
        final OAuth2AuthorizationRequest kept = this.browser.take(request, AUTHORIZATION,
                OAuth2AuthorizationRequest.class).orElse(null);
        return kept == null || state == null || !state.equals(kept.getState()) ? null : kept;
    }

    /**
     * Returns the account that started a connection, if the browser is still signed in as it.
     *
     * @param authorization the kept authorization request
     * @return the account
     * @throws ProviderRefusal with {@link ProviderRefusal.Reason#EXPIRED} if it is not
     */
    @NotNull
    private Account starter(@NotNull final OAuth2AuthorizationRequest authorization) {
        final String id = authorization.getAttribute(ACCOUNT);
        final Optional<Account> signedIn = this.current.find();
        return signedIn.filter(account -> id != null && account.id().equals(UUID.fromString(id)) && account.active())
                .orElseThrow(() -> new ProviderRefusal(ProviderRefusal.Reason.EXPIRED, "The browser is no longer "
                        + "signed in as the account that started"));
    }

    /**
     * Checks the provider's answer and reads the person.
     *
     * @param provider      the provider
     * @param authorization the kept authorization request
     * @param request       the request with the answer
     * @return what the provider said
     * @throws ProviderRefusal if the answer does not check out
     */
    @NotNull
    private ProviderClaims authenticate(@NotNull final SignInProvider provider,
                                        @NotNull final OAuth2AuthorizationRequest authorization,
                                        @NotNull final HttpServletRequest request) {
        this.requireIssuer(provider, request.getParameter("iss"));
        final String error = request.getParameter(OAuth2ParameterNames.ERROR);
        if (error != null) {
            throw new ProviderRefusal("access_denied".equals(error) ? ProviderRefusal.Reason.CANCELED
                    : ProviderRefusal.Reason.FAILED, "The provider answered " + error);
        }
        final String code = request.getParameter(OAuth2ParameterNames.CODE);
        if (code == null || code.isEmpty()) {
            throw this.failed(provider.key(), "The answer carries no code");
        }
        final OAuth2AuthorizationResponse answer = OAuth2AuthorizationResponse.success(code)
                .state(request.getParameter(OAuth2ParameterNames.STATE))
                .redirectUri(authorization.getRedirectUri()).build();
        final ClientRegistration registration = this.registrations.registration(provider);
        final OAuth2LoginAuthenticationToken attempt = new OAuth2LoginAuthenticationToken(registration,
                new OAuth2AuthorizationExchange(authorization, answer));
        final RestClientAuthorizationCodeTokenResponseClient tokenClient =
                new RestClientAuthorizationCodeTokenResponseClient();
        tokenClient.setRestClient(this.http.tokenClient());
        final DefaultOAuth2UserService userService = new DefaultOAuth2UserService();
        userService.setRestOperations(this.http.operations());
        final OAuth2LoginAuthenticationToken result;
        try {
            if (provider.type() == ProviderType.OIDC) {
                final OidcUserService oidcUsers = new OidcUserService();
                oidcUsers.setOauth2UserService(userService);
                final OidcAuthorizationCodeAuthenticationProvider oidc =
                        new OidcAuthorizationCodeAuthenticationProvider(tokenClient, oidcUsers);
                oidc.setJwtDecoderFactory(this.tokens);
                result = (OAuth2LoginAuthenticationToken) oidc.authenticate(attempt);
            } else {
                result = (OAuth2LoginAuthenticationToken) new OAuth2LoginAuthenticationProvider(tokenClient,
                        userService).authenticate(attempt);
            }
        } catch (final OAuth2AuthenticationException exception) {
            throw this.failed(provider.key(), "The sign-in did not check out: "
                    + exception.getError().getErrorCode());
        } catch (final ProviderHttp.ProviderHttpException | IllegalStateException | RestClientException exception) {
            throw this.failed(provider.key(), "The provider could not be asked: "
                    + exception.getClass().getSimpleName());
        }
        if (result == null || result.getPrincipal() == null) {
            throw this.failed(provider.key(), "The provider sent no person");
        }
        return this.claims(provider, result);
    }

    /**
     * Reads what the provider said about the person.
     *
     * @param provider the provider
     * @param result   the checked sign-in
     * @return the claims
     */
    @NotNull
    private ProviderClaims claims(@NotNull final SignInProvider provider,
                                  @NotNull final OAuth2LoginAuthenticationToken result) {
        final OAuth2User principal = Objects.requireNonNull(result.getPrincipal());
        final Map<String, Object> claims = principal.getAttributes();
        if (principal instanceof final OidcUser oidc) {
            final String issuer = Objects.requireNonNull(oidc.getIdToken().getIssuer()).toString();
            final String email = ProviderClaims.text(claims.get("email"));
            return new ProviderClaims(issuer, oidc.getSubject(), email == null ? null : email.toLowerCase(Locale.ROOT),
                    ProviderClaims.yes(claims.get("email_verified")), ProviderClaims.text(claims.get("name")),
                    ProviderClaims.text(claims.get("preferred_username")));
        }
        final String subject = ProviderClaims.text(claims.get("id"));
        if (subject == null) {
            throw this.failed(provider.key(), "The provider sent no id");
        }
        final String email = this.githubEmail(provider, Objects.requireNonNull(result.getAccessToken())
                .getTokenValue());
        return new ProviderClaims(provider.issuer(), subject, email, email != null,
                ProviderClaims.text(claims.get("name")), ProviderClaims.text(claims.get("login")));
    }

    /**
     * Reads the verified primary address of a GitHub person.
     *
     * @param provider    the provider
     * @param accessToken the person's access token
     * @return the address in lower case, or {@code null} if the primary one is not verified
     */
    @Nullable
    private String githubEmail(@NotNull final SignInProvider provider, @NotNull final String accessToken) {
        final String user = Objects.requireNonNull(provider.userInfoUri());
        final Optional<JsonNode> emails;
        try {
            emails = this.http.array(URI.create(user + "/emails"), accessToken);
        } catch (final ProviderHttp.ProviderHttpException exception) {
            throw this.failed(provider.key(), "GitHub " + exception.getMessage());
        }
        if (emails.isEmpty()) {
            return null;
        }
        for (final JsonNode entry : emails.get()) {
            if (entry.path("primary").asBoolean(false) && entry.path("verified").asBoolean(false)) {
                final String email = ProviderClaims.text(entry.path("email").asString(""));
                return email == null ? null : email.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    /**
     * Checks the issuer an answer names, which a provider that announces it must name.
     *
     * @param provider the provider
     * @param issuer   the issuer the answer names, or {@code null}
     * @throws ProviderRefusal if the issuer is missing where required or differs
     */
    private void requireIssuer(@NotNull final SignInProvider provider, @Nullable final String issuer) {
        if (issuer == null) {
            if (provider.issParameter()) {
                throw this.failed(provider.key(), "The answer does not name its issuer");
            }
            return;
        }
        if (!provider.issuer().equals(issuer)) {
            throw this.failed(provider.key(), "The answer names another issuer");
        }
    }

    /**
     * Writes a failed answer to the security log and makes its refusal.
     *
     * @param key     the provider's key
     * @param message what happened
     * @return the refusal to throw
     */
    @NotNull
    private ProviderRefusal failed(@NotNull final String key, @NotNull final String message) {
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).detail("method", "provider").detail("provider", key)
                .detail("reason", ProviderRefusal.Reason.FAILED.code()).detail("problem", message).recordAlone();
        return new ProviderRefusal(ProviderRefusal.Reason.FAILED, message);
    }

    /**
     * Makes the address of a page with a refusal.
     *
     * @param page   the page
     * @param key    the provider's key
     * @param reason why
     * @return the address
     */
    @NotNull
    private static String problem(@NotNull final String page,
                                  @NotNull final String key,
                                  @NotNull final ProviderRefusal.Reason reason) {
        return page + "?provider=" + encode(key) + "&problem=" + reason.code();
    }

    /**
     * Encodes a query value.
     *
     * @param value the value
     * @return the encoded value
     */
    @NotNull
    private static String encode(@NotNull final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * What a provider flow is for.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Intent {

        /**
         * Signing in.
         */
        SIGN_IN,

        /**
         * Connecting the identity to the signed-in account.
         */
        CONNECT,

        /**
         * Accept an invitation: create the invited account, connected to the provider's account, and sign it in.
         */
        JOIN
    }
}
