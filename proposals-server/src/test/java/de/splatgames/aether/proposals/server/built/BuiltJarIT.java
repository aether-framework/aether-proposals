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

package de.splatgames.aether.proposals.server.built;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import de.splatgames.aether.proposals.server.testing.ServerClient;
import de.splatgames.aether.proposals.server.testing.TestPostgres;
import de.splatgames.aether.proposals.server.testing.TestSecretKey;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * Starts the finished, executable jar as an operator would, with {@code java -jar} and a database, and checks that it
 * serves the browser application and its health check.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@EnabledIf(value = "de.splatgames.aether.proposals.server.testing.TestPostgres#available",
        disabledReason = "the build has no PostgreSQL binaries for this platform")
class BuiltJarIT {

    /**
     * How long the jar may take to start.
     */
    private static final Duration START = Duration.ofSeconds(90);

    /**
     * The directory for the output of the jar.
     */
    @TempDir
    @Nullable
    static Path logs;

    /**
     * The database of the jar.
     */
    @Nullable
    private static TestPostgres database;

    /**
     * The running jar.
     */
    @Nullable
    private static Process server;

    /**
     * The client of the running jar.
     */
    @Nullable
    private static ServerClient client;

    /**
     * Starts the jar on a free loopback port and waits until its health check answers.
     *
     * @throws Exception if it does not start in time
     */
    @BeforeAll
    static void start() throws Exception {
        database = TestPostgres.start();
        final int port = TestPostgres.freePort();
        final Path log = requireLogs().resolve("server.log");
        final ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx384m",
                "-XX:TieredStopAtLevel=1", "-jar", System.getProperty("proposals.built.jar"),
                "--server.address=127.0.0.1", "--server.port=" + port,
                "--spring.datasource.url=" + database.url(), "--spring.datasource.username=" + TestPostgres.USER,
                "--spring.datasource.password=" + database.password());
        // The key goes in through the environment, as in a real deployment, and so stays out of the process list.
        builder.environment().put("PROPOSALS_SECRET_KEY", TestSecretKey.VALUE);
        server = builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        client = new ServerClient(port);
        final long deadline = System.nanoTime() + START.toNanos();
        while (System.nanoTime() < deadline) {
            if (!server.isAlive()) {
                throw new IllegalStateException("the jar ended: " + Files.readString(log, StandardCharsets.UTF_8));
            }
            try {
                if (client.get("/actuator/health", "application/json").statusCode() == 200) {
                    return;
                }
            } catch (final IOException exception) {
                // Not listening yet.
            }
            TimeUnit.MILLISECONDS.sleep(100);
        }
        throw new IllegalStateException("the jar did not start within " + START + ": "
                + Files.readString(log, StandardCharsets.UTF_8));
    }

    /**
     * Stops the jar and deletes its database.
     *
     * @throws InterruptedException if the wait for the end is interrupted
     */
    @AfterAll
    static void stop() throws InterruptedException {
        if (server != null) {
            server.destroy();
            if (!server.waitFor(30, TimeUnit.SECONDS)) {
                server.destroyForcibly();
            }
        }
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("the jar serves the browser application at the root")
    void servesApplication() throws IOException {
        assumeFalse(Boolean.getBoolean("proposals.web.skip"), "the jar was built without the browser application");

        final HttpResponse<String> response = requireClient().get("/", "text/html");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("<title>Aether Proposals</title>", "<div id=\"root\"></div>");
    }

    @Test
    @DisplayName("the jar answers a deep link with the browser application, a missing public page with it and a 404, "
            + "and an unknown API path with a problem")
    void servesDeepLinks() throws IOException {
        assumeFalse(Boolean.getBoolean("proposals.web.skip"), "the jar was built without the browser application");

        for (final String path : new String[] {"/p/AP/new", "/p/AP/settings", "/sign-in", "/demo"}) {
            final HttpResponse<String> response = requireClient().get(path, "text/html");
            assertThat(response.statusCode()).as(path).isEqualTo(200);
            assertThat(response.body()).as(path).contains("<div id=\"root\"></div>");
        }
        for (final String path : new String[] {"/p/AP", "/p/AP/12"}) {
            final HttpResponse<String> response = requireClient().get(path, "text/html");
            assertThat(response.statusCode()).as(path).isEqualTo(404);
            assertThat(response.body()).as(path).contains("<div id=\"root\"></div><noscript>")
                    .containsPattern("<script type=\"module\" crossorigin src=\"/assets/index-[^\"]+\\.js\">");
        }
        final HttpResponse<String> unknown = requireClient().get("/api/v1/does-not-exist", "application/json");
        assertThat(unknown.statusCode()).isEqualTo(404);
        assertThat(unknown.headers().firstValue("Content-Type")).hasValueSatisfying(type ->
                assertThat(type).startsWith("application/problem+json"));
        assertThat(requireClient().get("/assets/missing.js", "*/*").statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("the jar's manifest names the project's version, which the server reports to agents")
    void manifestNamesVersion() throws IOException {
        try (JarFile jar = new JarFile(System.getProperty("proposals.built.jar"))) {
            final Manifest manifest = jar.getManifest();
            assertThat(manifest).isNotNull();
            assertThat(manifest.getMainAttributes().getValue("Implementation-Version"))
                    .isEqualTo(System.getProperty("proposals.built.version"))
                    .isNotBlank();
        }
    }

    @Test
    @DisplayName("the jar's health check answers UP")
    void healthIsUp() throws IOException {
        final HttpResponse<String> response = requireClient().get("/actuator/health", "application/json");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"status\":\"UP\"}");
    }

    /**
     * Returns the client of the running jar.
     *
     * @return the client
     */
    @NotNull
    private static ServerClient requireClient() {
        assertThat(client).as("the jar was started").isNotNull();
        return client;
    }

    /**
     * Returns the directory for the output of the jar.
     *
     * @return the directory
     */
    @NotNull
    private static Path requireLogs() {
        assertThat(logs).as("JUnit made the directory").isNotNull();
        return logs;
    }
}
