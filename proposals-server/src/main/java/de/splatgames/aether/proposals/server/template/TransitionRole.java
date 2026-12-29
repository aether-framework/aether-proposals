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

/**
 * Who may make a transition, as a role relative to the project and the proposal.
 *
 * <p>A person can hold several roles at once; a transition is allowed when the person holds any of the roles it names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TransitionDefinition
 */
public enum TransitionRole {

    /**
     * The owner of the project.
     */
    @JsonProperty("owner")
    OWNER,

    /**
     * One of the authors of the proposal.
     */
    @JsonProperty("author")
    AUTHOR,

    /**
     * One of the deciders of the project.
     */
    @JsonProperty("decider")
    DECIDER,

    /**
     * Anyone who may take part in the project at all.
     */
    @JsonProperty("participant")
    PARTICIPANT
}
