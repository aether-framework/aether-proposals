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

package de.splatgames.aether.proposals.server.identity.provider.signin;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountRules;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.NewAccount;
import de.splatgames.aether.proposals.server.identity.provider.Identity;
import de.splatgames.aether.proposals.server.identity.provider.IdentityRows;
import de.splatgames.aether.proposals.server.identity.provider.SignInProvider;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
import de.splatgames.aether.proposals.server.identity.registration.Invitations;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds, creates and connects the accounts behind a provider sign-in.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A provider identity signs in to the account it is connected to, and only while that account is active.</li>
 *   <li>An identity is never connected by its e-mail address. When no account is connected but one has the
 *       provider's verified address, the sign-in is refused with {@link ProviderRefusal.Reason#LINK_EXISTING}: the
 *       owner signs in to that account and connects the provider there.</li>
 *   <li>A new account comes from a provider only if the provider allows it and the registration mode is
 *       {@link RegistrationMode#OPEN}. It is a member; it takes the address only if the provider verified it and no
 *       account has it.</li>
 *   <li>A provider identity belongs to at most one account, and an account has at most one identity per provider;
 *       sign-ins and connections of the same identity are serialized, and unique constraints back that up.</li>
 *   <li>Every refusal is written to the security log, outside the refused transaction.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProviderAccounts {

    /**
     * The longest shown name kept.
     */
    private static final int MAX_SHOWN_NAME = 254;

    /**
     * The identities.
     */
    @NotNull
    private final IdentityRows identities;

    /**
     * The accounts' rows.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * Creates accounts.
     */
    @NotNull
    private final Accounts accounts;

    /**
     * Knows the registration mode.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * The invitations accepted through a provider.
     */
    @NotNull
    private final Invitations invitations;

    /**
     * The database, for the locks.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param identities   the identities
     * @param rows         the accounts' rows
     * @param accounts     creates accounts
     * @param registration knows the registration mode
     * @param invitations  the invitations accepted through a provider
     * @param jdbc         the database, for the locks
     * @param events       the security log
     * @param clock        the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderAccounts(@NotNull final IdentityRows identities,
                            @NotNull final AccountRows rows,
                            @NotNull final Accounts accounts,
                            @NotNull final RegistrationSettings registration,
                            @NotNull final Invitations invitations,
                            @NotNull final JdbcClient jdbc,
                            @NotNull final SecurityEvents events,
                            @NotNull final Clock clock) {
        this.identities = Objects.requireNonNull(identities, "identities");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.invitations = Objects.requireNonNull(invitations, "invitations");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Finds or creates the account a provider sign-in leads to.
     *
     * @param provider the provider
     * @param claims   what the provider said
     * @return the account
     * @throws ProviderRefusal if the account is disabled, no account is connected and none may be created, or an
     *                         account has the provider's verified address but is not connected
     */
    @NotNull
    @Transactional
    public Account signIn(@NotNull final SignInProvider provider, @NotNull final ProviderClaims claims) {
        this.lock(provider, claims);
        final Optional<Identity> connected = this.identities.find(provider.id(), claims.issuer(), claims.subject());
        if (connected.isPresent()) {
            final Account account = this.rows.findById(connected.get().accountId()).orElseThrow(() -> this.refuse(
                    provider, null, ProviderRefusal.Reason.UNKNOWN, "The connected account is gone"));
            if (!account.active()) {
                throw this.refuse(provider, account, ProviderRefusal.Reason.DISABLED, "The account is not active");
            }
            this.identities.used(connected.get().id(), cut(shownName(claims)), this.clock.instant());
            return account;
        }
        final String verified = claims.verifiedEmail();
        final Optional<Account> sameAddress = verified == null ? Optional.empty() : this.rows.findByEmail(verified);
        if (sameAddress.isPresent()) {
            throw this.refuse(provider, sameAddress.get(), ProviderRefusal.Reason.LINK_EXISTING, "An account has the "
                    + "provider's verified address; it is never connected by the address alone");
        }
        if (!provider.allowNewAccounts() || this.registration.mode() != RegistrationMode.OPEN) {
            throw this.refuse(provider, null, ProviderRefusal.Reason.UNKNOWN, "No account is connected");
        }
        return this.create(provider, claims);
    }

    /**
     * Connects a provider identity to the signed-in account.
     *
     * @param account  the account
     * @param provider the provider
     * @param claims   what the provider said
     * @throws ProviderRefusal with {@link ProviderRefusal.Reason#TAKEN} if another account has the identity, with
     *                         {@link ProviderRefusal.Reason#ALREADY} if the account has another identity of the
     *                         provider
     */
    @Transactional
    public void connect(@NotNull final Account account,
                        @NotNull final SignInProvider provider,
                        @NotNull final ProviderClaims claims) {
        this.lock(provider, claims);
        final Optional<Identity> owner = this.identities.find(provider.id(), claims.issuer(), claims.subject());
        if (owner.isPresent()) {
            if (owner.get().accountId().equals(account.id())) {
                return;
            }
            throw this.refuse(provider, account, ProviderRefusal.Reason.TAKEN, "The provider account is connected "
                    + "to another account");
        }
        if (this.identities.findOfAccount(provider.id(), account.id()).isPresent()) {
            throw this.refuse(provider, account, ProviderRefusal.Reason.ALREADY, "The account has another account "
                    + "of this provider");
        }
        this.insert(account, provider, claims, "account");
    }

    /**
     * Accepts an invitation through a provider: creates the account with the invited address, connects the provider's
     * account to it and marks the invitation used, all at once or not at all.
     *
     * <p>The invitation is the administrator's consent, so the provider's setting for new accounts does not matter; the
     * account gets the invited address, which the invitation link proved, whatever address the provider sends.
     *
     * @param provider   the provider
     * @param claims     who the provider says signed in
     * @param invitation the invitation's id, checked when the flow started
     * @return the new account
     * @throws ProviderRefusal with {@link ProviderRefusal.Reason#TAKEN} if the provider's account is connected to an
     *                         account already, {@link ProviderRefusal.Reason#INVITATION} if the invitation no longer
     *                         works, {@link ProviderRefusal.Reason#FAILED} if the account cannot be made
     */
    @NotNull
    @Transactional
    public Account join(@NotNull final SignInProvider provider,
                        @NotNull final ProviderClaims claims,
                        @NotNull final UUID invitation) {
        this.lock(provider, claims);
        if (this.identities.find(provider.id(), claims.issuer(), claims.subject()).isPresent()) {
            throw this.refuse(provider, null, ProviderRefusal.Reason.TAKEN, "The provider account is connected to "
                    + "an account already; sign in with it instead");
        }
        final String email;
        try {
            email = this.invitations.claim(invitation);
        } catch (final ApiException exception) {
            throw this.refuse(provider, null, ProviderRefusal.Reason.INVITATION, "The invitation no longer works: "
                    + exception.getMessage());
        }
        final Account account = this.newAccount(provider, claims, email, "invitation+provider:" + provider.key());
        this.insert(account, provider, claims, "invitation");
        this.invitations.markUsed(invitation, account);
        return account;
    }

    /**
     * Serializes everything done with one provider identity.
     *
     * @param provider the provider
     * @param claims   what the provider said
     */
    private void lock(@NotNull final SignInProvider provider, @NotNull final ProviderClaims claims) {
        this.jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))")
                .param("identity:" + provider.id() + ":" + claims.issuer() + ":" + claims.subject())
                .query(Object.class).optional();
    }

    /**
     * Creates an account for a provider's person who has none, connected to the provider's account.
     *
     * @param provider the provider
     * @param claims   who the provider says signed in
     * @return the new account
     * @throws ProviderRefusal with {@link ProviderRefusal.Reason#FAILED} if the account cannot be made
     */
    @NotNull
    private Account create(@NotNull final SignInProvider provider, @NotNull final ProviderClaims claims) {
        final String verified = claims.verifiedEmail();
        final String email = verified != null && verified.length() <= AccountRules.MAX_EMAIL ? verified : null;
        final Account account = this.newAccount(provider, claims, email, "provider:" + provider.key());
        this.insert(account, provider, claims, "new-account");
        return account;
    }

    /**
     * Makes the account of a provider's person: the display name and username from the provider's claims.
     *
     * @param provider the provider
     * @param claims   who the provider says signed in
     * @param email    the account's address, or {@code null}
     * @param how      how the account came about, for the log
     * @return the new account, not yet connected
     * @throws ProviderRefusal with {@link ProviderRefusal.Reason#FAILED} if the account cannot be made
     */
    @NotNull
    private Account newAccount(@NotNull final SignInProvider provider,
                               @NotNull final ProviderClaims claims,
                               @Nullable final String email,
                               @NotNull final String how) {
        final String verified = claims.verifiedEmail();
        final String local = verified == null ? null : verified.substring(0, Math.max(0, verified.indexOf('@')));
        String displayName = claims.name() != null ? claims.name() : claims.username() != null ? claims.username()
                : local;
        if (displayName == null || displayName.isBlank()) {
            displayName = "Person from " + provider.label();
        }
        displayName = displayName.strip();
        if (displayName.length() > AccountRules.MAX_DISPLAY_NAME) {
            displayName = displayName.substring(0, AccountRules.MAX_DISPLAY_NAME).strip();
        }
        final String username = this.accounts.freeUsername(claims.username() != null ? claims.username()
                : displayName);
        try {
            return this.accounts.create(new NewAccount(username, displayName, email, null, null, InstanceRole.MEMBER,
                    how));
        } catch (final ApiException exception) {
            // Another sign-in took the username or the address in the moment between; the person tries again.
            throw this.refuse(provider, null, ProviderRefusal.Reason.FAILED, "The new account could not be made: "
                    + exception.getMessage());
        }
    }

    /**
     * Stores an identity and writes it to the security log.
     *
     * @param account  the account
     * @param provider the provider
     * @param claims   what the provider said
     * @param how      how it came to be, for the log
     */
    private void insert(@NotNull final Account account,
                        @NotNull final SignInProvider provider,
                        @NotNull final ProviderClaims claims,
                        @NotNull final String how) {
        try {
            this.identities.insert(new Identity(UUID.randomUUID(), account.id(), provider.id(), claims.issuer(),
                    claims.subject(), cut(shownName(claims)), this.clock.instant(), null));
        } catch (final DuplicateKeyException exception) {
            throw this.refuse(provider, account, ProviderRefusal.Reason.TAKEN, "The identity was connected in the "
                    + "meantime");
        }
        this.events.event(SecurityEventKind.IDENTITY_CONNECTED).self(account).detail("provider", provider.key())
                .detail("how", how).record();
    }

    /**
     * Writes a refusal to the security log and makes it.
     *
     * @param provider the provider
     * @param subject  the account concerned, or {@code null}
     * @param reason   why
     * @param message  what happened
     * @return the refusal to throw
     */
    @NotNull
    private ProviderRefusal refuse(@NotNull final SignInProvider provider,
                                   @Nullable final Account subject,
                                   @NotNull final ProviderRefusal.Reason reason,
                                   @NotNull final String message) {
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(subject).detail("method", "provider")
                .detail("provider", provider.key()).detail("reason", reason.code()).recordAlone();
        return new ProviderRefusal(reason, message);
    }

    /**
     * Returns the name that tells an identity apart.
     *
     * @param claims what the provider said
     * @return the provider's username, else the address, else the name, or {@code null}
     */
    @Nullable
    private static String shownName(@NotNull final ProviderClaims claims) {
        return claims.username() != null ? claims.username() : claims.email() != null ? claims.email()
                : claims.name();
    }

    /**
     * Cuts a shown name to the stored length.
     *
     * @param text the name
     * @return the name, cut, or {@code null}
     */
    @Nullable
    private static String cut(@Nullable final String text) {
        return text == null || text.length() <= MAX_SHOWN_NAME ? text : text.substring(0, MAX_SHOWN_NAME);
    }
}
