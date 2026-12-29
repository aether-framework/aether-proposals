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

package de.splatgames.aether.proposals.server.project.people;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * How a person who acted in a project is named to its readers.
 *
 * <p>It carries no e-mail address and nothing else about the account. Whether an agent acted for the person is told
 * by each entry the person wrote, not here.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id          the person's identifier, as entries name it
 * @param username    the person's username, unique on the server
 * @param displayName the name the person chose to be shown by
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PersonName(@NotNull UUID id, @NotNull String username, @NotNull String displayName) {

    /**
     * Checks that no value is missing.
     *
     * @param id          the identifier
     * @param username    the username
     * @param displayName the display name
     * @throws NullPointerException if an argument is {@code null}
     */
    public PersonName {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(displayName, "displayName");
    }
}
