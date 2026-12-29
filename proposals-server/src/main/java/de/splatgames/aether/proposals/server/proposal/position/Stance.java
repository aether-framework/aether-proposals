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


package de.splatgames.aether.proposals.server.proposal.position;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;

/**
 * A person's stance on a version of a proposal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Position
 */
public enum Stance {

    /**
     * The person is for it.
     */
    @JsonProperty("support")
    SUPPORT("support"),

    /**
     * The person has a concern that should be answered, but does not block.
     */
    @JsonProperty("concern")
    CONCERN("concern"),

    /**
     * The person objects; a template can refuse a decision while objections are open.
     */
    @JsonProperty("objection")
    OBJECTION("objection");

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
    Stance(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in the database and in JSON.
     *
     * @return for example {@code objection}
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the stance with a stored name.
     *
     * @param code the name
     * @return the stance
     * @throws IllegalArgumentException if the name is unknown
     */
    @NotNull
    public static Stance fromCode(@NotNull final String code) {
        for (final Stance stance : values()) {
            if (stance.code.equals(code)) {
                return stance;
            }
        }
        throw new IllegalArgumentException("Unknown stance " + code);
    }
}
