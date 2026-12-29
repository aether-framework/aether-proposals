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

package de.splatgames.aether.proposals.server.notification.web;

import de.splatgames.aether.proposals.server.notification.NotificationLinks;
import de.splatgames.aether.proposals.server.notification.Readers;
import de.splatgames.aether.proposals.server.notification.inbox.Inbox;
import de.splatgames.aether.proposals.server.notification.inbox.InboxEntry;
import de.splatgames.aether.proposals.server.notification.inbox.InboxReason;
import de.splatgames.aether.proposals.server.notification.inbox.InboxPage;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.InboxEntryView;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.InboxPageView;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.MarkedView;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.UnreadCountView;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.PageLinks;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The inbox of the signed-in person.
 *
 * <p>Every answer leaves out entries of projects the person may no longer read; such an entry answers 404 like one
 * that does not exist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Inbox", description = "The signed-in person's notifications: one entry per proposal or topic with news "
        + "about what they watch, were mentioned in or have to know about. Nobody is notified about their own actions, "
        + "and entries of projects the person can no longer read are not shown.")
@RestController
@RequestMapping(path = "/api/v1/notifications/inbox", produces = MediaType.APPLICATION_JSON_VALUE)
public class InboxController {

    /**
     * The answer for an entry that is missing or no longer readable.
     */
    @NotNull
    private static final String MISSING = "There is no such entry, or its project can no longer be read.";

    /**
     * The inbox.
     */
    @NotNull
    private final Inbox inbox;

    /**
     * The read access.
     */
    @NotNull
    private final Readers readers;

