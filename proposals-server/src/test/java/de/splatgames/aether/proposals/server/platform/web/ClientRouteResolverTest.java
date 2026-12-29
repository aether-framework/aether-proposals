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

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

/**
 * Checks which paths the server answers with the browser application's page, so a deep link opened in a new tab
 * works, and which keep their own answer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClientRouteResolverTest {

    /**
     * Where the test's application lies.
     */
    private static final Resource LOCATION = new ClassPathResource("client-routes/");

    @ParameterizedTest
    @ValueSource(strings = {"p/AP", "p/AP/12", "p/AP/12/versions", "sign-in", "demo", "accept-invitation",
            "confirm-registration", "account", "some/unknown/page"})
    @DisplayName("a route of the browser application is answered with its page")
    void clientRoutes(@NotNull final String path) throws IOException {
        final Resource resource = resolve(path);

        assertThat(resource).isNotNull();
        assertThat(resource.getFilename()).isEqualTo("index.html");
    }

    @Test
    @DisplayName("a file that exists is answered with itself")
    void files() throws IOException {
        final Resource resource = resolve("assets/app.js");

        assertThat(resource).isNotNull();
        assertThat(resource.getFilename()).isEqualTo("app.js");
    }

    @ParameterizedTest
    @ValueSource(strings = {"api/nope", "api", "mcp", "mcp/x", "actuator/env", "v3/api-docs", "assets/missing.js",
            "assets/missing", "favicon.ico", "p/AP/file.txt", "error"})
    @DisplayName("the server's own paths and missing files are not answered with the page")
    void ownPaths(@NotNull final String path) {
        assertThat(resolve(path)).isNull();
    }

    @Test
    @DisplayName("without the application's page, a route is not found instead of failing")
    void withoutPage() {
        final Resource empty = new ClassPathResource("client-routes/assets/");

        assertThat(new ClientRouteResolver().resolveResource(null, "p/AP", List.of(empty), null)).isNull();
    }

    /**
     * Resolves a path against the test's application.
     *
     * @param path the path, without the leading slash
     * @return the resource, or {@code null} if the path is not answered from the application
     */
    @Nullable
    private static Resource resolve(@NotNull final String path) {
        return new ClientRouteResolver().resolveResource(null, path, List.of(LOCATION), null);
    }
}
