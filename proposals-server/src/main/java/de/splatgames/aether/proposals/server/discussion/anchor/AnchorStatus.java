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

package de.splatgames.aether.proposals.server.discussion.anchor;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What happened to a quoted passage in later versions of the proposal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnchorPosition
 */
public enum AnchorStatus {

    /**
     * The words are unchanged; the changes of each version around them were followed exactly. Readers need no note.
     */
    @JsonProperty("unchanged")
    UNCHANGED,

    /**
     * The words are unchanged, but their surroundings were rewritten or they moved, possibly to another section; they
     * were found again by their exact words and context. A quiet note suits it.
     */
    @JsonProperty("moved")
    MOVED,

    /**
     * The words were changed a little; a passage close to the quote was found where it stood. Readers see the old
     * quote beside the new words and judge whether the change answers the post.
     */
    @JsonProperty("changed")
    CHANGED,

    /**
     * The passage could not be found any more: it was removed or rewritten beyond recognition. The post keeps its
     * original quote and shows it as outdated; nothing vanishes.
     */
    @JsonProperty("outdated")
    OUTDATED
}
