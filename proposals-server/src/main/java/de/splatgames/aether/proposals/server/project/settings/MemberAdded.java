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

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.MemberRole;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Tells that a person became a member of a project, so whatever keeps news for the person can tell them where they
 * now take part.
 *
 * <p>Published as a Spring application event inside the transaction that adds the member, before it commits: a
 * listener that writes joins that transaction, and a listener that throws fails the change. A change of the role of
 * someone who is a member already publishes {@link MemberRoleChanged} instead. Immutable and thread-safe.
 *
 * @param project the project's id
 * @param person  who was added
 * @param role    the role they got
 * @param actor   who added them
 * @param at      when
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MemberJoined
 */
public record MemberAdded(@NotNull UUID project, @NotNull PersonId person, @NotNull MemberRole role,
                          @NotNull Actor actor, @NotNull Instant at) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MemberAdded {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(at, "at");
    }
}
