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

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;

/**
 * Sends plain HTTP requests to a server on the loopback interface, as a browser would, and gives back the whole
 * answer.
 *
 * <p>Every request has a bound of ten seconds; a server that does not answer within it fails the test instead of
 * hanging the build. The client follows no redirects, so a test sees them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ServerClient {

    /**
     * How long one request may take.
     */
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /**
     * The client of all requests.
     */
    @NotNull
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER).build();

    /**
     * The address of the server, without a trailing slash.
     */
    @NotNull
    private final String base;

    /**
     * Creates a client for a server on a loopback port.
     *
     * @param port the port of the server
     */
    public ServerClient(final int port) {
        this.base = "http://127.0.0.1:" + port;
    }

    /**
     * Sends a {@code GET} request.
     *
     * @param path   the path with its query, starting with a slash
     * @param accept the media types the request accepts
     * @return the answer with its body as text
     * @throws IOException if the server cannot be reached or does not answer in time
     */
    @NotNull
    public HttpResponse<String> get(@NotNull final String path, @NotNull final String accept) throws IOException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create(this.base + path)).timeout(TIMEOUT)
                .header("Accept", accept).GET().build();
        try {
            return this.http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("the request was interrupted", exception);
        }
    }
}
