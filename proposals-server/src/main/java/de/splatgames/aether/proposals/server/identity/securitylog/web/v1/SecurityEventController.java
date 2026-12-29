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

package de.splatgames.aether.proposals.server.identity.securitylog.web.v1;

import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvent;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.PageLinks;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reads the security log: all of it for administrators, the own entries for everyone.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Security log", description = "What happened to accounts and to the instance's security.")
@RestController
public class SecurityEventController {

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Names the signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Creates the controller.
     *
     * @param events  the security log
     * @param current names the signed-in account
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecurityEventController(@NotNull final SecurityEvents events, @NotNull final CurrentAccount current) {
        this.events = Objects.requireNonNull(events, "events");
        this.current = Objects.requireNonNull(current, "current");
    }

    /**
     * Returns a page of the whole log, newest first.
     *
     * @param account only entries about this username
     * @param kind    only entries of this kind
     * @param cursor  where the page starts: the cursor the previous page named
     * @param limit   the most entries
     * @return the page
     */
    @NotNull
    @Operation(summary = "Reads the security log", description = "Newest first, a page at a time; for "
            + "administrators.")
    @ApiResponse(responseCode = "200", description = "A page of entries.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator. The account must first set a "
            + "sign-in method (sign-in-method-required) or a second factor (second-factor-required) while it has "
            + "none.")
    @ApiResponse(responseCode = "422", description = "The limit is outside 1 to 200, or the cursor is not one a "
            + "page named.")
    @GetMapping(path = "/api/v1/security-events", produces = MediaType.APPLICATION_JSON_VALUE)
    public EventPage all(@Nullable @Parameter(description = "Only entries whose actor or subject has this username.")
                         @RequestParam(name = "account", required = false) final String account,
                         @Nullable @Parameter(description = "Only entries of this kind.")
                         @RequestParam(name = "kind", required = false) final SecurityEventKind kind,
                         @Nullable @Parameter(description = "Where the page starts: the cursor the previous page "
                                 + "named. Left out, the page starts at the newest entry.")
                         @RequestParam(name = "cursor", required = false) final String cursor,
                         @Parameter(description = "The most entries, 1 to 200.")
                         @RequestParam(name = "limit", defaultValue = "50")
                         final int limit) {
        this.current.requireAdministrator();
        return this.page(account, kind, cursor, limit);
    }

    /**
     * Returns a page of the entries about the signed-in account, newest first.
     *
     * @param cursor where the page starts: the cursor the previous page named
     * @param limit  the most entries
     * @return the page
     */
    @NotNull
    @Operation(summary = "Reads the own security log", description = "The entries whose actor or subject is the "
            + "signed-in account, newest first. Address and user agent are shown only on entries the account itself "
            + "acted on; where another person, or a stranger, acted from is left out.")
    @ApiResponse(responseCode = "200", description = "A page of entries.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "422", description = "The limit is outside 1 to 200, or the cursor is not one a "
            + "page named.")
    @ApiResponse(responseCode = "403", description = "The account must first set a sign-in method "
            + "(sign-in-method-required) or a second factor (second-factor-required).")
    @GetMapping(path = "/api/v1/account/security-events", produces = MediaType.APPLICATION_JSON_VALUE)
    public EventPage own(@Nullable @Parameter(description = "Where the page starts: the cursor the previous page "
                                 + "named. Left out, the page starts at the newest entry.")
                         @RequestParam(name = "cursor", required = false) final String cursor,
                         @Parameter(description = "The most entries, 1 to 200.")
                         @RequestParam(name = "limit", defaultValue = "50")
                         final int limit) {
        final String username = this.current.require().username();
        final EventPage page = this.page(username, null, cursor, limit);
        return new EventPage(page.items().stream().map(event -> event.seenBy(username)).toList(), page.nextCursor(),
                page.next());
    }

    /**
     * Reads a page.
     *
     * @param account only entries about this username, or {@code null}
     * @param kind    only entries of this kind, or {@code null}
     * @param cursor  where the page starts, or {@code null} for the newest entry
     * @param limit   the most entries
     * @return the page
     * @throws ApiException with status 422 if the limit is outside 1 to 200 or the cursor is not one a page named
     */
    @NotNull
    private EventPage page(@Nullable final String account,
                           @Nullable final SecurityEventKind kind,
                           @Nullable final String cursor,
                           final int limit) {
        if (limit < 1 || limit > SecurityEvents.MAX_PAGE) {
            throw ApiException.invalid("The limit " + limit + " is outside 1 to " + SecurityEvents.MAX_PAGE);
        }
        final Long before;
        try {
            before = cursor == null ? null : Long.valueOf(cursor);
        } catch (final NumberFormatException exception) {
            throw ApiException.invalid("The cursor is not one a page of the security log named.");
        }
        final List<SecurityEvent> page = this.events.page(account, kind, before, limit);
        final String next = page.size() == limit ? Long.toString(page.getLast().id()) : null;
        return new EventPage(page, next, PageLinks.next(next));
    }

    /**
     * A page of the security log.
     *
     * @param items      the entries, newest first
     * @param nextCursor the cursor of the next page, or {@code null} if this page was not full
     * @param next       the link of the next page, or {@code null} if this page was not full
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A page of the security log, newest first.")
    public record EventPage(@NotNull @Unmodifiable @Schema(description = "The entries.") List<SecurityEvent> items,
                            @Nullable @Schema(description = "The cursor of the next page; null on the last page.",
                                    nullable = true) String nextCursor,
                            @Nullable @Schema(description = "The link of the next page; null on the last page.",
                                    nullable = true) String next) {

        /**
         * Copies the entries.
         *
         * @throws NullPointerException if {@code items} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EventPage {
            items = List.copyOf(items);
        }
    }
}
