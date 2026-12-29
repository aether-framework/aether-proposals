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


package de.splatgames.aether.proposals.server.proposal;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.content.TemplateMigration;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Finds proposals for an actor and answers the questions every proposal action asks: which roles the actor holds,
 * which template applies, and how text written for an older template version reads under the current one.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProposalLookup {

    /**
     * Finds projects and checks permissions.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Stores proposals.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Stores projects.
     */
    @NotNull
    private final ProjectRepository projectRows;

    /**
     * Stores template versions.
     */
    @NotNull
    private final TemplateStore templates;

    /**
     * Creates the lookup.
     *
     * @param projects  finds projects and checks permissions
     * @param projectRows stores projects
     * @param proposals stores proposals
     * @param templates stores template versions
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProposalLookup(@NotNull final ProjectService projects,
                          @NotNull final ProjectRepository projectRows,
                          @NotNull final ProposalRepository proposals,
                          @NotNull final TemplateStore templates) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRows = Objects.requireNonNull(projectRows, "projectRows");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.templates = Objects.requireNonNull(templates, "templates");
    }

    /**
     * Finds a project for an action.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param action the action
     * @return the project
     * @throws ApiException {@code 404} if the project is missing or hidden, {@code 401}/{@code 403} if the action is
     *                      refused
     */
    @NotNull
    public Project project(@Nullable final Actor actor, @NotNull final String key,
                           @NotNull final ProposalAction action) {
        return this.projects.require(actor, key, action);
    }

    /**
     * Finds a proposal for an action, without locking it. A proposal without a published version that the actor may
     * not see (see {@link #sees(Actor, Project, Proposal)}) is reported exactly like a missing one.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param action the action
     * @return the proposal and its project
     * @throws ApiException {@code 404} if the project or proposal is missing or hidden, {@code 401}/{@code 403} if
     *                      the action is refused
     */
    @NotNull
    public Located find(@Nullable final Actor actor,
                        @NotNull final String key,
                        final int number,
                        @NotNull final ProposalAction action) {
        final Project project = this.project(actor, key, action);
        final Proposal proposal = this.proposals.find(project.id(), number).filter(found -> this.sees(actor,
                project, found)).orElseThrow(() -> missing(project, number));
        return new Located(project, proposal);
    }

    /**
     * Returns which proposals of a project an actor sees while they have no published version, for queries over
     * many proposals.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param project the project, already checked for reading
     * @return the sight
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public DraftSight sight(@Nullable final Actor actor, @NotNull final Project project) {
        return DraftSight.of(this.projects.mayReadDrafts(actor, project), actor);
    }

    /**
     * Tells whether an actor sees a proposal at all: always once it has a published version, before that only if
     * the actor sees the project's unpublished texts or is one of its authors.
     *
     * @param actor    who asks, or {@code null} if nobody is signed in
     * @param project  the proposal's project, already checked for reading
     * @param proposal the proposal
     * @return {@code true} if the proposal exists for the actor
     * @throws NullPointerException if {@code project} or {@code proposal} is {@code null}
     */
    public boolean sees(@Nullable final Actor actor, @NotNull final Project project,
                        @NotNull final Proposal proposal) {
        Objects.requireNonNull(proposal, "proposal");
        return this.sight(actor, project).sees(proposal.headRevision(), () -> this.proposals.authors(proposal.id()));
    }

    /**
     * Tells whether an actor may read a proposal's draft, the text not yet published: the people who see the
     * project's unpublished texts and the proposal's authors.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param located the proposal
     * @return {@code true} if the actor may read the draft
     * @throws NullPointerException if {@code located} is {@code null}
     */
    public boolean mayReadDraft(@Nullable final Actor actor, @NotNull final Located located) {
        Objects.requireNonNull(located, "located");
        return this.projects.mayReadDrafts(actor, located.project())
                || (actor != null && this.proposals.authors(located.proposal().id()).contains(actor.person()));
    }

    /**
     * Finds a proposal whose draft the actor wants to read.
     *
     * @param actor  who asks, or {@code null} if nobody is signed in
     * @param key    the project key
     * @param number the proposal number
     * @return the proposal and its project
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the project or the proposal is missing or hidden, or the actor may
     *                              not read the draft: a draft the actor may not read is reported exactly like a
     *                              missing proposal
     */
    @NotNull
    public Located findDraft(@Nullable final Actor actor, @NotNull final String key, final int number) {
        final Located located = this.find(actor, key, number, ProposalAction.READ);
        if (!this.mayReadDraft(actor, located)) {
            throw missing(located.project(), number);
        }
        return located;
    }

    /**
     * Takes the key-share lock of a project inside the caller's transaction and checks the actor's permission again
     * on the fresh row.
     *
     * @param actor  who writes
     * @param key    the project key
     * @param action what the actor does
     * @return the fresh project
     * @throws ApiException {@code 404} if the project is gone or no longer readable for the actor; {@code 403} if the
     *                      actor may no longer do the action
     */
    @NotNull
    public Project lockProject(@NotNull final Actor actor,
                               @NotNull final String key,
                               @NotNull final ProposalAction action) {
        final Project fresh = this.projectRows.findShared(key).orElseThrow(() -> ApiException.notFound(
                "There is no project " + key));
        this.projects.recheck(actor, fresh, action);
        return fresh;
    }

    /**
     * Locks a proposal for a write inside the caller's transaction.
     *
     * <p>First the project gets a key-share lock (see {@link ProjectRepository#findShared}), then the proposal an
     * exclusive or shared row lock. The project is read afresh, so a template change committed meanwhile is seen.
     * Every write takes the project lock before the proposal lock, so two writes never wait on each other in a
     * circle. The actor's permission for the action is checked again on the fresh project.
     *
     * @param actor     who writes
     * @param project   the project as found before the transaction
     * @param number    the proposal number
     * @param exclusive {@code true} for an exclusive proposal lock, {@code false} for a shared one
     * @param action    what the actor does
     * @return the locked proposal with its project
     * @throws ApiException {@code 404} if the project or proposal is gone or no longer readable for the actor;
     *                      {@code 403} if the actor may no longer do the action
     */
    @NotNull
    public Located lock(@NotNull final Actor actor,
                        @NotNull final Project project,
                        final int number,
                        final boolean exclusive,
                        @NotNull final ProposalAction action) {
        final Project fresh = this.lockProject(actor, project.key(), action);
        final Proposal proposal = this.proposals.lock(fresh.id(), number, exclusive).filter(found -> this.sees(actor,
                fresh, found)).orElseThrow(() -> missing(fresh, number));
        return new Located(fresh, proposal);
    }

    /**
     * Returns the refusal for a proposal that does not exist.
     *
     * @param project the project
     * @param number  the number asked for
     * @return {@code 404}
     */
    @NotNull
    public static ApiException missing(@NotNull final Project project, final int number) {
        return ApiException.notFound("The project " + project.key() + " has no proposal " + number);
    }

    /**
     * Returns the actor that a write needs.
     *
     * @param actor who asks, or {@code null}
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
     * Returns the roles an actor holds for a proposal. Everybody is a participant.
     *
     * @param project  the project
     * @param proposal the proposal's identifier
     * @param actor    who asks, or {@code null}
     * @return the roles
     */
    @NotNull
    public Set<TransitionRole> roles(@NotNull final Project project,
                                     @NotNull final UUID proposal,
                                     @Nullable final Actor actor) {
        final EnumSet<TransitionRole> roles = EnumSet.of(TransitionRole.PARTICIPANT);
        if (actor == null) {
            return roles;
        }
        if (project.owner().equals(actor.person())) {
            roles.add(TransitionRole.OWNER);
        }
        if (project.deciders().contains(actor.person())) {
            roles.add(TransitionRole.DECIDER);
        }
        if (this.proposals.authors(proposal).contains(actor.person())) {
            roles.add(TransitionRole.AUTHOR);
        }
        return roles;
    }

    /**
     * Returns the project's current template.
     *
     * @param project the project
     * @return the definition of its current version
     */
    @NotNull
    public TemplateDefinition template(@NotNull final Project project) {
        return this.templates.require(project.id(), project.templateVersion());
    }

    /**
     * Returns a template version of the project.
     *
     * @param project the project
     * @param version the version
     * @return the definition
     * @throws IllegalStateException if the version is not stored
     */
    @NotNull
    public TemplateDefinition template(@NotNull final Project project, final int version) {
        return this.templates.require(project.id(), version);
    }

    /**
     * Brings a text written for a template version to the project's current version. Nothing is stored; the caller
     * stores the result when it writes.
     *
     * @param project the project
     * @param content the text
     * @param version the template version it was written for
     * @return the text under the current version; the same text if it is already current
     */
    @NotNull
    public ProposalContent current(@NotNull final Project project,
                                   @NotNull final ProposalContent content,
                                   final int version) {
        if (version == project.templateVersion()) {
            return content;
        }
        final List<List<TemplateChange>> steps = this.templates.steps(project.id(), project.templateVersion());
        final List<TemplateDefinition> targets = steps.stream().anyMatch(TemplateMigration::needsTarget)
                ? this.templates.targets(project.id(), project.templateVersion()) : List.of();
        return new TemplateMigration(steps, targets).migrate(content, version, project.templateVersion());
    }
}
