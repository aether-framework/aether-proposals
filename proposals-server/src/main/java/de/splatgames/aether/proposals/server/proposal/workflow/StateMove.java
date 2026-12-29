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

package de.splatgames.aether.proposals.server.proposal.workflow;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A state change that was just written, as the {@link StateMoveListener}s see it inside its transaction.
 *
 * @param located  the project and the proposal as it was before the move, locked
 * @param actor    who moved it
 * @param from     the state it left
 * @param to       the state it entered
 * @param at       when
 * @param decision {@code true} if the move is part of a decision, which records the move itself
 * @param note     the reason given with the move, or {@code null} for none
 * @param told     the people the move concerns directly, without the actor: the proposal's authors, then those who
 *                 hold a role that may make a move out of {@code to}
 * @param granted  the people whose open ask for {@code to} the move fulfilled, without the actor
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StateMove(@NotNull Located located,
                        @NotNull Actor actor,
                        @NotNull StateDefinition from,
                        @NotNull StateDefinition to,
                        @NotNull Instant at,
                        boolean decision,
                        @Nullable String note,
                        @NotNull @Unmodifiable List<PersonId> told,
                        @NotNull @Unmodifiable List<PersonId> granted) {

    /**
     * Checks the values.
     *
     * @param located  the project and the proposal, locked
     * @param actor    who moved it
     * @param from     the state it left
     * @param to       the state it entered
     * @param at       when
     * @param decision whether the move is part of a decision
     * @param note     the reason, or {@code null}
     * @param told     the people the move concerns directly
     * @param granted  the people whose ask it fulfilled
     * @throws NullPointerException if a required argument is {@code null}
     */
    public StateMove {
        Objects.requireNonNull(located, "located");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(at, "at");
        told = List.copyOf(Objects.requireNonNull(told, "told"));
        granted = List.copyOf(Objects.requireNonNull(granted, "granted"));
    }
}
