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

package de.splatgames.aether.proposals.server.identity.registration;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.MemberRole;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.settings.ProjectSettingsService;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Invitations into a project: the link creates the account and makes it a member of the project with the role
 * chosen on the project's Members page.
 *
 * <p>Who may:
 * <ul>
 *   <li>Sending needs both the owner's right over the project and an instance administrator, since the link
 *       creates an account on the instance. An agent may send one for its person when that person may.</li>
 *   <li>Listing and withdrawing the open invitations into the project need only the owner's right.</li>
 * </ul>
 *
 * <p>Sending again for the same address and project withdraws the older invitation, so a resend replaces the link.
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProjectInvitations {

    /**
     * Stores, mails and withdraws the invitations.
     */
    @NotNull
    private final Invitations invitations;

    /**
     * Finds the project and checks the owner's right.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Creates the service.
     *
     * @param invitations stores, mails and withdraws the invitations
     * @param projects    finds the project and checks the owner's right
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectInvitations(@NotNull final Invitations invitations, @NotNull final ProjectService projects) {
        this.invitations = Objects.requireNonNull(invitations, "invitations");
        this.projects = Objects.requireNonNull(projects, "projects");
    }

    /**
     * Invites an address into a project with a role.
     *
     * @param actor    who asks: the person, or an agent for them
     * @param account  the account of the person who asks
     * @param key      the project key
     * @param email    the address
     * @param role     the role the person gets on accepting
     * @param language the language of the mail
     * @return the invitation and its link
     * @throws NullPointerException if {@code account}, {@code key}, {@code role} or {@code language} is {@code null}
     * @throws ApiException         {@code 404} if there is no such project or the asker may not read it, {@code 403}
     *                              for anyone but the owner, for an owner who is no administrator and for an agent,
     *                              which never uses an administrator right, {@code 422}
     *                              if the project has the most members or the address is not valid, {@code 409} if
     *                              an account has the address or the instance has no public address
     */
    @NotNull
    public Invitations.Sent invite(@Nullable final Actor actor,
                                   @NotNull final Account account,
                                   @NotNull final String key,
                                   @Nullable final String email,
                                   @NotNull final MemberRole role,
                                   @NotNull final Locale language) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(language, "language");
        if (actor != null && actor.kind() == ActorKind.AGENT) {
            throw ApiException.forbidden(CurrentAccount.AGENT_NO_ADMINISTRATION + "; an agent adds people who have "
                    + "an account as members");
        }
        final Project project = this.projects.require(actor, key, ProposalAction.CONFIGURE);
        if (!account.administrator()) {
            throw ApiException.forbidden("Only administrators of the instance may invite new people; ask one to "
                    + "invite the address, then add the person");
        }
        if (project.members().size() >= ProjectSettingsService.MEMBERS) {
            throw ApiException.invalid("A project has at most " + ProjectSettingsService.MEMBERS + " members");
        }
        return this.invitations.invite(account, email, language, new Invitations.Target(project, role));
    }

    /**
     * Lists the open invitations into a project.
     *
     * @param actor who asks
     * @param key   the project key
     * @return the invitations, newest first
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if there is no such project or the asker may not read it, {@code 403}
     *                              for anyone but the owner
     */
    @NotNull
    public List<Invitation> open(@Nullable final Actor actor, @NotNull final String key) {
        return this.invitations.open(this.projects.require(actor, key, ProposalAction.CONFIGURE).id());
    }

    /**
     * Withdraws an open invitation into a project.
     *
     * @param actor   who asks
     * @param account the account of the person who asks
     * @param key     the project key
     * @param id      the invitation
     * @throws NullPointerException if an argument other than {@code actor} is {@code null}
     * @throws ApiException         {@code 404} if there is no such project, the asker may not read it or no open
     *                              invitation into it has the id, {@code 403} for anyone but the owner
     */
    public void withdraw(@Nullable final Actor actor,
                         @NotNull final Account account,
                         @NotNull final String key,
                         @NotNull final UUID id) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(id, "id");
        this.invitations.withdraw(account, id, this.projects.require(actor, key, ProposalAction.CONFIGURE).id());
    }
}
