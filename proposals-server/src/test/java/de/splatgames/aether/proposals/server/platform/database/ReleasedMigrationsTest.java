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

package de.splatgames.aether.proposals.server.platform.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Keeps released migrations as they were released. A database of an instance has run them already, and Flyway refuses
 * to start once a migration it ran reads differently, or once a new migration sorts below one it ran. So every
 * migration of a release is pinned in {@code released-migrations.properties} beside this class, by version and the
 * SHA-256 of its text, and every migration that is not pinned must be numbered above the highest pinned one.
 *
 * <p>A release adds the lines of its new migrations to that file; nothing else ever changes it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReleasedMigrationsTest {

    /**
     * The record of the released migrations, beside this class: one line {@code <version>=<sha256>} per migration.
     */
    private static final String RECORD = "released-migrations.properties";

    /**
     * The name of a migration: a version, a description and the suffix.
     */
    private static final Pattern NAME = Pattern.compile("V([1-9][0-9]*)__[A-Za-z0-9_]+\\.sql");

    @Test
    @DisplayName("the migrations keep every released one unchanged and number new ones above them")
    void migrationsKeepTheReleasedOnes() {
        final Map<@NotNull String, @NotNull String> files = migrations();

        final List<@NotNull String> problems = check(released(), files);

        assertThat(problems).isEmpty();
    }

    @Test
    @DisplayName("the first release pins version 1")
    void firstReleasePinsVersionOne() {
        assertThat(released()).containsKey(1L);
    }

    @Test
    @DisplayName("a released migration whose text changed is refused")
    void changedReleasedMigrationIsRefused() {
        final Map<Long, String> released = Map.of(1L, sha256("CREATE TABLE a (id int);\n"));

        final List<String> problems = check(released, Map.of("V1__initial.sql", "CREATE TABLE a (id bigint);\n"));

        assertThat(problems).singleElement().asString().contains("V1__initial.sql").contains("changed");
    }

    @Test
    @DisplayName("a released migration that is gone is refused")
    void missingReleasedMigrationIsRefused() {
        final Map<Long, String> released = Map.of(1L, sha256("x\n"), 2L, sha256("y\n"));

        final List<String> problems = check(released, Map.of("V1__initial.sql", "x\n"));

        assertThat(problems).singleElement().asString().contains("version 2").contains("missing");
    }

    @Test
    @DisplayName("a new migration numbered at or below the highest released one is refused")
    void newMigrationBelowTheReleasedOnesIsRefused() {
        final Map<Long, String> released = Map.of(1L, sha256("x\n"), 5L, sha256("y\n"));

        final List<String> problems = check(released,
                Map.of("V1__initial.sql", "x\n", "V5__five.sql", "y\n", "V3__late.sql", "z\n", "V6__next.sql", "w\n"));

        assertThat(problems).singleElement().asString().contains("V3__late.sql").contains("above 5");
    }

    @Test
    @DisplayName("a second migration with a released version is refused")
    void secondMigrationWithAReleasedVersionIsRefused() {
        final Map<Long, String> released = Map.of(1L, sha256("x\n"));

        final List<String> problems = check(released, Map.of("V1__initial.sql", "x\n", "V1__other.sql", "y\n"));

        assertThat(problems).isNotEmpty().anySatisfy(problem -> assertThat(problem).contains("V1__other.sql"));
    }

    @Test
    @DisplayName("a file in the migration folder that Flyway would read under another rule is refused")
    void strangeNameIsRefused() {
        final Map<Long, String> released = Map.of(1L, sha256("x\n"));

        final List<String> problems = check(released, Map.of("V1__initial.sql", "x\n", "R__view.sql", "y\n"));

        assertThat(problems).singleElement().asString().contains("R__view.sql");
    }

    @Test
    @DisplayName("line endings do not count as a change, so a checkout on Windows passes")
    void lineEndingsDoNotCount() {
        final Map<Long, String> released = Map.of(1L, sha256("a\nb\n"));

        assertThat(check(released, Map.of("V1__initial.sql", "a\r\nb\r\n"))).isEmpty();
    }

    @Test
    @DisplayName("new migrations above the released ones pass")
    void newMigrationAboveTheReleasedOnesPasses() {
        final Map<Long, String> released = Map.of(1L, sha256("x\n"));

        assertThat(check(released, Map.of("V1__initial.sql", "x\n", "V2__next.sql", "y\n"))).isEmpty();
    }

    /**
     * Compares the migrations with the record of the released ones.
     *
     * @param released the released versions and the SHA-256 of their texts
     * @param files    the migration files by name, with their texts
     * @return one line per problem, empty when the migrations keep the released ones
     */
    private static @NotNull List<@NotNull String> check(final @NotNull Map<Long, String> released,
            final @NotNull Map<String, String> files) {
        final List<String> problems = new ArrayList<>();
        final long highest = released.keySet().stream().mapToLong(Long::longValue).max().orElse(0);
        final Map<Long, String> found = new TreeMap<>();
        for (final Map.Entry<String, String> file : new TreeMap<>(files).entrySet()) {
            final Matcher name = NAME.matcher(file.getKey());
            if (!name.matches()) {
                problems.add(file.getKey() + " is not named V<number>__<description>.sql");
                continue;
            }
            final long version = Long.parseLong(name.group(1));
            final String pinned = released.get(version);
            if (found.putIfAbsent(version, file.getKey()) != null) {
                problems.add(file.getKey() + " takes version " + version + " of " + found.get(version));
            } else if (pinned != null && !pinned.equals(sha256(file.getValue()))) {
                problems.add(file.getKey() + " was released and has changed since; write a new migration instead");
            } else if (pinned == null && version <= highest) {
                problems.add(file.getKey() + " is new and must be numbered above " + highest
                        + ", the highest released version");
            }
        }
        for (final Long version : new TreeMap<>(released).keySet()) {
            if (!found.containsKey(version)) {
                problems.add("the released migration of version " + version + " is missing");
            }
        }
        return problems;
    }

    /**
     * Hashes the text of a migration as Flyway reads it: line endings do not count.
     *
     * @param text the migration's text
     * @return the SHA-256 in lower-case hex
     */
    private static @NotNull String sha256(final @NotNull String text) {
        try {
            final byte[] lines = text.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(lines));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("every JVM has SHA-256", e);
        }
    }

    /**
     * Reads the record of the released migrations.
     *
     * @return the released versions and the SHA-256 of their texts
     */
    private static @NotNull Map<Long, String> released() {
        final Properties record = new Properties();
        try (InputStream in = Objects.requireNonNull(ReleasedMigrationsTest.class.getResourceAsStream(RECORD),
                RECORD)) {
            record.load(in);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
        final Map<Long, String> released = new TreeMap<>();
        record.forEach((version, hash) -> released.put(Long.parseLong((String) version), (String) hash));
        return released;
    }

    /**
     * Reads the migration files from the classpath, where Flyway finds them.
     *
     * @return the files by name, with their texts
     */
    private static @NotNull Map<@NotNull String, @NotNull String> migrations() {
        final URL folder = Objects.requireNonNull(
                ReleasedMigrationsTest.class.getClassLoader().getResource("db/migration"), "db/migration");
        final Map<String, String> files = new TreeMap<>();
        try (Stream<Path> paths = Files.list(Path.of(folder.toURI()))) {
            for (final Path path : paths.toList()) {
                files.put(path.getFileName().toString(), Files.readString(path, StandardCharsets.UTF_8));
            }
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        } catch (final URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        return files;
    }
}
