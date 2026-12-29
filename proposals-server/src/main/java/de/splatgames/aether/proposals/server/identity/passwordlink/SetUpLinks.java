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

package de.splatgames.aether.proposals.server.identity.passwordlink;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountRules;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.NewAccount;
import de.splatgames.aether.proposals.server.identity.account.SignInMethods;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.net.URI;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Accounts an administrator creates directly, and the one-time link with which such an account signs in to set its
 * first way to sign in.
 *
 * <h2>Flow</h2>
 * <ol>
 *   <li>{@link #create} makes the account without any way to sign in and mails it a {@link PasswordLinkPurpose#SET_UP}
 *       link. When the instance cannot send mail, the administrator gets the link to pass on; when it can, the link is
 *       only mailed, so nobody but the address's owner holds it.</li>
 *   <li>{@link #redeem} takes the link once and returns the account to sign in. Signed in, the account can do nothing
 *       but set a password, add a passkey or connect a provider (see
 *       {@link de.splatgames.aether.proposals.server.identity.account.AccountRequirement#SIGN_IN_METHOD}).</li>
 *   <li>A link works only while the account has no way to sign in yet; {@link #renew} makes a new one for an account
 *       that lost or let its link expire.</li>
 * </ol>
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class SetUpLinks {

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * Creates accounts.
     */
    @NotNull
    private final Accounts accounts;

    /**
     * Counts an account's ways to sign in.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * The links.
     */
    @NotNull
    private final PasswordLinks links;

    /**
     * The mailer, if mail works.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the service.
     *
     * @param rows         the accounts
     * @param accounts     creates accounts
     * @param methods      counts an account's ways to sign in
     * @param links        the links
     * @param registration the mailer, if mail works
     * @param events       the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public SetUpLinks(@NotNull final AccountRows rows,
                      @NotNull final Accounts accounts,
                      @NotNull final SignInMethods methods,
                      @NotNull final PasswordLinks links,
                      @NotNull final RegistrationSettings registration,
                      @NotNull final SecurityEvents events) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.methods = Objects.requireNonNull(methods, "methods");
        this.links = Objects.requireNonNull(links, "links");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Creates an account without a way to sign in and sends it its set-up link.
     *
     * @param actor       the administrator
     * @param username    the username
     * @param displayName the name shown to others, or {@code null} for the username
     * @param email       the address the link goes to
     * @param role        the role on the instance, or {@code null} for a member
     * @param language    the language of the mail
     * @return the account and the link
     * @throws ApiException with status 409 and {@link ProblemType#PUBLIC_ADDRESS_MISSING} if the instance has no public
     *                      address, 409 with {@link ProblemType#USERNAME_TAKEN} or {@link ProblemType#EMAIL_TAKEN} if
     *                      the username or the address has an account, 422 if a value breaks a rule
     */
    @NotNull
    @Transactional
    public Sent create(@NotNull final Account actor,
                       @Nullable final String username,
                       @Nullable final String displayName,
                       @Nullable final String email,
                       @Nullable final InstanceRole role,
                       @NotNull final Locale language) {
        final String address = AccountRules.requireEmail(email);
        final String name = AccountRules.requireUsername(username);
        final Account account = this.accounts.create(new NewAccount(name,
                displayName == null || displayName.isBlank() ? name : displayName, address, null, null,
                role == null ? InstanceRole.MEMBER : role, "administrator:" + actor.username()));
        return this.send(actor, account, language);
    }

    /**
     * Makes a new set-up link for an account that has no way to sign in yet, replacing its earlier one.
     *
     * @param actor    the administrator
     * @param username the account's username
     * @param language the language of the mail
     * @return the account and the link
     * @throws ApiException with status 404 if there is no such account, 409 if it has a way to sign in already or no
     *                      address, 409 with {@link ProblemType#PUBLIC_ADDRESS_MISSING} if the instance has no public
     *                      address
     */
    @NotNull
    @Transactional
    public Sent renew(@NotNull final Account actor, @NotNull final String username, @NotNull final Locale language) {
        final Account found = this.rows.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no account " + username));
        final Account account = this.rows.lock(found.id())
                .orElseThrow(() -> ApiException.notFound("There is no account " + username));
        if (this.methods.countLocked(account) > 0) {
            throw ApiException.conflict("The account " + username + " can sign in already; it resets a forgotten "
                    + "password itself");
        }
        if (account.email() == null) {
            throw ApiException.conflict("The account " + username + " has no e-mail address for the link");
        }
        return this.send(actor, account, language);
    }

    /**
     * Redeems a set-up link: marks it used and returns its account, for the caller to sign in.
     *
     * @param token the token from the link
     * @return the account
     * @throws ApiException with status 404 and {@link ProblemType#LINK_UNKNOWN}, 410 with {@link ProblemType#LINK_USED}
     *                      or {@link ProblemType#LINK_EXPIRED} for a link that does not work, also when the account was
     *                      disabled or got a way to sign in meanwhile
     */
    @NotNull
    @Transactional
    public Account redeem(@Nullable final String token) {
        final UUID id = this.links.redeem(token, PasswordLinkPurpose.SET_UP);
        final Account account = this.rows.lock(id).filter(Account::active).orElseThrow(() -> ApiException.gone(
                ProblemType.LINK_EXPIRED, "This link no longer works; the account is disabled"));
        if (this.methods.countLocked(account) > 0) {
            throw ApiException.gone(ProblemType.LINK_USED, "This account is set up already; sign in, or reset the "
                    + "password if you forgot it");
        }
        return account;
    }

    /**
     * Issues the link, mails it when mail works, and logs it.
     *
     * @param actor    the administrator
     * @param account  the account, locked or new in this transaction
     * @param language the language of the mail
     * @return the account and the link
     */
    @NotNull
    private Sent send(@NotNull final Account actor, @NotNull final Account account, @NotNull final Locale language) {
        final PasswordLinks.Issued issued = this.links.issue(account, PasswordLinkPurpose.SET_UP);
        final boolean mailed = this.registration.mailer().map(mailer -> {
            mailer.send(new ConfirmationMail(ConfirmationMail.Kind.SET_UP_ACCOUNT, Objects.requireNonNull(
                    account.email()), issued.link(), issued.expiresAt(), language));
            return Boolean.TRUE;
        }).orElse(Boolean.FALSE);
        this.events.event(SecurityEventKind.SETUP_LINK_CREATED).actor(actor).subject(account)
                .detail("mailed", mailed).detail("replaced", issued.replaced()).record();
        return new Sent(account, mailed ? null : issued.link(), issued.expiresAt(), mailed);
    }

    /**
     * The outcome of making a set-up link.
     *
     * @param account   the account
     * @param link      the link for the administrator to pass on, or {@code null} when it was mailed: then only the
     *                  address's owner holds it
     * @param expiresAt until when the link works
     * @param mailed    whether the link was mailed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sent(@NotNull Account account, @Nullable URI link, @NotNull Instant expiresAt, boolean mailed) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sent {
            Objects.requireNonNull(account, "account");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }

        /**
         * Returns the outcome without the link, which carries a secret token.
         *
         * @return a text for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "SetUpLinks.Sent[" + this.account.username() + ", mailed=" + this.mailed + "]";
        }
    }
}
