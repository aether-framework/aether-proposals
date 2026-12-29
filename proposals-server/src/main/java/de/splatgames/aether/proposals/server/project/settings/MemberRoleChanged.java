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
 * Tells that a member of a project got another role, so whatever keeps news for the person can tell them what they
 * may do now.
 *
 * <p>Published as a Spring application event inside the transaction that changes the role, before it commits: a
 * listener that writes joins that transaction, and a listener that throws fails the change. Setting the role a
 * member has already publishes nothing. Immutable and thread-safe.
 *
 * @param project the project's id
 * @param person  the member
 * @param from    the role they had
 * @param to      the role they have now; never the same as {@code from}
 * @param actor   who changed it
 * @param at      when
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MemberAdded
 */
public record MemberRoleChanged(@NotNull UUID project, @NotNull PersonId person, @NotNull MemberRole from,
                                @NotNull MemberRole to, @NotNull Actor actor, @NotNull Instant at) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code from} and {@code to} are the same role
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MemberRoleChanged {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(at, "at");
        if (from == to) {
            throw new IllegalArgumentException("A role change needs another role than " + from.code());
        }
    }
}
