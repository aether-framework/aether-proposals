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


package de.splatgames.aether.proposals.server.search.web;

import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.platform.web.PageLinks;
import de.splatgames.aether.proposals.server.search.ProposalSearch;
import de.splatgames.aether.proposals.server.search.SearchCount;
import de.splatgames.aether.proposals.server.search.SearchPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The REST API of search over a project's proposals.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Search", description = "Finds proposals by number, by words of their title, header fields and text, "
        + "and by filters such as is:review, group:core, target:1.0, by:me, decided:2026 and number ranges; saved "
        + "views keep searches under a name.")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}/proposals/search", produces = MediaType.APPLICATION_JSON_VALUE)
public class SearchController {

    /**
     * The syntax, for the descriptions.
     */
    private static final String SYNTAX = "Words match the start of words; \"quoted phrases\" match words standing "
            + "together; a leading - leaves out. Filters: is:<state key, state name, kind, open or decided>, "
            + "group:<group key or name>, by:me or by:<username>, decided:<year or year..year>, number:<n or n..m>, "
            + "<field>:<value> for every header field, and sort:recent|number|decided. A number alone (4, #4, "
            + "XIP-0004) lists that proposal first, then the numbers starting with it. Several filters of one key "
            + "match any of their values; filters of different keys must all hold.";

    /**
     * Runs the searches.
     */
    @NotNull
    private final ProposalSearch search;

    /**
     * Tells who asks.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Creates the controller.
     *
     * @param search runs the searches
     * @param actors tells who asks
     * @throws NullPointerException if an argument is {@code null}
     */
    public SearchController(@NotNull final ProposalSearch search, @NotNull final CurrentActor actors) {
        this.search = Objects.requireNonNull(search, "search");
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * Searches a project's proposals.
     *
     * @param key    the project key
     * @param query  the search
     * @param cursor where the page starts, or {@code null} for the first page
     * @param limit  the most results on the page
     * @return the page
     */
    @NotNull
    @Operation(summary = "Searches proposals", description = "Searches the project's proposals, drafts included, "
            + "and returns a page of results with how many match in all, a snippet around the first match of the "
            + "words, and the parts of the search as understood. " + SYNTAX + " Without words the results are "
            + "ordered by last activity, with words by relevance.")
    @ApiResponse(responseCode = "200", description = "The page.", content = @Content(schema = @Schema(
            implementation = SearchPage.class)))
    @ApiResponse(responseCode = "400", description = "The search names an unknown key or a value the project does "
            + "not know, or is too long (query-invalid, with reason, key, start and end).")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The limit is out of range, or the cursor is not one a page "
            + "named.")
    @GetMapping
    public SearchPage search(@Parameter(description = "The project key.", example = "xini")
                             @PathVariable("key") @NotNull final String key,
                             @Parameter(description = "The search; empty for every proposal.",
                                     example = "is:review group:kabuki pattern")
                             @RequestParam(name = "q", defaultValue = "") @NotNull final String query,
                             @Parameter(description = "Where the page starts: the cursor the previous page named.")
                             @RequestParam(name = "cursor", required = false) @Nullable final String cursor,
                             @Parameter(description = "The most results on the page, 1 to "
                                     + ProposalSearch.MAX_LIMIT + ".", example = "50")
                             @RequestParam(name = "limit", defaultValue = "50") final int limit) {
        final SearchPage page = this.search.search(this.actors.current().orElse(null), key, query, cursor, limit);
        return page.withNext(PageLinks.next(page.nextCursor()));
    }

    /**
     * Counts how many proposals several searches find.
     *
     * @param key     the project key
     * @param queries the searches
     * @return one count per search
     */
    @NotNull
    @Operation(summary = "Counts searches", description = "Counts how many proposals each search finds, for the "
            + "counts beside the views; up to " + ProposalSearch.MAX_COUNTS + " searches in one call. A search "
            + "the project refuses does not fail the others: its count is null and its error says why.")
    @ApiResponse(responseCode = "200", description = "One count per search, in the order asked.",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = SearchCount.class))))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "More than " + ProposalSearch.MAX_COUNTS + " searches.")
    @GetMapping("/counts")
    public List<SearchCount> counts(@Parameter(description = "The project key.", example = "xini")
                                    @PathVariable("key") @NotNull final String key,
                                    @Parameter(description = "The searches, each as its own q parameter.",
                                            example = "is:review")
                                    @RequestParam(name = "q", required = false) @Nullable final List<String> queries) {
        return this.search.counts(this.actors.current().orElse(null), key, queries == null ? List.of() : queries);
    }
}
