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


package de.splatgames.aether.proposals.server.search.query;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A word or a quoted phrase of a search, as typed.
 *
 * <p>A word that looks like a proposal number ({@code 4}, {@code #4}, {@code XIP-0004}) carries that number, so a
 * search for it alone can jump to the proposal; the search decides whether the prefix is the project's.
 *
 * @param text    the word or the phrase without its quotes; never empty
 * @param phrase  whether it was quoted, so its words must stand together in this order
 * @param negated whether it was written with a leading {@code -}, so it must not occur
 * @param number  the proposal number the word names, or {@code null} if it names none
 * @param prefix  the number prefix written before the number ({@code XIP} of {@code XIP-4}), or {@code null}
 * @param start   where the term starts in the query, counted in UTF-16 units from 0
 * @param end     where it ends, exclusive
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TextTerm(@NotNull String text,
                       boolean phrase,
                       boolean negated,
                       @Nullable Integer number,
                       @Nullable String prefix,
                       int start,
                       int end) {

    /**
     * Checks the components.
     *
     * @param text    the word or the phrase
     * @param phrase  whether it was quoted
     * @param negated whether it was written with a leading {@code -}
     * @param number  the number it names, or {@code null}
     * @param prefix  the number prefix written, or {@code null}
     * @param start   where it starts in the query
     * @param end     where it ends, exclusive
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty or the range is not one
     */
    public TextTerm {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            throw new IllegalArgumentException("A term has text");
        }
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("A term has a range");
        }
    }
}
