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

import de.splatgames.aether.proposals.server.testing.TestPostgres;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.flywaydb.core.Flyway;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Checks that the first migration builds the schema of the first release exactly: the schema and the rows that the
 * migrations before it was written built step by step, recorded in {@code schema-v1.txt} beside this class.
 *
 * <p>The record is the text of {@link SchemaDump}. The second check proves it against the old migrations themselves:
 * {@code node scripts/schema-equivalence.mjs} takes them from a git revision, runs them on one empty database and the
 * first migration on another, and compares both texts. It runs only from that script, since the old migrations are no
 * longer part of the sources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SchemaEquivalenceTest {

    /**
     * The system property with the directory of the old migrations, set by {@code scripts/schema-equivalence.mjs}.
     */
    private static final String CHAIN_PROPERTY = "proposals.schema.chain";

    /**
     * The record of the schema version 1 builds, beside this class.
     */
    private static final String RECORD = "schema-v1.txt";

    /**
     * Where a check that fails writes the texts it compared, for a diff.
     */
    private static final Path OUT = Path.of("target", "schema-equivalence");

    @Test
    @DisplayName("version 1 builds exactly the recorded schema and rows")
    void versionOneMatchesTheRecord() {
        final List<@NotNull String> built = dump("classpath:db/migration", "1");

        final List<@NotNull String> recorded = record();

        write("v1.txt", built);
        assertThat(built).containsExactlyElementsOf(recorded);
    }

    @Test
    @EnabledIfSystemProperty(named = CHAIN_PROPERTY, matches = ".+")
    @DisplayName("the old migrations, run one after another, build exactly what version 1 builds")
    void oldMigrationsMatchVersionOne() {
        final String chain = Path.of(System.getProperty(CHAIN_PROPERTY)).toAbsolutePath().toString();

        final List<@NotNull String> old = dump("filesystem:" + chain, null);
        final List<@NotNull String> squashed = dump("classpath:db/migration", "1");

        write("chain.txt", old);
        write("v1.txt", squashed);
        assertThat(squashed).containsExactlyElementsOf(old);
    }

    /**
     * Migrates an empty database and writes its schema and rows.
     *
     * @param location where Flyway finds the migrations
     * @param target   the last version to run, or {@code null} for all
     * @return the text of {@link SchemaDump}
     */
    @NotNull
    private static List<@NotNull String> dump(@NotNull final String location, @Nullable final String target) {
        try (TestPostgres database = TestPostgres.start()) {
            final DriverManagerDataSource source = new DriverManagerDataSource(database.url(), TestPostgres.USER,
                    database.password());
            final var configuration = Flyway.configure().dataSource(source).locations(location);
            if (target != null) {
                configuration.target(target);
            }
            configuration.load().migrate();
            return SchemaDump.of(JdbcClient.create(source));
        }
    }

    /**
     * Reads the record beside this class.
     *
     * @return its lines
     */
    @NotNull
    private static List<@NotNull String> record() {
        try (InputStream in = Objects.requireNonNull(SchemaEquivalenceTest.class.getResourceAsStream(RECORD),
                RECORD)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Writes a text below {@link #OUT}, so that a failed check can be read as a diff and a new record taken from it.
     *
     * @param name  the file name
     * @param lines the text
     */
    private static void write(@NotNull final String name, @NotNull final List<@NotNull String> lines) {
        try {
            Files.createDirectories(OUT);
            Files.write(OUT.resolve(name), lines, StandardCharsets.UTF_8);
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
