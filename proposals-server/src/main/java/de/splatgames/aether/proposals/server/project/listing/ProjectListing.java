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

package de.splatgames.aether.proposals.server.project.listing;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Lists the projects a person may read, page by page.
 *
 * <p>Whether a project is listed is decided by {@link ProposalPermissions}, the same seam that decides whether it can
 * be read, so a listed project always opens and a project that does not open is never listed. Pages are ordered by
 * key; the cursor is the last key of the previous page, so a project created or made readable while someone pages
 * appears on a later page or not at all, but never twice.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProjectListing {

    /**
     * The largest page a caller may ask for.
     */
    public static final int MAX_PAGE = 100;

    /**
     * The longest cursor a caller may give; a key is at most 40 characters.
     */
    private static final int MAX_CURSOR = 64;

    /**
     * How many projects are read at once while filling a page.
     */
    private static final int BATCH = 200;

    /**
     * Reads the projects.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Reads template versions.
     */
    @NotNull
    private final ProjectService service;

    /**
     * Decides who may read a project.
     */
    @NotNull
    private final ProposalPermissions permissions;

    /**
     * Counts proposals.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the listing.
     *
     * @param projects    reads the projects
     * @param service     reads template versions
     * @param permissions decides who may read a project
     * @param database    counts proposals
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectListing(@NotNull final ProjectRepository projects,
                          @NotNull final ProjectService service,
                          @NotNull final ProposalPermissions permissions,
                          @NotNull final JdbcClient database) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.service = Objects.requireNonNull(service, "service");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Returns one page of the projects a person may read.
     *
     * @param actor  who asks, or {@code null} if nobody is signed in
     * @param cursor the cursor of the previous page, or {@code null} for the first page
     * @param size   how many projects the page holds at most, 1 to {@value #MAX_PAGE}
     * @return the page
     * @throws ApiException {@code 422} if the size or the cursor is out of range
     */
    @NotNull
    public ProjectPage page(@Nullable final Actor actor, @Nullable final String cursor, final int size) {
        if (size < 1 || size > MAX_PAGE) {
            throw ApiException.invalid("A page holds 1 to " + MAX_PAGE + " projects");
        }
        if (cursor != null && cursor.length() > MAX_CURSOR) {
            throw ApiException.invalid("The cursor is not one this server gave out");
        }
        final List<Project> visible = new ArrayList<>();
        String after = cursor;
        while (visible.size() <= size) {
            final List<Project> batch = this.projects.page(after, BATCH);
            for (final Project project : batch) {
                if (visible.size() <= size && this.permissions.allows(actor, ProposalAction.READ, project)) {
                    visible.add(project);
                }
            }
            if (batch.size() < BATCH) {
                break;
            }
            after = batch.getLast().key();
        }
        final boolean more = visible.size() > size;
        final List<Project> shown = more ? visible.subList(0, size) : visible;
        final Map<UUID, String> descriptions = this.projects.descriptions(shown.stream().map(Project::id).toList());
        final Map<UUID, Map<String, Integer>> counts = this.counts(shown, actor);
        final List<ListedProject> listed = new ArrayList<>(shown.size());
        for (final Project project : shown) {
            final Map<String, StateKind> kinds = new HashMap<>();
            final TemplateDefinition template = this.service.template(project, project.templateVersion());
            for (final StateDefinition state : template.states()) {
                kinds.put(state.key(), state.kind());
            }
            int open = 0;
            int review = 0;
            for (final Map.Entry<String, Integer> count : counts.getOrDefault(project.id(), Map.of()).entrySet()) {
                final StateKind kind = kinds.get(count.getKey());
                if (kind != StateKind.ACCEPTED && kind != StateKind.DELIVERED && kind != StateKind.CLOSED) {
                    open += count.getValue();
                }
                if (kind == StateKind.REVIEW) {
                    review += count.getValue();
                }
            }
            listed.add(new ListedProject(project.key(), project.name(), descriptions.get(project.id()),
                    project.visibility(), open, review));
        }
        return new ProjectPage(listed, more ? shown.getLast().key() : null);
    }

    /**
     * Counts the proposals of projects by state, as the reader sees them: a proposal without a published version
     * counts only in a project whose unpublished texts the reader sees, or if the reader is one of its authors.
     *
     * @param projects the projects
     * @param actor    who asks, or {@code null}
     * @return per project identifier, the number of proposals per state key
     */
    @NotNull
    private Map<UUID, Map<String, Integer>> counts(@NotNull final List<Project> projects,
                                                   @Nullable final Actor actor) {
        final Map<UUID, Map<String, Integer>> counts = new HashMap<>();
        if (projects.isEmpty()) {
            return counts;
        }
        final String[] drafts = projects.stream().filter(project -> this.permissions.mayReadDrafts(actor, project))
                .map(project -> project.id().toString()).toArray(String[]::new);
        this.database.sql("SELECT project_id, state, count(*) AS proposals FROM proposal p "
                        + "WHERE project_id = ANY(?::uuid[]) AND (p.head_revision > 0 OR project_id = ANY(?::uuid[]) "
                        + "OR EXISTS (SELECT 1 FROM proposal_author a WHERE a.proposal_id = p.id "
                        + "AND a.person_id = ?)) GROUP BY project_id, state")
                .params(projects.stream().map(project -> project.id().toString()).toArray(String[]::new), drafts,
                        actor == null ? new UUID(0L, 0L) : actor.person().value())
                .query((row, index) -> {
                    counts.computeIfAbsent(row.getObject("project_id", UUID.class), id -> new HashMap<>())
                            .put(row.getString("state"), row.getInt("proposals"));
                    return Boolean.TRUE;
                })
                .list();
        return counts;
    }
}
