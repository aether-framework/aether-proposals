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

package de.splatgames.aether.proposals.server.identity.provider.web.v1;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.provider.signin.OwnIdentities;
import de.splatgames.aether.proposals.server.identity.provider.signin.ProviderSignIn;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The provider identities of the own account. Connecting and disconnecting need a sign-in or confirmation within
 * the last minutes.
 *
 * <h2>Thread safety</h2>
 * Stateless and safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@RestController
@RequestMapping(path = "/api/v1/account/identities", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Own identities", description = "The sign-in providers connected to the own account.")
public class OwnIdentityController {

    /**
     * Lists and disconnects identities.
     */
    @NotNull
    private final OwnIdentities identities;

    /**
     * Starts connections.
     */
    @NotNull
    private final ProviderSignIn signIn;

    /**
     * Names the signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Checks the recent confirmation.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Creates the controller.
     *
     * @param identities lists and disconnects identities
     * @param signIn     starts connections
     * @param current    names the signed-in account
     * @param browser    checks the recent confirmation
     * @throws NullPointerException if an argument is {@code null}
     */
    public OwnIdentityController(@NotNull final OwnIdentities identities,
                                 @NotNull final ProviderSignIn signIn,
                                 @NotNull final CurrentAccount current,
                                 @NotNull final BrowserSession browser) {
        this.identities = Objects.requireNonNull(identities, "identities");
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.current = Objects.requireNonNull(current, "current");
        this.browser = Objects.requireNonNull(browser, "browser");
    }

    /**
     * Lists the own identities.
     *
     * @return the identities
     */
    @NotNull
    @Operation(summary = "Lists the own provider identities")
    @ApiResponse(responseCode = "200", description = "The identities, oldest first.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping
    public List<OwnIdentities.OwnIdentity> list() {
        return this.identities.list(this.current.requireAllowingSetup());
    }

    /**
     * Starts connecting a provider.
     *
     * @param key     the provider's key
     * @param request the request
     * @return where to send the browser
     */
    @NotNull
    @Operation(summary = "Starts connecting a provider", description = "Answers the provider's address to send the "
            + "browser to. The identity is connected when the provider sends the browser back and the browser is "
            + "still signed in to this account.")
    @ApiResponse(responseCode = "200", description = "Where to send the browser.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required).")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @ApiResponse(responseCode = "409", description = "The provider is turned off, or the instance has no public "
            + "address.")
    @PostMapping(path = "/{key}")
    public ProviderBodies.Redirect connect(@NotNull @Parameter(description = "The provider's key.") @PathVariable
                                           final String key,
                                           @NotNull final HttpServletRequest request) {
        final Account account = this.current.requireAllowingSetup();
        this.browser.requireRecent(request);
        return new ProviderBodies.Redirect(this.signIn.start(key, ProviderSignIn.Intent.CONNECT, account, request));
    }

    /**
     * Disconnects a provider.
     *
     * @param key     the provider's key
     * @param request the request
     * @return no content
     */
    @NotNull
    @Operation(summary = "Disconnects a provider", description = "Refused when it is the account's last way to sign "
            + "in.")
    @ApiResponse(responseCode = "204", description = "Disconnected.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required). The account must first "
            + "set a sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it "
            + "has none.")
    @ApiResponse(responseCode = "404", description = "The account has no identity at that provider.")
    @ApiResponse(responseCode = "409", description = "It is the last way to sign in (last-sign-in-method).")
    @DeleteMapping(path = "/{key}")
    public ResponseEntity<Void> disconnect(@NotNull @Parameter(description = "The provider's key.") @PathVariable
                                           final String key,
                                           @NotNull final HttpServletRequest request) {
        final Account account = this.current.require();
        this.browser.requireRecent(request);
        this.identities.disconnect(account, key);
        return ResponseEntity.noContent().build();
    }
}
