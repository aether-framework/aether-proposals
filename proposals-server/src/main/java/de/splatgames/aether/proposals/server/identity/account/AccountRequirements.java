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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tells what a signed-in account still has to set up, from the database on every call.
 *
 * <p>The rules: an account without a password, a passkey and a connected provider must first set one of them
 * ({@link AccountRequirement#SIGN_IN_METHOD}); an account the {@link SecondFactorPolicy} covers must have an
 * authenticator app or a passkey ({@link AccountRequirement#SECOND_FACTOR}). Recovery codes do not count: they only
 * stand in for an app. {@link CurrentAccount#require()} refuses every request of an account with a requirement except
 * those that fulfill it.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AccountRequirements {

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
    public AccountRequirements(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns the instance's rule on second factors.
     *
     * @return the rule; {@link SecondFactorPolicy#OFF} if none is stored
     */
    @NotNull
    @Transactional(readOnly = true)
    public SecondFactorPolicy policy() {
        return SecondFactorPolicy.parse(this.jdbc.sql("SELECT setting_value FROM instance_setting WHERE name = ?")
                .param(SecondFactorPolicy.SETTING).query(String.class).optional().orElse(null));
    }

    /**
     * Returns what an account still has to set up.
     *
     * @param account the account
     * @return the requirements, in the order they are best fulfilled; empty when the account may do anything its role
     *         allows
     * @throws NullPointerException if {@code account} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AccountRequirement> of(@NotNull final Account account) {
        Objects.requireNonNull(account, "account");
        final Facts facts = this.facts(account);
        final List<AccountRequirement> required = new ArrayList<>(2);
        if (!facts.password() && !facts.passkey() && !facts.identity()) {
            required.add(AccountRequirement.SIGN_IN_METHOD);
        }
        if (!facts.totp() && !facts.passkey() && this.policy().covers(account)) {
            required.add(AccountRequirement.SECOND_FACTOR);
        }
        return List.copyOf(required);
    }

    /**
     * Tells whether an account has a second factor, whatever the rule says.
     *
     * @param account the account
     * @return {@code true} if it has an authenticator app or a passkey
     * @throws NullPointerException if {@code account} is {@code null}
     */
    @Transactional(readOnly = true)
    public boolean hasSecondFactor(@NotNull final Account account) {
        final Facts facts = this.facts(Objects.requireNonNull(account, "account"));
        return facts.totp() || facts.passkey();
    }

    /**
     * Reads what the database knows about an account's ways to sign in.
     *
     * @param account the account
     * @return the facts
     */
    @NotNull
    private Facts facts(@NotNull final Account account) {
        return this.jdbc.sql("SELECT (SELECT password_hash IS NOT NULL FROM account WHERE id = ?) AS "
                        + "password, EXISTS (SELECT 1 FROM totp_secret WHERE account_id = ?) AS totp, EXISTS (SELECT 1 "
                        + "FROM user_credentials c JOIN user_entities e ON e.id = c.user_entity_user_id WHERE e.name "
                        + "= ?) AS passkey, EXISTS (SELECT 1 FROM account_identity WHERE account_id = ?) AS identity")
                .param(account.id()).param(account.id()).param(account.username()).param(account.id())
                .query((row, number) -> new Facts(row.getBoolean("password"), row.getBoolean("totp"),
                        row.getBoolean("passkey"), row.getBoolean("identity")))
                .single();
    }

    /**
     * What the database knows about an account's ways to sign in.
     *
     * @param password whether it has a password
     * @param totp     whether it has an authenticator app
     * @param passkey  whether it has a passkey
     * @param identity whether a provider is connected
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Facts(boolean password, boolean totp, boolean passkey, boolean identity) {
    }
}
