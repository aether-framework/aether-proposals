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

package de.splatgames.aether.proposals.server.identity.passwordlink.web.v1;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountView;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.passwordlink.SetUpLinks;
import de.splatgames.aether.proposals.server.identity.session.SignIn;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The sign-in with the one-time link an account an administrator created gets, at
 * {@code /api/v1/sign-in/set-up-link}, open to everybody.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Session", description = "Signing a browser in and out.")
@RestController
public class SetUpLinkController {

    /**
     * Redeems the links.
     */
    @NotNull
    private final SetUpLinks links;

    /**
     * Signs the browser in.
     */
    @NotNull
    private final SignIn signIn;

    /**
     * Shows the account with what it still has to set up.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Creates the controller.
     *
     * @param links   redeems the links
     * @param signIn  signs the browser in
     * @param current shows the account with what it still has to set up
     * @throws NullPointerException if an argument is {@code null}
     */
    public SetUpLinkController(@NotNull final SetUpLinks links,
                               @NotNull final SignIn signIn,
                               @NotNull final CurrentAccount current) {
        this.links = Objects.requireNonNull(links, "links");
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.current = Objects.requireNonNull(current, "current");
    }

    /**
     * Signs in with a set-up link.
     *
     * @param body     the token
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so its new cookie is set
     * @return the account, with {@code sign-in-method} among what it still has to set up
     */
    @NotNull
    @Operation(summary = "Signs in with a set-up link", description = "Uses the link up and starts a session with a "
            + "new id. Until the account sets a password (PUT /api/v1/account/password), adds a passkey or connects a "
            + "provider, every other request answers 403 sign-in-method-required. The link works only while the "
            + "account has no way to sign in yet.")
    @ApiResponse(responseCode = "200", description = "The signed-in account; required lists sign-in-method.")
    @ApiResponse(responseCode = "404", description = "The link is not known (link-unknown).")
    @ApiResponse(responseCode = "410", description = "The link was used or has expired, the account is disabled, or "
            + "it is set up already (link-used, link-expired).")
    @PostMapping(path = "/api/v1/sign-in/set-up-link", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @Transactional
    public AccountView signIn(@NotNull @RequestBody final PasswordLinkBodies.SetUpToken body,
                              @NotNull final HttpServletRequest request,
                              @NotNull final HttpServletResponse response,
                              @NotNull final CsrfToken csrf) {
        final Account account = this.links.redeem(body.token());
        this.signIn.newAccount(account, "set-up-link", request, response);
        csrf.getToken();
        return this.current.view(account);
    }
}
