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

package de.splatgames.aether.proposals.server.project.home.web;

import de.splatgames.aether.proposals.server.agent.access.AgentSecurityConfiguration;
import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.setup.AgentTokenLifetime;
import de.splatgames.aether.proposals.server.identity.setup.DemoShowcase;
import de.splatgames.aether.proposals.server.identity.setup.InstanceName;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.home.DefaultProject;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The instance's start page: its name and the project it opens, for everybody at {@code /api/v1/instance}, and the
 * choice of that project for administrators at {@code /api/v1/instance-settings/default-project}.
 *
 * <h2>Usage</h2>
 * The browser application reads {@code GET /api/v1/instance} on its start page {@code /}: when it names a
 * {@code defaultProject}, the page opens that project's proposals; otherwise it shows the list of projects, which
 * stays reachable at {@code /projects} in any case.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DefaultProject
 */
@Tag(name = "Start page", description = "The instance's name and the project its start page opens.")
@RestController
public class DefaultProjectController {

    /**
     * The name of the setting the security log names when the default project changes.
     */
    @NotNull
    static final String SETTING = "project.default";

    /**
     * The default project.
     */
    @NotNull
    private final DefaultProject defaults;

    /**
     * The instance's name.
     */
    @NotNull
    private final InstanceName name;

    /**
     * Who asks, signed in or as an agent.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * The signed-in account, for the administration.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Whether the demo proposal is offered.
     */
    @NotNull
    private final DemoShowcase demo;

    /**
     * Whether the instance can send mail.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * The public address, for the agents' address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The longest lifetime of an agent token.
     */
    @NotNull
    private final AgentTokenLifetime lifetime;

    /**
     * Creates the controller.
     *
     * @param defaults     the default project
     * @param name         the instance's name
     * @param actors       who asks
     * @param current      the signed-in account
     * @param events       the security log
     * @param demo         whether the demo proposal is offered
     * @param registration whether the instance can send mail
     * @param settings     the public address
     * @param lifetime     the longest lifetime of an agent token
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public DefaultProjectController(@NotNull final DefaultProject defaults,
                                    @NotNull final InstanceName name,
                                    @NotNull final CurrentActor actors,
                                    @NotNull final CurrentAccount current,
                                    @NotNull final SecurityEvents events,
                                    @NotNull final DemoShowcase demo,
                                    @NotNull final RegistrationSettings registration,
                                    @NotNull final InstanceSettings settings,
                                    @NotNull final AgentTokenLifetime lifetime) {
        this.defaults = Objects.requireNonNull(defaults, "defaults");
        this.name = Objects.requireNonNull(name, "name");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.current = Objects.requireNonNull(current, "current");
        this.events = Objects.requireNonNull(events, "events");
        this.demo = Objects.requireNonNull(demo, "demo");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
    }

    /**
     * Returns the instance's name and the project its start page opens for the asker.
     *
     * @return the start page
     */
    @NotNull
    @Operation(summary = "Reads the start page", description = "Returns the instance's name, the key of the "
            + "project its start page opens, whether the demo proposal is offered, whether the instance can send "
            + "mail, the address agents connect to, and the longest lifetime of an agent token. The project is named "
            + "only to "
            + "who may read it: a signed-out visitor learns of a private default project nothing, not even that one "
            + "is chosen. Without a default, or without the right to read it, defaultProject is null and the start "
            + "page lists the projects. Needs no sign-in.")
    @ApiResponse(responseCode = "200", description = "The start page.")
    @GetMapping(path = "/api/v1/instance", produces = MediaType.APPLICATION_JSON_VALUE)
    @Transactional(readOnly = true)
    public InstanceView instance() {
        final Actor actor = this.actors.current().orElse(null);
        return new InstanceView(this.name.value().orElse(null),
                this.defaults.forVisitor(actor).map(Project::key).orElse(null), this.demo.shown(),
                this.registration.mailAvailable(),
                this.settings.publicAddress().map(address -> address + AgentSecurityConfiguration.PATH).orElse(null),
                this.lifetime.maxDays().orElse(null));
    }

    /**
     * Returns the choice of the default project, for administrators.
     *
     * @return the choice and the suggestion
     */
    @NotNull
    @Operation(summary = "Reads the default project", description = "Returns the project the start page opens, or "
            + "null while none is chosen; and, while none is chosen and the instance has exactly one project, that "
            + "project as a suggestion. The suggestion is never applied on its own.")
    @ApiResponse(responseCode = "200", description = "The choice.")
    @ApiResponse(responseCode = "401", description = "Not signed in.")
    @ApiResponse(responseCode = "403", description = "Not an administrator, or the account must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required).")
    @GetMapping(path = "/api/v1/instance-settings/default-project", produces = MediaType.APPLICATION_JSON_VALUE)
    @Transactional(readOnly = true)
    public DefaultProjectView read() {
        this.current.requireAdministrator();
        return this.view();
    }

