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
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.account.emailchange.EmailChanges;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Changes the e-mail address of the signed-in account, after the new address confirmed it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Own account", description = "The signed-in person's own account.")
@RestController
@RequestMapping(path = "/api/v1/account/email", produces = MediaType.APPLICATION_JSON_VALUE)
public class EmailChangeController {

    /**
     * The signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * The pending changes.
     */
    @NotNull
    private final EmailChanges changes;

    /**
     * Tells whether the sign-in is recent.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Creates the controller.
     *
     * @param current the signed-in account
     * @param changes the pending changes
     * @param browser tells whether the sign-in is recent
     */
    public EmailChangeController(@NotNull final CurrentAccount current, @NotNull final EmailChanges changes,
                                 @NotNull final BrowserSession browser) {
        this.current = Objects.requireNonNull(current, "current");
        this.changes = Objects.requireNonNull(changes, "changes");
        this.browser = Objects.requireNonNull(browser, "browser");
    }

    /**
     * Shows the change the account waits for.
     *
     * @return the pending change, or one with {@code null} values when there is none
     */
    @NotNull
    @Operation(summary = "Shows the pending address change", description = "The new address the account waits to "
            + "have confirmed, and until when its link works; both null when there is none.")
    @ApiResponse(responseCode = "200", description = "The pending change.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping
    public PendingView pending() {
        return this.changes.pending(this.current.require())
                .map(found -> new PendingView(found.email(), found.expiresAt()))
                .orElse(new PendingView(null, null));
    }

    /**
     * Asks to change the address; the new one receives a link.
     *
     * @param body    the new address
     * @param request the request, for the recent sign-in and the mail's language
     * @return the pending change
     */
    @NotNull
    @Operation(summary = "Asks to change the own address", description = "Sends a link to the new address, valid for "
            + "24 hours; the account keeps its old address until the link is opened while signed in. Asking again "
            + "replaces the earlier link. Needs a sign-in or a confirmation within the last 15 minutes.")
    @ApiResponse(responseCode = "202", description = "The link is on its way.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The sign-in is not recent (confirmation-required).")
    @ApiResponse(responseCode = "409", description = "Another account has the address (email-taken), the instance "
            + "cannot send mail (mail-unavailable) or has no public address for the link (public-address-missing).")
    @ApiResponse(responseCode = "422", description = "The address is missing, malformed or the account's already.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public PendingView request(@NotNull @RequestBody final NewAddress body,
                               @NotNull final HttpServletRequest request) {
        final Account account = this.current.require();
        this.browser.requireRecent(request);
        final EmailChanges.Pending pending = this.changes.request(account, body.email(), request.getLocale());
        return new PendingView(pending.email(), pending.expiresAt());
    }

    /**
     * Drops the pending change; its link stops working.
     *
     * @return 204
     */
    @NotNull
    @Operation(summary = "Drops the pending address change", description = "The link sent to the new address stops "
            + "working. Answers 204 also when there was none.")
    @ApiResponse(responseCode = "204", description = "There is no pending change now.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @DeleteMapping
    public ResponseEntity<Void> cancel() {
        this.changes.cancel(this.current.require());
        return ResponseEntity.noContent().build();
    }

    /**
     * Confirms the change from the link sent to the new address.
     *
     * @param body the token from the link
     * @return the new address
     */
    @NotNull
    @Operation(summary = "Confirms the address change", description = "Takes the token from the link sent to the "
            + "new address (the part after #). Works only while signed in to the account that asked.")
    @ApiResponse(responseCode = "200", description = "The account has the new address.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The link is unknown, replaced, or meant for another account "
            + "(link-unknown).")
    @ApiResponse(responseCode = "409", description = "Another account took the address meanwhile (email-taken).")
    @ApiResponse(responseCode = "410", description = "The link has expired (link-expired).")
    @PostMapping(path = "/confirmation", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Confirmed confirm(@NotNull @RequestBody final Token body) {
        return new Confirmed(this.changes.confirm(this.current.require(), body.token()));
    }

    /**
     * A new address.
     *
     * @param email the address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The new address.")
    public record NewAddress(@Nullable @Schema(description = "The new e-mail address.", example = "ada@example.org",
            requiredMode = Schema.RequiredMode.REQUIRED) String email) {
    }

    /**
     * The token of a confirmation link.
     *
     * @param token the part of the link after {@code #}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The token from the link.")
    public record Token(@Nullable @Schema(description = "The part of the link after #.",
            requiredMode = Schema.RequiredMode.REQUIRED) String token) {
    }

    /**
     * A pending change.
     *
     * @param email     the new address, or {@code null} when there is none
     * @param expiresAt when its link stops working, or {@code null} when there is none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The address change the account waits for.")
    public record PendingView(@Nullable @Schema(description = "The new address, or null when there is none.")
                              String email,
                              @Nullable @Schema(description = "When its link stops working, or null.")
                              Instant expiresAt) {
    }

    /**
     * A confirmed change.
     *
     * @param email the account's address now
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The confirmed change.")
    public record Confirmed(@NotNull @Schema(description = "The account's address now.") String email) {

        /**
         * Checks the address.
         *
         * @param email the address
         */
        public Confirmed {
            Objects.requireNonNull(email, "email");
        }
    }
}
