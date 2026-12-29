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

package de.splatgames.aether.proposals.server.identity.account;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Names the account the current request is made by.
 *
 * <p>The account is read from the database on every call, so a disabled account is refused at its next request even
 * if its session survived somewhere, and a role change takes effect at once.
 *
 * <p>An account that still has to set something up ({@link AccountRequirements}) is refused by {@link #require()} and
 * {@link #requireAdministrator()} with 403 and the requirement's problem type. Only the endpoints that fulfill a
 * requirement (setting a password, adding a second factor or a passkey, connecting a provider, confirming the sign-in,
 * reading the own account) use {@link #requireAllowingSetup()}.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CurrentAccount {

    /**
     * Why an agent is refused an administrator's action.
     */
    @NotNull
    public static final String AGENT_NO_ADMINISTRATION = "An agent never uses administrator rights; the administrator "
            + "does this in person";

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows accounts;

    /**
     * What accounts still have to set up.
     */
    @NotNull
    private final AccountRequirements requirements;

    /**
     * Creates the component.
     *
     * @param accounts     the accounts
     * @param requirements what accounts still have to set up
     * @throws NullPointerException if an argument is {@code null}
     */
    public CurrentAccount(@NotNull final AccountRows accounts, @NotNull final AccountRequirements requirements) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.requirements = Objects.requireNonNull(requirements, "requirements");
    }

    /**
     * Returns the signed-in account, if any.
     *
     * @return the active account the request is made by, or empty for nobody or a disabled or deleted account
     */
    @NotNull
    public Optional<Account> find() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return this.accounts.findByUsername(authentication.getName()).filter(Account::active);
    }

    /**
     * Returns the signed-in account or refuses the request, also while the account still has to set something up.
     *
     * @return the active account the request is made by
     * @throws ApiException with status 401 if nobody is signed in, 403 with the requirement's problem type if the
     *                      account still has to set something up
     */
    @NotNull
    public Account require() {
        final Account account = this.requireAllowingSetup();
        final List<AccountRequirement> open = this.requirements.of(account);
        if (!open.isEmpty()) {
            throw ApiException.forbidden(open.getFirst().problem(), open.getFirst().advice());
        }
        return account;
    }

    /**
     * Returns the signed-in account or refuses the request, but lets an account through that still has to set
     * something up: for the endpoints that fulfill a requirement.
     *
     * @return the active account the request is made by
     * @throws ApiException with status 401 if nobody is signed in, or the account is disabled or gone
     */
    @NotNull
    public Account requireAllowingSetup() {
        return this.find().orElseThrow(() -> ApiException.unauthorized("Sign in first"));
    }

    /**
     * Returns what the signed-in account still has to set up.
     *
     * @param account the signed-in account
     * @return the requirements; empty if none
     * @throws NullPointerException if {@code account} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<AccountRequirement> requirements(@NotNull final Account account) {
        return this.requirements.of(account);
    }

    /**
     * Returns the signed-in account if it is an administrator acting in person, or refuses the request.
     *
     * <p>An agent never uses administrator rights, also not with a token of an administrator, so a leaked token
     * cannot change accounts, sign-in providers or instance settings.
     *
     * @return the active administrator the request is made by
     * @throws ApiException with status 401 if nobody is signed in, 403 if the account is no administrator, still has
     *                      to set something up, or an agent acts for it
     */
    @NotNull
    public Account requireAdministrator() {
        final Account account = this.require();
        if (agentActing()) {
            throw ApiException.forbidden(AGENT_NO_ADMINISTRATION);
        }
        if (!account.administrator()) {
            throw ApiException.forbidden("Only administrators of the instance may do this");
        }
        return account;
    }

    /**
     * Tells whether an agent makes the current request, through a token of its person.
     *
     * @return {@code true} if the request's authentication names an agent
     */
    public static boolean agentActing() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getDetails() instanceof final Actor acting
                && acting.kind() == ActorKind.AGENT;
    }

    /**
     * Makes the view of the signed-in account, with what it still has to set up.
     *
     * @param account the signed-in account
     * @return the view
     * @throws NullPointerException if {@code account} is {@code null}
     */
    @NotNull
    public AccountView view(@NotNull final Account account) {
        return AccountView.of(account, this.requirements.of(account));
    }
}
