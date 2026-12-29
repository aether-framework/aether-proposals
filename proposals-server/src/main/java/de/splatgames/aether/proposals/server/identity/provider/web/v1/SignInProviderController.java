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

import de.splatgames.aether.proposals.server.identity.provider.ProviderRows;
import de.splatgames.aether.proposals.server.identity.provider.signin.ProviderSignIn;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Signing in through a provider, open to everybody: the providers on the sign-in page, the start, and the callback
 * the provider sends the browser back to.
 *
 * <h2>Thread safety</h2>
 * Stateless and safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@RestController
@RequestMapping(path = ProviderSignIn.BASE)
@Tag(name = "Sign-in", description = "Signing in and out, and the second step.")
public class SignInProviderController {

    /**
     * The providers.
     */
    @NotNull
    private final ProviderRows providers;

    /**
     * Runs the flow.
     */
    @NotNull
    private final ProviderSignIn signIn;

    /**
     * Knows the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Creates the controller.
     *
     * @param providers the providers
     * @param signIn    runs the flow
     * @param settings  knows the public address
     * @throws NullPointerException if an argument is {@code null}
     */
    public SignInProviderController(@NotNull final ProviderRows providers,
                                    @NotNull final ProviderSignIn signIn,
                                    @NotNull final InstanceSettings settings) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Lists the providers people can sign in with.
     *
     * @return the turned-on providers
     */
    @NotNull
    @Operation(summary = "Lists the providers to sign in with")
    @ApiResponse(responseCode = "200", description = "The turned-on providers in label order.")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Transactional(readOnly = true)
    public List<ProviderBodies.SignInOption> list() {
        return this.providers.all().stream().filter(provider -> provider.enabled())
                .map(provider -> new ProviderBodies.SignInOption(provider.key(), provider.label(), provider.type()))
                .toList();
    }

    /**
     * Starts signing in through a provider.
     *
     * @param key     the provider's key
     * @param request the request
     * @return where to send the browser
     */
    @NotNull
    @Operation(summary = "Starts signing in through a provider", description = "Answers the provider's address to "
            + "send the browser to; the provider sends it back to the callback.")
    @ApiResponse(responseCode = "200", description = "Where to send the browser.")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @ApiResponse(responseCode = "409", description = "The provider is turned off, or the instance has no public "
            + "address (public-address-missing).")
    @PostMapping(path = "/{key}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ProviderBodies.Redirect start(@NotNull @Parameter(description = "The provider's key.") @PathVariable
                                         final String key,
                                         @NotNull final HttpServletRequest request) {
        return new ProviderBodies.Redirect(this.signIn.start(key, ProviderSignIn.Intent.SIGN_IN, null, request));
    }

    /**
     * Starts accepting an invitation through a provider.
     *
     * @param key     the provider's key
     * @param body    the invitation's token
     * @param request the request
     * @return where to send the browser
     */
    @NotNull
    @Operation(summary = "Starts accepting an invitation through a provider", description = "Checks the invitation "
            + "and answers the provider's address. Back from the provider, the account is created with the invited "
            + "address and connected to the provider's account, the invitation is used up, and the browser is signed "
            + "in; the provider's setting for new accounts does not apply, the invitation stands for it. A provider "
            + "account that is connected already, or an invitation used meanwhile, comes back with problem=taken or "
            + "problem=invitation.")
    @ApiResponse(responseCode = "200", description = "Where to send the browser.")
    @ApiResponse(responseCode = "404", description = "There is no such provider, or the link is not known "
            + "(link-unknown).")
    @ApiResponse(responseCode = "409", description = "The provider is turned off, or the instance has no public "
            + "address (public-address-missing).")
    @ApiResponse(responseCode = "410", description = "The invitation was used, withdrawn or has expired (link-used, "
            + "link-expired).")
    @PostMapping(path = "/{key}/invitation", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ProviderBodies.Redirect startInvitation(@NotNull @Parameter(description = "The provider's key.")
                                                   @PathVariable final String key,
                                                   @NotNull @RequestBody final ProviderBodies.InvitationToken body,
                                                   @NotNull final HttpServletRequest request) {
        return new ProviderBodies.Redirect(this.signIn.startInvitation(key, body.token(), request));
    }

    /**
     * Takes the browser back from the provider.
     *
     * @param key      the provider's key
     * @param request  the request with the provider's answer
     * @param response the response
     * @return a redirect to the page that goes on
     */
    @NotNull
    @Operation(summary = "Takes the browser back from a provider", description = "The redirect address registered "
            + "at the provider. Always answers a redirect: to the start page after a sign-in, to the sign-in page "
            + "for the second step (step=second-factor), to the account page after a connection (connected=key), or "
            + "back with provider=key and problem=code, the code being one of unknown, link-existing, disabled, "
            + "taken, already, failed, canceled, expired, provider-off, invitation.")
    @ApiResponse(responseCode = "302", description = "The page that goes on.")
    @GetMapping(path = "/{key}/callback")
    public ResponseEntity<Void> callback(@NotNull @Parameter(description = "The provider's key.") @PathVariable
                                         final String key,
                                         @NotNull final HttpServletRequest request,
                                         @NotNull final HttpServletResponse response) {
        final String page = this.signIn.finish(key, request, response);
        final String base = this.settings.publicAddress().map(URI::toString).orElse("");
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, base + page)
                .header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }
}
