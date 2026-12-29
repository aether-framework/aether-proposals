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

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.settings.MemberDirectory;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * Finds the person an owner adds as a member among the instance's active accounts.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AccountMemberDirectory implements MemberDirectory {

    /**
     * Reads accounts.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * Creates the directory; Spring calls it.
     *
     * @param rows reads accounts
     * @throws NullPointerException if {@code rows} is {@code null}
     */
    public AccountMemberDirectory(@NotNull final AccountRows rows) {
        this.rows = Objects.requireNonNull(rows, "rows");
    }

    /**
     * {@inheritDoc}
     *
     * @param login the username, or the e-mail address when it contains {@code @}
     * @return the person, empty if no active account has that name or address
     */
    @NotNull
    @Override
    public Optional<Listing> byLogin(@NotNull final String login) {
        Objects.requireNonNull(login, "login");
        if (login.isBlank()) {
            return Optional.empty();
        }
        return this.rows.findByLogin(login).filter(Account::active).map(AccountMemberDirectory::listing);
    }

    /**
     * {@inheritDoc}
     *
     * @param people the people
     * @return the names found, by person; people without an account are left out
     */
    @NotNull
    @Override
    @Unmodifiable
    public Map<PersonId, Listing> names(@NotNull final Collection<PersonId> people) {
        final Map<PersonId, Listing> names = new LinkedHashMap<>();
        for (final PersonId person : people) {
            this.rows.findById(person.value()).ifPresent(account -> names.put(person, listing(account)));
        }
        return Collections.unmodifiableMap(names);
    }

    /**
     * Lists an account.
     *
     * @param account the account
     * @return the listing
     */
    @NotNull
    private static Listing listing(@NotNull final Account account) {
        return new Listing(PersonId.of(account.id()), account.username(), account.displayName());
    }
}
