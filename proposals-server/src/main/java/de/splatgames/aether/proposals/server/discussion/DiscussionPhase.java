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

package de.splatgames.aether.proposals.server.discussion;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;

/**
 * Where a proposal's discussion stands with respect to its decisions. Topics are always {@link #OPEN}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Discussion
 */
public enum DiscussionPhase {

    /**
     * No decision was posted since the last review round opened (or ever): posts are ordinary.
     */
    @JsonProperty("open")
    OPEN("open"),

    /**
     * A decision was posted and the template keeps the discussion open: later posts are marked "after the decision".
     */
    @JsonProperty("decided")
    DECIDED("decided"),

    /**
     * A decision was posted and the template closes the discussion: it takes no new posts until a new review round
     * opens it again.
     */
    @JsonProperty("closed")
    CLOSED("closed");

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
    DiscussionPhase(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in the database and in JSON.
     *
     * @return {@code open}, {@code decided} or {@code closed}
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the phase with a stored name.
     *
     * @param code the stored name
     * @return the phase
     * @throws IllegalArgumentException if the name is unknown
     */
    @NotNull
    public static DiscussionPhase fromCode(@NotNull final String code) {
        for (final DiscussionPhase phase : values()) {
            if (phase.code.equals(code)) {
                return phase;
            }
        }
        throw new IllegalArgumentException("Unknown discussion phase " + code);
    }
}
