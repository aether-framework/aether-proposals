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

/**
 * A filter of a search, such as {@code is:review} or {@code -group:kabuki}, as typed.
 *
 * <p>The parser checks that the key is known and that the value has the right form for keys whose values it can
 * check alone ({@code sort}, {@code number}, {@code decided}, {@code by}); state, group and field values are checked
 * against the project's template by the search.
 *
 * @param key     the key in lower case, such as {@code is}
 * @param value   the value without quotes; never empty
 * @param negated whether it was written with a leading {@code -}
 * @param start   where the filter starts in the query, counted in UTF-16 units from 0
 * @param end     where it ends, exclusive
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Filter(@NotNull String key, @NotNull String value, boolean negated, int start, int end) {

    /**
     * Checks the components.
     *
     * @param key     the key in lower case
     * @param value   the value without quotes
     * @param negated whether it was written with a leading {@code -}
     * @param start   where the filter starts in the query
     * @param end     where it ends, exclusive
     * @throws NullPointerException     if {@code key} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the key or the value is empty, or the range is not one
     */
    public Filter {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        if (key.isEmpty() || value.isEmpty()) {
            throw new IllegalArgumentException("A filter has a key and a value");
        }
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("A filter has a range");
        }
    }
}
