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

import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The orders a search can ask for with {@code sort:}.
 *
 * <p>Without {@code sort:} a search orders by relevance when it has words, by number when it looks for a number, and
 * by recent activity otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum SortOrder {

    /**
     * Most recent activity first; ties by the higher number.
     */
    RECENT("recent"),

    /**
     * Lowest number first, as an index reads.
     */
    NUMBER("number"),

    /**
     * Most recently decided first; proposals without a decision last, by the higher number.
     */
    DECIDED("decided");

    /**
     * The word after {@code sort:}.
     */
    @NotNull
    private final String word;

    /**
     * Creates a constant.
     *
     * @param word the word after {@code sort:}
     */
    SortOrder(@NotNull final String word) {
        this.word = word;
    }

    /**
     * Returns the word after {@code sort:}.
     *
     * @return the word, such as {@code recent}
     */
    @NotNull
    public String word() {
        return this.word;
    }

    /**
     * Finds the order a word names, ignoring case.
     *
     * @param word the word after {@code sort:}
     * @return the order, empty if the word names none
     * @throws NullPointerException if {@code word} is {@code null}
     */
    @NotNull
    public static Optional<SortOrder> find(@NotNull final String word) {
        final String lower = word.toLowerCase(Locale.ROOT);
        for (final SortOrder order : values()) {
            if (order.word.equals(lower)) {
                return Optional.of(order);
            }
        }
        return Optional.empty();
    }
}
