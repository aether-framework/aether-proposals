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

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * An account as the API shows it to its owner and to administrators. The password hash is never part of it.
 *
 * @param id           the account's id
 * @param username     the username, lower case
 * @param displayName  the name shown to others
 * @param email        the confirmed e-mail address, or {@code null}
 * @param role         the role on the instance
 * @param state        whether it may sign in
 * @param hasPassword  whether it has a password, or signs in only with passkeys or providers
 * @param createdAt    when it was created
 * @param lastSignInAt when it last signed in, or {@code null}
 * @param version      the version, for changes that must not overwrite another's
 * @param required     what the account must set up before it may do anything else, as {@link AccountRequirement}
 *                     codes; filled in the answers about the own session and account, empty elsewhere
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "An account.")
public record AccountView(@NotNull @Schema(description = "The account's id.") UUID id,
                          @NotNull @Schema(description = "The username, lower case.") String username,
                          @NotNull @Schema(description = "The name shown to others.") String displayName,
                          @Nullable @Schema(description = "The confirmed e-mail address.", nullable = true)
                          String email,
                          @NotNull @Schema(description = "The role on the instance.") InstanceRole role,
                          @NotNull @Schema(description = "Whether it may sign in.") AccountState state,
                          @Schema(description = "Whether it has a password.") boolean hasPassword,
                          @NotNull @Schema(description = "When it was created.") Instant createdAt,
                          @Nullable @Schema(description = "When it last signed in.", nullable = true)
                          Instant lastSignInAt,
                          @Schema(description = "The version, for changes that must not overwrite another's.")
                          long version,
                          @NotNull @Unmodifiable @Schema(description = "What the account must set up before it may "
                                  + "do anything else: sign-in-method (a password or a passkey), second-factor (an "
                                  + "authenticator app or a passkey). Filled in the answers about the own session and "
                                  + "account; empty in lists and in other accounts.") List<String> required) {

    /**
     * Checks the required components.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AccountView {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(createdAt, "createdAt");
        required = List.copyOf(required);
    }

    /**
     * Makes the view of an account.
     *
     * @param account the account
     * @return the view
     * @throws NullPointerException if {@code account} is {@code null}
     */
    @NotNull
    public static AccountView of(@NotNull final Account account) {
        return of(account, List.of());
    }

    /**
     * Makes the view of the signed-in account, with what it still has to set up.
     *
     * @param account  the account
     * @param required what it still has to set up
     * @return the view
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static AccountView of(@NotNull final Account account, @NotNull final List<AccountRequirement> required) {
        return new AccountView(account.id(), account.username(), account.displayName(), account.email(),
                account.role(), account.state(), account.passwordHash() != null, account.createdAt(),
                account.lastSignInAt(), account.version(), required.stream().map(AccountRequirement::code).toList());
    }
}
