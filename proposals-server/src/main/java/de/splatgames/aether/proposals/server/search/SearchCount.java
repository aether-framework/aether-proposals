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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * How many proposals one search finds, for the counts beside the views.
 *
 * @param query the search as asked
 * @param count how many proposals match, or {@code null} if the search is refused
 * @param error why the search is refused, or {@code null} if it is not
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "SearchCount", description = "How many proposals one search finds.")
public record SearchCount(
        @Schema(description = "The search as asked.", example = "is:review") @NotNull String query,
        @Schema(description = "How many proposals match, or null if the search is refused.", example = "12")
        @Nullable Integer count,
        @Schema(description = "Why the search is refused, or null if it is not; a saved view may name a state the "
                + "template no longer has.") @Nullable String error) {

    /**
     * Checks the values.
     *
     * @param query the search
     * @param count how many match, or {@code null}
     * @param error why it is refused, or {@code null}
     * @throws NullPointerException if {@code query} is {@code null}
     */
    public SearchCount {
        Objects.requireNonNull(query, "query");
    }
}
