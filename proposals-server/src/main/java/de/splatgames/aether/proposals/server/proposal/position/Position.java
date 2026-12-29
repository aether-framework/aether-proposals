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


package de.splatgames.aether.proposals.server.proposal.position;

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A person's position on a proposal. A position is set on a version and counts on every later version until the
 * person withdraws it or sets a new one; read for a later version, it is carried over.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param revision the version the position was set on
 * @param actor    who holds the position, and whether an agent set it for them
 * @param stance   the stance
 * @param setAt    when it was last set
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Position(int revision, @NotNull Actor actor, @NotNull Stance stance, @NotNull Instant setAt) {

    /**
     * Checks that no reference is missing.
     *
     * @param revision the version
     * @param actor    the actor
     * @param stance   the stance
     * @param setAt    the time
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public Position {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(stance, "stance");
        Objects.requireNonNull(setAt, "setAt");
    }
}
