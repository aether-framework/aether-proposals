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

package de.splatgames.aether.proposals.server.project.home;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The project the start page opens, kept in the one-row table {@code default_project}.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>At most one project is the default at any time; choosing another replaces it.</li>
 *   <li>{@link #forVisitor(Actor)} answers the default only to who may read it. Everybody else, and everybody while
 *   none is chosen, gets nothing, and the start page shows the list of projects: never an error.</li>
 *   <li>Deleting the project removes the choice with it (a cascading foreign key), so the default never names a
 *   project that is gone.</li>
 *   <li>Nothing chooses a default on its own: {@link #suggestion()} only names the one project of an instance that
 *   has exactly one, for an administrator to choose.</li>
 * </ul>
 * Who may choose is the caller's to check; the administration asks for an administrator.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use. A choice is one statement, so two administrators choosing at once leave one of the two
 * choices, never a mix or none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DefaultProject {

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The projects.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Who may read which project.
     */
    @NotNull
    private final ProposalPermissions permissions;

    /**
     * The clock a choice is stamped with.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param jdbc        the database
     * @param projects    the projects
     * @param permissions who may read which project
     * @param clock       the clock a choice is stamped with
     * @throws NullPointerException if an argument is {@code null}
     */
    public DefaultProject(@NotNull final JdbcClient jdbc,
                          @NotNull final ProjectRepository projects,
                          @NotNull final ProposalPermissions permissions,
                          @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the default project if the visitor may read it.
     *
     * @param actor who visits, or {@code null} if nobody is signed in
     * @return the project, or empty if none is chosen or the visitor may not read it
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<Project> forVisitor(@Nullable final Actor actor) {
        return this.chosen().filter(project -> this.permissions.allows(actor, ProposalAction.READ, project));
    }

    /**
     * Returns the chosen default project, whoever may read it.
     *
     * @return the project, or empty if none is chosen
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<Project> chosen() {
        return this.jdbc.sql("SELECT p.key FROM default_project d JOIN project p ON p.id = d.project_id")
                .query(String.class).optional().flatMap(this.projects::find);
    }

    /**
     * Names the project an administrator may want to choose: the only project of an instance that has exactly one,
     * while no default is chosen.
     *
     * @return the project, or empty if a default is chosen or the instance has no project or several
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<Project> suggestion() {
        if (this.chosen().isPresent()) {
            return Optional.empty();
        }
        return soleOf(this.jdbc.sql("SELECT key FROM project ORDER BY key LIMIT 2").query(String.class).list())
                .flatMap(this.projects::find);
    }

    /**
     * Makes a project the default, in place of the one before.
     *
     * @param actor who chooses, or {@code null}; the project must be one they may read
     * @param key   the project's key
     * @param by    the account that chooses, stored with the choice, or {@code null} for the server
     * @return the project now chosen
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         with status 404 if there is no such project or {@code actor} may not read it
     */
    @NotNull
    @Transactional
    public Project choose(@Nullable final Actor actor, @NotNull final String key, @Nullable final UUID by) {
        Objects.requireNonNull(key, "key");
        final Project project = this.projects.find(key)
                .filter(found -> this.permissions.allows(actor, ProposalAction.READ, found))
                .orElseThrow(() -> ApiException.notFound("There is no project " + key));
        this.jdbc.sql("INSERT INTO default_project (singleton, project_id, updated_at, updated_by) "
                        + "VALUES (true, ?, ?, ?) ON CONFLICT (singleton) DO UPDATE SET "
                        + "project_id = EXCLUDED.project_id, updated_at = EXCLUDED.updated_at, "
                        + "updated_by = EXCLUDED.updated_by")
                .param(project.id()).param(Timestamp.from(this.clock.instant())).param(by).update();
        return project;
    }

    /**
     * Clears the choice; the start page shows the list of projects again.
     *
     * @return {@code true} if a project was the default, {@code false} if none was
     */
    @Transactional
    public boolean clear() {
        return this.jdbc.sql("DELETE FROM default_project").update() > 0;
    }

    /**
     * Returns the only element of a list.
     *
     * @param <T>   the type of the elements
     * @param found the elements; a caller asks for at most two, which is enough to tell one from several
     * @return the element if the list has exactly one, else empty
     * @throws NullPointerException if {@code found} is {@code null}
     */
    @NotNull
    static <T> Optional<T> soleOf(@NotNull final List<T> found) {
        return Objects.requireNonNull(found, "found").size() == 1 ? Optional.of(found.getFirst()) : Optional.empty();
    }
}
