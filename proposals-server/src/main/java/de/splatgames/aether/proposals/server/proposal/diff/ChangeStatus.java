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


package de.splatgames.aether.proposals.server.proposal.diff;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What happened to a Markdown block, or to a whole section, between two versions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlockChange
 * @see SectionDiff
 */
public enum ChangeStatus {

    /**
     * The same in both versions.
     */
    @JsonProperty("unchanged")
    UNCHANGED,

    /**
     * Only in the newer version.
     */
    @JsonProperty("added")
    ADDED,

    /**
     * Only in the older version.
     */
    @JsonProperty("removed")
    REMOVED,

    /**
     * In both versions, with different text.
     */
    @JsonProperty("changed")
    CHANGED
}
