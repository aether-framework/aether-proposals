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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks that tests side by side get databases that have nothing to do with each other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@EnabledIf(value = "de.splatgames.aether.proposals.server.testing.TestPostgres#available",
        disabledReason = "the build has no PostgreSQL binaries for this platform")
class TestPostgresTest {

    @Test
    @DisplayName("two databases of one test JVM share no table, and closing one leaves the other")
    void separatesDatabases() throws SQLException {
        final TestPostgres one = TestPostgres.start();
        try (TestPostgres other = TestPostgres.start()) {
            run(one, "CREATE TABLE note (id int)");
            assertThat(run(one, "SELECT count(*) FROM pg_tables WHERE tablename = 'note'")).isEqualTo(1);
            assertThat(run(other, "SELECT count(*) FROM pg_tables WHERE tablename = 'note'")).isZero();
            try (Connection user = connect(one)) {
                assertThat(user.isValid(5)).isTrue();
                one.close();
                one.close();
                assertThat(user.isValid(5)).as("a connection somebody left open").isFalse();
            }
            assertThatThrownBy(() -> connect(one).close()).isInstanceOf(SQLException.class);
            assertThat(run(other, "SELECT 1")).isEqualTo(1);
        } finally {
            one.close();
        }
    }

    @Test
    @DisplayName("nobody stops the server other tests use, and a server of its own stops alone")
    void stopsOnlyItsOwn() throws SQLException {
        try (TestPostgres shared = TestPostgres.start(); TestPostgres alone = TestPostgres.startAlone()) {
            assertThatThrownBy(shared::stop).isInstanceOf(IllegalStateException.class);
            assertThat(run(alone, "SELECT 1")).isEqualTo(1);
            alone.stop();
            assertThatThrownBy(() -> connect(alone).close()).isInstanceOf(SQLException.class);
            assertThat(run(shared, "SELECT 1")).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("test JVMs that start together on an empty directory unpack the binaries once and all find them")
    void unpacksOnce(@TempDir @NotNull final Path root) throws Exception {
        final Path archive = Path.of(System.getProperty("proposals.test.postgres.root"), "archive").toAbsolutePath();
        Files.createSymbolicLink(root.resolve("archive"), archive);
        final List<Process> machines = new ArrayList<>();
        try {
            for (int machine = 0; machine < 3; machine++) {
                machines.add(new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Xmx128m", "-cp", System.getProperty("surefire.test.class.path",
                        System.getProperty("java.class.path")),
                        "-Dproposals.test.postgres.sha256=" + System.getProperty("proposals.test.postgres.sha256"),
                        Unpacking.class.getName(), root.toString()).redirectErrorStream(true)
                        .redirectOutput(root.resolve("machine-" + machine + ".log").toFile()).start());
            }
            for (int machine = 0; machine < machines.size(); machine++) {
                assertThat(machines.get(machine).waitFor(60, TimeUnit.SECONDS)).isTrue();
                assertThat(Files.readString(root.resolve("machine-" + machine + ".log"))).isEqualTo("complete");
            }
        } finally {
            machines.forEach(Process::destroyForcibly);
        }
    }

    /**
     * What each of the test JVMs of {@link #unpacksOnce} does.
     */
    static final class Unpacking {

        /**
         * Unpacks the binaries and says whether they are all there.
         *
         * @param arguments the directory with the archive
         * @throws Exception if that fails
         */
        public static void main(@NotNull final String... arguments) throws Exception {
            final Path binaries = TestPostgres.unpack(Path.of(arguments[0]));
            System.out.print(Files.isExecutable(binaries.resolve("bin/initdb"))
                    && Files.isDirectory(binaries.resolve("share")) ? "complete" : "incomplete");
        }
    }

    /**
     * Connects to a database.
     *
     * @param postgres the database
     * @return the connection
     * @throws SQLException if it does not answer
     */
    @NotNull
    private static Connection connect(@NotNull final TestPostgres postgres) throws SQLException {
        return DriverManager.getConnection(postgres.url(), TestPostgres.USER, postgres.password());
    }

    /**
     * Runs a statement.
     *
     * @param postgres the database
     * @param sql      the statement
     * @return the number it answers, 0 without an answer
     * @throws SQLException if it fails
     */
    private static int run(@NotNull final TestPostgres postgres, @NotNull final String sql) throws SQLException {
        try (Connection connection = connect(postgres); Statement statement = connection.createStatement()) {
            if (!statement.execute(sql)) {
                return 0;
            }
            try (ResultSet result = statement.getResultSet()) {
                result.next();
                return result.getInt(1);
            }
        }
    }
}
