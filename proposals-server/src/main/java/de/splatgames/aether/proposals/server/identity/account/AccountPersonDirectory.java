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

import de.splatgames.aether.proposals.server.discussion.event.PersonDirectory;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Finds the people that mentions name, from the accounts of the instance. Only active accounts are found: a disabled
 * account is not told about a mention.
 *
 * <p>Thread-safe; every lookup is one query in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PersonDirectory
 */
@Component
public class AccountPersonDirectory implements PersonDirectory {

    /**
     * Reads the accounts.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * Creates the directory.
     *
     * @param rows reads the accounts
     * @throws NullPointerException if {@code rows} is {@code null}
     */
    public AccountPersonDirectory(@NotNull final AccountRows rows) {
        this.rows = Objects.requireNonNull(rows, "rows");
    }

    /**
     * Finds the active account with a user name.
     *
     * @param username the name in lower case, without the {@code @}
     * @return the person, empty if no active account has the name
     * @throws NullPointerException if {@code username} is {@code null}
     */
    @NotNull
    @Override
    public Optional<PersonId> byUsername(@NotNull final String username) {
        Objects.requireNonNull(username, "username");
        return this.rows.findByUsername(username).filter(Account::active).map(account -> PersonId.of(account.id()));
    }
}
