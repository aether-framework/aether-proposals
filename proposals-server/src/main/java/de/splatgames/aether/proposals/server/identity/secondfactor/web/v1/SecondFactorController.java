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

package de.splatgames.aether.proposals.server.identity.secondfactor.web.v1;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.secondfactor.Passkey;
import de.splatgames.aether.proposals.server.identity.secondfactor.Passkeys;
import de.splatgames.aether.proposals.server.identity.secondfactor.SecondFactors;
import de.splatgames.aether.proposals.server.identity.secondfactor.TotpFactor;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * The signed-in person's second factors at {@code /api/v1/account/second-factors}.
 *
 * <p>Every change needs a sign-in or confirmation from the last 15 minutes ({@code POST
 * /api/v1/session/confirmation}); without it the answer is {@code 403} with the type {@code confirmation-required}.
 * Setting up an authenticator app and adding a passkey are two calls each; the state between them is kept in the
 * browser's session.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Second factors", description = "The own authenticator app, recovery codes and passkeys.")
@RestController
@RequestMapping(path = "/api/v1/account/second-factors", produces = MediaType.APPLICATION_JSON_VALUE)
public class SecondFactorController {

    /**
     * The session attribute of a started authenticator setup.
     */
    @NotNull
    private static final String TOTP_SETUP = "proposals.secondFactor.totpSetup";

    /**
     * The session attribute of a started passkey registration.
     */
    @NotNull
    private static final String PASSKEY_OPTIONS = "proposals.secondFactor.passkeyOptions";

    /**
     * Changes second factors.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Reads passkey answers.
     */
    @NotNull
    private final Passkeys passkeys;

