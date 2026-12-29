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

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A parsed search query: its words and phrases, its filters, its number ranges and its sort.
 *
 * <p>Every part must hold for a proposal to match: all positive words and phrases (in the title, the header fields or
 * the text), no negated one, every filter and every range. An empty query matches every proposal.
 *
 * @param text    the words and phrases in the order typed
 * @param filters the filters in the order typed, without {@code sort:}
 * @param ranges  the number ranges, from {@code number:} or typed alone
 * @param sort    the order asked for with {@code sort:}, or {@code null} for the default
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryParser
 */
public record SearchQuery(@NotNull @Unmodifiable List<TextTerm> text,
                          @NotNull @Unmodifiable List<Filter> filters,
                          @NotNull @Unmodifiable List<NumberRange> ranges,
                          @Nullable SortOrder sort) {

    /**
     * Copies the lists.
     *
     * @param text    the words and phrases
     * @param filters the filters
     * @param ranges  the number ranges
     * @param sort    the order, or {@code null} for the default
     * @throws NullPointerException if a list or an element is {@code null}
     */
    public SearchQuery {
        text = List.copyOf(Objects.requireNonNull(text, "text"));
        filters = List.copyOf(Objects.requireNonNull(filters, "filters"));
        ranges = List.copyOf(Objects.requireNonNull(ranges, "ranges"));
    }

    /**
     * Returns the term a search jumps to by number: the only word of the query, if it names a number and is neither
     * quoted nor negated.
     *
     * @return the term, or {@code null} if the query is no number search
     */
    @Nullable
    public TextTerm jump() {
        if (this.text.size() != 1) {
            return null;
        }
        final TextTerm only = this.text.getFirst();
        return only.number() != null && !only.phrase() && !only.negated() ? only : null;
    }

    /**
     * Returns the filters with a key.
     *
     * @param key the key in lower case
     * @return the filters in the order typed
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Filter> filters(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.filters.stream().filter(filter -> filter.key().equals(key)).toList();
    }

    /**
     * Tells whether the query is empty.
     *
     * @return {@code true} if it has no word, filter, range or sort
     */
    public boolean isEmpty() {
        return this.text.isEmpty() && this.filters.isEmpty() && this.ranges.isEmpty() && this.sort == null;
    }
}
