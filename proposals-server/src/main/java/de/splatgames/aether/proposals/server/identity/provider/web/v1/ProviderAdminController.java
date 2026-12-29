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
import de.splatgames.aether.proposals.server.identity.provider.ProviderPreset;
import de.splatgames.aether.proposals.server.identity.provider.ProviderView;
import de.splatgames.aether.proposals.server.identity.provider.Providers;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The administration of the sign-in providers. Every request needs an administrator; changes also need a sign-in
 * or confirmation within the last minutes.
 *
 * <h2>Thread safety</h2>
 * Stateless and safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@RestController
@RequestMapping(path = "/api/v1/providers", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Sign-in providers", description = "OpenID Connect providers and GitHub that people sign in with.")
public class ProviderAdminController {

    /**
     * Administers the providers.
     */
    @NotNull
    private final Providers providers;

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
     * @param providers administers the providers
     * @param current   names the signed-in account
     * @param browser   checks the recent confirmation
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderAdminController(@NotNull final Providers providers,
                                   @NotNull final CurrentAccount current,
                                   @NotNull final BrowserSession browser) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.current = Objects.requireNonNull(current, "current");
        this.browser = Objects.requireNonNull(browser, "browser");
    }

    /**
     * Lists the providers.
     *
     * @return the providers
     */
    @NotNull
    @Operation(summary = "Lists the sign-in providers")
    @ApiResponse(responseCode = "200", description = "The providers in label order.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator. The account must first set a "
            + "sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it has "
            + "none.")
    @GetMapping
    public List<ProviderView> list() {
        this.current.requireAdministrator();
        return this.providers.list();
    }

    /**
     * Lists the presets.
     *
     * @return the presets
     */
    @NotNull
    @Operation(summary = "Lists the provider presets", description = "Starting points for the form: generic OpenID "
            + "Connect, GitLab, Gitea, Forgejo, Codeberg and GitHub.")
    @ApiResponse(responseCode = "200", description = "The presets.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator. The account must first set a "
            + "sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it has "
            + "none.")
    @GetMapping(path = "/presets")
    public List<ProviderBodies.Preset> presets() {
        this.current.requireAdministrator();
        return Arrays.stream(ProviderPreset.values()).map(preset -> new ProviderBodies.Preset(preset, preset.type(),
                preset.label(), preset.issuer(), preset.hint())).toList();
    }

    /**
     * Returns one provider.
     *
     * @param key the provider's key
     * @return the provider
     */
    @NotNull
    @Operation(summary = "Returns a sign-in provider")
    @ApiResponse(responseCode = "200", description = "The provider.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator. The account must first set a "
            + "sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it has "
            + "none.")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @GetMapping(path = "/{key}")
    public ProviderView get(@NotNull @Parameter(description = "The provider's key.") @PathVariable final String key) {
        this.current.requireAdministrator();
        return this.providers.get(key);
    }

    /**
     * Sets up a provider.
     *
     * @param input   the provider
     * @param request the request
     * @return the provider
     */
    @NotNull
    @Operation(summary = "Sets up a sign-in provider", description = "Reads an OpenID Connect provider's discovery "
            + "document at once, so a wrong issuer fails here. The client secret is sealed and never answered.")
    @ApiResponse(responseCode = "201", description = "The provider.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator, or confirm first "
            + "(confirmation-required). The account must first set a sign-in method (sign-in-method-required) or a "
            + "second factor (second-factor-required) while it has none.")
    @ApiResponse(responseCode = "409", description = "The key is taken.")
    @ApiResponse(responseCode = "422", description = "A value is missing or wrong, or no discovery document could "
            + "be read.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ProviderView create(@NotNull @RequestBody final Providers.Input input,
                               @NotNull final HttpServletRequest request) {
        final Account actor = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        return this.providers.create(actor, input);
    }

    /**
     * Changes a provider.
     *
     * @param key     the provider's key
     * @param change  the values to change
     * @param request the request
     * @return the provider after the change
     */
    @NotNull
    @Operation(summary = "Changes a sign-in provider", description = "Absent values stay; a blank client secret "
            + "removes it. The issuer cannot change while accounts have connected identities.")
    @ApiResponse(responseCode = "200", description = "The provider after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator, or confirm first "
            + "(confirmation-required). The account must first set a sign-in method (sign-in-method-required) or a "
            + "second factor (second-factor-required) while it has none.")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @ApiResponse(responseCode = "409", description = "It changed in the meantime (version-conflict), or the issuer "
            + "would change under connected identities.")
    @ApiResponse(responseCode = "422", description = "A value is wrong.")
    @PatchMapping(path = "/{key}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProviderView change(@NotNull @Parameter(description = "The provider's key.") @PathVariable
                               final String key,
                               @NotNull @RequestBody final Providers.Change change,
                               @NotNull final HttpServletRequest request) {
        final Account actor = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        return this.providers.change(actor, key, change);
    }

    /**
     * Deletes a provider.
     *
     * @param key     the provider's key
     * @param request the request
     * @return no content
     */
    @NotNull
    @Operation(summary = "Deletes a sign-in provider", description = "Disconnects every identity of it. Refused "
            + "while an account signs in only through it.")
    @ApiResponse(responseCode = "204", description = "Deleted.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator, or confirm first "
            + "(confirmation-required). The account must first set a sign-in method (sign-in-method-required) or a "
            + "second factor (second-factor-required) while it has none.")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @ApiResponse(responseCode = "409", description = "An account would lose its last way to sign in "
            + "(last-sign-in-method).")
    @DeleteMapping(path = "/{key}")
    public ResponseEntity<Void> delete(@NotNull @Parameter(description = "The provider's key.") @PathVariable
                                       final String key,
                                       @NotNull final HttpServletRequest request) {
        final Account actor = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        this.providers.delete(actor, key);
        return ResponseEntity.noContent().build();
    }
}
