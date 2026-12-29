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


package de.splatgames.aether.proposals.server.person;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;

/**
 * Who carried out an action: the person themself, or an agent (through MCP) acting on behalf of that person.
 *
 * <p>An agent may do everything its person may; the kind only makes the agent's actions visible as such in the
 * revisions, the positions and the decision trail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Actor
 */
public enum ActorKind {

    /**
     * The person acted themself.
     */
    @JsonProperty("person")
    PERSON,

    /**
     * An agent acted on behalf of the person.
     */
    @JsonProperty("agent")
    AGENT;

    /**
     * Returns the name stored in the database and sent in JSON.
     *
     * @return {@code person} or {@code agent}
     */
    @NotNull
    public String code() {
        return this == PERSON ? "person" : "agent";
    }

    /**
     * Returns the kind with a stored name.
     *
     * @param code {@code person} or {@code agent}
     * @return the kind
     * @throws IllegalArgumentException if {@code code} is neither
     */
    @NotNull
    public static ActorKind fromCode(@NotNull final String code) {
        return switch (code) {
            case "person" -> PERSON;
            case "agent" -> AGENT;
            default -> throw new IllegalArgumentException("Unknown actor kind " + code);
        };
    }
}
