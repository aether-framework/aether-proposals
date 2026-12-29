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

package de.splatgames.aether.proposals.server.discussion.concern;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;

/**
 * Where a concern raised in a post stands.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Concern
 */
public enum ConcernState {

    /**
     * Raised and not yet settled; a decision must answer it.
     */
    @JsonProperty("open")
    OPEN("open"),

    /**
     * Resolved by the person who raised it, possibly naming the version that settled it.
     */
    @JsonProperty("resolved")
    RESOLVED("resolved"),

    /**
     * Answered in a decision without the raiser resolving it; the decision gives the reason.
     */
    @JsonProperty("overruled")
    OVERRULED("overruled");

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
    ConcernState(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in the database and in JSON.
     *
     * @return {@code open}, {@code resolved} or {@code overruled}
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the state with a stored name.
     *
     * @param code the stored name
     * @return the state
     * @throws IllegalArgumentException if the name is unknown
     */
    @NotNull
    public static ConcernState fromCode(@NotNull final String code) {
        for (final ConcernState state : values()) {
            if (state.code.equals(code)) {
                return state;
            }
        }
        throw new IllegalArgumentException("Unknown concern state " + code);
    }
}
