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

package de.splatgames.aether.proposals.server.discussion;

import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionPermissions;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.DraftSight;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalRepository;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Finds discussions for a person and checks what they may do, before a write and again under its locks.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A project the person may not read, or whose discussions they may not read, looks as if it did not exist
 *       ({@code 404}); so does a discussion that is not there.</li>
 *   <li>Any other refused action is {@code 401} without a sign-in and {@code 403} with one.</li>
 *   <li>The {@code lock} methods read the project row with a key-share lock and ask both permissions again on it, so
 *       a permission taken away between the first check and the lock is honored before anything is written.</li>
 * </ul>
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DiscussionAccess {

    /**
     * Finds projects and checks the project's own permissions.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Reads and locks project rows.
     */
    @NotNull
    private final ProjectRepository projectRows;

    /**
     * Stores discussions.
     */
    @NotNull
    private final DiscussionRepository discussions;

    /**
     * Finds proposals by number.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Decides who may read, write and moderate in discussions.
     */
    @NotNull
    private final DiscussionPermissions permissions;

    /**
     * Creates the access checks.
     *
     * @param projects     finds projects and checks the project's own permissions
     * @param projectRows  reads and locks project rows
     * @param discussions  stores discussions
     * @param proposals    finds proposals by number
     * @param permissions  decides who may read, write and moderate in discussions
     * @throws NullPointerException if an argument is {@code null}
     */
    public DiscussionAccess(@NotNull final ProjectService projects,
                            @NotNull final ProjectRepository projectRows,
                            @NotNull final DiscussionRepository discussions,
                            @NotNull final ProposalRepository proposals,
                            @NotNull final DiscussionPermissions permissions) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRows = Objects.requireNonNull(projectRows, "projectRows");
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
    }

    /**
     * Finds a project for an action in its discussions.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param action what the actor wants to do
     * @return the project
     * @throws ApiException {@code 404} if the project is missing or its discussions are hidden from the actor;
     *                      {@code 401}/{@code 403} if the action is refused
     */
    @NotNull
    public Project project(@Nullable final Actor actor, @NotNull final String key,
                           @NotNull final DiscussionAction action) {
        final Project project = this.projects.require(actor, Objects.requireNonNull(key, "key"),
                ProposalAction.READ);
        this.check(actor, action, project);
        return project;
    }

    /**
     * Finds a discussion by its number for an action.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param action what the actor wants to do
     * @return the discussion and its project
     * @throws ApiException {@code 404} if the project or discussion is missing or hidden; {@code 401}/{@code 403} if
     *                      the action is refused
     */
    @NotNull
    public ProjectDiscussion find(@Nullable final Actor actor,
                                  @NotNull final String key,
                                  final int number,
                                  @NotNull final DiscussionAction action) {
        final Project project = this.project(actor, key, action);
        return new ProjectDiscussion(project, this.discussions.find(project.id(), number)
                .filter(found -> this.sees(actor, project, found)).orElseThrow(() -> missing(project, number)));
    }

    /**
     * Finds the discussion of a proposal for an action.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param action what the actor wants to do
     * @return the discussion and its project
     * @throws ApiException {@code 404} if the project or proposal is missing or hidden; {@code 401}/{@code 403} if
     *                      the action is refused
     */
    @NotNull
    public ProjectDiscussion findForProposal(@Nullable final Actor actor,
                                             @NotNull final String key,
                                             final int number,
                                             @NotNull final DiscussionAction action) {
        final Project project = this.project(actor, key, action);
        final Proposal proposal = this.proposals.find(project.id(), number).filter(found -> found.headRevision() > 0
                || this.proposals.sees(found.id(), this.sight(actor, project))).orElseThrow(() ->
                ProposalLookup.missing(project, number));
        return new ProjectDiscussion(project, this.discussions.findByProposal(proposal.id()).orElseThrow(() ->
                new IllegalStateException(project.formatNumber(number) + " has no discussion")));
    }

    /**
     * Reads a project under a key-share lock and checks the action again on the fresh row. Called inside a write's
     * transaction, before anything is written.
     *
     * @param actor  who acts, or {@code null}
     * @param key    the project key
     * @param action what the actor wants to do
     * @return the fresh project
     * @throws ApiException {@code 404} if the project is gone or no longer readable; {@code 401}/{@code 403} if the
     *                      action is no longer allowed
     */
    @NotNull
    public Project lockProject(@Nullable final Actor actor, @NotNull final String key,
                               @NotNull final DiscussionAction action) {
        final Project fresh = this.projectRows.findShared(Objects.requireNonNull(key, "key")).orElseThrow(() ->
                ApiException.notFound("There is no project " + key));
        this.projects.recheck(actor, fresh, ProposalAction.READ);
        this.check(actor, action, fresh);
        return fresh;
    }

    /**
     * Locks a discussion for a write: the project under a key-share lock with the action checked again, then the
     * discussion row until the transaction ends.
     *
     * @param actor  who acts, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param action what the actor wants to do
     * @return the fresh discussion and project
     * @throws ApiException {@code 404} if either is gone or no longer readable; {@code 401}/{@code 403} if the action
     *                      is no longer allowed
     */
    @NotNull
    public ProjectDiscussion lock(@Nullable final Actor actor,
                                  @NotNull final String key,
                                  final int number,
                                  @NotNull final DiscussionAction action) {
        final Project project = this.lockProject(actor, key, action);
        return new ProjectDiscussion(project, this.discussions.lock(project.id(), number)
                .filter(found -> this.sees(actor, project, found)).orElseThrow(() -> missing(project, number)));
    }

    /**
     * Returns which proposals without a published version an actor sees in a project.
     *
     * @param actor   who reads, or {@code null}
     * @param project the project, already checked for reading
     * @return the sight
     */
    @NotNull
    private DraftSight sight(@Nullable final Actor actor, @NotNull final Project project) {
        return DraftSight.of(this.projects.mayReadDrafts(actor, project), actor);
    }

    /**
     * Tells whether an actor sees a discussion: a topic always, the discussion of a proposal only while the actor
     * sees the proposal, so that a proposal without a published version stays hidden with its discussion.
     *
     * @param actor      who reads, or {@code null}
     * @param project    the project, already checked for reading
     * @param discussion the discussion
     * @return {@code true} if the discussion exists for the actor
     */
    private boolean sees(@Nullable final Actor actor, @NotNull final Project project,
                         @NotNull final Discussion discussion) {
        final UUID proposal = discussion.proposal();
        return proposal == null || this.proposals.sees(proposal, this.sight(actor, project));
    }

    /**
     * Tells whether a person may do something in the discussions of a project, without refusing.
     *
     * @param actor   who asks, or {@code null}
     * @param action  what they want to do
     * @param project the project
     * @return {@code true} if they may
     */
    public boolean allows(@Nullable final Actor actor, @NotNull final DiscussionAction action,
                          @NotNull final Project project) {
        return this.permissions.allows(actor, action, project);
    }

    /**
     * Tells whether a person may create proposals in a project, without refusing: for a view that offers turning a
     * topic into a proposal only to those the server then lets do it.
     *
     * @param actor   who asks, or {@code null}
     * @param project the project
     * @return {@code true} if they may read the project and create proposals in it
     */
    public boolean mayCreateProposal(@Nullable final Actor actor, @NotNull final Project project) {
        return this.projects.allows(actor, ProposalAction.CREATE_PROPOSAL, project);
    }

    /**
     * Requires a signed-in actor.
     *
     * @param actor who acts, or {@code null}
     * @return the actor
     * @throws ApiException {@code 401} if nobody is signed in
     */
    @NotNull
    public static Actor signedIn(@Nullable final Actor actor) {
        if (actor == null) {
            throw ApiException.unauthorized("Sign in first");
        }
        return actor;
    }

    /**
     * Returns the answer for a discussion that is missing or hidden.
     *
     * @param project the project
     * @param number  the discussion number
     * @return the {@code 404}
     */
    @NotNull
    public static ApiException missing(@NotNull final Project project, final int number) {
        return ApiException.notFound("The project " + project.key() + " has no discussion " + number);
    }

    /**
     * Checks an action against the discussion permissions.
     *
     * @param actor   who asks, or {@code null}
     * @param action  what they want to do
     * @param project the project
     * @throws ApiException {@code 404} if they may not read the discussions; {@code 409} with the problem type
     *                      {@code project-archived} for a change in an archived project; {@code 401}/{@code 403}
     *                      otherwise
     */
    private void check(@Nullable final Actor actor, @NotNull final DiscussionAction action,
                       @NotNull final Project project) {
        if (!this.permissions.allows(actor, DiscussionAction.READ, project)) {
            throw ApiException.notFound("There is no project " + project.key());
        }
        if (action != DiscussionAction.READ && project.archived() && actor != null) {
            throw ProjectService.archived(project);
        }
        if (action != DiscussionAction.READ && !this.permissions.allows(actor, action, project)) {
            throw ProjectService.refusal(actor, action.name().toLowerCase(Locale.ROOT) + " in the discussions of "
                    + project.key());
        }
    }
}
