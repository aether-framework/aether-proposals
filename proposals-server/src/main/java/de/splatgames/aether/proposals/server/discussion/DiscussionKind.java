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
 * Whether a discussion is a general topic or the discussion of a proposal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Discussion
 */
public enum DiscussionKind {

    /**
     * A general topic with a title: an idea before a proposal exists, a question about the project, anything. It can
     * be resolved, and promoted to a proposal.
     */
    @JsonProperty("topic")
    TOPIC("topic"),

    /**
     * The one discussion of a proposal, opened with the proposal. It carries review rounds, concerns, quotes of the
     * text and the decisions.
     */
    @JsonProperty("proposal")
    PROPOSAL("proposal");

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
    DiscussionKind(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in the database and in JSON.
     *
     * @return {@code topic} or {@code proposal}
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
    public static DiscussionKind fromCode(@NotNull final String code) {
        for (final DiscussionKind kind : values()) {
            if (kind.code.equals(code)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Unknown discussion kind " + code);
    }
}
