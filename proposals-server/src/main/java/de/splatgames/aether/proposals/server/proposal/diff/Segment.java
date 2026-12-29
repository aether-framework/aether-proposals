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


package de.splatgames.aether.proposals.server.proposal.diff;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A run of text that was kept, inserted or deleted.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind whether the text was kept, inserted or deleted
 * @param text the text, never empty
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlockChange
 */
public record Segment(@NotNull SegmentKind kind, @NotNull String text) {

    /**
     * Checks the values.
     *
     * @param kind the kind
     * @param text the text
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty
     */
    public Segment {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            throw new IllegalArgumentException("A segment holds text");
        }
    }
}
