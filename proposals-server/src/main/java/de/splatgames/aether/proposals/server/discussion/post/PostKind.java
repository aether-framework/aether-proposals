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

package de.splatgames.aether.proposals.server.discussion.post;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;

/**
 * What a post is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Post
 */
public enum PostKind {

    /**
     * An ordinary post: a remark, a question, an answer, a concern.
     */
    @JsonProperty("comment")
    COMMENT("comment"),

    /**
     * The announcement of a review round: its fixed facts live in the round, the post holds the covering words.
     */
    @JsonProperty("review")
    REVIEW("review"),

    /**
     * A decision: its fixed shape lives in the decision, the post holds the reason. It never changes.
     */
    @JsonProperty("decision")
    DECISION("decision");

    /**
     * The name in the database and in JSON.
     */
    @NotNull
    private final String code;

    /**
     * Creates a constant.
     *
     * @param code the name in the database and in JSON
     */
    PostKind(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in the database and in JSON.
     *
     * @return {@code comment}, {@code review} or {@code decision}
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the kind with a stored name.
     *
     * @param code the stored name
     * @return the kind
     * @throws IllegalArgumentException if the name is unknown
     */
    @NotNull
    public static PostKind fromCode(@NotNull final String code) {
        for (final PostKind kind : values()) {
            if (kind.code.equals(code)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Unknown post kind " + code);
    }
}
