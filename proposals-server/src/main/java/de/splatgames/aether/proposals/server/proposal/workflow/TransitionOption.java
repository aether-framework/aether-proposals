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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A state change the template offers from the proposal's current state, with the verdict for the person asking.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param transition the transition
 * @param verdict    whether the person may take it now, and what stands in the way
 * @param ask        whether the person may ask for it now, and what stands in the way; {@code null} if nobody may ask
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TransitionOption(@NotNull TransitionDefinition transition,
                               @NotNull TransitionVerdict verdict,
                               @Nullable TransitionVerdict ask) {

    /**
     * Checks that no reference is missing.
     *
     * @param transition the transition
     * @param verdict    the verdict
     * @param ask        the verdict on asking, or {@code null}
     * @throws NullPointerException if {@code transition} or {@code verdict} is {@code null}
     */
    public TransitionOption {
        Objects.requireNonNull(transition, "transition");
        Objects.requireNonNull(verdict, "verdict");
    }
}
