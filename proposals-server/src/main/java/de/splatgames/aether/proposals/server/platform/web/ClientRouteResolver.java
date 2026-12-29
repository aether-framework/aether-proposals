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

package de.splatgames.aether.proposals.server.platform.web;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Finds the browser application's files, and answers the application's own routes with its page, so a link such as
 * {@code /p/AP/12} opened in a new tab or sent in a mail shows the proposal instead of a 404.
 *
 * <p>A path is a route of the application when no file lies there, its first segment is none of the server's own
 * ({@code api}, {@code mcp}, {@code actuator}, {@code v3}, {@code assets}, {@code error}) and its last segment has no
 * dot. So {@code /api/nope}, a missing script and {@code /favicon.ico} stay not found, answered with a problem, and
 * every controller, the MCP endpoint and the health check keep their own answer: they are matched before any file.
 * Without the page, as in a server built without the browser application, a route is not found either.
 *
 * <p>The class is thread-safe; it holds no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public class ClientRouteResolver extends PathResourceResolver {

    /**
     * The application's page.
     */
    @NotNull
    public static final String PAGE = "index.html";

    /**
     * The first path segments that belong to the server, never to the application.
     */
    @NotNull
    private static final Set<String> SERVER_SEGMENTS = Set.of("api", "mcp", "actuator", "v3", "assets", "error");

    /**
     * Creates the resolver.
     */
    public ClientRouteResolver() {
        super();
    }

    /**
     * Finds the file at a path, or the application's page for a route of the application.
     *
     * @param resourcePath the path below the location, without the leading slash
     * @param location     the location of the application's files
     * @return the file or the page, or {@code null} if neither answers the path
     * @throws IOException if the location cannot be read
     */
    @Override
    @Nullable
    protected Resource getResource(@NotNull final String resourcePath, @NotNull final Resource location)
            throws IOException {
        final Resource file = super.getResource(resourcePath, location);
        if (file != null || !isRoute(resourcePath)) {
            return file;
        }
        return super.getResource(PAGE, location);
    }

    /**
     * Tells whether a path is a route of the browser application.
     *
     * @param path the path, with or without the leading slash
     * @return {@code true} if the application's page answers it
     */
    static boolean isRoute(@NotNull final String path) {
        final String trimmed = path.startsWith("/") ? path.substring(1) : path;
        if (trimmed.isEmpty()) {
            return false;
        }
        final int slash = trimmed.indexOf('/');
        final String first = (slash < 0 ? trimmed : trimmed.substring(0, slash)).toLowerCase(Locale.ROOT);
        final String last = trimmed.substring(trimmed.lastIndexOf('/') + 1);
        return !SERVER_SEGMENTS.contains(first) && last.indexOf('.') < 0;
    }
}
