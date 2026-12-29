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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.util.FileSystemUtils;

/**
 * A database on a real PostgreSQL server, started from binaries the build puts below {@code target/postgres}.
 *
 * <p>Each test JVM has one server, started on first use, and {@link #start()} gives a new, empty database on it. So
 * test JVMs side by side share nothing, and neither do two tests of one JVM. What PostgreSQL counts for the whole
 * server, such as {@code pg_stat_activity}, also shows the databases of other tests: ask for
 * {@code current_database()}. A test that takes its server away needs one of its own, from {@link #startAlone()}.
 *
 * <p>The archive's SHA-256 is pinned in the build and checked before anything of it runs. The server listens on a free
 * loopback port, accepts one role with a random password, and keeps its files below {@code target/postgres}. It runs
 * below a small shell that waits on a pipe from this JVM: when the JVM ends, even killed, the pipe closes and the shell
 * stops the server by its process id and deletes its files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestPostgres implements AutoCloseable {

    /** The role of the tests. */
    public static final String USER = "proposals";

    /** The system property with the directory of the archive, the binaries and the data. */
    private static final String ROOT_PROPERTY = "proposals.test.postgres.root";

    /** The system property with the pinned SHA-256 of the archive. */
    private static final String SHA256_PROPERTY = "proposals.test.postgres.sha256";

    /** How long a start, a stop or a tool may take before it counts as hung. */
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    /** The shell above the server. Arguments: the {@code postgres} binary, the cluster directory, the port. */
    private static final String WATCHDOG = """
            trap '' INT TERM HUP
            "$1" -D "$2/data" -p "$3" >"$2/postgres.log" 2>&1 </dev/null &
            server=$!
            read -r _ || true
            kill -INT "$server" 2>/dev/null
            waited=0
            while kill -0 "$server" 2>/dev/null && [ "$waited" -lt 300 ]; do
              sleep 0.1
              waited=$((waited + 1))
            done
            kill -KILL "$server" 2>/dev/null
            wait "$server" 2>/dev/null
            rm -rf -- "$2"
            """;

    /** The settings of the server: loopback only, no durability a test does not need. */
    private static final String SETTINGS = """

            listen_addresses = '127.0.0.1'
            unix_socket_directories = ''
            fsync = off
            synchronous_commit = off
            full_page_writes = off
            max_connections = 400
            shared_buffers = 32MB
            dynamic_shared_memory_type = mmap
            timezone = 'UTC'
            lc_messages = 'C'
            """;

    /** The first and the last port {@link #freePort} looks at, below those the system hands out by itself. */
    private static final int[] PORTS = {15_000, 32_000};

    /** The server of this JVM, started on first use; it ends with the JVM. */
    @Nullable
    private static TestPostgres shared;

    /** The number of databases made on {@link #shared} so far, which names the next one. */
    private static int databases;

    /** The shell that owns the server. */
    @NotNull
    private final Process watchdog;

    /** The port of the server. */
    private final int port;

    /** The password of {@link #USER}. */
    @NotNull
    private final String password;

    /** The name of the database. */
    @NotNull
    private final String database;

    /** Whether the server serves this database only and ends with it. */
    private final boolean alone;

    /** Whether the database was given back. */
    private boolean closed;

    /**
     * Wraps a database of a server.
     *
     * @param watchdog the shell that owns the server
     * @param port     the port of the server
     * @param password the password of {@link #USER}
     * @param database the name of the database
     * @param alone    whether the server ends with this database
     */
    private TestPostgres(@NotNull final Process watchdog, final int port, @NotNull final String password,
                         @NotNull final String database, final boolean alone) {
        this.watchdog = watchdog;
        this.port = port;
        this.password = password;
        this.database = database;
        this.alone = alone;
    }

    /**
     * Tells whether the build found binaries for this platform.
     *
     * @return {@code true} if a server can be started
     */
    public static boolean available() {
        return !System.getProperty(SHA256_PROPERTY, "").isBlank();
    }

    /**
     * Makes an empty database on the server of this JVM, and starts that server if this is the first one.
     *
     * @return the database, ready for connections; closing it deletes it
     */
    @NotNull
    public static synchronized TestPostgres start() {
        if (shared == null) {
            shared = startAlone();
        }
        databases++;
        final TestPostgres made = new TestPostgres(shared.watchdog, shared.port, shared.password,
                "test_" + databases, false);
        shared.execute("CREATE DATABASE " + made.database);
        return made;
    }

    /**
     * Starts a server of its own with an empty database, for a test that stops it.
     *
     * @return the server, ready for connections
     */
    @NotNull
    public static TestPostgres startAlone() {
        return start(freePort(), UUID.randomUUID().toString());
    }

    /**
     * Starts a server with an empty database on a chosen port, for a test whose database appears late.
     *
     * @param port     a free loopback port
     * @param password the password of {@link #USER}
     * @return the server, ready for connections
     */
    @NotNull
    public static TestPostgres start(final int port, @NotNull final String password) {
        try {
            final Path root = Path.of(System.getProperty(ROOT_PROPERTY)).toAbsolutePath();
            final Path binaries = unpack(root);
            final Path cluster = Files.createDirectory(root.resolve("cluster-" + UUID.randomUUID()));
            final Path passwordFile = Files.writeString(cluster.resolve("password"), password, StandardCharsets.UTF_8);
            run(cluster.resolve("initdb.log"), binaries.resolve("bin/initdb").toString(), "-D",
                    cluster.resolve("data").toString(), "-U", USER, "--pwfile=" + passwordFile, "-A", "scram-sha-256",
                    "-E", "UTF8", "--locale-provider=builtin", "--builtin-locale=C.UTF-8", "--no-sync",
                    "--no-instructions");
            Files.writeString(cluster.resolve("data/postgresql.conf"), SETTINGS, StandardCharsets.UTF_8,
                    StandardOpenOption.APPEND);
            final Process watchdog = new ProcessBuilder("/bin/sh", "-c", WATCHDOG, "proposals-test-postgres",
                    binaries.resolve("bin/postgres").toString(), cluster.toString(), Integer.toString(port))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            final TestPostgres server = new TestPostgres(watchdog, port, password, "postgres", true);
            try {
                server.awaitReady(cluster.resolve("postgres.log"));
            } catch (final IOException | RuntimeException exception) {
                server.close();
                throw exception;
            }
            return server;
        } catch (final IOException exception) {
            throw new IllegalStateException("PostgreSQL could not be started", exception);
        }
    }

    /**
     * Returns the JDBC address of the database.
     *
     * @return the address
     */
    @NotNull
    public String url() {
        return "jdbc:postgresql://127.0.0.1:" + this.port + "/" + this.database;
    }

    /**
     * Returns the JDBC address of a server of its own that may not run yet.
     *
     * @param port its port
     * @return the address
     */
    @NotNull
    public static String urlAt(final int port) {
        return "jdbc:postgresql://127.0.0.1:" + port + "/postgres";
    }

    /**
     * Returns the password of {@link #USER}.
     *
     * @return the password
     */
    @NotNull
    public String password() {
        return this.password;
    }

    /**
     * Deletes the database, whoever still uses it, or stops the server if it is one of its own. Calling it again does
     * nothing.
     */
    @Override
    public void close() {
        if (this.alone) {
            this.stop();
        } else if (!this.closed) {
            this.closed = true;
            this.execute("DROP DATABASE " + this.database + " WITH (FORCE)");
        }
    }

    /**
     * Stops the server and deletes its files, for a test that goes on without its database. Calling it again does
     * nothing.
     *
     * @throws IllegalStateException if other tests use the server too, see {@link #startAlone()}
     */
    public void stop() {
        if (!this.alone) {
            throw new IllegalStateException("this server is shared; a test that stops it needs startAlone()");
        }
        try {
            this.watchdog.getOutputStream().close();
            if (!this.watchdog.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                throw new IllegalStateException("PostgreSQL did not stop within " + TIMEOUT);
            }
        } catch (final IOException exception) {
            throw new IllegalStateException("PostgreSQL could not be stopped", exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("stopping PostgreSQL was interrupted", exception);
        }
    }

    /**
     * Runs one statement in the database every server has from the start.
     *
     * @param sql the statement
     */
    private void execute(@NotNull final String sql) {
        try (Connection connection = DriverManager.getConnection(urlAt(this.port), USER, this.password);
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (final SQLException exception) {
            throw new IllegalStateException("PostgreSQL refused: " + sql, exception);
        }
    }

    /**
     * Waits until the server accepts this server's password.
     *
     * @param log the server's log, for the failure message
     * @throws IOException if the log cannot be read
     */
    private void awaitReady(@NotNull final Path log) throws IOException {
        final long deadline = System.nanoTime() + TIMEOUT.toNanos();
        SQLException last = null;
        while (System.nanoTime() < deadline) {
            try (Connection connection = DriverManager.getConnection(this.url(), USER, this.password)) {
                if (connection.isValid(5)) {
                    return;
                }
            } catch (final SQLException exception) {
                last = exception;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(50);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException("PostgreSQL did not start: " + Files.readString(log, StandardCharsets.UTF_8),
                last);
    }

    /**
     * Unpacks the binaries unless an earlier run or another test JVM did. One JVM unpacks while the others wait.
     *
     * @param root the directory with the archive in {@code archive}
     * @return the directory with {@code bin}, {@code lib} and {@code share}
     * @throws IOException if the archive cannot be read
     */
    @NotNull
    static synchronized Path unpack(@NotNull final Path root) throws IOException {
        try (FileChannel file = FileChannel.open(root.resolve("unpacking.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE)) {
            // The lock ends with the channel, and with its JVM, however that ends.
            file.lock();
            return unpackAlone(root);
        }
    }

    /**
     * Unpacks the binaries unless that is done, while no other JVM does.
     *
     * @param root the directory with the archive in {@code archive}
     * @return the directory with {@code bin}, {@code lib} and {@code share}
     * @throws IOException if the archive cannot be read
     */
    @NotNull
    private static Path unpackAlone(@NotNull final Path root) throws IOException {
        final String expected = System.getProperty(SHA256_PROPERTY);
        final Path binaries = root.resolve("binaries-" + expected);
        if (Files.isExecutable(binaries.resolve("bin/postgres"))) {
            return binaries;
        }
        final Path archive;
        try (Stream<Path> files = Files.list(root.resolve("archive"))) {
            final List<Path> archives = files.filter(file -> file.toString().endsWith(".txz")).toList();
            if (archives.size() != 1) {
                throw new IllegalStateException("expected one PostgreSQL archive: " + archives);
            }
            archive = archives.getFirst();
        }
        final String actual = sha256(archive);
        if (!actual.equals(expected)) {
            throw new IllegalStateException(archive + " has the SHA-256 " + actual + ", not the pinned " + expected);
        }
        final Path scratch = root.resolve("unpacking");
        FileSystemUtils.deleteRecursively(scratch);
        Files.createDirectory(scratch);
        run(root.resolve("tar.log"), "tar", "-xJf", archive.toString(), "-C", scratch.toString());
        Files.move(scratch, binaries);
        return binaries;
    }

    /**
     * Returns the SHA-256 of a file.
     *
     * @param file the file
     * @return the digest in lower-case hexadecimal
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String sha256(@NotNull final Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file);
                DigestInputStream digest = new DigestInputStream(input, MessageDigest.getInstance("SHA-256"))) {
            digest.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(digest.getMessageDigest().digest());
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("this JVM has no SHA-256", exception);
        }
    }

    /**
     * Returns a loopback port that is free right now and stays so while a test prepares what listens there: the system
     * never hands it out to another server or connection.
     *
     * @return the port
     */
    public static int freePort() {
        for (int attempt = 0; attempt < 100; attempt++) {
            final int port = ThreadLocalRandom.current().nextInt(PORTS[0], PORTS[1]);
            try (ServerSocket socket = new ServerSocket(port, 1, InetAddress.getLoopbackAddress())) {
                return socket.getLocalPort();
            } catch (final IOException exception) {
                // Somebody listens there; another port will do.
            }
        }
        throw new IllegalStateException("no loopback port is free");
    }

    /**
     * Runs a tool to its end and fails with its output if it fails or hangs.
     *
     * @param log     the file for its output
     * @param command the command and its arguments
     * @throws IOException if the tool cannot be started
     */
    private static void run(@NotNull final Path log, @NotNull final String... command) throws IOException {
        final Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile())
                .start();
        try {
            if (!process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException(command[0] + " did not finish within " + TIMEOUT);
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException(command[0] + " was interrupted", exception);
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(command[0] + " failed: " + Files.readString(log, StandardCharsets.UTF_8));
        }
    }
}
