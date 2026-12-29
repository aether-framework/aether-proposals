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

package de.splatgames.aether.proposals.server.identity.provider;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

/**
 * A sign-in provider on this machine for tests: an OpenID Connect provider below {@link #issuer()} and a GitHub
 * below {@link #githubBase()}.
 *
 * <p>The authorization endpoint answers at once with a redirect to the client's redirect address, carrying a code
 * for the person set with {@link #next(Map)}, the state and the issuer. The token endpoint checks the client's
 * credentials, the code, the redirect address and the PKCE verifier, and answers an access token and, for OpenID
 * Connect, an ID token signed with the provider's RSA key, with the nonce of the authorization request. Switches make
 * the next answer wrong in one way: {@link #wrongNonce()}, {@link #wrongIssuer(String)}, {@link #answerIssuer},
 * {@link #sendIss(boolean)} and {@link #error(String)}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use; the switches act on the next answer of any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FakeProvider implements AutoCloseable {

    /**
     * The client id the provider knows.
     */
    @NotNull
    public static final String CLIENT_ID = "aether-proposals";

    /**
     * The client secret the provider knows; an obvious fake.
     */
    @NotNull
    public static final String CLIENT_SECRET = "a client secret of the fake provider";

    /**
     * The claim of a GitHub person that holds its addresses, as GitHub's e-mail API answers them.
     */
    @NotNull
    public static final String EMAILS = "emails";

    /**
     * Writes JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The server.
     */
    @NotNull
    private final HttpServer server;

    /**
     * The signing key.
     */
    @NotNull
    private final RSAKey key;

    /**
     * The person the next sign-in is for.
     */
    @NotNull
    private volatile Map<String, Object> person = Map.of("sub", "nobody");

    /**
     * The codes given out, by code.
     */
    @NotNull
    private final Map<String, Grant> grants = new ConcurrentHashMap<>();

    /**
     * The people behind the access tokens given out.
     */
    @NotNull
    private final Map<String, Map<String, Object>> accessTokens = new ConcurrentHashMap<>();

    /**
     * Whether the next ID token carries a wrong nonce.
     */
    private volatile boolean wrongNonce;

    /**
     * The issuer the next ID token names instead of the right one.
     */
    @Nullable
    private volatile String wrongIssuer;

    /**
     * Whether authorization answers name their issuer.
     */
    private volatile boolean sendIss = true;

    /**
     * The issuer the next authorization answer names instead of the right one.
     */
    @Nullable
    private volatile String answerIssuer;

    /**
     * The error the next authorization answer carries.
     */
    @Nullable
    private volatile String error;

    /**
     * Starts the provider on a free port of the loopback address.
     *
     * @throws IOException if the server cannot start
     */
    public FakeProvider() throws IOException {
        try {
            this.key = new RSAKeyGenerator(2048).keyID("fake-" + UUID.randomUUID()).generate();
        } catch (final JOSEException exception) {
            throw new IOException("No RSA key", exception);
        }
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.server.setExecutor(Executors.newFixedThreadPool(4));
        this.server.createContext("/", this::handle);
        this.server.start();
    }

    /**
     * Returns the provider's base address.
     *
     * @return the address
     */
    @NotNull
    public String base() {
        return "http://127.0.0.1:" + this.server.getAddress().getPort();
    }

    /**
     * Returns the issuer of the OpenID Connect provider.
     *
     * @return the issuer
     */
    @NotNull
    public String issuer() {
        return this.base() + "/realms/studio";
    }

    /**
     * Returns the base address of the GitHub.
     *
     * @return the base address
     */
    @NotNull
    public String githubBase() {
        return this.base() + "/github";
    }

    /**
     * Sets the person the next sign-ins are for: the ID token's claims, or GitHub's user with its {@link #EMAILS}.
     *
     * @param claims the person
     * @return this provider
     */
    @NotNull
    public FakeProvider next(@NotNull final Map<String, Object> claims) {
        this.person = new LinkedHashMap<>(claims);
        return this;
    }

    /**
     * Makes the next ID token carry a wrong nonce.
     *
     * @return this provider
     */
    @NotNull
    public FakeProvider wrongNonce() {
        this.wrongNonce = true;
        return this;
    }

    /**
     * Makes the next ID token name another issuer.
     *
     * @param issuer the issuer
     * @return this provider
     */
    @NotNull
    public FakeProvider wrongIssuer(@NotNull final String issuer) {
        this.wrongIssuer = issuer;
        return this;
    }

    /**
     * Makes the next authorization answer name another issuer.
     *
     * @param issuer the issuer
     * @return this provider
     */
    @NotNull
    public FakeProvider answerIssuer(@NotNull final String issuer) {
        this.answerIssuer = issuer;
        return this;
    }

    /**
     * Sets whether authorization answers name their issuer.
     *
     * @param send whether they do
     * @return this provider
     */
    @NotNull
    public FakeProvider sendIss(final boolean send) {
        this.sendIss = send;
        return this;
    }

    /**
     * Makes the next authorization answer an error.
     *
     * @param code the error code, such as {@code access_denied}
     * @return this provider
     */
    @NotNull
    public FakeProvider error(@NotNull final String code) {
        this.error = code;
        return this;
    }

    /**
     * Stops the provider.
     */
    @Override
    public void close() {
        this.server.stop(0);
        ((ExecutorService) Objects.requireNonNull(this.server.getExecutor())).shutdownNow();
    }

    /**
     * Answers a request.
     *
     * @param exchange the request
     * @throws IOException if the answer cannot be written
     */
    private void handle(@NotNull final HttpExchange exchange) throws IOException {
        try {
            final String path = exchange.getRequestURI().getPath();
            final Map<String, String> query = form(exchange.getRequestURI().getRawQuery());
            if (path.equals("/realms/studio/.well-known/openid-configuration")) {
                final String issuer = this.issuer();
                json(exchange, 200, Map.of("issuer", issuer,
                        "authorization_endpoint", issuer + "/protocol/openid-connect/auth",
                        "token_endpoint", issuer + "/protocol/openid-connect/token",
                        "jwks_uri", issuer + "/protocol/openid-connect/certs",
                        "userinfo_endpoint", issuer + "/protocol/openid-connect/userinfo",
                        "authorization_response_iss_parameter_supported", true,
                        "code_challenge_methods_supported", List.of("S256")));
            } else if (path.endsWith("/certs")) {
                json(exchange, 200, new JWKSet(this.key.toPublicJWK()).toJSONObject());
            } else if (path.endsWith("/auth") || path.endsWith("/authorize")) {
                this.authorize(exchange, path, query);
            } else if (path.endsWith("/token") || path.endsWith("/access_token")) {
                this.token(exchange);
            } else if (path.endsWith("/userinfo") || path.equals("/github/api/v3/user")) {
                final Map<String, Object> found = this.bearer(exchange);
                if (found == null) {
                    json(exchange, 401, Map.of("error", "invalid_token"));
                } else {
                    final Map<String, Object> shown = new LinkedHashMap<>(found);
                    shown.remove(EMAILS);
                    json(exchange, 200, shown);
                }
            } else if (path.equals("/github/api/v3/user/emails")) {
                final Map<String, Object> found = this.bearer(exchange);
                if (found == null) {
                    json(exchange, 401, Map.of("message", "Bad credentials"));
                } else {
                    json(exchange, 200, found.getOrDefault(EMAILS, List.of()));
                }
            } else {
                json(exchange, 404, Map.of("error", "not_found"));
            }
        } catch (final RuntimeException exception) {
            json(exchange, 500, Map.of("error", String.valueOf(exception)));
        }
    }

    /**
     * Answers an authorization request with a redirect back to the client.
     *
     * @param exchange the request
     * @param path     its path
     * @param query    its parameters
     * @throws IOException if the answer cannot be written
     */
    private void authorize(@NotNull final HttpExchange exchange,
                           @NotNull final String path,
                           @NotNull final Map<String, String> query) throws IOException {
        final String redirect = Objects.requireNonNull(query.get("redirect_uri"), "redirect_uri");
        final StringBuilder answer = new StringBuilder(redirect).append(redirect.contains("?") ? '&' : '?');
        final String failure = this.error;
        final boolean github = path.startsWith("/github/");
        if (failure != null) {
            this.error = null;
            answer.append("error=").append(failure);
        } else {
            final String code = UUID.randomUUID().toString();
            this.grants.put(code, new Grant(github, query.get("client_id"), redirect, query.get("nonce"),
                    query.get("code_challenge"), new LinkedHashMap<>(this.person)));
            answer.append("code=").append(code);
        }
        answer.append("&state=").append(encode(Objects.requireNonNullElse(query.get("state"), "")));
        final String issuer = this.answerIssuer != null ? this.answerIssuer : github ? null : this.issuer();
        this.answerIssuer = null;
        if (this.sendIss && issuer != null) {
            answer.append("&iss=").append(encode(issuer));
        }
        exchange.getResponseHeaders().add("Location", answer.toString());
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    /**
     * Answers a token request.
     *
     * @param exchange the request
     * @throws IOException if the answer cannot be written
     */
    @SuppressWarnings("JavaUtilDate")
    private void token(@NotNull final HttpExchange exchange) throws IOException {
        final Map<String, String> body = form(new String(exchange.getRequestBody().readAllBytes(),
                StandardCharsets.UTF_8));
        final String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        final String expected = "Basic " + Base64.getEncoder().encodeToString((encode(CLIENT_ID) + ":"
                + encode(CLIENT_SECRET)).getBytes(StandardCharsets.UTF_8));
        if (!expected.equals(authorization)) {
            json(exchange, 401, Map.of("error", "invalid_client"));
            return;
        }
        final Grant grant = this.grants.remove(Objects.requireNonNullElse(body.get("code"), ""));
        if (grant == null || !grant.redirect().equals(body.get("redirect_uri"))
                || grant.challenge() == null || !grant.challenge().equals(challenge(body.get("code_verifier")))) {
            json(exchange, 400, Map.of("error", "invalid_grant"));
            return;
        }
        final String accessToken = UUID.randomUUID().toString();
        this.accessTokens.put(accessToken, grant.person());
        final Map<String, Object> answer = new HashMap<>(Map.of("access_token", accessToken, "token_type",
                grant.github() ? "bearer" : "Bearer", "expires_in", 300));
        if (grant.github()) {
            answer.put("scope", "read:user,user:email");
        } else {
            final JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder();
            grant.person().forEach(claims::claim);
            final String issuer = this.wrongIssuer != null ? this.wrongIssuer : this.issuer();
            this.wrongIssuer = null;
            final Instant now = Instant.now();
            claims.issuer(issuer).audience(grant.clientId()).issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(300))).claim("auth_time", now.getEpochSecond());
            if (grant.nonce() != null) {
                claims.claim("nonce", this.wrongNonce ? "not-the-nonce" : grant.nonce());
            }
            this.wrongNonce = false;
            answer.put("id_token", this.sign(claims.build()));
            answer.put("scope", "openid profile email");
        }
        json(exchange, 200, answer);
    }

    /**
     * Returns the person behind a request's bearer token.
     *
     * @param exchange the request
     * @return the person, or {@code null} without a known token
     */
    @Nullable
    private Map<String, Object> bearer(@NotNull final HttpExchange exchange) {
        final String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        return authorization == null || !authorization.startsWith("Bearer ") ? null
                : this.accessTokens.get(authorization.substring("Bearer ".length()));
    }

    /**
     * Signs claims with the provider's key.
     *
     * @param claims the claims
     * @return the signed token
     */
    @NotNull
    private String sign(@NotNull final JWTClaimsSet claims) {
        try {
            final SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(this.key.getKeyID())
                    .build(), claims);
            jwt.sign(new RSASSASigner(this.key));
            return jwt.serialize();
        } catch (final JOSEException exception) {
            throw new IllegalStateException("Cannot sign", exception);
        }
    }

    /**
     * Computes the S256 challenge of a PKCE verifier.
     *
     * @param verifier the verifier
     * @return the challenge, or {@code null} without a verifier
     */
    @Nullable
    private static String challenge(@Nullable final String verifier) {
        if (verifier == null) {
            return null;
        }
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Parses form or query parameters.
     *
     * @param raw the encoded parameters
     * @return the parameters
     */
    @NotNull
    private static Map<String, String> form(@Nullable final String raw) {
        final Map<String, String> values = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return values;
        }
        for (final String pair : raw.split("&", -1)) {
            final int equals = pair.indexOf('=');
            final String name = URLDecoder.decode(equals < 0 ? pair : pair.substring(0, equals),
                    StandardCharsets.UTF_8);
            values.put(name, equals < 0 ? "" : URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
        }
        return values;
    }

    /**
     * Encodes a form value.
     *
     * @param value the value
     * @return the encoded value
     */
    @NotNull
    private static String encode(@NotNull final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * Writes a JSON answer.
     *
     * @param exchange the request
     * @param status   the status
     * @param body     the body
     * @throws IOException if it cannot be written
     */
    private static void json(@NotNull final HttpExchange exchange, final int status, @NotNull final Object body)
            throws IOException {
        final byte[] bytes = JSON.writeValueAsBytes(body);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /**
     * Returns the path and query of an address.
     *
     * @param location the address
     * @return its raw path with the raw query
     */
    @NotNull
    public static String pathOf(@NotNull final String location) {
        final URI uri = URI.create(location);
        return uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
    }

    /**
     * A code given out.
     *
     * @param github    whether it is GitHub's
     * @param clientId  the client it was given to
     * @param redirect  the redirect address of the request
     * @param nonce     the request's nonce, or {@code null}
     * @param challenge the request's PKCE challenge, or {@code null}
     * @param person    the person
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Grant(boolean github,
                         @Nullable String clientId,
                         @NotNull String redirect,
                         @Nullable String nonce,
                         @Nullable String challenge,
                         @NotNull Map<String, Object> person) {
    }
}
