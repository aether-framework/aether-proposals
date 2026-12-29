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


package de.splatgames.aether.proposals.server.project;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorRows;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores projects, their deciders and their proposal counters.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ProjectRepository {

    /**
     * The columns every read selects.
     */
    @NotNull
    private static final String COLUMNS = "id, key, name, visibility, number_prefix, number_width, owner_id, "
            + "template_version, created_at, actor_kind, agent, agent_token";

    /**
     * The columns every read selects: {@link #COLUMNS} and whether the project is archived.
     */
    @NotNull
    private static final String READ_COLUMNS = COLUMNS + ", archived_at";

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the repository.
     *
     * @param database runs the statements
     */
    public ProjectRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Stores a new project with its deciders; its template version must be stored in the same transaction.
     *
     * @param project the project
     * @throws NullPointerException if {@code project} is {@code null}
     * @throws org.springframework.dao.DuplicateKeyException if the key is taken
     */
    public void insert(@NotNull final Project project) {
        this.insert(project, null);
    }

    /**
     * Stores a new project with its deciders and description; its template version must be stored in the same
     * transaction.
     *
     * @param project     the project
     * @param description what the project is about, already checked, or {@code null}
     * @throws NullPointerException if {@code project} is {@code null}
     * @throws org.springframework.dao.DuplicateKeyException if the key is taken
     */
    public void insert(@NotNull final Project project, @Nullable final String description) {
        final Actor creator = project.creator();
        this.database.sql("INSERT INTO project (" + COLUMNS + ", description) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, "
                        + "?, ?, ?)")
                .params(project.id(), project.key(), project.name(), project.visibility().code(),
                        project.numberPrefix(), project.numberWidth(), project.owner().value(),
                        project.templateVersion(), Timestamp.from(project.createdAt()),
                        creator == null ? null : creator.kind().code(), creator == null ? null : creator.agent(),
                        creator == null ? null : creator.token(), description)
                .update();
        this.replaceDeciders(project.id(), project.deciders());
    }

    /**
     * Finds a project by its key.
     *
     * @param key the key
     * @return the project, empty if there is none
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<Project> find(@NotNull final String key) {
        return this.read("SELECT " + READ_COLUMNS + " FROM project WHERE key = ? "
                + "AND deleted_at IS NULL", Objects.requireNonNull(key, "key"));
    }

    /**
     * Finds a project by its key and locks it until the transaction ends, so that changes to its settings, template
     * or deciders happen one after another.
     *
     * @param key the key
     * @return the project, empty if there is none
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<Project> findForUpdate(@NotNull final String key) {
        return this.read("SELECT " + READ_COLUMNS + " FROM project WHERE key = ? "
                        + "AND deleted_at IS NULL FOR UPDATE",
                Objects.requireNonNull(key, "key"));
    }

    /**
     * Reads a project that is not deleted by its identifier and locks its row until the transaction ends, so its
     * members can change consistently, as {@link #findForUpdate(String)} does by key.
     *
     * @param id the project's identifier
     * @return the project, or empty if there is none or it was deleted
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<Project> findForUpdate(@NotNull final UUID id) {
        final Optional<String> key = this.database.sql("SELECT key FROM project WHERE id = ? AND deleted_at IS NULL")
                .param(Objects.requireNonNull(id, "id")).query(String.class).optional();
        return key.flatMap(this::findForUpdate);
    }

    /**
     * Finds a project by its key and holds a key-share lock until the transaction ends. The lock lets proposal writes
     * and number taking run side by side, but waits for a template or decider change in progress and keeps one from
     * starting, so a proposal write always works with the template that is current when it commits.
     *
     * @param key the key
     * @return the project, empty if there is none
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<Project> findShared(@NotNull final String key) {
        return this.read("SELECT " + READ_COLUMNS + " FROM project WHERE key = ? AND deleted_at IS NULL "
                        + "FOR KEY SHARE",
                Objects.requireNonNull(key, "key"));
    }

    /**
     * Reads the number the next proposal of a project gets, without taking it.
     *
     * @param project the project
     * @return the next number, from 1
     * @throws NullPointerException  if {@code project} is {@code null}
     * @throws IllegalStateException if the project does not exist
     */
    public int nextNumber(@NotNull final UUID project) {
        return this.database.sql("SELECT next_number FROM project WHERE id = ?")
                .param(Objects.requireNonNull(project, "project"))
                .query(Integer.class).optional()
                .orElseThrow(() -> new IllegalStateException("The project " + project + " does not exist"));
    }

    /**
     * Takes the next proposal number of a project. The counter row stays locked until the transaction ends, so
     * parallel creations get consecutive numbers; a transaction that rolls back gives its number back with it, so no
     * committed proposal ever shares a number with another.
     *
     * @param project the project
     * @return the number
     * @throws NullPointerException  if {@code project} is {@code null}
     * @throws IllegalStateException if the project does not exist
     */
    public int takeNumber(@NotNull final UUID project) {
        return this.database.sql("UPDATE project SET next_number = next_number + 1 WHERE id = ? "
                        + "RETURNING next_number - 1")
                .param(Objects.requireNonNull(project, "project"))
                .query(Integer.class).optional()
                .orElseThrow(() -> new IllegalStateException("The project " + project + " does not exist"));
    }

    /**
     * Makes a template version the project's current one.
     *
     * @param project the project
     * @param version the version, stored in the same transaction or before
     * @throws NullPointerException if {@code project} is {@code null}
     */
    public void setTemplateVersion(@NotNull final UUID project, final int version) {
        this.database.sql("UPDATE project SET template_version = ? WHERE id = ?")
                .params(version, Objects.requireNonNull(project, "project")).update();
    }

    /**
     * Appends a change of a project's deciders to its kept changes.
     *
     * @param project  the project, locked by the caller
     * @param at       when
     * @param by       who changed them
     * @param deciders the deciders the change leaves, in the order they were named
     * @throws NullPointerException if an argument is {@code null}
     */
    public void recordDeciderChange(@NotNull final UUID project,
                                    @NotNull final Instant at,
                                    @NotNull final Actor by,
                                    @NotNull final Set<PersonId> deciders) {
        final String ids = Objects.requireNonNull(deciders, "deciders").stream()
                .map(decider -> decider.value().toString()).collect(Collectors.joining(",", "{", "}"));
        this.database.sql("INSERT INTO project_decider_change (project_id, seq, at, actor_id, actor_kind, agent, "
                        + "agent_token, deciders) SELECT ?, coalesce(max(seq), 0) + 1, ?, ?, ?, ?, ?, CAST(? AS "
                        + "uuid[]) "
                        + "FROM project_decider_change WHERE project_id = ?")
                .params(Objects.requireNonNull(project, "project"), Timestamp.from(at), by.person().value(),
                        by.kind().code(), by.agent(), by.token(), ids, project)
                .update();
    }

    /**
     * Returns the kept changes of a project's deciders.
     *
     * @param project the project
     * @return the changes, oldest first
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<DeciderChange> deciderChanges(@NotNull final UUID project) {
        return this.database.sql("SELECT seq, at, actor_id, actor_kind, agent, agent_token, deciders "
                        + "FROM project_decider_change WHERE project_id = ? ORDER BY seq")
                .param(Objects.requireNonNull(project, "project"))
                .query((row, index) -> new DeciderChange(row.getInt("seq"), row.getTimestamp("at").toInstant(),
                        ActorRows.require(row, "actor_id", ""), Arrays.stream((UUID[]) row.getArray("deciders")
                        .getArray()).map(PersonId::new).toList()))
                .list();
    }

    /**
     * Replaces the deciders of a project.
     *
     * @param project  the project
     * @param deciders the new deciders
     * @throws NullPointerException if an argument is {@code null}
     */
    public void replaceDeciders(@NotNull final UUID project, @NotNull final Set<PersonId> deciders) {
        Objects.requireNonNull(project, "project");
        this.database.sql("DELETE FROM project_decider WHERE project_id = ?").param(project).update();
        for (final PersonId decider : deciders) {
            this.database.sql("INSERT INTO project_decider (project_id, person_id) VALUES (?, ?)")
                    .params(project, decider.value()).update();
        }
    }

    /**
     * Reads projects in the order of their keys, each with its deciders, whether or not anybody may read them.
     *
     * <p>Keys are compared byte by byte, so the order matches {@link String#compareTo} for the characters keys are
     * made of.
     *
     * @param after the key to start after, or {@code null} to start at the first project
     * @param size  how many projects to read at most
     * @return the projects, at most {@code size}
     */
    @NotNull
    public List<Project> page(@Nullable final String after, final int size) {
        final List<Project> rows = this.database.sql("SELECT " + READ_COLUMNS + " FROM project "
                        + "WHERE key COLLATE \"C\" > ? AND deleted_at IS NULL ORDER BY key COLLATE \"C\" LIMIT ?")
                .params(after == null ? "" : after, size).query(this::row).list();
        if (rows.isEmpty()) {
            return rows;
        }
        final Map<UUID, Set<PersonId>> deciders = new HashMap<>();
        this.database.sql("SELECT project_id, person_id FROM project_decider WHERE project_id = ANY(?::uuid[]) "
                        + "ORDER BY person_id")
                .param(rows.stream().map(project -> project.id().toString()).toArray(String[]::new))
                .query((row, index) -> Map.entry(row.getObject("project_id", UUID.class),
                        new PersonId(row.getObject("person_id", UUID.class))))
                .list().forEach(entry -> deciders.computeIfAbsent(entry.getKey(), id -> new LinkedHashSet<>())
                        .add(entry.getValue()));
        final Map<UUID, Map<PersonId, MemberRole>> members = new HashMap<>();
        this.database.sql("SELECT project_id, person_id, role FROM project_member WHERE project_id = ANY(?::uuid[]) "
                        + "ORDER BY added_at, person_id")
                .param(rows.stream().map(project -> project.id().toString()).toArray(String[]::new))
                .query((row, index) -> Map.entry(row.getObject("project_id", UUID.class), Map.entry(
                        new PersonId(row.getObject("person_id", UUID.class)), MemberRole.fromCode(row.getString(
                                "role")))))
                .list().forEach(entry -> members.computeIfAbsent(entry.getKey(), id -> new LinkedHashMap<>())
                        .put(entry.getValue().getKey(), entry.getValue().getValue()));
        return rows.stream().map(project -> new Project(project.id(), project.key(), project.name(),
                project.visibility(), project.numberPrefix(), project.numberWidth(), project.owner(),
                deciders.getOrDefault(project.id(), Set.of()), project.templateVersion(), project.createdAt(),
                project.creator(), members.getOrDefault(project.id(), Map.of()), project.archived())).toList();
    }

    /**
     * Changes the settings of a project that readers see.
     *
     * @param project      the project's identifier
     * @param name         the new name, already checked
     * @param description  the new description, already checked, or {@code null} for none
     * @param visibility   the new visibility
     * @param numberPrefix the new number prefix, already checked
     * @param numberWidth  the new number width, already checked
     * @throws NullPointerException if a reference argument other than {@code description} is {@code null}
     */
    public void changeSettings(@NotNull final UUID project, @NotNull final String name,
                               @Nullable final String description, @NotNull final Visibility visibility,
                               @NotNull final String numberPrefix, final int numberWidth) {
        this.database.sql("UPDATE project SET name = ?, description = ?, visibility = ?, number_prefix = ?, "
                        + "number_width = ? WHERE id = ?")
                .params(Objects.requireNonNull(name, "name"), description,
                        Objects.requireNonNull(visibility, "visibility").code(),
                        Objects.requireNonNull(numberPrefix, "numberPrefix"), numberWidth,
                        Objects.requireNonNull(project, "project"))
                .update();
    }

    /**
     * Archives a project or takes it out of the archive.
     *
     * @param project the project's identifier
     * @param at      when it was archived, or {@code null} to take it out of the archive
     * @throws NullPointerException if {@code project} is {@code null}
     */
    public void archive(@NotNull final UUID project, @Nullable final Instant at) {
        this.database.sql("UPDATE project SET archived_at = ? WHERE id = ?")
                .params(at == null ? null : Timestamp.from(at), Objects.requireNonNull(project, "project")).update();
    }

    /**
     * Hides a project for good: every read by key and every list leaves it out, and its key stays taken. Its rows
     * stay, since versions and the trail are never removed.
     *
     * @param project the project's identifier
     * @param at      when it was deleted
     * @throws NullPointerException if an argument is {@code null}
     */
    public void delete(@NotNull final UUID project, @NotNull final Instant at) {
        this.database.sql("UPDATE project SET deleted_at = ? WHERE id = ?")
                .params(Timestamp.from(Objects.requireNonNull(at, "at")), Objects.requireNonNull(project, "project"))
                .update();
    }

    /**
     * Adds a member to a project or changes the role of one.
     *
     * @param project the project's identifier
     * @param person  the person
     * @param role    the role
     * @param at      when, for a new member
     * @param by      who added them, for a new member
     * @return {@code true} if the person was not a member before
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean putMember(@NotNull final UUID project, @NotNull final PersonId person,
                             @NotNull final MemberRole role, @NotNull final Instant at, @NotNull final PersonId by) {
        final int changed = this.database.sql("UPDATE project_member SET role = ? WHERE project_id = ? "
                        + "AND person_id = ?")
                .params(Objects.requireNonNull(role, "role").code(), Objects.requireNonNull(project, "project"),
                        Objects.requireNonNull(person, "person").value())
                .update();
        if (changed > 0) {
            return false;
        }
        this.database.sql("INSERT INTO project_member (project_id, person_id, role, added_at, added_by) "
                        + "VALUES (?, ?, ?, ?, ?)")
                .params(project, person.value(), role.code(), Timestamp.from(Objects.requireNonNull(at, "at")),
                        Objects.requireNonNull(by, "by").value())
                .update();
        return true;
    }

    /**
     * Removes a member from a project.
     *
     * @param project the project's identifier
     * @param person  the person
     * @return {@code true} if the person was a member
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean removeMember(@NotNull final UUID project, @NotNull final PersonId person) {
        return this.database.sql("DELETE FROM project_member WHERE project_id = ? AND person_id = ?")
                .params(Objects.requireNonNull(project, "project"), Objects.requireNonNull(person, "person").value())
                .update() > 0;
    }

    /**
     * Reads the descriptions of projects.
     *
     * @param projects the projects' identifiers
     * @return each project's description, absent for a project without one
     */
    @NotNull
    public Map<UUID, String> descriptions(@NotNull final Collection<UUID> projects) {
        if (projects.isEmpty()) {
            return Map.of();
        }
        final Map<UUID, String> descriptions = new HashMap<>();
        this.database.sql("SELECT id, description FROM project WHERE id = ANY(?::uuid[]) AND description IS NOT NULL")
                .param(projects.stream().map(UUID::toString).toArray(String[]::new))
                .query((row, index) -> Map.entry(row.getObject("id", UUID.class), row.getString("description")))
                .list().forEach(entry -> descriptions.put(entry.getKey(), entry.getValue()));
        return descriptions;
    }

    /**
     * Reads one project with its deciders.
     *
     * @param sql the query, selecting {@link #COLUMNS}
     * @param key the key the query takes
     * @return the project, empty if there is none
     */
    @NotNull
    private Optional<Project> read(@NotNull final String sql, @NotNull final String key) {
        return this.database.sql(sql).param(key).query(this::row).optional()
                .map(project -> new Project(project.id(), project.key(), project.name(), project.visibility(),
                        project.numberPrefix(), project.numberWidth(), project.owner(),
                        new LinkedHashSet<>(this.deciders(project.id())), project.templateVersion(),
                        project.createdAt(), project.creator(), this.members(project.id()), project.archived()));
    }

    /**
     * Reads the deciders of a project.
     *
     * @param project the project
     * @return the deciders, ordered by identifier
     */
    @NotNull
    private List<PersonId> deciders(@NotNull final UUID project) {
        return this.database.sql("SELECT person_id FROM project_decider WHERE project_id = ? ORDER BY person_id")
                .param(project).query((row, index) -> new PersonId(row.getObject("person_id", UUID.class))).list();
    }

    /**
     * Reads the members of a project.
     *
     * @param project the project
     * @return the members with their roles, in the order they were added
     */
    @NotNull
    private Map<PersonId, MemberRole> members(@NotNull final UUID project) {
        final Map<PersonId, MemberRole> members = new LinkedHashMap<>();
        this.database.sql("SELECT person_id, role FROM project_member WHERE project_id = ? ORDER BY added_at, "
                        + "person_id")
                .param(project).query((row, index) -> Map.entry(new PersonId(row.getObject("person_id", UUID.class)),
                        MemberRole.fromCode(row.getString("role"))))
                .list().forEach(entry -> members.put(entry.getKey(), entry.getValue()));
        return members;
    }

    /**
     * Maps a row without deciders.
     *
     * @param row   the row
     * @param index its number
     * @return the project with no deciders
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private Project row(@NotNull final ResultSet row, final int index) throws SQLException {
        return new Project(row.getObject("id", UUID.class), row.getString("key"), row.getString("name"),
                Visibility.fromCode(row.getString("visibility")), row.getString("number_prefix"),
                row.getInt("number_width"), new PersonId(row.getObject("owner_id", UUID.class)), Set.of(),
                row.getInt("template_version"), row.getTimestamp("created_at").toInstant(),
                row.getString("actor_kind") == null ? null : ActorRows.require(row, "owner_id", ""), Map.of(),
                row.getTimestamp("archived_at") != null);
    }
}
