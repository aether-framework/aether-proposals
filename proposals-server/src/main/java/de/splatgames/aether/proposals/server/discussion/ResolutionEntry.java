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

package de.splatgames.aether.proposals.server.discussion;

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One line of a topic's resolution trace: a resolve or a reopen with who, when and the note. Lines are written once
 * and never changed, so an earlier closing note survives a reopen.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param seq      the number of the line, from 1
 * @param resolved {@code true} if the topic was resolved, {@code false} if it was opened again
 * @param at       when
 * @param by       who did it, and whether an agent did it for them
 * @param note     the note, empty if none was written
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ResolutionEntry(int seq, boolean resolved, @NotNull Instant at, @NotNull Actor by,
                              @NotNull String note) {

    /**
     * Checks the values.
     *
     * @param seq      the number of the line, from 1
     * @param resolved {@code true} if the topic was resolved, {@code false} if it was opened again
     * @param at       when
     * @param by       who did it, and whether an agent did it for them
     * @param note     the note, empty if none was written
     * @throws NullPointerException     if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code seq} is below 1
     */
    public ResolutionEntry {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(note, "note");
        if (seq < 1) {
            throw new IllegalArgumentException("seq must be at least 1, was " + seq);
        }
    }
}
