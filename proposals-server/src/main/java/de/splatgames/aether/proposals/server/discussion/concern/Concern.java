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

package de.splatgames.aether.proposals.server.discussion.concern;

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The concern a post raises and where it stands. The person who raised it is the post's author.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param state    open, resolved or overruled
 * @param note     the raiser's closing line, or the decision's answer for an overruled concern; empty while open
 * @param revision the version the raiser named as settling it, {@code null} if none was named
 * @param at       when it was settled, {@code null} while open
 * @param by       who settled it, and whether an agent did it for them; {@code null} while open
 * @param decision the number of the decision post that overruled it, {@code null} unless overruled
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Concern(@NotNull ConcernState state,
                      @NotNull String note,
                      @Nullable Integer revision,
                      @Nullable Instant at,
                      @Nullable Actor by,
                      @Nullable Integer decision) {

    /**
     * An open concern.
     */
    @NotNull
    public static final Concern OPEN = new Concern(ConcernState.OPEN, "", null, null, null, null);

    /**
     * Checks the values.
     *
     * @param state    open, resolved or overruled
     * @param note     the raiser's closing line, or the decision's answer for an overruled concern; empty while open
     * @param revision the version the raiser named as settling it, {@code null} if none was named
     * @param at       when it was settled, {@code null} while open
     * @param by       who settled it, and whether an agent did it for them; {@code null} while open
     * @param decision the number of the decision post that overruled it, {@code null} unless overruled
     * @throws NullPointerException     if a required argument is {@code null}
     * @throws IllegalArgumentException if a settled concern lacks its time or person, or only an overruled one names a
     *                                  decision
     */
    public Concern {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(note, "note");
        if ((state != ConcernState.OPEN) != (at != null && by != null)) {
            throw new IllegalArgumentException("A settled concern names when and by whom, an open one neither");
        }
        if ((state == ConcernState.OVERRULED) != (decision != null)) {
            throw new IllegalArgumentException("Exactly an overruled concern names its decision");
        }
    }
}
