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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A piece of code and its role: the UTF-16 offsets {@code [start, end)} into the code of one block.
 *
 * <p>Offsets count UTF-16 code units, as {@link String#length()} and JavaScript strings do, so the browser can apply
 * the same spans to the same text. A span never splits a surrogate pair; {@link CodeHighlighting} refuses the whole
 * result of a highlighter whose span does.
 *
 * @param start where the piece begins, inclusive, from 0
 * @param end   where the piece ends, exclusive; at least {@code start}
 * @param role  what the piece is
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Highlighting
 */
public record TokenSpan(int start, int end, @NotNull TokenRole role) {

    /**
     * Checks the offsets and the role.
     *
     * @param start where the piece begins, inclusive, from 0
     * @param end   where the piece ends, exclusive; at least {@code start}
     * @param role  what the piece is
     * @throws NullPointerException     if {@code role} is {@code null}
     * @throws IllegalArgumentException if {@code start} is negative or {@code end} is less than {@code start}
     */
    public TokenSpan {
        Objects.requireNonNull(role, "role");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("A span runs from a start of at least 0 to an end not before it, not "
                    + start + " to " + end);
        }
    }
}