    /**
     * Tells who sent the request.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the controller.
     *
     * @param inbox   the inbox
     * @param readers the read access
     * @param actors  tells who sent the request
     * @param clock   the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public InboxController(@NotNull final Inbox inbox, @NotNull final Readers readers,
                           @NotNull final CurrentActor actors, @NotNull final Clock clock) {
        this.inbox = Objects.requireNonNull(inbox, "inbox");
        this.readers = Objects.requireNonNull(readers, "readers");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Lists a page of the inbox.
     *
     * @param limit  the most entries
     * @param cursor where the page starts, or {@code null}
     * @param unread {@code true} for unread entries only
     * @return the page
     */
    @NotNull
    @Operation(summary = "Lists the inbox", description = "Lists the entries, the one with the newest event first. An "
            + "entry that gets news moves to the top.")
    @ApiResponse(responseCode = "200", description = "The page.", content = @Content(schema = @Schema(
            implementation = InboxPageView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "422", description = "The limit is out of range or the cursor is not one a page "
            + "named.")
    @GetMapping
    public InboxPageView list(@Parameter(description = "The most entries on the page, 1 to " + Inbox.PAGE_LIMIT + ".",
                                      example = "50")
                              @RequestParam(name = "limit", defaultValue = "50") final int limit,
                              @Parameter(description = "Where the page starts: the cursor the previous page named.")
                              @RequestParam(name = "cursor", required = false) @Nullable final String cursor,
                              @Parameter(description = "true for unread entries only.")
                              @RequestParam(name = "unread", defaultValue = "false") final boolean unread) {
        final PersonId person = this.person();
        if (limit < 1 || limit > Inbox.PAGE_LIMIT) {
            throw ApiException.invalid("The limit is 1 to " + Inbox.PAGE_LIMIT + ".");
        }
        final InboxPage page;
        try {
            page = this.inbox.page(person, cursor, limit, unread, this.readers.check());
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("The cursor is not one an inbox page named.");
        }
        return new InboxPageView(page.entries().stream().map(InboxController::view).toList(), page.next(),
                PageLinks.next(page.next()));
    }

    /**
     * Counts the unread entries.
     *
     * @return the count
     */
    @NotNull
    @Operation(summary = "Counts unread entries", description = "Counts the unread entries in projects the person "
            + "may read, for a badge.")
    @ApiResponse(responseCode = "200", description = "The count.", content = @Content(schema = @Schema(
            implementation = UnreadCountView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping("/unread-count")
    public UnreadCountView unreadCount() {
        return new UnreadCountView(this.inbox.unread(this.person(), this.readers.check()));
    }

    /**
     * Reads one entry.
     *
     * @param id the entry's id
     * @return the entry
     */
    @NotNull
    @Operation(summary = "Reads an entry", description = "Reads one entry without marking it read.")
    @ApiResponse(responseCode = "200", description = "The entry.", content = @Content(schema = @Schema(
            implementation = InboxEntryView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{id}")
    public InboxEntryView read(@Parameter(description = "The entry's id.") @PathVariable("id") @NotNull final UUID id) {
        return view(this.inbox.find(this.person(), id, this.readers.check())
                .orElseThrow(() -> ApiException.notFound(MISSING)));
    }

    /**
     * Marks an entry read.
     *
     * @param id the entry's id
     * @return the entry afterwards
     */
    @NotNull
    @Operation(summary = "Marks an entry read", description = "Marks the entry read; it also leaves the daily digest. "
            + "Marking a read entry again changes nothing.")
    @ApiResponse(responseCode = "200", description = "The entry.", content = @Content(schema = @Schema(
            implementation = InboxEntryView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @PostMapping("/{id}/read")
    public InboxEntryView markRead(@Parameter(description = "The entry's id.") @PathVariable("id") @NotNull
                                   final UUID id) {
        return view(this.inbox.mark(this.person(), id, true, this.clock.instant(), this.readers.check())
                .orElseThrow(() -> ApiException.notFound(MISSING)));
    }

    /**
     * Marks an entry unread.
     *
     * @param id the entry's id
     * @return the entry afterwards
     */
    @NotNull
    @Operation(summary = "Marks an entry unread", description = "Marks the entry unread again, keeping its count.")
    @ApiResponse(responseCode = "200", description = "The entry.", content = @Content(schema = @Schema(
            implementation = InboxEntryView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @PostMapping("/{id}/unread")
    public InboxEntryView markUnread(@Parameter(description = "The entry's id.") @PathVariable("id") @NotNull
                                     final UUID id) {
        return view(this.inbox.mark(this.person(), id, false, this.clock.instant(), this.readers.check())
                .orElseThrow(() -> ApiException.notFound(MISSING)));
    }

    /**
     * Marks every entry read.
     *
     * @return how many entries were marked
     */
    @NotNull
    @Operation(summary = "Marks everything read", description = "Marks every unread entry read whose newest event "
            + "happened before the request; news that arrives meanwhile stays unread.")
    @ApiResponse(responseCode = "200", description = "How many entries were marked.", content = @Content(schema =
            @Schema(implementation = MarkedView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @PostMapping("/read-all")
    public MarkedView markAllRead() {
        return new MarkedView(this.inbox.markAllRead(this.person(), this.clock.instant()));
    }

    /**
     * Returns the signed-in person.
     *
     * @return the person
     * @throws ApiException with status 401 if nobody is signed in
     */
    @NotNull
    private PersonId person() {
        return this.actors.current().orElseThrow(() -> ApiException.unauthorized("Nobody is signed in.")).person();
    }

    /**
     * Turns an entry into its body.
     *
     * @param entry the entry
     * @return the body
     */
    @NotNull
    private static InboxEntryView view(@NotNull final InboxEntry entry) {
        return new InboxEntryView(entry.id(), entry.project(), entry.projectName(), entry.discussion(),
                entry.proposal(), entry.label(), entry.title(), entry.reason().code(), entry.posts(),
                entry.firstPost(), entry.lastPost(), entry.lastActor().value(), entry.lastActorName(),
                entry.lastAgent(), entry.updatedAt(), entry.readAt(), entry.unread(), link(entry), entry.replyToYou(),
                entry.excerpt(), entry.from(), entry.to(), entry.version(), entry.concern());
    }

    /**
     * Returns where an entry leads in the web application: the first unseen post; the decision's post with its
     * reason for a decision; the proposal for other news about its state; the answered post for an answer; the
     * project for a new member; the project's members for someone who accepted the person's invitation.
     *
     * @param entry the entry
     * @return the path
     */
    @NotNull
    private static String link(@NotNull final InboxEntry entry) {
        if (entry.reason() == InboxReason.MEMBER) {
            return NotificationLinks.project(entry.project());
        }
        if (entry.reason() == InboxReason.JOINED) {
            return NotificationLinks.members(entry.project());
        }
        if (!entry.reason().linksToPost() && entry.proposal() != null) {
            return NotificationLinks.proposal(entry.project(), entry.proposal());
        }
        return NotificationLinks.post(entry.project(), entry.discussion(), entry.proposal(), entry.firstPost());
    }
}
