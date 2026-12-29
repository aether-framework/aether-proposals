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
 * What happens to a proposal's discussion once a decision is posted in it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiscussionRules
 */
public enum AfterDecision {

    /**
     * The discussion stays open; posts written after the decision are marked as such.
     */
    @JsonProperty("open")
    OPEN,

    /**
     * The discussion closes: it refuses new posts until a new review round opens it again. Everything written stays
     * readable.
     */
    @JsonProperty("closed")
    CLOSED
}
