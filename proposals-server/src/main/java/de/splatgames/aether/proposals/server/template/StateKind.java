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


package de.splatgames.aether.proposals.server.template;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;

/**
 * The fixed meaning of a state, whatever the project calls it.
 *
 * <p>Lists, filters, colors, feeds and agents work on kinds, so they work for every template: a project may call its
 * states "Hold" or "Final Comment Period", and the product still knows that one waits and the other wants feedback
 * now.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StateDefinition
 */
public enum StateKind {

    /**
     * The authors are writing; no decision is asked for yet.
     */
    @JsonProperty("draft")
    DRAFT("draft"),

    /**
     * Feedback is wanted now.
     */
    @JsonProperty("review")
    REVIEW("review"),

    /**
     * Alive, but waiting, for example deferred or returned for revision.
     */
    @JsonProperty("parked")
    PARKED("parked"),

    /**
     * Decided yes, not yet delivered.
     */
    @JsonProperty("accepted")
    ACCEPTED("accepted"),

    /**
     * Done: built and released.
     */
    @JsonProperty("delivered")
    DELIVERED("delivered"),

    /**
     * Ended without delivery: rejected, withdrawn or superseded.
     */
    @JsonProperty("closed")
    CLOSED("closed");

    /**
     * The name in JSON.
     */
    @NotNull
    private final String code;

    /**
     * Creates a constant.
     *
     * @param code the name in JSON
     */
    StateKind(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in JSON.
     *
     * @return for example {@code review}
     */
    @NotNull
    public String code() {
        return this.code;
    }
}
