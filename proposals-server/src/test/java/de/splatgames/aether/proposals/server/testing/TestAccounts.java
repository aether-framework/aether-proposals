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

package de.splatgames.aether.proposals.server.testing;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.NewAccount;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Makes accounts for tests, each with a fresh username and the password {@link ApiClient#PASSWORD}, so tests that
 * share one server never meet each other's accounts.
 *
 * <p>The instance has to be set up first, with {@link ApiClient#administrator}. The setup works only while there is
 * no account, so an account made before it would leave the shared database without its administrator, and every
 * later test class that signs in as one would fail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestAccounts {

    /**
     * Not instantiable.
     */
    private TestAccounts() {
        throw new AssertionError("No instances");
    }

    /**
     * Makes a member.
     *
     * @param accounts the accounts service
     * @return the username
     * @throws AssertionError if the instance is not set up
     */
    @NotNull
    public static String member(@NotNull final Accounts accounts) {
        return make(accounts, InstanceRole.MEMBER);
    }

    /**
     * Makes an account with a role.
     *
     * @param accounts the accounts service
     * @param role     the role
     * @return the username
     * @throws AssertionError if the instance is not set up
     */
    @NotNull
    public static String make(@NotNull final Accounts accounts, @NotNull final InstanceRole role) {
        if (accounts.freeUsername(ApiClient.ADMIN).equals(ApiClient.ADMIN)) {
            throw new AssertionError("Set the instance up with ApiClient.administrator before making accounts");
        }
        final String username = freshName();
        accounts.create(new NewAccount(username, username, username + "@example.org", ApiClient.PASSWORD, null, role,
                "test"));
        return username;
    }

    /**
     * Returns a username no test used before.
     *
     * @return {@code t} and twelve hex digits
     */
    @NotNull
    public static String freshName() {
        return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
