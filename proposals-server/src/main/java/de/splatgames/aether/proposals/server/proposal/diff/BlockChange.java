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

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One top-level Markdown block (a paragraph, heading, list, quote, code block or table) and what happened to it.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@code before} is the block's source in the older version, empty for an added block; {@code after} the same
 *       for the newer version, empty for a removed block.</li>
 *   <li>The offsets are UTF-16 positions of the block in its section's source; -1 where the block does not exist.</li>
 *   <li>Joining the {@link SegmentKind#EQUAL} and {@link SegmentKind#DELETE} segments in order gives exactly
 *       {@code before}; joining the {@code EQUAL} and {@link SegmentKind#INSERT} segments gives exactly
 *       {@code after}. Neighboring segments never have the same kind.</li>
 *   <li>A changed paragraph is compared word by word; a changed code block or table line by line.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param status       what happened to the block
 * @param before       the source in the older version
 * @param after        the source in the newer version
 * @param beforeOffset where the block starts in the older section, or -1
 * @param afterOffset  where the block starts in the newer section, or -1
 * @param segments     the kept, inserted and deleted runs of text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record BlockChange(@NotNull ChangeStatus status,
                          @NotNull String before,
                          @NotNull String after,
                          @Range(from = -1, to = Integer.MAX_VALUE) int beforeOffset,
                          @Range(from = -1, to = Integer.MAX_VALUE) int afterOffset,
                          @NotNull @Unmodifiable List<Segment> segments) {

    /**
     * Checks the values and copies the segments.
     *
     * @param status       the status
     * @param before       the older source
     * @param after        the newer source
     * @param beforeOffset the older offset
     * @param afterOffset  the newer offset
     * @param segments     the segments
     * @throws NullPointerException if an argument is {@code null} or {@code segments} holds {@code null}
     */
    public BlockChange {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        segments = List.copyOf(segments);
    }
}
