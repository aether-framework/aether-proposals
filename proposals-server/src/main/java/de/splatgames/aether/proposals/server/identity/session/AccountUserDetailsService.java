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

package de.splatgames.aether.proposals.server.identity.session;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gives Spring Security the accounts that sign in with a password, and stores hashes Spring upgrades.
 *
 * <p>An account signs in by its username or its e-mail address. A disabled account and an account without a password
 * are reported as unknown, so a refusal never tells which of the three it was. When a password was hashed with an
 * older format or fewer iterations, Spring rehashes it on the next successful sign-in and calls
 * {@link #updatePassword(UserDetails, String)}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AccountUserDetailsService implements UserDetailsService, UserDetailsPasswordService {

    /**
     * The authority of every account.
     */
    @NotNull
    public static final String MEMBER = "ROLE_MEMBER";

    /**
     * The authority of an administrator of the instance.
     */
    @NotNull
    public static final String ADMINISTRATOR = "ROLE_ADMINISTRATOR";

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows accounts;

    /**
     * Creates the service.
     *
     * @param accounts the accounts
     * @throws NullPointerException if {@code accounts} is {@code null}
     */
    public AccountUserDetailsService(@NotNull final AccountRows accounts) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
    }

    /**
     * Loads an active account with a password.
     *
     * <p>A login that names no account is the normal failure of a sign-in, so it does not mark the caller's
     * transaction for rollback: the caller logs the failure and refuses the sign-in itself.
     *
     * @param login the username or the e-mail address
     * @return the account's details, named by its username
     * @throws UsernameNotFoundException if there is no such active account with a password
     */
    @NotNull
    @Override
    @Transactional(readOnly = true, noRollbackFor = UsernameNotFoundException.class)
    public UserDetails loadUserByUsername(@NotNull final String login) {
        final Account account = this.accounts.findByLogin(login).filter(Account::active)
                .orElseThrow(() -> new UsernameNotFoundException("No such account"));
        final UserDetails details = details(account);
        if (details == null) {
            throw new UsernameNotFoundException("No such account");
        }
        return details;
    }

    /**
     * Stores a rehashed password.
     *
     * @param user        the account's details
     * @param newPassword the new hash
     * @return the account's details with the new hash
     * @throws UsernameNotFoundException if the account is gone
     */
    @NotNull
    @Override
    @Transactional(noRollbackFor = UsernameNotFoundException.class)
    public UserDetails updatePassword(@NotNull final UserDetails user, @Nullable final String newPassword) {
        final Account stored = this.accounts.findByUsername(user.getUsername())
                .orElseThrow(() -> new UsernameNotFoundException("No such account"));
        this.accounts.updatePassword(stored.id(), newPassword);
        final UserDetails details = this.accounts.findById(stored.id()).map(AccountUserDetailsService::details)
                .orElse(null);
        if (details == null) {
            throw new UsernameNotFoundException("No such account");
        }
        return details;
    }

    /**
     * Returns the authorities of an account.
     *
     * @param account the account
     * @return {@value #MEMBER}, and {@value #ADMINISTRATOR} for an administrator
     */
    @NotNull
    @Unmodifiable
    public static List<GrantedAuthority> authorities(@NotNull final Account account) {
        return account.administrator()
                ? List.of(new SimpleGrantedAuthority(MEMBER), new SimpleGrantedAuthority(ADMINISTRATOR))
                : List.of(new SimpleGrantedAuthority(MEMBER));
    }

    /**
     * Makes the details of an account.
     *
     * @param account the account
     * @return the details, or {@code null} if the account has no password
     */
    @Nullable
    private static UserDetails details(@NotNull final Account account) {
        final String hash = account.passwordHash();
        if (hash == null) {
            return null;
        }
        return User.withUsername(account.username()).password(hash).authorities(authorities(account))
                .disabled(!account.active()).build();
    }
}
