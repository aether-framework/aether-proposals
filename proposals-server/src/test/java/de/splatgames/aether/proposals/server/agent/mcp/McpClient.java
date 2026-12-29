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

package de.splatgames.aether.proposals.server.agent.mcp;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Speaks the agent protocol to the endpoint of a running test server, one JSON-RPC request per HTTP request.
 *
 * <p>Each call sends the bearer token it is given, so one client serves every token of a test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class McpClient {

    /**
     * Reads and writes the JSON bodies.
     */
    @NotNull
    static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * How long one request may take before the test fails.
     */
    @NotNull
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /**
     * Numbers the requests.
     */
    @NotNull
    private static final AtomicLong IDS = new AtomicLong();

    /**
     * The server's port.
     */
    private final int port;

    /**
     * The {@code Origin} header to send, or {@code null} to send none.
     */
    @Nullable
    private final String origin;

    /**
     * Sends the requests.
     */
    @NotNull
    private final HttpClient client;

    /**
     * Creates a client for a server.
     *
     * @param port the server's port
     */
    McpClient(final int port) {
        this(port, null);
    }

    /**
     * Creates a client that sends an {@code Origin} header, as a browser would.
     *
     * @param port   the server's port
     * @param origin the origin to send, or {@code null} to send none
     */
    McpClient(final int port, @Nullable final String origin) {
        this.port = port;
        this.origin = origin;
        this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(TIMEOUT).build();
    }

    /**
     * Sends one JSON-RPC request.
     *
     * @param token  the bearer token, or {@code null} to send none
     * @param method the JSON-RPC method, such as {@code tools/call}
     * @param params the parameters
     * @return the HTTP status and the body
     * @throws IOException if the request fails
     */
    @NotNull
    Answer rpc(@Nullable final String token, @NotNull final String method, @NotNull final Map<String, ?> params)
            throws IOException {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", IDS.incrementAndGet());
        body.put("method", method);
        body.put("params", params);
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.port
                        + "/mcp")).timeout(TIMEOUT).header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body), StandardCharsets.UTF_8));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (this.origin != null) {
            request.header("Origin", this.origin);
        }
        try {
            final HttpResponse<String> response = this.client.send(request.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            final String text = response.body();
            return new Answer(response.statusCode(), text == null || text.isBlank() ? JSON.missingNode()
                    : JSON.readTree(text), response.headers().firstValue("WWW-Authenticate").orElse(""));
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", exception);
        }
    }

    /**
     * Calls a tool.
     *
     * @param token     the bearer token
     * @param tool      the tool's name
     * @param arguments the arguments
     * @return the answer; the tool's result is in {@link Answer#result()}
     * @throws IOException if the request fails
     */
    @NotNull
    Answer call(@Nullable final String token, @NotNull final String tool, @NotNull final Map<String, ?> arguments)
            throws IOException {
        return this.rpc(token, "tools/call", Map.of("name", tool, "arguments", arguments));
    }

    /**
     * An answer from the endpoint.
     *
     * @param status       the HTTP status
     * @param body         the JSON-RPC answer, a missing node without a body
     * @param authenticate the {@code WWW-Authenticate} header, empty without one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Answer(int status, @NotNull JsonNode body, @NotNull String authenticate) {

        /**
         * Returns the JSON-RPC result.
         *
         * @return the result, a missing node for an error
         */
        @NotNull
        JsonNode result() {
            return this.body.path("result");
        }

        /**
         * Returns whether a tool call ended in a refusal.
         *
         * @return whether the tool result is marked as an error
         */
        boolean refused() {
            return this.result().path("isError").asBoolean(false);
        }

        /**
         * Returns the structured content of a tool result: the REST answer, or the problem document of a refusal.
         *
         * @return the structured content
         */
        @NotNull
        JsonNode content() {
            return this.result().path("structuredContent");
        }

        /**
         * Returns the problem type's last segment of a refused tool call.
         *
         * @return for example {@code agent-read-only}, empty if the call was not refused with a problem
         */
        @NotNull
        String problem() {
            final String type = this.content().path("type").asString("");
            return type.substring(Math.max(type.lastIndexOf('/'), type.lastIndexOf(':')) + 1);
        }

        /**
         * Returns the HTTP status a refusal carries in its problem document, or 200 for a success.
         *
         * @return the status the same call would have had over REST
         */
        int toolStatus() {
            return this.refused() ? this.content().path("status").asInt(0) : 200;
        }
    }
}
