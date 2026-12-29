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

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Tells that a project was created, so whatever keeps news for people can let its owner and its first deciders
 * follow it from the start.
 *
 * <p>Published as a Spring application event inside the transaction that creates the project, before it commits: a
 * listener that writes joins that transaction, and a listener that throws fails the creation. Immutable and
 * thread-safe.
 *
 * @param project  the project's id
 * @param owner    who created it and owns it
 * @param deciders the deciders it was created with, the owner among them when the request named none; copied
 * @param actor    who created it, and the agent that acted for them, if any
 * @param at       when
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProjectCreated(@NotNull UUID project, @NotNull PersonId owner,
                             @NotNull @Unmodifiable Set<PersonId> deciders, @NotNull Actor actor,
                             @NotNull Instant at) {

    /**
     * Checks the components and copies the deciders.
     *
     * @throws NullPointerException if a component or a decider is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProjectCreated {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(owner, "owner");
        deciders = Set.copyOf(Objects.requireNonNull(deciders, "deciders"));
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(at, "at");
    }
}
