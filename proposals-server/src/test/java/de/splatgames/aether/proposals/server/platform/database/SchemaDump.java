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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Writes the schema {@code public} of a database, and the rows its tables hold, as plain text that is the same for two
 * databases exactly when their schemas and rows are the same.
 *
 * <p>The text is read from the system catalogs, so it needs no {@code pg_dump}: every table, view and sequence with
 * its columns in their order (types, defaults, nullability, identity, collation), every constraint and index by name
 * and definition, every function, trigger, type, policy, comment and grant, the installed extensions, and the rows of
 * every table but Flyway's own history. A column's position counts, its number does not, so a column that a migration
 * dropped leaves no trace. Times in rows are written as {@code <time>}, since a migration that stamps a row with the
 * current time stamps it differently on every run; every other value is compared as it is.
 *
 * <p>Each line starts with the kind of the object and its name, and the lines of a part are sorted, so the text does
 * not depend on the order in which the objects were created.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaDump {

    /**
     * The table Flyway keeps its history in: its rows differ by design between two ways to the same schema.
     */
    private static final String HISTORY = "flyway_schema_history";

    /**
     * The catalog queries, each returning one text column of lines. Every query is limited to the schema
     * {@code public} and leaves out Flyway's history table.
     */
    private static final List<String> QUERIES = List.of(
            // Relations with their kind, options and row security.
            """
            SELECT 'relation ' || c.relname || ' kind=' || c.relkind::text || ' options='
                   || coalesce(c.reloptions::text, '')
                   || ' rls=' || c.relrowsecurity || ' forced=' || c.relforcerowsecurity
                   || ' persistence=' || c.relpersistence::text
            FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v', 'm', 'S', 'f') AND c.relname <> :history
            """,
            // Columns, numbered by their position among the columns that are left.
            """
            SELECT 'column ' || c.relname || '.' || lpad(row_number() OVER (PARTITION BY c.oid ORDER BY a.attnum)::text,
                   3, '0') || ' ' || a.attname || ' ' || format_type(a.atttypid, a.atttypmod)
                   || CASE WHEN a.attnotnull THEN ' NOT NULL' ELSE '' END
                   || coalesce(' DEFAULT ' || pg_get_expr(d.adbin, d.adrelid), '')
                   || CASE a.attidentity WHEN '' THEN '' ELSE ' IDENTITY ' || a.attidentity::text END
                   || CASE a.attgenerated WHEN '' THEN '' ELSE ' GENERATED ' || a.attgenerated::text END
                   || CASE WHEN a.attcollation <> t.typcollation THEN ' COLLATE ' || co.collname ELSE '' END
                   || ' storage=' || a.attstorage::text || ' compression='
                   || coalesce(nullif(a.attcompression::text, ''), '-')
                   || ' statistics=' || coalesce(a.attstattarget::text, '-')
            FROM pg_attribute a
            JOIN pg_class c ON c.oid = a.attrelid
            JOIN pg_namespace n ON n.oid = c.relnamespace
            JOIN pg_type t ON t.oid = a.atttypid
            LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
            LEFT JOIN pg_collation co ON co.oid = a.attcollation
            WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v', 'm', 'f') AND c.relname <> :history
              AND a.attnum > 0 AND NOT a.attisdropped
            """,
            // Constraints by name and definition, including deferral, and NOT NULL constraints by name.
            """
            SELECT 'constraint ' || c.relname || '.' || k.conname || ' ' || k.contype::text || ' '
                   || pg_get_constraintdef(k.oid) || ' deferrable=' || k.condeferrable
                   || ' deferred=' || k.condeferred || ' valid=' || k.convalidated
                   || ' inherit=' || NOT k.connoinherit
            FROM pg_constraint k
            JOIN pg_class c ON c.oid = k.conrelid
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relname <> :history
            """,
            // Indexes by name and full definition, including partial and unique ones.
            """
            SELECT 'index ' || tablename || '.' || indexname || ' ' || indexdef
            FROM pg_indexes WHERE schemaname = 'public' AND tablename <> :history
            """,
            // Sequences with their settings, the column that owns them and their current value.
            """
            SELECT 'sequence ' || s.sequencename || ' ' || s.data_type || ' start=' || s.start_value
                   || ' min=' || s.min_value || ' max=' || s.max_value || ' increment=' || s.increment_by
                   || ' cycle=' || s.cycle || ' cache=' || s.cache_size || ' last=' || coalesce(s.last_value::text, '-')
                   || ' owner=' || coalesce((SELECT oc.relname || '.' || oa.attname
                                             FROM pg_depend dep
                                             JOIN pg_class oc ON oc.oid = dep.refobjid
                                             JOIN pg_attribute oa ON oa.attrelid = dep.refobjid
                                                  AND oa.attnum = dep.refobjsubid
                                             WHERE dep.classid = 'pg_class'::regclass
                                               AND dep.objid = (quote_ident(s.schemaname) || '.'
                                                   || quote_ident(s.sequencename))::regclass
                                               AND dep.refclassid = 'pg_class'::regclass
                                               AND dep.deptype IN ('a', 'i')), '-')
            FROM pg_sequences s WHERE s.schemaname = 'public' AND s.sequencename NOT LIKE :historyPrefix
            """,
            // Views and materialized views by their definition.
            """
            SELECT 'view ' || c.relname || ' ' || pg_get_viewdef(c.oid, true)
            FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relkind IN ('v', 'm')
            """,
            // Functions and procedures by their full definition, with their grants.
            """
            SELECT 'function ' || p.proname || '(' || pg_get_function_identity_arguments(p.oid) || ') '
                   || pg_get_functiondef(p.oid) || ' acl=' || coalesce(p.proacl::text, '-')
            FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
            WHERE n.nspname = 'public' AND p.prokind IN ('f', 'p', 'w')
            """,
            // Triggers by their full definition and whether they are enabled.
            """
            SELECT 'trigger ' || c.relname || '.' || t.tgname || ' ' || pg_get_triggerdef(t.oid, true)
                   || ' enabled=' || t.tgenabled::text
            FROM pg_trigger t
            JOIN pg_class c ON c.oid = t.tgrelid
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND NOT t.tgisinternal
            """,
            // Enum, domain and composite types of their own, and range types.
            """
            SELECT 'type ' || t.typname || ' ' || t.typtype::text || ' '
                   || coalesce((SELECT string_agg(e.enumlabel, ',' ORDER BY e.enumsortorder)
                                FROM pg_enum e WHERE e.enumtypid = t.oid), '')
                   || coalesce(' base=' || format_type(t.typbasetype, t.typtypmod), '')
                   || ' notnull=' || t.typnotnull || coalesce(' default=' || t.typdefault, '')
                   || coalesce((SELECT ' ' || string_agg(pg_get_constraintdef(k.oid), ' ' ORDER BY k.conname)
                                FROM pg_constraint k WHERE k.contypid = t.oid), '')
            FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
            WHERE n.nspname = 'public' AND t.typtype IN ('e', 'd', 'r', 'm')
               OR (n.nspname = 'public' AND t.typtype = 'c'
                   AND (SELECT c.relkind FROM pg_class c WHERE c.oid = t.typrelid) = 'c')
            """,
            // Row security policies.
            """
            SELECT 'policy ' || tablename || '.' || policyname || ' ' || permissive || ' ' || roles::text || ' ' || cmd
                   || ' using=' || coalesce(qual, '-') || ' check=' || coalesce(with_check, '-')
            FROM pg_policies WHERE schemaname = 'public'
            """,
            // Comments on relations, columns, functions, constraints, triggers and types.
            """
            SELECT 'comment ' || CASE
                       WHEN d.classoid = 'pg_class'::regclass AND d.objsubid = 0 THEN 'relation '
                           || (SELECT relname FROM pg_class WHERE oid = d.objoid)
                       WHEN d.classoid = 'pg_class'::regclass THEN 'column '
                           || (SELECT relname FROM pg_class WHERE oid = d.objoid) || '.'
                           || (SELECT attname FROM pg_attribute WHERE attrelid = d.objoid AND attnum = d.objsubid)
                       WHEN d.classoid = 'pg_proc'::regclass THEN 'function '
                           || (SELECT proname FROM pg_proc WHERE oid = d.objoid)
                       WHEN d.classoid = 'pg_constraint'::regclass THEN 'constraint '
                           || (SELECT conname FROM pg_constraint WHERE oid = d.objoid)
                       WHEN d.classoid = 'pg_trigger'::regclass THEN 'trigger '
                           || (SELECT tgname FROM pg_trigger WHERE oid = d.objoid)
                       WHEN d.classoid = 'pg_type'::regclass THEN 'type '
                           || (SELECT typname FROM pg_type WHERE oid = d.objoid)
                       ELSE d.classoid::regclass::text || ' ' || d.objoid END
                   || ' = ' || d.description
            FROM pg_description d
            WHERE (d.classoid = 'pg_class'::regclass AND d.objoid IN (
                       SELECT c.oid FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                       WHERE n.nspname = 'public'))
               OR (d.classoid = 'pg_proc'::regclass AND d.objoid IN (
                       SELECT p.oid FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
                       WHERE n.nspname = 'public'))
               OR (d.classoid = 'pg_constraint'::regclass AND d.objoid IN (
                       SELECT k.oid FROM pg_constraint k JOIN pg_namespace n ON n.oid = k.connamespace
                       WHERE n.nspname = 'public'))
               OR (d.classoid = 'pg_trigger'::regclass AND d.objoid IN (
                       SELECT t.oid FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid
                       JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public'))
               OR (d.classoid = 'pg_type'::regclass AND d.objoid IN (
                       SELECT t.oid FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
                       WHERE n.nspname = 'public'))
            """,
            // Grants on relations beyond those of their owner.
            """
            SELECT 'grant ' || c.relname || ' ' || coalesce(c.relacl::text, '-')
            FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relacl IS NOT NULL AND c.relname <> :history
            """,
            // Installed extensions.
            """
            SELECT 'extension ' || extname || ' ' || extversion FROM pg_extension
            """);

    /**
     * Not to be made: the class holds only {@link #of}.
     */
    private SchemaDump() {
    }

    /**
     * Writes the schema {@code public} of a database and the rows of its tables. A definition that spans lines, such
     * as a function's body, stays one line: its line breaks read {@code \n} and its backslashes {@code \\}, so
     * the lines compare one to one.
     *
     * @param database the database to read; read only
     * @return the lines of the schema, then those of the rows, each part sorted, one line each
     * @throws NullPointerException if {@code database} is {@code null}
     */
    @NotNull
    static List<@NotNull String> of(@NotNull final JdbcClient database) {
        Objects.requireNonNull(database, "database");
        final List<@NotNull String> lines = new ArrayList<>();
        for (final String query : QUERIES) {
            lines.addAll(database.sql(query)
                    .param("history", HISTORY)
                    .param("historyPrefix", HISTORY + "%")
                    .query(String.class).list().stream()
                    .map(line -> line.replace("\\", "\\\\").replace("\n", "\\n"))
                    .sorted().toList());
        }
        lines.addAll(rows(database));
        return lines;
    }

    /**
     * Writes the rows of every table but Flyway's history, one line per row as a JSON object, with every time written
     * as {@code <time>}.
     *
     * @param database the database to read
     * @return the lines, sorted
     */
    @NotNull
    private static List<@NotNull String> rows(@NotNull final JdbcClient database) {
        final List<@NotNull String> tables = database.sql("""
                SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p') AND c.relname <> :history ORDER BY c.relname
                """).param("history", HISTORY).query(String.class).list();
        final List<@NotNull String> lines = new ArrayList<>();
        for (final String table : tables) {
            final List<@NotNull String> times = database.sql("""
                    SELECT a.attname FROM pg_attribute a
                    WHERE a.attrelid = ('public.' || quote_ident(:table))::regclass AND a.attnum > 0
                      AND NOT a.attisdropped
                      AND a.atttypid IN ('timestamptz'::regtype, 'timestamp'::regtype, 'date'::regtype,
                                         'time'::regtype, 'timetz'::regtype)
                    """).param("table", table).query(String.class).list();
            final StringBuilder row = new StringBuilder("to_jsonb(t)");
            for (final String time : times) {
                row.insert(0, '(').append(" || jsonb_build_object(").append(literal(time)).append(", CASE WHEN t.")
                        .append(identifier(time)).append(" IS NULL THEN NULL ELSE '<time>' END))");
            }
            database.sql("SELECT (" + row + ")::text FROM public." + identifier(table) + " t")
                    .query(String.class).list().stream()
                    .map(json -> "row " + table + " " + json)
                    .sorted()
                    .forEach(lines::add);
        }
        return lines;
    }

    /**
     * Quotes a name read from the catalog as an SQL identifier.
     *
     * @param name the name
     * @return the name in double quotes, with inner quotes doubled
     */
    @NotNull
    private static String identifier(@NotNull final String name) {
        return '"' + name.replace("\"", "\"\"") + '"';
    }

    /**
     * Quotes a name read from the catalog as an SQL text literal.
     *
     * @param name the name
     * @return the name in single quotes, with inner quotes doubled
     */
    @NotNull
    private static String literal(@NotNull final String name) {
        return '\'' + name.replace("'", "''") + '\'';
    }
}
