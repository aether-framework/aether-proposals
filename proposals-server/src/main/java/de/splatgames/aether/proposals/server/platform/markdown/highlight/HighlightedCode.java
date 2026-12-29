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

package de.splatgames.aether.proposals.server.platform.markdown.highlight;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One fenced code block as the server shows it: its code cut into pieces that cover it exactly, each with a role,
 * and the outcome of the language check.
 *
 * @param fence    the block's info string, read
 * @param code     the code of the block
 * @param segments pieces that cover {@code code} exactly, in order, without gaps or overlaps, adjacent pieces of
 *                 the same role merged; one {@link TokenRole#PLAIN} piece for plain code, none for empty code
 * @param checked  whether a language check ran and its outcome counts: a highlighter that checks took the block, it
 *                 succeeded in time, and the block does not skip the check
 * @param problem  the first problem the check found, or {@code null} if the code is valid or no check ran
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeHighlighting#highlight(FenceInfo, String, HighlightDeadline)
 */
public record HighlightedCode(@NotNull FenceInfo fence,
                              @NotNull String code,
                              @NotNull @Unmodifiable List<TokenSpan> segments,
                              boolean checked,
                              @Nullable CodeDiagnostic problem) {

    /**
     * Checks that the pieces cover the code and that a problem comes only with a check.
     *
     * @param fence    the block's info string, read
     * @param code     the code of the block
     * @param segments pieces that cover {@code code} exactly, in order, without gaps or overlaps, adjacent pieces of
     *                 the same role merged; one {@link TokenRole#PLAIN} piece for plain code, none for empty code
     * @param checked  whether a language check ran and its outcome counts: a highlighter that checks took the block, it
     *                 succeeded in time, and the block does not skip the check
     * @param problem  the first problem the check found, or {@code null} if the code is valid or no check ran
     * @throws NullPointerException     if {@code fence}, {@code code}, {@code segments} or a segment is {@code null}
     * @throws IllegalArgumentException if the segments do not cover the code exactly, or a problem is given without
     *                                  a check
     */
    public HighlightedCode {
        Objects.requireNonNull(fence, "fence");
        Objects.requireNonNull(code, "code");
        segments = List.copyOf(Objects.requireNonNull(segments, "segments"));
        int at = 0;
        for (final TokenSpan segment : segments) {
            if (segment.start() != at || segment.end() == at) {
                throw new IllegalArgumentException("The segments leave a gap, overlap or are empty at " + at);
            }
            at = segment.end();
        }
        if (at != code.length()) {
            throw new IllegalArgumentException("The segments end at " + at + ", the code at " + code.length());
        }
        if (problem != null && !checked) {
            throw new IllegalArgumentException("A problem needs a check");
        }
    }

    /**
     * Shows a block as plain code, without a check.
     *
     * @param fence the block's info string, read
     * @param code  the code of the block
     * @return the block as one plain piece
     * @throws NullPointerException if {@code fence} or {@code code} is {@code null}
     */
    @NotNull
    public static HighlightedCode plain(@NotNull final FenceInfo fence, @NotNull final String code) {
        return new HighlightedCode(fence, code, code.isEmpty() ? List.of()
                : List.of(new TokenSpan(0, code.length(), TokenRole.PLAIN)), false, null);
    }

    /**
     * Tells whether the check found the code invalid.
     *
     * @return {@code true} if a check ran and reported a problem
     */
    public boolean invalid() {
        return this.problem != null;
    }
}