    /**
     * Names the signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Keeps ceremony state and checks the recent confirmation.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Creates the controller.
     *
     * @param factors  changes second factors
     * @param passkeys reads passkey answers
     * @param current  names the signed-in account
     * @param browser  keeps ceremony state and checks the recent confirmation
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecondFactorController(@NotNull final SecondFactors factors,
                                  @NotNull final Passkeys passkeys,
                                  @NotNull final CurrentAccount current,
                                  @NotNull final BrowserSession browser) {
        this.factors = Objects.requireNonNull(factors, "factors");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        this.current = Objects.requireNonNull(current, "current");
        this.browser = Objects.requireNonNull(browser, "browser");
    }

    /**
     * Describes the second factors.
     *
     * @return the overview
     */
    @NotNull
    @Operation(summary = "Describes the own second factors")
    @ApiResponse(responseCode = "200", description = "The overview.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping
    public SecondFactors.Overview overview() {
        return this.factors.overview(this.current.requireAllowingSetup());
    }

    /**
     * Starts setting up an authenticator app.
     *
     * @param request the request
     * @return the secret and the {@code otpauth:} address
     */
    @NotNull
    @Operation(summary = "Starts setting up an authenticator app", description = "Answers the secret and the "
            + "otpauth: address for a QR code. Nothing is stored until a code confirms it at PUT .../totp.")
    @ApiResponse(responseCode = "200", description = "The secret to show.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required).")
    @ApiResponse(responseCode = "409", description = "The account has an authenticator app already.")
    @PostMapping(path = "/totp")
    public TotpSetup startTotp(@NotNull final HttpServletRequest request) {
        final Account account = this.current.requireAllowingSetup();
        this.browser.requireRecent(request);
        final TotpFactor.Setup setup = this.factors.startTotp(account);
        this.browser.keep(request, TOTP_SETUP, setup.sealed());
        return new TotpSetup(setup.secret(), setup.uri());
    }

    /**
     * Confirms the authenticator app with a code and makes recovery codes.
     *
     * @param body    the code
     * @param request the request
     * @return the recovery codes, shown once
     */
    @NotNull
    @Operation(summary = "Confirms the authenticator app", description = "Stores the app once a code from it is "
            + "right, and answers ten recovery codes, which are shown only now. A wrong code keeps the setup, so the "
            + "person can try again.")
    @ApiResponse(responseCode = "200", description = "The recovery codes.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required).")
    @ApiResponse(responseCode = "409", description = "No setup was started, or the account has an app already.")
    @ApiResponse(responseCode = "422", description = "The code is not right.")
    @PutMapping(path = "/totp", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RecoveryCodeList enableTotp(@NotNull @RequestBody final CodeBody body,
                                       @NotNull final HttpServletRequest request) {
        final Account account = this.current.requireAllowingSetup();
        this.browser.requireRecent(request);
        final String sealed = this.browser.take(request, TOTP_SETUP, String.class)
                .orElseThrow(() -> ApiException.conflict("Start setting up the authenticator app again"));
        try {
            return new RecoveryCodeList(this.factors.enableTotp(account, sealed, Objects.requireNonNullElse(
                    body.code(), "")));
        } catch (final ApiException refused) {
            this.browser.keep(request, TOTP_SETUP, sealed);
            throw refused;
        }
    }

    /**
     * Removes the authenticator app and the recovery codes.
     *
     * @param request the request
     * @return 204
     */
    @NotNull
    @Operation(summary = "Removes the authenticator app", description = "Removes the recovery codes too.")
    @ApiResponse(responseCode = "204", description = "Removed.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required). The account must first "
            + "set a sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it "
            + "has none.")
    @ApiResponse(responseCode = "404", description = "The account has no authenticator app.")
    @ApiResponse(responseCode = "409", description = "The instance requires a second factor and this is the last one "
            + "(second-factor-required).")
    @DeleteMapping(path = "/totp")
    public ResponseEntity<Void> removeTotp(@NotNull final HttpServletRequest request) {
        final Account account = this.current.require();
        this.browser.requireRecent(request);
        this.factors.removeTotp(account);
        return ResponseEntity.noContent().build();
    }

    /**
     * Replaces the recovery codes.
     *
     * @param request the request
     * @return the new codes, shown once
     */
    @NotNull
    @Operation(summary = "Makes new recovery codes", description = "The old codes stop working.")
    @ApiResponse(responseCode = "200", description = "The new codes.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required). The account must first "
            + "set a sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it "
            + "has none.")
    @ApiResponse(responseCode = "409", description = "The account has no authenticator app.")
    @PostMapping(path = "/recovery-codes")
    public RecoveryCodeList renewRecoveryCodes(@NotNull final HttpServletRequest request) {
        final Account account = this.current.require();
        this.browser.requireRecent(request);
        return new RecoveryCodeList(this.factors.renewRecoveryCodes(account));
    }

    /**
     * Starts adding a passkey.
     *
     * @param request the request
     * @return the options for {@code navigator.credentials.create}
     */
    @NotNull
    @Operation(summary = "Starts adding a passkey", description = "Answers the W3C "
            + "PublicKeyCredentialCreationOptions JSON.")
    @ApiResponse(responseCode = "200", description = "The options for navigator.credentials.create.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required).")
    @ApiResponse(responseCode = "409", description = "The instance has no public address, which passkeys need.")
    @PostMapping(path = "/passkeys/options")
    public JsonNode passkeyOptions(@NotNull final HttpServletRequest request) {
        final Account account = this.current.requireAllowingSetup();
        this.browser.requireRecent(request);
        final PublicKeyCredentialCreationOptions options = this.factors.startPasskey(account);
        this.browser.keep(request, PASSKEY_OPTIONS, options);
        return this.passkeys.toJson(options);
    }

    /**
     * Adds a passkey.
     *
     * @param body    {@code {"credential": <PublicKeyCredential JSON>, "label": "..."}}
     * @param request the request
     * @return the stored passkey
     */
    @NotNull
    @Operation(summary = "Adds a passkey", description = "The body is {\"credential\": <the W3C "
            + "PublicKeyCredential JSON of navigator.credentials.create>, \"label\": \"a name\"}.")
    @ApiResponse(responseCode = "201", description = "The stored passkey.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required).")
    @ApiResponse(responseCode = "409", description = "No passkey was started.")
    @ApiResponse(responseCode = "422", description = "The answer is no passkey or does not check out.")
    @PostMapping(path = "/passkeys", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Passkey addPasskey(@NotNull @RequestBody final String body, @NotNull final HttpServletRequest request) {
        final Account account = this.current.requireAllowingSetup();
        this.browser.requireRecent(request);
        final PublicKeyCredentialCreationOptions options = this.browser.take(request, PASSKEY_OPTIONS,
                PublicKeyCredentialCreationOptions.class)
                .orElseThrow(() -> ApiException.conflict("Start adding the passkey again"));
        return this.factors.addPasskey(account, options, this.passkeys.read(body));
    }

    /**
     * Renames a passkey.
     *
     * @param id   the passkey's id
     * @param body the new name
     * @return the renamed passkey
     */
    @NotNull
    @Operation(summary = "Renames a passkey")
    @ApiResponse(responseCode = "200", description = "The renamed passkey.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The account has no such passkey.")
    @ApiResponse(responseCode = "422", description = "The name is too long.")
    @ApiResponse(responseCode = "403", description = "The account must first set a sign-in method "
            + "(sign-in-method-required) or a second factor (second-factor-required).")
    @PatchMapping(path = "/passkeys/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Passkey renamePasskey(@NotNull @Parameter(description = "The passkey's id.") @PathVariable final String id,
                                 @NotNull @RequestBody final LabelBody body) {
        return this.factors.renamePasskey(this.current.require(), id, body.label());
    }

    /**
     * Removes a passkey.
     *
     * @param id      the passkey's id
     * @param request the request
     * @return 204
     */
    @NotNull
    @Operation(summary = "Removes a passkey", description = "Refused when it is the account's last way to sign in.")
    @ApiResponse(responseCode = "204", description = "Removed.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required). The account must first "
            + "set a sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it "
            + "has none.")
    @ApiResponse(responseCode = "404", description = "The account has no such passkey.")
    @ApiResponse(responseCode = "409", description = "It is the last way to sign in (last-sign-in-method), or the "
            + "instance requires a second factor and it is the last one (second-factor-required).")
    @DeleteMapping(path = "/passkeys/{id}")
    public ResponseEntity<Void> removePasskey(@NotNull @Parameter(description = "The passkey's id.") @PathVariable
                                              final String id,
                                              @NotNull final HttpServletRequest request) {
        final Account account = this.current.require();
        this.browser.requireRecent(request);
        this.factors.removePasskey(account, id);
        return ResponseEntity.noContent().build();
    }

    /**
     * A new authenticator secret.
     *
     * @param secret the secret in Base32, for typing it in
     * @param uri    the {@code otpauth:} address, for a QR code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A new authenticator secret.")
    public record TotpSetup(@NotNull @Schema(description = "The secret in Base32, for typing it in.") String secret,
                            @NotNull @Schema(description = "The otpauth: address, for a QR code.") String uri) {

        /**
         * Returns the setup without its secret.
         *
         * @return a text that hides the secret
         */
        @NotNull
        @Override
        public String toString() {
            return "TotpSetup[hidden]";
        }
    }

    /**
     * A code of the authenticator app.
     *
     * @param code the code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A code of the authenticator app.")
    public record CodeBody(@Nullable @Schema(description = "The code.", example = "123456") String code) {
    }

    /**
     * A passkey's new name.
     *
     * @param label the name; blank for the default
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A passkey's new name.")
    public record LabelBody(@Nullable @Schema(description = "The name, at most 64 characters.") String label) {
    }

    /**
     * Recovery codes, shown once.
     *
     * @param codes the codes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "Recovery codes, shown once.")
    public record RecoveryCodeList(@NotNull @Unmodifiable @Schema(description = "The codes.") List<String> codes) {

        /**
         * Copies the codes.
         *
         * @throws NullPointerException if {@code codes} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RecoveryCodeList {
            codes = List.copyOf(codes);
        }

        /**
         * Returns the list without the codes.
         *
         * @return the number of codes
         */
        @NotNull
        @Override
        public String toString() {
            return "RecoveryCodeList[" + this.codes.size() + " hidden]";
        }
    }
}
