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
 * The kind of value a header field holds. Every value is stored as text; the type decides what text is valid.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FieldDefinition
 */
public enum FieldType {

    /**
     * Free text on one line.
     */
    @JsonProperty("text")
    TEXT,

    /**
     * One of the field's choices, by its exact text.
     */
    @JsonProperty("choice")
    CHOICE,

    /**
     * A person, by the UUID of their identifier.
     */
    @JsonProperty("person")
    PERSON,

    /**
     * A calendar date in ISO form, for example {@code 2026-12-26}.
     */
    @JsonProperty("date")
    DATE,

    /**
     * A version such as {@code 0.2.0}: digits and dots, optionally followed by a hyphen and a label.
     */
    @JsonProperty("version")
    VERSION,

    /**
     * Another proposal of the same project, by its number, for example {@code 7}.
     */
    @JsonProperty("proposal")
    PROPOSAL_LINK
}
