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

import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The judgment on a state change: the transition it would take, and every reason it is refused.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param transition the template's transition between the two states, or {@code null} if there is none
 * @param refusals   every reason the change is refused, in a fixed order (transition, role, version, required
 *                   parts, reason, objections, period); empty if it may happen
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TransitionRules
 */
public record TransitionVerdict(@Nullable TransitionDefinition transition,
                                @NotNull @Unmodifiable List<Refusal> refusals) {

    /**
     * Copies the refusals.
     *
     * @param transition the transition, or {@code null}
     * @param refusals   the refusals
     * @throws NullPointerException if {@code refusals} is {@code null} or holds {@code null}
     */
    public TransitionVerdict {
        refusals = List.copyOf(refusals);
    }

    /**
     * Tells whether the change may happen.
     *
     * @return {@code true} if there is a transition and nothing refuses it
     */
    public boolean allowed() {
        return this.transition != null && this.refusals.isEmpty();
    }
}
