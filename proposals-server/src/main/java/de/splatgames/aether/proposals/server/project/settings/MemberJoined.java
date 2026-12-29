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
import de.splatgames.aether.proposals.server.project.MemberRole;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Tells that a person joined a project by accepting an invitation, so whoever sent the invitation learns it without
 * coming back to look.
 *
 * <p>Published as a Spring application event inside the transaction that creates the account and adds the member,
 * after the {@link MemberAdded} of the same membership and before the transaction commits: a listener that writes
 * joins that transaction, and a listener that throws fails the acceptance. Not published when the account that sent
 * the invitation is gone. Immutable and thread-safe.
 *
 * @param project the project's id
 * @param person  who joined
 * @param role    the role they got
 * @param inviter who sent the invitation
 * @param at      when they joined
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MemberAdded
 */
public record MemberJoined(@NotNull UUID project, @NotNull PersonId person, @NotNull MemberRole role,
                           @NotNull PersonId inviter, @NotNull Instant at) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MemberJoined {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(inviter, "inviter");
        Objects.requireNonNull(at, "at");
    }
}
