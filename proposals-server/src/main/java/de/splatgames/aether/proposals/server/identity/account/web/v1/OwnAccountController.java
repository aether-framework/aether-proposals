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

package de.splatgames.aether.proposals.server.identity.account.web.v1;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountView;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in person's own account at {@code /api/v1/account}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Own account", description = "The signed-in person's own account.")
@RestController
@RequestMapping(path = "/api/v1/account", produces = MediaType.APPLICATION_JSON_VALUE)
public class OwnAccountController {

    /**
     * Changes accounts.
     */
    @NotNull
    private final Accounts accounts;

    /**
     * Names the signed-in account.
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
     * @param accounts changes accounts
     * @param current  names the signed-in account
     * @param browser  asks for a recent sign-in
     * @throws NullPointerException if an argument is {@code null}
     */
    public OwnAccountController(@NotNull final Accounts accounts,
                                @NotNull final CurrentAccount current,
                                @NotNull final BrowserSession browser) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.current = Objects.requireNonNull(current, "current");
        this.browser = Objects.requireNonNull(browser, "browser");
    }

    /**
     * Returns the signed-in account.
     *
     * @return the account
     */
    @NotNull
    @Operation(summary = "Returns the own account")
    @ApiResponse(responseCode = "200", description = "The account.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping
    public AccountView get() {
        return this.current.view(this.current.requireAllowingSetup());
    }

    /**
     * Changes the signed-in person's profile.
     *
     * @param body the change
     * @return the changed account
     */
    @NotNull
    @Operation(summary = "Changes the own profile", description = "Changes the display name; the username never "
            + "changes.")
    @ApiResponse(responseCode = "200", description = "The changed account.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "422", description = "The display name is missing or too long.")
    @ApiResponse(responseCode = "403", description = "The account must first set a sign-in method "
            + "(sign-in-method-required) or a second factor (second-factor-required).")
    @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountView change(@NotNull @RequestBody final AccountBodies.ProfileChange body) {
        return this.current.view(this.accounts.changeDisplayName(this.current.require(), body.displayName()));
    }

    /**
     * Changes the signed-in person's password and ends the account's other sessions.
     *
     * @param body    the current and the new password
     * @param request the request
     * @return 204
     */
    @NotNull
    @Operation(summary = "Changes the own password", description = "Needs the current password, unless the account "
            + "has none yet; then it needs a sign-in or a confirmation within the last 15 minutes. Ends every other "
            + "session of the account; this one stays signed in.")
    @ApiResponse(responseCode = "204", description = "The password is changed.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The current password is wrong (wrong-password), or the account "
            + "has none and the sign-in is not recent (confirmation-required).")
    @ApiResponse(responseCode = "422", description = "The new password breaks a rule.")
    @ApiResponse(responseCode = "429", description = "Too many wrong passwords recently.")
    @PutMapping(path = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> changePassword(@NotNull @RequestBody final AccountBodies.PasswordChange body,
                                               @NotNull final HttpServletRequest request) {
        final Account account = this.current.requireAllowingSetup();
        if (account.passwordHash() == null) {
            // Without a current password to ask for, only a fresh sign-in shows that the person is still at the
            // keyboard.
            this.browser.requireRecent(request);
        }
        final HttpSession session = request.getSession(false);
        this.accounts.changePassword(account, body.currentPassword(), body.newPassword(), request.getRemoteAddr(),
                session == null ? null : session.getId());
        return ResponseEntity.noContent().build();
    }
}
