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


package de.splatgames.aether.proposals.server.template.change;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What a template change does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateChange
 */
public enum ChangeKind {

    /**
     * A section got a new key; its texts move to the new key.
     */
    @JsonProperty("rename-section")
    RENAME_SECTION,

    /**
     * A section was removed; its texts move to the retired part of each proposal.
     */
    @JsonProperty("retire-section")
    RETIRE_SECTION,

    /**
     * A header field got a new key; its values move to the new key.
     */
    @JsonProperty("rename-field")
    RENAME_FIELD,

    /**
     * A header field was removed; its values move to the retired part of each proposal.
     */
    @JsonProperty("retire-field")
    RETIRE_FIELD,

    /**
     * A header field keeps its key but its type or choices changed; every value that does not fit the new definition
     * moves to the retired part of its proposal, and values that still fit stay.
     */
    @JsonProperty("retire-invalid-values")
    RETIRE_INVALID_VALUES,

    /**
     * A group got a new key; proposals in it move along.
     */
    @JsonProperty("rename-group")
    RENAME_GROUP,

    /**
     * A group was removed; proposals in it lose their group, which is kept in their retired part.
     */
    @JsonProperty("retire-group")
    RETIRE_GROUP,

    /**
     * A state got a new key; proposals in it move along, and their decision trail records the move.
     */
    @JsonProperty("rename-state")
    RENAME_STATE;

    /**
     * Tells whether the change gives a new key, so it names a target.
     *
     * @return {@code true} for the renames
     */
    public boolean renames() {
        return this == RENAME_SECTION || this == RENAME_FIELD || this == RENAME_GROUP || this == RENAME_STATE;
    }
}
