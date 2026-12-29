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

import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Counts the ways an account can sign in on its own, so no change leaves it locked out.
 *
 * <p>An account signs in with its password, with one of its passkeys, or through one of its connected provider
 * identities. Removing a passkey or disconnecting an identity is refused when it is the last of these.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SignInMethods {

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the component.
     *
     * @param jdbc the database
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public SignInMethods(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Counts the ways an account can sign in, holding the account's row lock until the transaction ends, so two
     * removals at the same time cannot both pass the check.
     *
     * @param account the account
     * @return the password (0 or 1) plus the passkeys plus the connected identities
     * @throws IllegalStateException if no transaction is active
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int countLocked(@NotNull final Account account) {
        final Boolean password = this.jdbc.sql("SELECT password_hash IS NOT NULL FROM account WHERE id = ? FOR UPDATE")
                .param(account.id()).query(Boolean.class).optional().orElse(Boolean.FALSE);
        final int passkeys = this.jdbc.sql("SELECT count(*) FROM user_credentials c JOIN user_entities e "
                + "ON e.id = c.user_entity_user_id WHERE e.name = ?").param(account.username()).query(Integer.class)
                .single();
        final int identities = this.jdbc.sql("SELECT count(*) FROM account_identity WHERE account_id = ?")
                .param(account.id()).query(Integer.class).single();
        return (password ? 1 : 0) + passkeys + identities;
    }

    /**
     * Refuses removing one way to sign in when it is the last.
     *
     * @param account the account
     * @throws ApiException with status 409 and {@link ProblemType#LAST_SIGN_IN_METHOD} if it is the last way
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireAnotherBesidesOne(@NotNull final Account account) {
        if (this.countLocked(account) <= 1) {
            throw ApiException.conflict(ProblemType.LAST_SIGN_IN_METHOD, "This is the last way your account signs "
                    + "in; set a password, add a passkey or connect a provider first");
        }
    }
}
