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

package de.splatgames.aether.proposals.server.project.settings.web;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.settings.ProjectSettingsService;
import de.splatgames.aether.proposals.server.project.settings.SettingsChange;
import de.splatgames.aether.proposals.server.project.settings.TemplateImpact;
import de.splatgames.aether.proposals.server.project.settings.TemplateImpactService;
import de.splatgames.aether.proposals.server.project.settings.web.SettingsBodies.ArchiveBody;
import de.splatgames.aether.proposals.server.project.settings.web.SettingsBodies.FoundPersonView;
import de.splatgames.aether.proposals.server.project.settings.web.SettingsBodies.MemberView;
import de.splatgames.aether.proposals.server.project.settings.web.SettingsBodies.MembersView;
import de.splatgames.aether.proposals.server.project.settings.web.SettingsBodies.NewMemberBody;
import de.splatgames.aether.proposals.server.project.settings.web.SettingsBodies.RoleBody;
import de.splatgames.aether.proposals.server.project.settings.web.SettingsBodies.SettingsChangeBody;
import de.splatgames.aether.proposals.server.project.settings.web.SettingsBodies.SettingsView;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.TemplateUpdateBody;
import de.splatgames.aether.proposals.server.template.TemplateCodec;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;

/**
 * The REST API of a project's settings: what readers see, the archive, deleting the project and its members. Only
 * the project's owner uses it.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Project settings", description = "A project's owner changes its name, description, visibility and "
        + "numbering, archives or deletes it, and names the members who read a private project or take part in it.")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectSettingsController {

    /**
     * Refusals every endpoint here shares.
     */
    @NotNull
    private static final String NOT_OWNER = "The asker is not the project's owner.";

    /**
     * Changes the settings and members.
     */
    @NotNull
    private final ProjectSettingsService settings;

    /**
     * Finds projects for the owner.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Tells who asks.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Tells what a template version would do.
     */
    @NotNull
    private final TemplateImpactService impacts;

    /**
     * Creates the controller.
     *
     * @param settings changes the settings and members
     * @param projects finds projects for the owner
     * @param actors   tells who asks
     * @param impacts  tells what a template version would do
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectSettingsController(@NotNull final ProjectSettingsService settings,
                                     @NotNull final ProjectService projects,
                                     @NotNull final CurrentActor actors,
                                     @NotNull final TemplateImpactService impacts) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.impacts = Objects.requireNonNull(impacts, "impacts");
    }

    /**
     * Reads a project's settings.
     *
     * @param key the project key
     * @return the settings
     */
    @NotNull
    @Operation(summary = "Reads a project's settings", description = "Returns what the owner changes: name, "
            + "description, visibility, numbering and whether the project is archived. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The settings.", content = @Content(schema = @Schema(
            implementation = SettingsView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @GetMapping("/settings")
    public SettingsView read(@Parameter(description = "The project key.", example = "xini")
                             @PathVariable("key") @NotNull final String key) {
        final Project project = this.projects.require(this.actor(), key, ProposalAction.CONFIGURE);
        return SettingsView.of(project, this.settings.description(project), this.settings.nextNumber(project));
    }

    /**
     * Changes a project's settings.
     *
     * @param key  the project key
     * @param body the values to change
     * @return the settings
     */
    @NotNull
    @Operation(summary = "Changes a project's settings", description = "Changes the name, description, visibility "
            + "or numbering; values left out stay. The key never changes. A new number prefix or width changes how "
            + "every proposal's number is shown; the numbers stay, and addresses with the old prefix still lead to "
            + "the proposal. Making a project private hides it from everyone it does not name. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The settings.", content = @Content(schema = @Schema(
            implementation = SettingsView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "A value breaks its rule (with problems).")
    @PatchMapping(path = "/settings", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SettingsView change(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @RequestBody @NotNull final SettingsChangeBody body) {
        final Project project = this.settings.change(this.actor(), key, new SettingsChange(body.name(),
                body.description(), body.visibility(), body.numberPrefix(), body.numberWidth()));
        return SettingsView.of(project, this.settings.description(project), this.settings.nextNumber(project));
    }

    /**
     * Archives a project or takes it out of the archive.
     *
     * @param key  the project key
     * @param body whether to archive it
     * @return the settings
     */
    @NotNull
    @Operation(summary = "Archives a project or takes it out of the archive", description = "An archived project "
            + "stays readable, in the list of projects and at its addresses; nobody writes, takes positions, changes "
            + "states or posts in it (project-archived) until the owner takes it out of the archive. Nothing is lost "
            + "either way. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The settings.", content = @Content(schema = @Schema(
            implementation = SettingsView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @PutMapping(path = "/archive", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SettingsView archive(@Parameter(description = "The project key.", example = "xini")
                                @PathVariable("key") @NotNull final String key,
                                @RequestBody @NotNull final ArchiveBody body) {
        Required.in().value("archived", body.archived()).check();
        final Project project = this.settings.archive(this.actor(), key, Objects.requireNonNull(body.archived()));
        return SettingsView.of(project, this.settings.description(project), this.settings.nextNumber(project));
    }

    /**
     * Deletes a project.
     *
     * @param key     the project key
     * @param confirm the key once more
     */
    @Operation(summary = "Deletes a project", description = "The project disappears for everyone: from the list, "
            + "its addresses, searches and exports; its key stays taken and is never given to another project. "
            + "Proposals, versions and the trail are kept in the database and never erased. To keep it readable, "
            + "archive it instead. Only the owner may, typing the key once more.")
    @ApiResponse(responseCode = "204", description = "The project is deleted.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "confirm is not the project key (confirmation-mismatch); "
            + "nothing changed.")
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@Parameter(description = "The project key.", example = "xini")
                       @PathVariable("key") @NotNull final String key,
                       @Parameter(description = "The project key once more, as the owner typed it.", example = "xini")
                       @RequestParam(name = "confirm", required = false) @Nullable final String confirm) {
        this.settings.delete(this.actor(), key, confirm);
    }

    /**
     * Lists a project's members.
     *
     * @param key the project key
     * @return the members, at most {@link ProjectSettingsService#MEMBERS}
     */
    @NotNull
    @Operation(summary = "Lists a project's members", description = "Returns the people the owner added, with their "
            + "roles, in the order they were added. The owner and the deciders are listed by "
            + "GET /api/v1/projects/{key}. A project has at most " + ProjectSettingsService.MEMBERS + " members, "
            + "so the list is answered whole. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The members.", content = @Content(schema = @Schema(
            implementation = MembersView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @GetMapping("/members")
    public MembersView members(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key) {
        return MembersView.of(this.settings.members(this.actor(), key));
    }

    /**
     * Adds a member.
     *
     * @param key  the project key
     * @param body who, and the role
     * @return the member
     */
    @NotNull
    @Operation(summary = "Adds a member", description = "Adds the person with this username or e-mail address, or "
            + "gives them the new role if they are a member already. In a private project, a reader reads it and a "
            + "member also writes, takes positions and posts. The person must have an active account on the "
            + "instance. Only the owner may.")
    @ApiResponse(responseCode = "201", description = "The member.", content = @Content(schema = @Schema(
            implementation = MemberView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it; or "
            + "no active account has that username or address (account-unknown).")
    @ApiResponse(responseCode = "422", description = "The person is the owner, or the project has 500 members.")
    @PostMapping(path = "/members", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MemberView add(@Parameter(description = "The project key.", example = "xini")
                          @PathVariable("key") @NotNull final String key,
                          @RequestBody @NotNull final NewMemberBody body) {
        Required.in().value("login", body.login()).value("role", body.role()).check();
        return MemberView.of(this.settings.add(this.actor(), key, Objects.requireNonNull(body.login()),
                Objects.requireNonNull(body.role())));
    }

    /**
     * Finds a person by username or e-mail address.
     *
     * @param key   the project key
     * @param login the username or e-mail address
     * @return the person
     */
    @NotNull
    @Operation(summary = "Finds a person by username or e-mail address", description = "Tells the owner who has "
            + "this username or e-mail address, to add them as a member or decider. Only active accounts are "
            + "found, and the address is never returned. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The person.", content = @Content(schema = @Schema(
            implementation = FoundPersonView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it; or "
            + "no active account has that username or address (account-unknown).")
    @GetMapping("/people/lookup")
    public FoundPersonView lookup(@Parameter(description = "The project key.", example = "xini")
                                  @PathVariable("key") @NotNull final String key,
                                  @Parameter(description = "The username or e-mail address.", example = "ada")
                                  @RequestParam(name = "login", required = false) @Nullable final String login) {
        Required.in().value("login", login).check();
        return FoundPersonView.of(this.settings.lookup(this.actor(), key, Objects.requireNonNull(login)));
    }

    /**
     * Changes a member's role.
     *
     * @param key    the project key
     * @param person the member
     * @param body   the new role
     * @return the member
     */
    @NotNull
    @Operation(summary = "Changes a member's role", description = "Gives a member another role. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The member.", content = @Content(schema = @Schema(
            implementation = MemberView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, the asker may not read it, or the "
            + "person is no member.")
    @ApiResponse(responseCode = "422", description = "The person is the owner.")
    @PutMapping(path = "/members/{person}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MemberView changeRole(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key,
                                 @Parameter(description = "The member.") @PathVariable("person") @NotNull
                                 final UUID person,
                                 @RequestBody @NotNull final RoleBody body) {
        Required.in().value("role", body.role()).check();
        final PersonId member = PersonId.of(person);
        this.settings.changeRole(this.actor(), key, member, Objects.requireNonNull(body.role()));
        return this.settings.members(this.actor(), key).stream().filter(found -> found.person().equals(member))
                .findFirst().map(MemberView::of)
                .orElseThrow(() -> ApiException.notFound("The person is no member of " + key));
    }

    /**
     * Removes a member.
     *
     * @param key    the project key
     * @param person the member
     */
    @Operation(summary = "Removes a member", description = "Takes a person off the members. What they wrote, their "
            + "positions and their proposals stay; in a private project they no longer read it unless they decide. "
            + "Only the owner may.")
    @ApiResponse(responseCode = "204", description = "The person is no longer a member.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, the asker may not read it, or the "
            + "person is no member.")
    @DeleteMapping("/members/{person}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@Parameter(description = "The project key.", example = "xini")
                       @PathVariable("key") @NotNull final String key,
                       @Parameter(description = "The member.") @PathVariable("person") @NotNull final UUID person) {
        this.settings.remove(this.actor(), key, PersonId.of(person));
    }

    /**
     * Tells what publishing a new template version would do.
     *
     * @param key  the project key
     * @param body the same body as publishing takes
     * @return the impact
     */
    @NotNull
    @Operation(summary = "Tells what publishing a template version would do", description = "Runs the checks of "
            + "PUT /api/v1/projects/{key}/template on the same body and tells, without writing anything, which "
            + "proposals move to renamed states, which dropped states still hold proposals, which drafts hold "
            + "values a narrowed field refuses, and which texts move to the retired part. A template change never "
            + "deletes text. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The impact.", content = @Content(schema = @Schema(
            implementation = TemplateImpact.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The definition cannot be read at all (template-invalid).")
    @ApiResponse(responseCode = "428", description = "The base version is missing.")
    @PostMapping(path = "/template/impact", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TemplateImpact impact(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key,
                                 @RequestBody @NotNull final TemplateUpdateBody body) {
        if (body.baseVersion() == null) {
            throw ApiException.preconditionRequired("Name the template version you are replacing in baseVersion");
        }
        Required.in().value("definition", body.definition()).elements("changes", body.changes()).check();
        final TemplateDefinition next;
        try {
            next = TemplateCodec.read(Objects.requireNonNull(body.definition()).toString(),
                    TemplateCodec.FORMAT.current());
        } catch (final JacksonException | IllegalArgumentException | NullPointerException exception) {
            final String reason = Objects.requireNonNullElse(exception.getMessage(),
                    exception.getClass().getSimpleName());
            throw ApiException.invalid(ProblemType.TEMPLATE_INVALID, "The template is no valid definition: " + reason)
                    .with("problems", List.of(reason));
        }
        return this.impacts.impact(this.actor(), key, body.baseVersion(), next,
                body.changes() == null ? List.of() : body.changes());
    }

    /**
     * Returns who asks.
     *
     * @return the actor, or {@code null} if nobody is signed in
     */
    @Nullable
    private Actor actor() {
        return this.actors.current().orElse(null);
    }
}
