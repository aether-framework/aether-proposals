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

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A concern or objection someone held at the moment of a state change.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param person   who held it
 * @param stance   {@link Stance#CONCERN} or {@link Stance#OBJECTION}
 * @param revision the version the person set it on, which may be older than the version of the state change
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TrailEntry
 */
public record HeldPosition(@NotNull PersonId person, @NotNull Stance stance, int revision) {

    /**
     * Checks the values.
     *
     * @param person   who held it
     * @param stance   the stance
     * @param revision the version it was set on
     * @throws NullPointerException if an argument is {@code null}
     */
    public HeldPosition {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(stance, "stance");
    }
}
