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

package de.splatgames.aether.proposals.server.discussion.review;

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One extension of a review round. Written once, never changed; the trail of the proposal holds a line for it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param seq       the number within the round, from 1
 * @param oldEndsOn the last day before
 * @param newEndsOn the last day after
 * @param at        when
 * @param actor     who extended it
 * @param reason    why
 * @param trailSeq  the number of the trail line
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReviewExtension(int seq, @NotNull LocalDate oldEndsOn, @NotNull LocalDate newEndsOn,
                              @NotNull Instant at, @NotNull Actor actor, @NotNull String reason, int trailSeq) {

    /**
     * Checks the values.
     *
     * @param seq       the number within the round, from 1
     * @param oldEndsOn the last day before
     * @param newEndsOn the last day after
     * @param at        when
     * @param actor     who extended it
     * @param reason    why
     * @param trailSeq  the number of the trail line
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReviewExtension {
        Objects.requireNonNull(oldEndsOn, "oldEndsOn");
        Objects.requireNonNull(newEndsOn, "newEndsOn");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(reason, "reason");
    }
}
