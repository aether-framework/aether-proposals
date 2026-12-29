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
 * Whether the text of a proposal may change while it is in a state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StateDefinition
 */
public enum TextPolicy {

    /**
     * The authors edit the draft and publish new versions freely.
     */
    @JsonProperty("editable")
    EDITABLE,

    /**
     * The text changes only as visible amendments: every new version must say in its message what it changes.
     */
    @JsonProperty("amendment")
    AMENDMENT,

    /**
     * The text is final: the draft cannot be edited and no version can be published.
     */
    @JsonProperty("frozen")
    FROZEN
}
