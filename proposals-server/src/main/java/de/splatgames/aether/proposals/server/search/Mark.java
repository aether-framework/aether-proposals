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


package de.splatgames.aether.proposals.server.search;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A matched stretch of a text, as offsets into it.
 *
 * @param start where the match starts, in UTF-16 units from 0
 * @param end   where it ends, exclusive
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "SearchMark", description = "A matched stretch of a text, as offsets into it.")
public record Mark(
        @Schema(description = "Where the match starts, in UTF-16 code units from 0.", example = "12") int start,
        @Schema(description = "Where it ends, exclusive.", example = "19") int end) {

    /**
     * Checks the range.
     *
     * @param start where the match starts
     * @param end   where it ends, exclusive
     * @throws IllegalArgumentException if the range is empty or starts below 0
     */
    public Mark {
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("A mark covers at least one character");
        }
    }
}
