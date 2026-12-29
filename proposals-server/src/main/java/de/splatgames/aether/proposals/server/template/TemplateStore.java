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


package de.splatgames.aether.proposals.server.template;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorRows;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores the versions of each project's template. A stored version is never changed or deleted (the database refuses
 * it), so a proposal can always be read with the version it was written for.
 *
 * <p>Nothing is cached: a version written in a transaction that rolls back must never be seen again, and reading a
 * definition costs one indexed row.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class TemplateStore {

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the store.
     *
     * @param database runs the statements
     */
    public TemplateStore(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Stores a new version.
     *
     * @param project    the project
     * @param version    the version number, one above the newest stored one
     * @param definition the definition, valid
     * @param changes    the changes from the previous version; empty for version 1
     * @param at         when the version was made
     * @param by         who made it, and whether an agent did it for them
     * @throws NullPointerException if an argument is {@code null}
     * @throws org.springframework.dao.DuplicateKeyException if the version exists already
     */
    public void insert(@NotNull final UUID project,
                       final int version,
                       @NotNull final TemplateDefinition definition,
                       @NotNull final List<TemplateChange> changes,
                       @NotNull final Instant at,
                       @NotNull final Actor by) {
        this.database.sql("INSERT INTO template_version (project_id, version, format, definition, changes, "
                        + "created_at, created_by, actor_kind, agent, agent_token) "
                        + "VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?, ?, ?)")
                .params(project, version, TemplateCodec.FORMAT.current(), TemplateCodec.write(definition),
                        TemplateCodec.writeChanges(changes), Timestamp.from(at), by.person().value(), by.kind().code(),
                        by.agent(), by.token())
                .update();
    }

    /**
     * Reads who published a version.
     *
     * @param project the project
     * @param version the version
     * @return who published it, and whether an agent did it for them; empty if the project has no such version
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public Optional<Actor> author(@NotNull final UUID project, final int version) {
        return this.database.sql("SELECT created_by, actor_kind, agent, agent_token FROM template_version "
                        + "WHERE project_id = ? AND version = ?")
                .params(Objects.requireNonNull(project, "project"), version)
                .query((row, index) -> ActorRows.require(row, "created_by", ""))
                .optional();
    }

    /**
     * Reads a version's definition.
     *
     * @param project the project
     * @param version the version
     * @return the definition, empty if the project has no such version
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public Optional<TemplateDefinition> find(@NotNull final UUID project, final int version) {
        return this.database.sql("SELECT definition::text AS definition, format FROM template_version "
                        + "WHERE project_id = ? AND version = ?")
                .params(Objects.requireNonNull(project, "project"), version)
                .query((row, index) -> TemplateCodec.read(row.getString("definition"), row.getInt("format")))
                .optional();
    }

    /**
     * Reads a version's definition that must exist.
     *
     * @param project the project
     * @param version the version
     * @return the definition
     * @throws NullPointerException  if {@code project} is {@code null}
     * @throws IllegalStateException if the version is not stored
     */
    @NotNull
    public TemplateDefinition require(@NotNull final UUID project, final int version) {
        return this.find(project, version).orElseThrow(() -> new IllegalStateException("The project " + project
                + " has no template version " + version));
    }

    /**
     * Reads the definitions of every version after the first, up to a version.
     *
     * @param project the project
     * @param latest  the newest version to include
     * @return element 0 holds version 2, and so on up to {@code latest}
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<TemplateDefinition> targets(@NotNull final UUID project, final int latest) {
        return this.database.sql("SELECT definition::text AS definition, format FROM template_version "
                        + "WHERE project_id = ? AND version BETWEEN 2 AND ? ORDER BY version")
                .params(Objects.requireNonNull(project, "project"), latest)
                .query((row, index) -> TemplateCodec.read(row.getString("definition"), row.getInt("format")))
                .list();
    }

    /**
     * Reads the changes of every version after the first, up to a version.
     *
     * @param project the project
     * @param latest  the newest version to include
     * @return element 0 holds the changes from version 1 to 2, and so on up to {@code latest}
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<List<TemplateChange>> steps(@NotNull final UUID project, final int latest) {
        return this.database.sql("SELECT changes::text AS changes FROM template_version "
                        + "WHERE project_id = ? AND version BETWEEN 2 AND ? ORDER BY version")
                .params(Objects.requireNonNull(project, "project"), latest)
                .query((row, index) -> TemplateCodec.readChanges(row.getString("changes")))
                .list();
    }
}
