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

import de.splatgames.aether.proposals.server.identity.passwordlink.PasswordResets;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Password resets by mail, at {@code /api/v1/password-reset}, open to everybody.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Password reset", description = "A forgotten password, reset through a link sent by mail.")
@RestController
@RequestMapping(path = "/api/v1/password-reset", produces = MediaType.APPLICATION_JSON_VALUE)
public class PasswordResetController {

    /**
     * Resets passwords.
     */
    @NotNull
    private final PasswordResets resets;

    /**
     * Creates the controller.
     *
     * @param resets resets passwords
     * @throws NullPointerException if {@code resets} is {@code null}
     */
    public PasswordResetController(@NotNull final PasswordResets resets) {
        this.resets = Objects.requireNonNull(resets, "resets");
    }

    /**
     * Asks for a reset link.
     *
     * @param body    the address
     * @param request the request, for the language and the client's address
     * @return 202
     */
    @NotNull
    @Operation(summary = "Asks for a password reset link", description = "Mails a link to the address if it has an "
            + "active account; the link works once, for one hour. The answer is the same, and comes as fast, whether "
            + "or not the address has an account. An account gets at most one such mail every two minutes.")
    @ApiResponse(responseCode = "202", description = "If the address has an account, the mail is on its way.")
    @ApiResponse(responseCode = "409", description = "The instance cannot send e-mail (mail-unavailable) or has no "
            + "public address (public-address-missing).")
    @ApiResponse(responseCode = "422", description = "The address is not an e-mail address.")
    @ApiResponse(responseCode = "429", description = "Too many requests from here; Retry-After says how many seconds "
            + "to wait.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> request(@NotNull @RequestBody final PasswordLinkBodies.ResetRequest body,
                                        @NotNull final HttpServletRequest request) {
        this.resets.request(body.email(), request.getLocale(), request.getRemoteAddr());
        return ResponseEntity.accepted().build();
    }

    /**
     * Sets a new password with a reset link.
     *
     * @param body the token and the new password
     * @return 204
     */
    @NotNull
    @Operation(summary = "Sets a new password with a reset link", description = "Uses the link up and ends every "
            + "session of the account. Does not sign in; the next sign-in still asks for the second factor. A "
            + "password that breaks a rule leaves the link usable.")
    @ApiResponse(responseCode = "204", description = "The password is set.")
    @ApiResponse(responseCode = "404", description = "The link is not known (link-unknown).")
    @ApiResponse(responseCode = "410", description = "The link was used or has expired, or the account is disabled "
            + "(link-used, link-expired).")
    @ApiResponse(responseCode = "422", description = "The password breaks a rule.")
    @PostMapping(path = "/confirmation", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> confirm(@NotNull @RequestBody final PasswordLinkBodies.Reset body) {
        this.resets.confirm(body.token(), body.password());
        return ResponseEntity.noContent().build();
    }
}