    /**
     * Makes a project the default.
     *
     * @param body the project
     * @return the choice after the change
     */
    @NotNull
    @Operation(summary = "Chooses the default project", description = "Makes the project the one the start page "
            + "opens, in place of the one before. Visitors who may not read it keep getting the list of projects. "
            + "Choosing the project that already is the default changes nothing. The change is recorded in the "
            + "security log.")
    @ApiResponse(responseCode = "200", description = "The choice after the change.")
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Not signed in.")
    @ApiResponse(responseCode = "403", description = "Not an administrator, or the account must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required).")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the administrator may not read "
            + "it.")
    @PutMapping(path = "/api/v1/instance-settings/default-project", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @Transactional
    public DefaultProjectView choose(@NotNull @RequestBody final Choice body) {
        Required.in().value("project", body.project()).check();
        final Account administrator = this.current.requireAdministrator();
        final String before = this.defaults.chosen().map(Project::key).orElse(null);
        final Project chosen = this.defaults.choose(Actor.person(PersonId.of(administrator.id())),
                Objects.requireNonNull(body.project()), administrator.id());
        if (!chosen.key().equals(before)) {
            this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(administrator).detail("setting", SETTING)
                    .detail("value", chosen.key()).record();
        }
        return this.view();
    }

    /**
     * Clears the default project.
     *
     * @return the choice after the change
     */
    @NotNull
    @Operation(summary = "Clears the default project", description = "The start page lists the projects again. "
            + "Clearing while none is chosen changes nothing.")
    @ApiResponse(responseCode = "200", description = "The choice after the change, with no project.")
    @ApiResponse(responseCode = "401", description = "Not signed in.")
    @ApiResponse(responseCode = "403", description = "Not an administrator, or the account must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required).")
    @DeleteMapping(path = "/api/v1/instance-settings/default-project", produces = MediaType.APPLICATION_JSON_VALUE)
    @Transactional
    public DefaultProjectView clear() {
        final Account administrator = this.current.requireAdministrator();
        if (this.defaults.clear()) {
            this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(administrator).detail("setting", SETTING)
                    .detail("value", "-").record();
        }
        return this.view();
    }

    /**
     * Returns the choice as answered.
     *
     * @return the choice
     */
    @NotNull
    private DefaultProjectView view() {
        return new DefaultProjectView(this.defaults.chosen().map(ProjectRef::of).orElse(null),
                this.defaults.suggestion().map(ProjectRef::of).orElse(null));
    }

    /**
     * The instance's start page as one visitor sees it.
     *
     * @param name           the instance's name, or {@code null} while none is set
     * @param defaultProject the key of the project the start page opens for this visitor, or {@code null}
     * @param showDemo       whether the start page and the sign-in offer the demo proposal
     * @param mailAvailable  whether the instance can send mail
     * @param agentAddress   the absolute address agents connect to, or {@code null} while no public address is set
     * @param agentTokenMaxLifetimeDays the longest lifetime of an agent token in days, or {@code null} for no bound
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The instance's start page as the asker sees it.")
    public record InstanceView(@Nullable @Schema(description = "The instance's name, set by an administrator; null "
                                       + "while none is set.", nullable = true, example = "XINI Proposals")
                               String name,
                               @Nullable @Schema(description = "The key of the project the start page opens; null "
                                       + "while none is chosen or the asker may not read it.", nullable = true,
                                       example = "xini") String defaultProject,
                               @Schema(description = "Whether the start page and the sign-in offer the demo "
                                       + "proposal; false unless an administrator turned it on.") boolean showDemo,
                               @Schema(description = "Whether the instance can send mail. Without mail, address "
                                       + "changes, password resets and notification mails do not go out; "
                                       + "administrators hand on links instead.") boolean mailAvailable,
                               @Nullable @Schema(description = "The address an agent (an MCP client) connects to "
                                       + "with an agent token, built from the public address; null while no public "
                                       + "address is set, so a client uses the address it reached the instance at.",
                                       nullable = true, example = "https://proposals.example.org/mcp")
                               String agentAddress,
                               @Nullable @Schema(description = "The longest lifetime of a new agent token in days; "
                                       + "null where an administrator lifted the bound, so a token may also never "
                                       + "expire.", nullable = true, example = "365")
                               Integer agentTokenMaxLifetimeDays) {
    }

    /**
     * A project named by key and name.
     *
     * @param key  the project's key
     * @param name the project's name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A project, by key and name.")
    public record ProjectRef(@NotNull @Schema(description = "The project's key.", example = "xini") String key,
                             @NotNull @Schema(description = "The project's name.", example = "XINI") String name) {

        /**
         * Names a project.
         *
         * @param project the project
         * @return its key and name
         */
        @NotNull
        static ProjectRef of(@NotNull final Project project) {
            return new ProjectRef(project.key(), project.name());
        }
    }

    /**
     * The choice of the default project.
     *
     * @param project    the project the start page opens, or {@code null} while none is chosen
     * @param suggestion the only project of the instance while none is chosen, else {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The choice of the default project.")
    public record DefaultProjectView(@Nullable @Schema(description = "The project the start page opens; null while "
                                             + "none is chosen.", nullable = true) ProjectRef project,
                                     @Nullable @Schema(description = "While none is chosen and the instance has "
                                             + "exactly one project: that project, for the administrator to choose. "
                                             + "Never applied on its own.", nullable = true) ProjectRef suggestion) {
    }

    /**
     * A choice of the default project.
     *
     * @param project the project's key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The project to make the default.")
    public record Choice(@Nullable @Schema(description = "The project's key.", example = "xini",
            requiredMode = Schema.RequiredMode.REQUIRED) String project) {
    }
}
