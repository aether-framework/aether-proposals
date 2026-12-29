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

package de.splatgames.aether.proposals.server.project.settings;

import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Finds the people an owner names when adding members or deciders: by username or e-mail address, and by identifier
 * to show them. It never returns an e-mail address.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface MemberDirectory {

    /**
     * Finds the active account a username or an e-mail address names.
     *
     * @param login the username, or the e-mail address when it contains {@code @}
     * @return the person, empty if no active account has that name or address
     * @throws NullPointerException if {@code login} is {@code null}
     */
    @NotNull
    Optional<Listing> byLogin(@NotNull final String login);

    /**
     * Names people by identifier.
     *
     * @param people the people
     * @return the names found, by person; people without an account are left out
     * @throws NullPointerException if {@code people} is {@code null} or holds {@code null}
     */
    @NotNull
    @Unmodifiable
    Map<PersonId, Listing> names(@NotNull final Collection<PersonId> people);

    /**
     * A person as the directory lists them.
     *
     * @param person      the person
     * @param username    the username
     * @param displayName the display name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Listing(@NotNull PersonId person, @NotNull String username, @NotNull String displayName) {

        /**
         * Checks the values.
         *
         * @param person      the person
         * @param username    the username
         * @param displayName the display name
         * @throws NullPointerException if an argument is {@code null}
         */
        public Listing {
            Objects.requireNonNull(person, "person");
            Objects.requireNonNull(username, "username");
            Objects.requireNonNull(displayName, "displayName");
        }
    }
}
