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
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.platform.web.RuleBreach;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import de.splatgames.aether.proposals.server.proposal.InvalidatedValues;
import de.splatgames.aether.proposals.server.proposal.workflow.StateRenames;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import de.splatgames.aether.proposals.server.template.TemplateValidator;
import de.splatgames.aether.proposals.server.template.change.EvolutionCheck;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import de.splatgames.aether.proposals.server.template.change.TemplateEvolution;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates projects, finds them for a reader, and changes their deciders and template.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Every method asks {@link ProposalPermissions} first. A project the actor may not read is reported as missing
 *       ({@code 404}); a refused action is {@code 401} without a sign-in and {@code 403} with one.</li>
 *   <li>Only the owner changes deciders and template, on top of the permission.</li>
 *   <li>A new template version names the version it replaces; if another version came first, the change is refused
 *       with {@link ProblemType#VERSION_CONFLICT} and nothing is written.</li>
 *   <li>A new template version is checked as a whole and as a step from the current one; nothing disappears without
 *       a rename or a retirement, and a state that proposals are in is never dropped. Renamed states move their
 *       proposals along and write a trail entry for each, in the same transaction.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * The service is thread-safe; changes to one project are serialized by a row lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProjectService {

    /**
     * The most deciders a project may have.
     */
    public static final int DECIDERS = 50;

    /**
     * The most characters a project's description has.
     */
    public static final int DESCRIPTION = 500;

    /**
     * What a project key looks like.
     */
    @NotNull
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9-]{1,39}");

    /**
     * What a number prefix looks like.
     */
    @NotNull
    private static final Pattern PREFIX = Pattern.compile("[A-Z][A-Z0-9]{0,9}");

    /**
     * Stores projects.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Stores template versions.
     */
    @NotNull
    private final TemplateStore templates;

    /**
     * Moves proposals along when a template renames a state.
     */
    @NotNull
    private final StateRenames renames;

    /**
     * Finds drafts whose values a new template version would refuse.
     */
    @NotNull
    private final InvalidatedValues invalidated;

    /**
     * Decides who may do what.
     */
    @NotNull
    private final ProposalPermissions permissions;

    /**
     * Runs the writes in transactions.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Publishes {@link ProjectCreated} inside the transaction that creates a project.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Creates the service; Spring calls it, with the application's clock if one is defined and the system clock in
     * UTC otherwise.
     *
     * @param projects     stores projects
     * @param templates    stores template versions
     * @param renames      moves proposals along renamed states
     * @param invalidated  finds drafts whose values a new template version would refuse
     * @param permissions  decides who may do what
     * @param transactions runs the writes in transactions
     * @param clock        the application's clock, if any
     * @param events       publishes {@link ProjectCreated}
     */
    @Autowired
    public ProjectService(@NotNull final ProjectRepository projects,
                          @NotNull final TemplateStore templates,
                          @NotNull final StateRenames renames,
                          @NotNull final InvalidatedValues invalidated,
                          @NotNull final ProposalPermissions permissions,
                          @NotNull final TransactionTemplate transactions,
                          @NotNull final ObjectProvider<Clock> clock,
                          @NotNull final ApplicationEventPublisher events) {
        this(projects, templates, renames, invalidated, permissions, transactions,
                clock.getIfAvailable(Clock::systemUTC), events);
    }

    /**
     * Creates the service with a given clock.
     *
     * @param projects     stores projects
     * @param templates    stores template versions
     * @param renames      moves proposals along renamed states
     * @param invalidated  finds drafts whose values a new template version would refuse
     * @param permissions  decides who may do what
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @param events       publishes {@link ProjectCreated}
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectService(@NotNull final ProjectRepository projects,
                          @NotNull final TemplateStore templates,
                          @NotNull final StateRenames renames,
                          @NotNull final InvalidatedValues invalidated,
                          @NotNull final ProposalPermissions permissions,
                          @NotNull final TransactionTemplate transactions,
                          @NotNull final Clock clock,
                          @NotNull final ApplicationEventPublisher events) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.templates = Objects.requireNonNull(templates, "templates");
        this.renames = Objects.requireNonNull(renames, "renames");
        this.invalidated = Objects.requireNonNull(invalidated, "invalidated");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Creates a project with its first template version; the actor becomes its owner and, when the request names
     * no deciders, its only decider, so that a new project's proposals can be decided from the start. Publishes
     * {@link ProjectCreated} in the same transaction.
     *
     * @param actor   who creates it, or {@code null} if nobody is signed in
     * @param request the project's settings and template
     * @return the project
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws ApiException         {@code 401}/{@code 403} if the actor may not create projects, {@code 422} with
     *                              {@link ProblemType#TEMPLATE_INVALID} or a plain {@code 422} for invalid settings,
     *                              {@code 409} with {@link ProblemType#PROJECT_KEY_TAKEN} if the key is taken
     */
    @NotNull
    public Project create(@Nullable final Actor actor, @NotNull final NewProject request) {
        Objects.requireNonNull(request, "request");
        if (!this.permissions.mayCreateProject(actor)) {
            throw refusal(actor, "create projects");
        }
        final Actor creator = Objects.requireNonNull(actor);
        final List<RuleBreach> problems = new ArrayList<>();
        if (!KEY.matcher(request.key()).matches()) {
            problems.add(RuleBreach.of("project-key-invalid", "The key must be 2 to 40 lower-case letters, digits "
                    + "and hyphens, starting with a letter", "min", 2, "max", 40));
        }
        final String description = request.description() == null || request.description().isBlank() ? null
                : request.description().strip();
        problems.addAll(settingsProblems(request.name(), description, request.numberPrefix(), request.numberWidth()));
        if (request.deciders().size() > DECIDERS) {
            problems.add(RuleBreach.of("deciders-too-many", "A project has at most " + DECIDERS + " deciders",
                    "max", DECIDERS));
        }
        if (!problems.isEmpty()) {
            throw RuleBreach.refusal(ApiException.invalid(RuleBreach.joined(problems)), problems);
        }
        requireValid(request.template());
        final Instant now = this.clock.instant();
        final Project project = new Project(UUID.randomUUID(), request.key(), request.name().strip(),
                request.visibility(), request.numberPrefix(), request.numberWidth(), creator.person(),
                request.deciders().isEmpty() ? Set.of(creator.person()) : request.deciders(), 1, now, creator);
        try {
            this.transactions.executeWithoutResult(status -> {
                this.projects.insert(project, description);
                this.templates.insert(project.id(), 1, request.template(), List.of(), now, creator);
                this.events.publishEvent(new ProjectCreated(project.id(), project.owner(), project.deciders(),
                        creator, now));
            });
        } catch (final DuplicateKeyException exception) {
            throw ApiException.conflict(ProblemType.PROJECT_KEY_TAKEN, "The project key " + request.key()
                    + " is taken; choose another");
        }
        return project;
    }

    /**
     * Checks the settings of a project that readers see, as creating and changing a project do.
     *
     * @param name         the name
     * @param description  the description, already stripped, or {@code null} for none
     * @param numberPrefix the number prefix
     * @param numberWidth  the number width
     * @return the broken rules, empty if the settings are valid
     * @throws NullPointerException if a reference argument other than {@code description} is {@code null}
     */
    @NotNull
    public static List<RuleBreach> settingsProblems(@NotNull final String name, @Nullable final String description,
                                                    @NotNull final String numberPrefix, final int numberWidth) {
        final List<RuleBreach> problems = new ArrayList<>();
        if (name.isBlank() || name.length() > TemplateValidator.NAME_LENGTH || name.indexOf('\0') >= 0) {
            problems.add(RuleBreach.of("project-name-length", "The name must have 1 to "
                    + TemplateValidator.NAME_LENGTH + " characters and no NUL character",
                    "max", TemplateValidator.NAME_LENGTH));
        }
        if (!PREFIX.matcher(numberPrefix).matches()) {
            problems.add(RuleBreach.of("number-prefix-invalid", "The number prefix must be an upper-case letter "
                    + "followed by up to 9 upper-case letters or digits, for example XIP"));
        }
        if (numberWidth < 1 || numberWidth > 8) {
            problems.add(RuleBreach.of("number-width-invalid", "The number width must be 1 to 8 digits",
                    "min", 1, "max", 8));
        }
        if (description != null && (description.length() > DESCRIPTION || description.indexOf('\0') >= 0)) {
            problems.add(RuleBreach.of("project-description-length", "The description must have at most "
                    + DESCRIPTION + " characters and no NUL character", "max", DESCRIPTION));
        }
        return problems;
    }

    /**
     * Finds a project for an action.
     *
     * @param actor  who asks, or {@code null} if nobody is signed in
     * @param key    the project key
     * @param action what the actor wants to do
     * @return the project
     * @throws NullPointerException if {@code key} or {@code action} is {@code null}
     * @throws ApiException         {@code 404} if the project does not exist or the actor may not read it,
     *                              {@code 401}/{@code 403} if the action is refused
     */
    @NotNull
    public Project require(@Nullable final Actor actor,
                           @NotNull final String key,
                           @NotNull final ProposalAction action) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(action, "action");
        final Project project = this.projects.find(key).filter(found -> this.permissions.allows(actor,
                ProposalAction.READ, found)).orElseThrow(() -> ApiException.notFound("There is no project " + key));
        this.check(actor, action, project);
        return project;
    }

    /**
     * Tells whether an actor may create a project, without refusing: for views that offer the step only to those
     * who may take it.
     *
     * @param actor who asks, or {@code null} if nobody is signed in
     * @return {@code true} if {@link #create(Actor, NewProject)} would not refuse the actor
     */
    public boolean mayCreateProject(@Nullable final Actor actor) {
        return this.permissions.mayCreateProject(actor);
    }

    /**
     * Tells whether an actor may do an action in a project, without refusing: for views that offer a step only to
     * those who may take it.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param action  what the actor wants to do
     * @param project the project
     * @return {@code true} if the actor may read the project and do the action
     * @throws NullPointerException if {@code action} or {@code project} is {@code null}
     */
    public boolean allows(@Nullable final Actor actor,
                          @NotNull final ProposalAction action,
                          @NotNull final Project project) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(project, "project");
        return this.permissions.allows(actor, ProposalAction.READ, project) && this.permissions.allows(actor, action,
                project);
    }

    /**
     * Tells whether an actor sees the unpublished texts of every proposal of a project: the drafts and the proposals
     * without a published version. The authors of a proposal see its draft in any case; the proposal process adds
     * them. Callers have checked {@link ProposalAction#READ} on the project already; this asks nothing more about it,
     * so that a read counts as exactly one permission check.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param project the project, which the actor may read
     * @return {@code true} if the actor may read its unpublished texts
     * @throws NullPointerException if {@code project} is {@code null}
     * @see ProposalPermissions#mayReadDrafts(Actor, Project)
     */
    public boolean mayReadDrafts(@Nullable final Actor actor, @NotNull final Project project) {
        Objects.requireNonNull(project, "project");
        return this.permissions.mayReadDrafts(actor, project);
    }

    /**
     * Checks an action again on a project row just read under a lock, so that a permission taken away (a project
     * made private, a decider removed) between the first check and the lock is honored.
     *
     * @param actor   who acts, or {@code null}
     * @param project the freshly read project
     * @param action  what the actor wants to do
     * @throws NullPointerException if {@code project} or {@code action} is {@code null}
     * @throws ApiException         {@code 404} if the actor may no longer read the project; {@code 401}/{@code 403}
     *                              if the actor may no longer do the action
     */
    public void recheck(@Nullable final Actor actor,
                        @NotNull final Project project,
                        @NotNull final ProposalAction action) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(action, "action");
        if (!this.permissions.allows(actor, ProposalAction.READ, project)) {
            throw ApiException.notFound("There is no project " + project.key());
        }
        this.check(actor, action, project);
    }

    /**
     * Returns a template version of a project.
     *
     * @param project the project
     * @param version the version, at least 1 and at most the project's current one
     * @return the definition
     * @throws NullPointerException if {@code project} is {@code null}
     * @throws ApiException         {@code 404} if the project has no such version
     */
    @NotNull
    public TemplateDefinition template(@NotNull final Project project, final int version) {
        return this.templates.find(project.id(), version).orElseThrow(() -> ApiException.notFound("The project "
                + project.key() + " has no template version " + version));
    }

    /**
     * Returns the newest change of a project's deciders.
     *
     * @param project the project
     * @return the newest change, or {@code null} if the deciders never changed since the project was created
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @Nullable
    public DeciderChange lastDeciderChange(@NotNull final Project project) {
        final List<DeciderChange> changes = this.projects.deciderChanges(Objects.requireNonNull(project, "project")
                .id());
        return changes.isEmpty() ? null : changes.getLast();
    }

    /**
     * Returns who published a template version of a project.
     *
     * @param project the project
     * @param version the version
     * @return who published it, and whether an agent did it for them; {@code null} if the project has no such
     *         version
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @Nullable
    public Actor templateAuthor(@NotNull final Project project, final int version) {
        return this.templates.author(Objects.requireNonNull(project, "project").id(), version).orElse(null);
    }

    /**
     * Makes a new template version the project's current one.
     *
     * @param actor       who asks, or {@code null} if nobody is signed in
     * @param key         the project key
     * @param baseVersion the current version the new one replaces, as the actor saw it
     * @param next        the new definition
     * @param changes     how it follows from the current version
     * @return the project with its new current version
     * @throws NullPointerException if a reference argument other than {@code actor} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} (also for anyone but the owner),
     *                              {@code 409} with {@link ProblemType#VERSION_CONFLICT} if {@code baseVersion} is not
     *                              the current version, {@code 422} with {@link ProblemType#TEMPLATE_INVALID} for an
     *                              invalid definition or step, {@code 409} with {@link ProblemType#STATE_IN_USE} if a
     *                              dropped state still holds proposals, {@code 422} with
     *                              {@link ProblemType#VALUES_INVALIDATED} if a field's new type or choices refuse
     *                              values in drafts and no change says what happens to them
     */
    @NotNull
    public Project publishTemplate(@Nullable final Actor actor,
                                   @NotNull final String key,
                                   final int baseVersion,
                                   @NotNull final TemplateDefinition next,
                                   @NotNull final List<TemplateChange> changes) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(changes, "changes");
        this.require(actor, key, ProposalAction.CONFIGURE);
        requireValid(next);
        final Actor owner = Objects.requireNonNull(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project project = this.projects.findForUpdate(key).orElseThrow(() -> ApiException.notFound(
                    "There is no project " + key));
            this.check(owner, ProposalAction.CONFIGURE, project);
            if (project.templateVersion() != baseVersion) {
                throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The template is at version "
                        + project.templateVersion() + ", not " + baseVersion + "; reload it and apply the change "
                        + "again").with("currentVersion", project.templateVersion());
            }
            final TemplateDefinition previous = this.templates.require(project.id(), project.templateVersion());
            final EvolutionCheck check = TemplateEvolution.check(previous, next, changes);
            if (!check.acceptable()) {
                throw RuleBreach.refusal(ApiException.invalid(ProblemType.TEMPLATE_INVALID,
                        RuleBreach.joined(check.breaches())), check.breaches());
            }
            final List<String> inUse = this.renames.inUse(project.id(), check.droppedStates());
            if (!inUse.isEmpty()) {
                throw ApiException.conflict(ProblemType.STATE_IN_USE, "Proposals are in " + String.join(", ", inUse)
                        + ", which the new version drops; rename the state instead or move the proposals first")
                        .with("states", inUse);
            }
            final InvalidatedValues.Found refused = this.invalidated.find(project, next, changes,
                    check.narrowedFields());
            if (!refused.proposals().isEmpty()) {
                throw ApiException.invalid(ProblemType.VALUES_INVALIDATED, "The new type or choices of "
                        + String.join(", ", refused.fields()) + " refuse values in " + String.join(", ",
                        refused.proposals()) + "; add a retire-invalid-values change per field to move those values "
                        + "to the proposals' retired part, or fix the drafts first")
                        .with("fields", refused.fields()).with("proposals", refused.proposals());
            }
            final int version = project.templateVersion() + 1;
            final Instant now = this.clock.instant();
            this.templates.insert(project.id(), version, next, changes, now, owner);
            this.projects.setTemplateVersion(project.id(), version);
            this.renames.apply(project.id(), check.stateRenames(), version, owner, now);
            final Project published = project.withTemplateVersion(version);
            this.renames.settled(published, next);
            return published;
        }));
    }

    /**
     * Replaces the deciders of a project.
     *
     * @param actor    who asks, or {@code null} if nobody is signed in
     * @param key      the project key
     * @param deciders the new deciders, at most {@value #DECIDERS}
     * @return the project with its new deciders
     * @throws NullPointerException if {@code key} or {@code deciders} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} (also for anyone but the owner), {@code 422}
     *                              for too many deciders
     */
    @NotNull
    public Project setDeciders(@Nullable final Actor actor,
                               @NotNull final String key,
                               @NotNull final Set<PersonId> deciders) {
        Objects.requireNonNull(deciders, "deciders");
        if (deciders.size() > DECIDERS) {
            throw ApiException.invalid("A project has at most " + DECIDERS + " deciders");
        }
        this.require(actor, key, ProposalAction.CONFIGURE);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project project = this.projects.findForUpdate(key).orElseThrow(() -> ApiException.notFound(
                    "There is no project " + key));
            this.check(actor, ProposalAction.CONFIGURE, project);
            this.projects.replaceDeciders(project.id(), deciders);
            this.projects.recordDeciderChange(project.id(), this.clock.instant(), Objects.requireNonNull(actor),
                    deciders);
            return project.withDeciders(deciders);
        }));
    }

    /**
     * Checks an action beyond reading: the permission, and for configuring, that the actor owns the project.
     *
     * @param actor   who asks, or {@code null}
     * @param action  what the actor wants to do
     * @param project the project
     * @throws ApiException {@code 401}/{@code 403} if the action is refused, {@code 409} with
     *                      {@link ProblemType#PROJECT_ARCHIVED} for anything but configuring an archived project
     */
    private void check(@Nullable final Actor actor,
                       @NotNull final ProposalAction action,
                       @NotNull final Project project) {
        if (action == ProposalAction.READ) {
            return;
        }
        if (project.archived() && action != ProposalAction.CONFIGURE && actor != null) {
            throw archived(project);
        }
        if (!this.permissions.allows(actor, action, project)) {
            throw refusal(actor, "do this in the project " + project.key());
        }
        if (action == ProposalAction.CONFIGURE && !project.owner().equals(Objects.requireNonNull(actor).person())) {
            throw ApiException.forbidden("Only the owner of the project " + project.key() + " may change its "
                    + "settings, deciders and template");
        }
    }

    /**
     * Returns the refusal of a change in an archived project.
     *
     * @param project the archived project
     * @return the {@code 409} with {@link ProblemType#PROJECT_ARCHIVED}
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public static ApiException archived(@NotNull final Project project) {
        return ApiException.conflict(ProblemType.PROJECT_ARCHIVED, "The project "
                + Objects.requireNonNull(project, "project").key() + " is archived; it can be read but not changed. "
                + "Its owner can take it out of the archive in its settings");
    }

    /**
     * Returns the refusal for an action that is not allowed.
     *
     * @param actor who asked, or {@code null}
     * @param what  what was refused, after "may not"
     * @return {@code 401} without a sign-in, {@code 403} with one
     */
    @NotNull
    public static ApiException refusal(@Nullable final Actor actor, @NotNull final String what) {
        return actor == null ? ApiException.unauthorized("Sign in first") : ApiException.forbidden("You may not "
                + what);
    }

    /**
     * Refuses an invalid template.
     *
     * @param template the template
     * @throws ApiException {@code 422} with {@link ProblemType#TEMPLATE_INVALID} and the problems
     */
    private static void requireValid(@NotNull final TemplateDefinition template) {
        final @Unmodifiable List<RuleBreach> problems = TemplateValidator.check(template);
        if (!problems.isEmpty()) {
            throw RuleBreach.refusal(ApiException.invalid(ProblemType.TEMPLATE_INVALID, RuleBreach.joined(problems)),
                    problems);
        }
    }
}
