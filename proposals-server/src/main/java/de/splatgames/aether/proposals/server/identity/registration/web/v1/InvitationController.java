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
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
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

/**
 * Invitations, for the instance's administrators, at {@code /api/v1/invitations}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Invitations", description = "Invitations to create an account, for administrators.")
@RestController
@RequestMapping(path = "/api/v1/invitations", produces = MediaType.APPLICATION_JSON_VALUE)
public class InvitationController {

    /**
     * The invitations.
     */
    @NotNull
    private final Invitations invitations;

    /**
     * The signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Asks for a recent sign-in.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Creates the controller.
     *
     * @param invitations the invitations
     * @param current     the signed-in account
     * @param browser     asks for a recent sign-in
     * @throws NullPointerException if an argument is {@code null}
     */
    public InvitationController(@NotNull final Invitations invitations,
                                @NotNull final CurrentAccount current,
                                @NotNull final BrowserSession browser) {
        this.invitations = Objects.requireNonNull(invitations, "invitations");
        this.current = Objects.requireNonNull(current, "current");
        this.browser = Objects.requireNonNull(browser, "browser");
    }

    /**
     * Lists the open invitations.
     *
     * @return the invitations, newest first
     */
    @NotNull
    @Operation(summary = "Lists the open invitations", description = "Invitations neither used, withdrawn nor "
            + "expired, newest first. The links are not listed: only their hashes are stored.")
    @ApiResponse(responseCode = "200", description = "The open invitations.")
    @ApiResponse(responseCode = "401", description = "Not signed in.")
    @ApiResponse(responseCode = "403", description = "Not an administrator, or it must first set a sign-in method "
            + "(sign-in-method-required) or a second factor (second-factor-required).")
    @GetMapping
    public List<Invitation> list() {
        this.current.requireAdministrator();
        return this.invitations.open();
    }

    /**
     * Invites an address.
     *
     * @param body    the address
     * @param request the request, for the language of the mail and the recent sign-in
     * @return the invitation, and its link if it was not mailed
     */
    @NotNull
    @Operation(summary = "Invites an address", description = "Mails a link to the address if the instance can send "
            + "e-mail; otherwise answers the link, to pass on another way. The link works for 7 days and "
            + "creates one account with the address. A newer invitation for the same address withdraws the older "
            + "one; invitations into a project are sent from the project and kept apart. Works in every "
            + "registration mode, CLOSED included: the mode only governs who may register without an invitation. "
            + "Needs a sign-in or a confirmation within the last 15 minutes.")
    @ApiResponse(responseCode = "201", description = "The invitation, and its link if it was not mailed.")
    @ApiResponse(responseCode = "401", description = "Not signed in.")
    @ApiResponse(responseCode = "403", description = "Not an administrator; the account must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required); or the sign-in is "
            + "not recent (confirmation-required).")
    @ApiResponse(responseCode = "409", description = "An account has the address (email-taken), or the instance has "
            + "no public address for the link (public-address-missing).")
    @ApiResponse(responseCode = "422", description = "The address is not valid.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public RegistrationBodies.SentInvitation invite(@NotNull @RequestBody final RegistrationBodies.NewInvitation body,
                                                    @NotNull final HttpServletRequest request) {
        final Account administrator = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        final Invitations.Sent sent = this.invitations.invite(administrator, body.email(), request.getLocale());
        return new RegistrationBodies.SentInvitation(sent.invitation(), sent.mailed() ? null : sent.link(),
                sent.mailed());
    }

    /**
     * Withdraws an open invitation.
     *
     * @param id the invitation
     */
    @Operation(summary = "Withdraws an invitation", description = "Its link stops working at once.")
    @ApiResponse(responseCode = "204", description = "Withdrawn.")
    @ApiResponse(responseCode = "401", description = "Not signed in.")
    @ApiResponse(responseCode = "403", description = "Not an administrator, or it must first set a sign-in method "
            + "(sign-in-method-required) or a second factor (second-factor-required).")
    @ApiResponse(responseCode = "404", description = "No open invitation has the id.")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@NotNull @Parameter(description = "The invitation's id.") @PathVariable final UUID id) {
        this.invitations.withdraw(this.current.requireAdministrator(), id);
    }
}
