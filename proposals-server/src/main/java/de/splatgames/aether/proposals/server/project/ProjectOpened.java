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

package de.splatgames.aether.proposals.server.project;

import de.splatgames.aether.proposals.server.person.PersonId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Tells that a signed-in person opened a project, so news that only asked them to open it, such as being added to
 * it, counts as seen.
 *
 * <p>Published as a Spring application event after the project was read, outside any transaction: a listener that
 * writes does so on its own, and a listener that throws fails the read. Immutable and thread-safe.
 *
 * @param project the project's id
 * @param person  who opened it
 * @param at      when
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProjectOpened(@NotNull UUID project, @NotNull PersonId person, @NotNull Instant at) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProjectOpened {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(at, "at");
    }
}
