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


package de.splatgames.aether.proposals.server.search;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One part of a search as the server understood it, so the page can show what it searched for.
 *
 * @param kind    what the part is
 * @param key     the filter key, such as {@code is}; for words, phrases and numbers the kind's own name
 * @param value   what it means, resolved for people: state names, the group's name, a username, a number as readers
 *                see it, a word as typed
 * @param negated whether the part leaves proposals out
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "SearchPart", description = "One part of a search as the server understood it.")
public record Understood(
        @Schema(description = "What the part is.") @NotNull Kind kind,
        @Schema(description = "The filter key, such as is; for words, phrases, numbers and ranges the kind itself.",
                example = "is") @NotNull String key,
        @Schema(description = "What it means, resolved for people: state names, a group's name, a username, a "
                + "number as readers see it, or the word as typed.", example = "Review") @NotNull String value,
        @Schema(description = "Whether the part leaves proposals out.") boolean negated) {

    /**
     * Checks the values.
     *
     * @param kind    what the part is
     * @param key     the filter key or the kind's name
     * @param value   what it means
     * @param negated whether it leaves proposals out
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public Understood {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
    }

    /**
     * What a part of a search is.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SearchPartKind", description = "What a part of a search is.")
    public enum Kind {

        /**
         * A word, matched as the start of words.
         */
        @JsonProperty("word")
        WORD,

        /**
         * A quoted phrase, matched as words standing together.
         */
        @JsonProperty("phrase")
        PHRASE,

        /**
         * A number to jump to, then the numbers starting with it.
         */
        @JsonProperty("number")
        NUMBER,

        /**
         * A range of numbers.
         */
        @JsonProperty("range")
        RANGE,

        /**
         * A filter such as {@code is:review}.
         */
        @JsonProperty("filter")
        FILTER,

        /**
         * The order asked for.
         */
        @JsonProperty("sort")
        SORT
    }
}
