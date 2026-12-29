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
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A page of search results.
 *
 * @param items      the proposals found on this page, best first
 * @param total      how many proposals match in all
 * @param nextCursor the cursor of the next page, or {@code null} on the last
 * @param next       the link of the next page, or {@code null} on the last; filled in by the web layer, which
 *                   knows the request
 * @param understood the parts of the search as the server understood them, in the order typed
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "SearchPage", description = "A page of search results.")
public record SearchPage(
        @Schema(description = "The proposals found on this page, best first.")
        @NotNull @Unmodifiable List<SearchHit> items,
        @Schema(description = "How many proposals match in all.", example = "111") int total,
        @Schema(description = "The cursor of the next page, or null on the last.") @Nullable String nextCursor,
        @Schema(description = "The link of the next page, or null on the last.") @Nullable String next,
        @Schema(description = "The parts of the search as the server understood them, in the order typed.")
        @NotNull @Unmodifiable List<Understood> understood) {

    /**
     * Copies the lists.
     *
     * @param items      the proposals found
     * @param total      how many match in all
     * @param nextCursor the next page's cursor, or {@code null}
     * @param next       the next page's link, or {@code null}
     * @param understood the parts of the search
     * @throws NullPointerException if a list or an element is {@code null}
     */
    public SearchPage {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        understood = List.copyOf(Objects.requireNonNull(understood, "understood"));
    }

    /**
     * Returns this page with the link of the next page.
     *
     * @param link the link, or {@code null} on the last page
     * @return the page with the link
     */
    @NotNull
    public SearchPage withNext(@Nullable final String link) {
        return new SearchPage(this.items, this.total, this.nextCursor, link, this.understood);
    }
}
