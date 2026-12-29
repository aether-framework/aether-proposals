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
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountView;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.account.emailchange.EmailChanges;
import de.splatgames.aether.proposals.server.identity.passwordlink.PasswordResets;
import de.splatgames.aether.proposals.server.identity.passwordlink.SetUpLinks;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.PageLinks;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * All accounts of the instance, for its administrators, at {@code /api/v1/accounts}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Accounts", description = "All accounts of the instance, for administrators.")
@RestController
@RequestMapping(path = "/api/v1/accounts", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountAdminController {

    /**
     * The most accounts of one page.
     */
    public static final int MAX_PAGE = 200;

    /**
     * Reads accounts.
     */
    @NotNull
    private final AccountRows rows;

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
     * Creates accounts with a set-up link.
     */
    @NotNull
    private final SetUpLinks setUpLinks;

    /**
     * Makes password reset links for people who forgot their password.
     */
    @NotNull
    private final PasswordResets resets;

    /**
     * Changes addresses on an administrator's word.
     */
    @NotNull
    private final EmailChanges emails;

    /**
     * Asks for a recent sign-in.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Creates the controller.
     *
     * @param rows       reads accounts
     * @param accounts   changes accounts
     * @param current    names the signed-in account
     * @param setUpLinks creates accounts with a set-up link
     * @param resets     makes password reset links
     * @param emails     changes addresses on an administrator's word
     * @param browser    asks for a recent sign-in
     * @throws NullPointerException if an argument is {@code null}
     */
    public AccountAdminController(@NotNull final AccountRows rows,
                                  @NotNull final Accounts accounts,
                                  @NotNull final CurrentAccount current,
                                  @NotNull final SetUpLinks setUpLinks,
                                  @NotNull final PasswordResets resets,
                                  @NotNull final EmailChanges emails,
                                  @NotNull final BrowserSession browser) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.current = Objects.requireNonNull(current, "current");
        this.setUpLinks = Objects.requireNonNull(setUpLinks, "setUpLinks");
        this.resets = Objects.requireNonNull(resets, "resets");
        this.emails = Objects.requireNonNull(emails, "emails");
        this.browser = Objects.requireNonNull(browser, "browser");
    }

    /**
     * Lists the accounts by username.
     *
     * @param cursor where the page starts: the cursor the previous page named
     * @param limit  the most accounts
     * @param q      a text the username, the display name or the address contains, or {@code null} for every account
     * @return the page
     */
    @NotNull
    @Operation(summary = "Lists the accounts", description = "By username, a page at a time; with q only those whose "
            + "username, display name or e-mail address contains it, without regard to case.")
    @ApiResponse(responseCode = "200", description = "A page of accounts.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator. The account must first set a "
            + "sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it has "
            + "none.")
    @ApiResponse(responseCode = "422", description = "The limit is outside 1 to 200.")
    @GetMapping
    public AccountBodies.AccountPage list(
            @Nullable @Parameter(description = "Where the page starts: the cursor the previous page named. Left "
                    + "out, the page starts at the first account.")
            @RequestParam(name = "cursor", required = false) final String cursor,
            @Parameter(description = "The most accounts, 1 to 200.") @RequestParam(name = "limit", defaultValue = "50")
            final int limit,
            @Nullable @Parameter(description = "A text the username, the display name or the address contains.")
            @RequestParam(name = "q", required = false) final String q) {
        this.current.requireAdministrator();
        if (limit < 1 || limit > MAX_PAGE) {
            throw ApiException.invalid("The limit " + limit + " is outside 1 to " + MAX_PAGE);
        }
        final List<Account> page = q == null || q.isBlank() ? this.rows.page(cursor, limit + 1)
                : this.rows.search(q.strip(), cursor, limit + 1);
        final List<AccountView> views = page.stream().limit(limit).map(AccountView::of).toList();
        final String next = page.size() > limit ? views.getLast().username() : null;
        return new AccountBodies.AccountPage(views, next, PageLinks.next(next));
    }

    /**
     * Returns one account.
     *
     * @param username the account's username
     * @return the account
     */
    @NotNull
    @Operation(summary = "Returns one account")
    @ApiResponse(responseCode = "200", description = "The account.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator. The account must first set a "
            + "sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it has "
            + "none.")
    @ApiResponse(responseCode = "404", description = "There is no such account.")
    @GetMapping(path = "/{username}")
    public AccountView get(@NotNull @Parameter(description = "The account's username.") @PathVariable
                           final String username) {
        this.current.requireAdministrator();
        return AccountView.of(this.rows.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no account " + username)));
    }

    /**
     * Changes an account's role or state.
     *
     * @param username the account's username
     * @param body     the change
     * @param request  the request, for the recent sign-in
     * @return the changed account
     */
    @NotNull
    @Operation(summary = "Changes an account's role or state", description = "Disabling an account ends all its "
            + "sessions. The instance always keeps at least one active administrator who can sign in. Needs a "
            + "sign-in or a confirmation within the last 15 minutes.")
    @ApiResponse(responseCode = "200", description = "The changed account.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator; it must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required); or the sign-in is not "
            + "recent (confirmation-required).")
    @ApiResponse(responseCode = "404", description = "There is no such account.")
    @ApiResponse(responseCode = "409", description = "The account changed in the meantime (version-conflict), or "
            + "no active administrator would be left (last-administrator).")
    @PatchMapping(path = "/{username}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountView change(@NotNull @Parameter(description = "The account's username.") @PathVariable
                              final String username,
                              @NotNull @RequestBody final AccountBodies.AccountChange body,
                              @NotNull final HttpServletRequest request) {
        final Account administrator = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        return AccountView.of(this.accounts.change(administrator, username, body.role(), body.state(),
                body.version()));
    }

    /**
     * Changes an account's e-mail address without a confirmation mail.
     *
     * @param username the account's username
     * @param body     the new address and the version it is based on
     * @param request  the request, for the recent sign-in
     * @return the changed account
     */
    @NotNull
    @Operation(summary = "Changes an account's e-mail address", description = "Takes effect at once, without a "
            + "confirmation mail; the way to fix an address on a server that sends no mail. A waiting address change "
            + "and unused set-up and reset links of the account stop working. Needs a sign-in or a confirmation "
            + "within the last 15 minutes.")
    @ApiResponse(responseCode = "200", description = "The changed account.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator, or the sign-in is not "
            + "recent (confirmation-required).")
    @ApiResponse(responseCode = "404", description = "There is no such account.")
    @ApiResponse(responseCode = "409", description = "Another account has the address (email-taken, with the "
            + "member field set to email), or the account changed in the meantime (version-conflict).")
    @ApiResponse(responseCode = "422", description = "The address is missing or no address; the member field is "
            + "email.")
    @PutMapping(path = "/{username}/email", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountView changeEmail(@NotNull @Parameter(description = "The account's username.") @PathVariable
                                   final String username,
                                   @NotNull @RequestBody final AccountBodies.EmailChange body,
                                   @NotNull final HttpServletRequest request) {
        final Account administrator = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        return AccountView.of(this.emails.changeByAdministrator(administrator, username, body.email(),
                body.version()));
    }

    /**
     * Creates an account and mails it its set-up link.
     *
     * @param body    the account
     * @param request the request, for the language of the mail and the recent sign-in
     * @return the account and the link
     */
    @NotNull
    @Operation(summary = "Creates an account", description = "Creates the account without a password and mails a "
            + "one-time link to its address, valid for seven days. The link signs the person in once; until they set "
            + "a password or add a passkey, the account can do nothing else. When the instance cannot send mail the "
            + "answer carries the link to pass on instead. Works in every registration mode. Needs a sign-in or a "
            + "confirmation within the last 15 minutes.")
    @ApiResponse(responseCode = "201", description = "The account and its link.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator; it must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required); or the sign-in is not "
            + "recent (confirmation-required).")
    @ApiResponse(responseCode = "409", description = "The username or the address has an account (username-taken, "
            + "email-taken), or the instance has no public address for the link (public-address-missing).")
    @ApiResponse(responseCode = "422", description = "A value is missing or breaks a rule.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountBodies.SetUpLink create(@NotNull @RequestBody final AccountBodies.NewAccountRequest body,
                                          @NotNull final HttpServletRequest request) {
        final Account administrator = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        return answer(this.setUpLinks.create(administrator, body.username(), body.displayName(), body.email(),
                body.role(), request.getLocale()));
    }

    /**
     * Makes a new set-up link for an account that cannot sign in yet.
     *
     * @param username the account's username
     * @param request  the request, for the language of the mail and the recent sign-in
     * @return the account and the link
     */
    @NotNull
    @Operation(summary = "Sends a new set-up link", description = "For an account that has no way to sign in yet, "
            + "such as one whose link expired. Replaces the earlier link. Needs a sign-in or a confirmation within "
            + "the last 15 minutes.")
    @ApiResponse(responseCode = "200", description = "The account and its new link.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator; it must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required); or the sign-in is not "
            + "recent (confirmation-required).")
    @ApiResponse(responseCode = "404", description = "There is no such account.")
    @ApiResponse(responseCode = "409", description = "The account can sign in already or has no address, or the "
            + "instance has no public address (public-address-missing).")
    @PostMapping(path = "/{username}/set-up-link")
    public AccountBodies.SetUpLink renewSetUpLink(@NotNull @Parameter(description = "The account's username.")
                                                  @PathVariable final String username,
                                                  @NotNull final HttpServletRequest request) {
        final Account administrator = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        return answer(this.setUpLinks.renew(administrator, username, request.getLocale()));
    }

    /**
     * Makes a password reset link for an account whose person forgot the password.
     *
     * @param username the account's username
     * @param request  the request, for the language of the mail and the recent sign-in
     * @return the account, and the link when no mail went out
     */
    @NotNull
    @Operation(summary = "Makes a password reset link", description = "For a person who forgot the password. With a "
            + "mail server the link goes to the account's address and the answer carries no link; without one, or "
            + "when the account has no address, the answer carries the link once, for the administrator to pass on. "
            + "Replaces the account's earlier reset link; the current password keeps working until the link is used. "
            + "Needs a sign-in or a confirmation within the last 15 minutes.")
    @ApiResponse(responseCode = "200", description = "The account, the link when it was not mailed, and its expiry.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator; it must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required); or the sign-in is not "
            + "recent (confirmation-required).")
    @ApiResponse(responseCode = "404", description = "There is no such account.")
    @ApiResponse(responseCode = "409", description = "The account is disabled, or the instance has no public address "
            + "(public-address-missing).")
    @PostMapping(path = "/{username}/password-reset-link")
    public AccountBodies.ResetLink makeResetLink(@NotNull @Parameter(description = "The account's username.")
                                                 @PathVariable final String username,
                                                 @NotNull final HttpServletRequest request) {
        final Account administrator = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        final PasswordResets.Sent sent = this.resets.makeFor(administrator, username, request.getLocale());
        return new AccountBodies.ResetLink(AccountView.of(sent.account()), sent.link(), sent.expiresAt(),
                sent.mailed());
    }

    /**
     * Turns the outcome into the answer.
     *
     * @param sent the outcome
     * @return the answer
     */
    @NotNull
    private static AccountBodies.SetUpLink answer(@NotNull final SetUpLinks.Sent sent) {
        return new AccountBodies.SetUpLink(AccountView.of(sent.account()), sent.link(), sent.expiresAt(),
                sent.mailed());
    }
}
