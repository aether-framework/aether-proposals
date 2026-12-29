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
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One change of a project's deciders, kept for good.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param seq      the number of the change within the project, from 1
 * @param at       when the deciders were changed
 * @param by       who changed them, and whether an agent did it for them
 * @param deciders the deciders the change left, in the order they were named
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DeciderChange(int seq,
                            @NotNull Instant at,
                            @NotNull Actor by,
                            @NotNull @Unmodifiable List<PersonId> deciders) {

    /**
     * Checks the values and copies the deciders.
     *
     * @param seq      the number of the change, from 1
     * @param at       when
     * @param by       who
     * @param deciders the deciders it left
     * @throws NullPointerException     if a reference argument is {@code null} or {@code deciders} holds {@code null}
     * @throws IllegalArgumentException if {@code seq} is below 1
     */
    public DeciderChange {
        if (seq < 1) {
            throw new IllegalArgumentException("A decider change is numbered from 1, not " + seq);
        }
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(by, "by");
        deciders = List.copyOf(Objects.requireNonNull(deciders, "deciders"));
    }
}
