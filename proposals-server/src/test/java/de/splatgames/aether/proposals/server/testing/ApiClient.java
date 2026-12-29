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

package de.splatgames.aether.proposals.server.testing;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A browser for API tests: keeps its cookies, so it holds a session, and sends the CSRF token from the
 * {@code XSRF-TOKEN} cookie in the {@code X-XSRF-TOKEN} header of every request that changes something, as the web
 * application does. Without the cookie yet, it first loads a public address that sets it.
 *
 * <p>It talks to {@code http://localhost:<port>}, the public address the tests set up the instance with, so the
 * passkey relying party is {@code localhost}. Redirects are not followed, so a test sees them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ApiClient {

    /**
     * The password of every account the tests create.
     */
    @NotNull
    public static final String PASSWORD = "correct horse battery";

    /**
     * The setup token of the shared test server; {@link ServerTest} configures it, and {@link #administrator} sends it.
     */
    @NotNull
    public static final String SETUP_TOKEN = "a-test-setup-token";

    /**
     * The username of the administrator the setup creates.
     */
    @NotNull
    public static final String ADMIN = "admin";

    /**
     * How long a request may take.
     */
    @NotNull
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /**
     * Writes and reads JSON.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The server's port.
     */
    private final int port;

    /**
     * The cookies.
     */
    @NotNull
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);

    /**
     * The client.
     */
    @NotNull
    private final HttpClient client;

    /**
     * Whether to send the CSRF header.
     */
    private boolean sendCsrf = true;

    /**
     * Headers sent with every request, by name.
     */
    @NotNull
    private final Map<String, String> headers = new LinkedHashMap<>();

    /**
     * Creates a browser without a session.
     *
     * @param port the server's port
     */
    public ApiClient(final int port) {
        this.port = port;
        this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).executor(Runnable::run)
                .connectTimeout(TIMEOUT).cookieHandler(this.cookies).followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Returns the public address the tests set up the instance with.
     *
     * @param port the server's port
     * @return {@code http://localhost:<port>}
     */
    @NotNull
    public static String origin(final int port) {
        return "http://localhost:" + port;
    }

    /**
     * Returns a browser signed in as the administrator, running the setup first if no test ran it yet.
     *
     * @param port the server's port
     * @return the browser
     */
    @NotNull
    public static ApiClient administrator(final int port) {
        final ApiClient browser = new ApiClient(port);
        if (browser.get("/api/v1/setup").tree().get("required").booleanValue()) {
            final Answer setup = browser.post("/api/v1/setup", Map.of("username", ADMIN, "displayName",
                    "Administrator", "password", PASSWORD, "publicAddress", origin(port), "token", SETUP_TOKEN));
            if (setup.status() == 201) {
                return browser;
            }
            if (setup.status() != 409) {
                throw new AssertionError("The setup failed: " + setup.body());
            }
        }
        return browser.signIn(ADMIN);
    }

    /**
     * Sends a header with every later request of this browser, such as {@code X-Forwarded-For}.
     *
     * @param name  the header's name
     * @param value the header's value
     * @return this browser
     */
    @NotNull
    public ApiClient header(@NotNull final String name, @NotNull final String value) {
        this.headers.put(name, value);
        return this;
    }

    /**
     * Returns a forger: a browser with the same cookies that does not send the CSRF header.
     *
     * @return the forger
     */
    @NotNull
    public ApiClient withoutCsrf() {
        final ApiClient forger = new ApiClient(this.port);
        for (final HttpCookie cookie : this.cookies.getCookieStore().getCookies()) {
            forger.cookies.getCookieStore().add(URI.create(origin(this.port)), cookie);
        }
        forger.sendCsrf = false;
        return forger;
    }

    /**
     * Signs in with the test password, expecting no second step.
     *
     * @param login the username or address
     * @return this browser
     * @throws AssertionError if the sign-in does not finish
     */
    @NotNull
    public ApiClient signIn(@NotNull final String login) {
        final Answer answer = this.signIn(login, PASSWORD);
        if (answer.status() != 200) {
            throw new AssertionError("The sign-in of " + login + " failed: " + answer.status() + " " + answer.body());
        }
        return this;
    }

    /**
     * Sends a password sign-in.
     *
     * @param login    the username or address
     * @param password the password
     * @return the answer
     */
    @NotNull
    public Answer signIn(@NotNull final String login, @NotNull final String password) {
        this.get("/api/v1/setup");
        return this.post("/api/v1/session", Map.of("login", login, "password", password));
    }

    /**
     * Sends a {@code GET}.
     *
     * @param path the path
     * @return the answer
     */
    @NotNull
    public Answer get(@NotNull final String path) {
        return this.send("GET", path, null);
    }

    /**
     * Sends a {@code POST} with a JSON body.
     *
     * @param path the path
     * @param body the body, written as JSON, or {@code null} for none
     * @return the answer
     */
    @NotNull
    public Answer post(@NotNull final String path, @Nullable final Object body) {
        return this.send("POST", path, body);
    }

    /**
     * Sends a {@code PUT} with a JSON body.
     *
     * @param path the path
     * @param body the body, written as JSON, or {@code null} for none
     * @return the answer
     */
    @NotNull
    public Answer put(@NotNull final String path, @Nullable final Object body) {
        return this.send("PUT", path, body);
    }

    /**
     * Sends a {@code PATCH} with a JSON body.
     *
     * @param path the path
     * @param body the body, written as JSON
     * @return the answer
     */
    @NotNull
    public Answer patch(@NotNull final String path, @NotNull final Object body) {
        return this.send("PATCH", path, body);
    }

    /**
     * Sends a {@code DELETE}.
     *
     * @param path the path
     * @return the answer
     */
    @NotNull
    public Answer delete(@NotNull final String path) {
        return this.send("DELETE", path, null);
    }

    /**
     * Sends a request.
     *
     * @param method the method
     * @param path   the path, or a whole address
     * @param body   the body, written as JSON unless it is a string already, or {@code null} for none
     * @return the answer
     */
    @NotNull
    public Answer send(@NotNull final String method, @NotNull final String path, @Nullable final Object body) {
        final HttpResponse<String> response = this.exchange(method, path, null, body == null ? null
                : HttpRequest.BodyPublishers.ofString(body instanceof String text ? text
                : MAPPER.writeValueAsString(body)), false);
        return new Answer(response.statusCode(), response.headers().firstValue("Content-Type").orElse(""),
                response.headers().firstValue("Location").orElse(""), response.body());
    }

    /**
     * Sends a request as a person named by the test header, as the proposal tests do.
     *
     * @param method the method
     * @param path   the path from the server root
     * @param person the person who sends it, or {@code null} for whoever this browser is signed in as
     * @param body   the body, or {@code null} for none
     * @return the response
     * @throws IOException if the request fails
     */
    @NotNull
    public Reply send(@NotNull final String method,
                      @NotNull final String path,
                      @Nullable final UUID person,
                      @Nullable final Object body) throws IOException {
        return reply(this.exchangeChecked(method, path, person, body == null ? null
                : HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body), StandardCharsets.UTF_8),
                false));
    }

    /**
     * Sends a JSON body as given, with or without announcing its length.
     *
     * @param method  the method
     * @param path    the path from the server root
     * @param person  the person who sends it, or {@code null} for whoever this browser is signed in as
     * @param body    the bytes of the body
     * @param chunked whether to send the body without a length, in chunks
     * @return the response
     * @throws IOException if the request fails
     */
    @NotNull
    public Reply sendRaw(@NotNull final String method,
                         @NotNull final String path,
                         @Nullable final UUID person,
                         @NotNull final byte[] body,
                         final boolean chunked) throws IOException {
        return reply(this.exchangeChecked(method, path, person, chunked
                ? HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body))
                : HttpRequest.BodyPublishers.ofByteArray(body), true));
    }

    /**
     * Sends a request with the cookies and the CSRF token of this browser.
     *
     * @param method    the method
     * @param path      the path from the server root, or a whole address
     * @param person    the person for the test header, or {@code null} for none
     * @param body      the body, or {@code null} for none
     * @param forceJson whether to announce JSON even for an empty body
     * @return the response
     * @throws UncheckedIOException if the request fails
     */
    @NotNull
    private HttpResponse<String> exchange(@NotNull final String method,
                                          @NotNull final String path,
                                          @Nullable final UUID person,
                                          @Nullable final HttpRequest.BodyPublisher body,
                                          final boolean forceJson) {
        try {
            return this.exchangeChecked(method, path, person, body, forceJson);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Sends a request with the cookies and the CSRF token of this browser.
     *
     * @param method    the method
     * @param path      the path from the server root, or a whole address
     * @param person    the person for the test header, or {@code null} for none
     * @param body      the body, or {@code null} for none
     * @param forceJson whether to announce JSON even for an empty body
     * @return the response
     * @throws IOException if the request fails or is interrupted
     */
    @NotNull
    private HttpResponse<String> exchangeChecked(@NotNull final String method,
                                                 @NotNull final String path,
                                                 @Nullable final UUID person,
                                                 @Nullable final HttpRequest.BodyPublisher body,
                                                 final boolean forceJson) throws IOException {
        final URI target = URI.create(path.startsWith("http") ? path : origin(this.port) + path);
        final HttpRequest.Builder request = HttpRequest.newBuilder(target).timeout(TIMEOUT)
                .header("Accept", "application/json, application/problem+json");
        if (this.sendCsrf && !"GET".equals(method)) {
            if (this.cookie("XSRF-TOKEN") == null) {
                // A browser has loaded a page, and with it the token, before it sends anything.
                this.get("/api/v1/registration");
            }
            final String csrf = this.cookie("XSRF-TOKEN");
            if (csrf != null) {
                request.header("X-XSRF-TOKEN", csrf);
            }
        }
        if (person != null) {
            request.header(TestActors.PERSON, person.toString());
        }
        this.headers.forEach(request::header);
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json").method(method, body);
        }
        if (forceJson && body == null) {
            request.header("Content-Type", "application/json");
        }
        try {
            return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("the request was interrupted", exception);
        }
    }

    /**
     * Turns a response into a reply with a JSON body.
     *
     * @param response the response
     * @return the reply
     */
    @NotNull
    private static Reply reply(@NotNull final HttpResponse<String> response) {
        final String text = response.body();
        return new Reply(response.statusCode(), text == null || text.isEmpty()
                ? MAPPER.missingNode() : MAPPER.readTree(text));
    }

    /**
     * A response with its body read as JSON.
     *
     * @param status the status code
     * @param body   the body as JSON, a missing node if there was none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Reply(int status, @NotNull JsonNode body) {

        /**
         * Returns the problem type's last path segment, for problem documents.
         *
         * @return for example {@code version-conflict}, empty if the body has no type
         */
        @NotNull
        public String problem() {
            final String type = this.body.path("type").asString("");
            return type.substring(Math.max(type.lastIndexOf('/'), type.lastIndexOf(':')) + 1);
        }
    }

    /**
     * Returns a cookie's value.
     *
     * @param name the cookie's name
     * @return its value, or {@code null} if the browser has none
     */
    @Nullable
    public String cookie(@NotNull final String name) {
        return this.cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals(name))
                .map(HttpCookie::getValue).findFirst().orElse(null);
    }

    /**
     * Returns a map of alternating names and values that may hold {@code null}, which {@link Map#of} refuses.
     *
     * @param namesAndValues name, value, name, value ...
     * @return the map, in the given order
     */
    @NotNull
    public static Map<String, Object> body(@NotNull final Object... namesAndValues) {
        final Map<String, Object> map = new LinkedHashMap<>();
        for (int index = 0; index < namesAndValues.length; index += 2) {
            map.put((String) namesAndValues[index], namesAndValues[index + 1]);
        }
        return map;
    }

    /**
     * An answer of the server.
     *
     * @param status      the status code
     * @param contentType the {@code Content-Type}, or empty
     * @param location    the {@code Location}, or empty
     * @param body        the body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Answer(int status, @NotNull String contentType, @NotNull String location, @NotNull String body) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Answer {
            Objects.requireNonNull(contentType, "contentType");
            Objects.requireNonNull(location, "location");
            Objects.requireNonNull(body, "body");
        }

        /**
         * Returns the body as a JSON tree.
         *
         * @return the tree
         */
        @NotNull
        public JsonNode tree() {
            return MAPPER.readTree(this.body);
        }

        /**
         * Returns the problem type's name: the last segment of {@code type}.
         *
         * @return the slug, or empty if the body has no type
         */
        @NotNull
        public String problem() {
            final JsonNode type = this.tree().get("type");
            if (type == null || type.isNull()) {
                return "";
            }
            final String text = type.stringValue();
            return text.substring(Math.max(text.lastIndexOf(':'), text.lastIndexOf('/')) + 1);
        }

        /**
         * Returns the status and the body, for assertion messages.
         *
         * @return the status and the body
         */
        @NotNull
        @Override
        public String toString() {
            return this.status + " " + this.body;
        }
    }
}
