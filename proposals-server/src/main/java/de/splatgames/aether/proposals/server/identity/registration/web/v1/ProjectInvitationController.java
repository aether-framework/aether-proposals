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

package de.splatgames.aether.proposals.server.identity.registration.web.v1;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.registration.Invitation;
import de.splatgames.aether.proposals.server.identity.registration.Invitations;
import de.splatgames.aether.proposals.server.identity.registration.ProjectInvitations;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.notification.mail.SettingsStore;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.project.MemberRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The invitations into one project, under {@code /api/v1/projects/{key}/invitations}: someone without an account is
 * invited from the project's Members page and is a member of the project with the chosen role once they accept.
 *
 * <p>The owner lists and withdraws them; sending one also needs an instance administrator, because the link creates
 * an account. Accepting goes through {@code /api/v1/registration/invitation/acceptance} like every invitation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Project invitations", description = "Invitations that create an account and add it to a project.")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}/invitations", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectInvitationController {

    /**
     * Why someone other than the owner is refused.
     */
    @NotNull
    private static final String NOT_OWNER = "The asker is not the owner of the project, or it must first set a "
            + "sign-in method (sign-in-method-required) or a second factor (second-factor-required).";

    /**
     * The invitations into projects.
     */
    @NotNull
    private final ProjectInvitations invitations;

    /**
     * Tells who asks: a person, or an agent for one.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * The account of the person who asks.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Asks a person in the browser for a recent sign-in.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * The mail settings, for the language of the invitation mail: the inviting person's.
     */
    @NotNull
    private final SettingsStore settings;

    /**
     * Creates the controller.
     *
     * @param invitations the invitations into projects
     * @param actors      tells who asks
     * @param current     the account of the person who asks
     * @param browser     asks a person in the browser for a recent sign-in
     * @param settings    the language the inviting person's mails are written in
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectInvitationController(@NotNull final ProjectInvitations invitations,
                                       @NotNull final CurrentActor actors,
                                       @NotNull final CurrentAccount current,
                                       @NotNull final BrowserSession browser,
                                       @NotNull final SettingsStore settings) {
        this.invitations = Objects.requireNonNull(invitations, "invitations");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.current = Objects.requireNonNull(current, "current");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Lists the open invitations into the project.
     *
     * @param key the project key
     * @return the invitations, newest first
     */
    @NotNull
    @Operation(summary = "Lists a project's open invitations", description = "Invitations into the project neither "
            + "used, withdrawn nor expired, newest first, with who sent them, when, and the role they give. The "
            + "links are not listed: only their hashes are stored. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The open invitations.", content = @Content(array =
            @ArraySchema(schema = @Schema(implementation = Invitation.class))))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @GetMapping
    public List<Invitation> list(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key) {
        return this.invitations.open(this.actor(), key);
    }

    /**
     * Invites an address into the project.
     *
     * @param key  the project key
     * @param body the address and the role
     * @return the invitation, and its link if it was not mailed
     */
    @NotNull
    @Operation(summary = "Invites an address into a project", description = "Mails a link to the address if the "
            + "instance can send e-mail; otherwise answers the link, to pass on another way. The link works for 7 "
            + "days and creates one account with the address, which is then a member of the project with the role. "
            + "A newer invitation for the same address and project withdraws the older one, so sending again "
            + "renews the link. The mail is in the language the inviting person chose for mails. The owner may, if "
            + "they are also an administrator of the instance, in person: an agent never may, because the link "
            + "creates an account. Needs a sign-in or a confirmation within the last 15 minutes.")
    @ApiResponse(responseCode = "201", description = "The invitation, and its link if it was not mailed.")
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is not the owner, not an administrator of the "
            + "instance or an agent; it must first set a sign-in method (sign-in-method-required) or a second factor "
            + "(second-factor-required); or the sign-in is not recent (confirmation-required).")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "409", description = "An account has the address (email-taken), or the instance has "
            + "no public address for the link (public-address-missing).")
    @ApiResponse(responseCode = "422", description = "The address is not valid, or the project has 500 members.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public RegistrationBodies.SentInvitation invite(@Parameter(description = "The project key.", example = "xini")
                                                    @PathVariable("key") @NotNull final String key,
                                                    @RequestBody @NotNull final NewProjectInvitation body) {
        Required.in().value("email", body.email()).value("role", body.role()).check();
        final Actor actor = this.actors.current().orElseThrow(() -> ApiException.unauthorized("Sign in first"));
        final Account account = this.current.require();
        if (actor.kind() == ActorKind.PERSON) {
            if (!(RequestContextHolder.getRequestAttributes() instanceof final ServletRequestAttributes attributes)) {
                throw new IllegalStateException("A person invites only while a request is handled");
            }
            this.browser.requireRecent(attributes.getRequest());
        }
        final Invitations.Sent sent = this.invitations.invite(actor, account, key, body.email(),
                Objects.requireNonNull(body.role()),
                this.settings.languageOf(actor.person(), LocaleContextHolder.getLocale()));
        return new RegistrationBodies.SentInvitation(sent.invitation(), sent.mailed() ? null : sent.link(),
                sent.mailed());
    }

    /**
     * Withdraws an open invitation into the project.
     *
     * @param key the project key
     * @param id  the invitation
     */
    @Operation(summary = "Withdraws a project invitation", description = "Its link stops working at once, and "
            + "nobody joins the project through it. Only the owner may.")
    @ApiResponse(responseCode = "204", description = "Withdrawn.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_OWNER)
    @ApiResponse(responseCode = "404", description = "There is no such project, the asker may not read it, or no "
            + "open invitation into it has the id.")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@Parameter(description = "The project key.", example = "xini")
                         @PathVariable("key") @NotNull final String key,
                         @Parameter(description = "The invitation's id.") @PathVariable("id") @NotNull final UUID id) {
        this.invitations.withdraw(this.actor(), this.current.require(), key, id);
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

    /**
     * An address to invite into a project, and the role.
     *
     * @param email the address
     * @param role  the role the person gets on accepting
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An address to invite into a project, and the role the person gets there.")
    public record NewProjectInvitation(@Nullable @Schema(description = "The e-mail address.",
                                               example = "lea@example.org", requiredMode =
                                               Schema.RequiredMode.REQUIRED) String email,
                                       @Nullable @Schema(description = "The role on accepting: member writes, "
                                               + "reader only reads.", requiredMode = Schema.RequiredMode.REQUIRED)
                                       MemberRole role) {
    }
}
