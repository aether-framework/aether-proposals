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
import de.splatgames.aether.proposals.server.identity.account.AccountView;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.registration.Invitations;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.registration.Registrations;
import de.splatgames.aether.proposals.server.identity.session.SignIn;
import de.splatgames.aether.proposals.server.identity.setup.InstanceName;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * New accounts by self-registration or invitation, at {@code /api/v1/registration}; open to people who are not signed
 * in.
 *
 * <p>Tokens travel in request bodies, never in addresses, so they reach no access log.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Registration", description = "New accounts by self-registration with e-mail confirmation, or by "
        + "invitation.")
@RestController
@RequestMapping(path = "/api/v1/registration", produces = MediaType.APPLICATION_JSON_VALUE)
public class RegistrationController {

    /**
     * The mode and the mailer.
     */
    @NotNull
    private final RegistrationSettings settings;

    /**
     * Self-registration.
     */
    @NotNull
    private final Registrations registrations;

    /**
     * Invitations.
     */
    @NotNull
    private final Invitations invitations;

    /**
     * Signs the new account in.
     */
    @NotNull
    private final SignIn signIn;

    /**
     * Shows the new account with what it still has to set up.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Names the server on the invitation page.
     */
    @NotNull
    private final InstanceName name;

    /**
     * Creates the controller.
     *
     * @param settings      the mode and the mailer
     * @param registrations self-registration
     * @param invitations   invitations
     * @param signIn        signs the new account in
     * @param current       shows the new account with what it still has to set up
     * @param name          names the server on the invitation page
     * @throws NullPointerException if an argument is {@code null}
     */
    public RegistrationController(@NotNull final RegistrationSettings settings,
                                  @NotNull final Registrations registrations,
                                  @NotNull final Invitations invitations,
                                  @NotNull final SignIn signIn,
                                  @NotNull final CurrentAccount current,
                                  @NotNull final InstanceName name) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.registrations = Objects.requireNonNull(registrations, "registrations");
        this.invitations = Objects.requireNonNull(invitations, "invitations");
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.current = Objects.requireNonNull(current, "current");
        this.name = Objects.requireNonNull(name, "name");
    }

    /**
     * Tells how new accounts come about.
     *
     * @param csrf the CSRF token, loaded so its cookie is set
     * @return the mode, whether mail works, and the rules of usernames and passwords
     */
    @NotNull
    @Operation(summary = "Tells how new accounts come about", description = "The registration mode, whether the "
            + "instance can send e-mail, and the rules of usernames and passwords, so a form shows them before it is "
            + "sent. Readable without signing in. Also sets the XSRF-TOKEN cookie.")
    @ApiResponse(responseCode = "200", description = "The registration status.")
    @GetMapping
    public RegistrationBodies.Status status(@NotNull final CsrfToken csrf) {
        csrf.getToken();
        return new RegistrationBodies.Status(this.settings.mode(), this.settings.mailAvailable(),
                RegistrationBodies.Rules.CURRENT);
    }

    /**
     * Registers: stores the registration and mails its confirmation link.
     *
     * @param body    the registration
     * @param request the request, for the language and the client's address
     */
    @Operation(summary = "Registers with an e-mail address", description = "Mails a confirmation link to the address; "
            + "the account is created when the link is opened, within 24 hours. The answer is the same whether or not "
            + "the address has an account: an address with an account gets a mail saying so. A newer registration "
            + "for the same address replaces the older one.")
    @ApiResponse(responseCode = "202", description = "The confirmation mail is on its way.")
    @ApiResponse(responseCode = "403", description = "Self-registration is off (registration-closed).")
    @ApiResponse(responseCode = "409", description = "The username is taken (username-taken), the instance cannot "
            + "send e-mail (mail-unavailable), or it has no public address for the link (public-address-missing).")
    @ApiResponse(responseCode = "422", description = "A value is missing or breaks a rule.")
    @ApiResponse(responseCode = "429", description = "Too many registrations from this client; Retry-After says "
            + "when to try again.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void register(@NotNull @RequestBody final RegistrationBodies.Registration body,
                         @NotNull final HttpServletRequest request) {
        this.registrations.register(new Registrations.Request(body.email(), body.username(), body.displayName(),
                body.password(), request.getLocale()), request.getRemoteAddr());
    }

    /**
     * Confirms a registration: creates the account and signs the browser in.
     *
     * @param body     the token, the password and maybe another username
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so its new cookie is set
     * @return the new account
     */
    @NotNull
    @Operation(summary = "Confirms a registration", description = "Creates the account with the confirmed address "
            + "and signs the browser in. It needs the password chosen at the registration as well as the link, so the "
            + "link alone signs nobody in. A link works once. If the username was taken meanwhile, the answer is 409 "
            + "and the link keeps working: send it again with another username.")
    @ApiResponse(responseCode = "201", description = "The new account; the browser is signed in.")
    @ApiResponse(responseCode = "403", description = "The password is not the one chosen at the registration "
            + "(wrong-password; the link keeps working), or self-registration was turned off meanwhile "
            + "(registration-closed).")
    @ApiResponse(responseCode = "429", description = "Too many confirmations from this client.")
    @ApiResponse(responseCode = "404", description = "The link is not known (link-unknown).")
    @ApiResponse(responseCode = "409", description = "The username or the address got an account meanwhile "
            + "(username-taken, email-taken).")
    @ApiResponse(responseCode = "410", description = "The link was used or has expired (link-used, link-expired).")
    @PostMapping(path = "/confirmation", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountView confirm(@NotNull @RequestBody final RegistrationBodies.Confirmation body,
                               @NotNull final HttpServletRequest request,
                               @NotNull final HttpServletResponse response,
                               @NotNull final CsrfToken csrf) {
        final Account account = this.registrations.confirm(body.token(), body.username(), body.password(),
                request.getRemoteAddr());
        this.signIn.newAccount(account, "registration", request, response);
        csrf.getToken();
        return this.current.view(account);
    }

    /**
     * Tells what an invitation link invites, without using it.
     *
     * @param body the token
     * @return the invited address, who sent the invitation, the project it brings the person into and the server
     */
    @NotNull
    @Operation(summary = "Looks at an invitation link", description = "Tells which address the link invites, who "
            + "sent it, into which project and with which role, and the server's name, so the page can show them "
            + "before the person chooses a username. Does not use the link.")
    @ApiResponse(responseCode = "200", description = "What the link invites.")
    @ApiResponse(responseCode = "404", description = "The link is not known (link-unknown).")
    @ApiResponse(responseCode = "410", description = "The invitation was used, withdrawn or has expired (link-used, "
            + "link-expired).")
    @PostMapping(path = "/invitation", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RegistrationBodies.Invited invitation(@NotNull @RequestBody final RegistrationBodies.InvitationToken body) {
        final Invitations.Invited invited = this.invitations.look(body.token());
        return new RegistrationBodies.Invited(invited.email(), invited.expiresAt(), invited.invitedBy(),
                invited.project(), this.name.value().orElse(null));
    }

    /**
     * Accepts an invitation: creates the account and signs the browser in.
     *
     * @param body     the token and the new account
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so its new cookie is set
     * @return the new account
     */
    @NotNull
    @Operation(summary = "Accepts an invitation", description = "Creates the account with the invited address and "
            + "signs the browser in. An invitation creates one account. A refused acceptance, such as one with a taken "
            + "username, leaves the invitation open.")
    @ApiResponse(responseCode = "201", description = "The new account; the browser is signed in.")
    @ApiResponse(responseCode = "404", description = "The link is not known (link-unknown).")
    @ApiResponse(responseCode = "409", description = "The username or the address has an account (username-taken, "
            + "email-taken).")
    @ApiResponse(responseCode = "410", description = "The invitation was used, withdrawn or has expired (link-used, "
            + "link-expired).")
    @ApiResponse(responseCode = "422", description = "A value is missing or breaks a rule.")
    @PostMapping(path = "/invitation/acceptance", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountView accept(@NotNull @RequestBody final RegistrationBodies.Acceptance body,
                              @NotNull final HttpServletRequest request,
                              @NotNull final HttpServletResponse response,
                              @NotNull final CsrfToken csrf) {
        final Account account = this.invitations.accept(body.token(), body.username(), body.displayName(),
                body.password());
        this.signIn.newAccount(account, "invitation", request, response);
        csrf.getToken();
        return this.current.view(account);
    }
}
