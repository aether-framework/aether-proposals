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

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the notification endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NotificationBodies {

    /**
     * Not to be created: the class only groups records.
     */
    private NotificationBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * One inbox entry.
     *
     * @param id          the entry's id
     * @param project     the project key
     * @param projectName the project's name
     * @param discussion  the discussion number
     * @param proposal    the proposal number, or {@code null} for a general topic
     * @param label       the proposal's label, or {@code null} for a general topic
     * @param title       the title of the proposal or topic
     * @param reason      the strongest reason among the unseen events
     * @param posts       how many new posts the entry stands for
     * @param firstPost   the first unseen post
     * @param lastPost    the newest post
     * @param lastActor   who acted last
     * @param lastActorName the display name of {@code lastActor}, or {@code null} if the account is gone
     * @param lastAgent   the agent that acted last for {@code lastActor}, or {@code null}
     * @param updatedAt   when the newest event happened
     * @param readAt      when the entry was read, or {@code null}
     * @param unread      whether the entry is unread
     * @param link        the path of the first unseen post in the web application
     * @param replyToYou  whether one of the unseen posts answers a post of the person
     * @param excerpt     the start of the post that gave a mention, quote or concern its reason, else of the newest
     *                    answer to the person, else of the newest post; for news without a post of its own, the note
     *                    that came with it; or {@code null}
     * @param from        the state the proposal was in, for a move, an ask or a decline; the earlier role, for a
     *                    change of role; else {@code null}
     * @param to          the state it moved to or was asked for; for a membership or a joined invitation, the role;
     *                    else {@code null}
     * @param version     the version that answers the person's post, for an answer; else {@code null}
     * @param concern     whether the answered post raised a concern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "InboxEntry", description = "One proposal or topic with news. Events in one discussion fold into "
            + "one entry while it is unread: five posts are one entry with posts 5. Reading it and getting news again "
            + "starts it afresh.")
    public record InboxEntryView(
            @Schema(description = "The entry's id.") @NotNull UUID id,
            @Schema(description = "The project key.", example = "xini") @NotNull String project,
            @Schema(description = "The project's name.", example = "XINI") @NotNull String projectName,
            @Schema(description = "The discussion number.", example = "12") int discussion,
            @Schema(description = "The proposal number; null for a general topic.", example = "4")
            @Nullable Integer proposal,
            @Schema(description = "The proposal's label; null for a general topic.", example = "XIP-0004")
            @Nullable String label,
            @Schema(description = "The title of the proposal or topic.", example = "Includes") @NotNull String title,
            @Schema(description = "Why the person is told. Posts fold into one entry per discussion under their "
                    + "strongest reason, weakest first: activity, concern, quote (one of the person's posts was "
                    + "quoted), mention or decision. News without a post of its own has an entry per kind: request "
                    + "(someone asks the person to change the proposal's state), declined (someone declined the "
                    + "person's ask), moved (the proposal changed state without a decision), granted (a move "
                    + "fulfilled the person's ask), answered (an author marked one of the person's posts as answered "
                    + "in a version), member (someone added the person to the project or changed their role), "
                    + "position (someone took a position on the person's proposal; one entry per person who took "
                    + "one, telling their newest stance) and joined (someone the person invited accepted and is in "
                    + "the project now; one entry per newcomer).",
                    example = "mention") @NotNull String reason,
            @Schema(description = "How many new posts the entry stands for; 0 for news without a new post.",
                    example = "5") int posts,
            @Schema(description = "The first unseen post.", example = "17") int firstPost,
            @Schema(description = "The newest post.", example = "21") int lastPost,
            @Schema(description = "Who acted last.") @NotNull UUID lastActor,
            @Schema(description = "The display name of who acted last, for the person the entry is for to read; "
                    + "null if the account no longer exists.", example = "Max Becker") @Nullable String lastActorName,
            @Schema(description = "The agent that acted last for that person; null for the person.")
            @Nullable String lastAgent,
            @Schema(description = "When the newest event happened.") @NotNull Instant updatedAt,
            @Schema(description = "When the entry was read; null while unread.") @Nullable Instant readAt,
            @Schema(description = "Whether the entry is unread.") boolean unread,
            @Schema(description = "The path of the first unseen post in the web application; for a request, a "
                    + "declined ask, a move or a granted ask, the path of the proposal; for an answer, the path of "
                    + "the answered post; for a new member, the path of the project; for joined, the path of the "
                    + "project's members.",
                    example = "/p/xini/4#post-17") @NotNull String link,
            @Schema(description = "Whether one of the unseen posts answers a post of the person.")
            boolean replyToYou,
            @Schema(description = "The start of the post that gave a mention, quote or concern its reason, else of "
                    + "the newest unseen answer to the person, else of the newest post, on one line, without the "
                    + "lines it quotes and cut after 160 characters; null if that post is "
                    + "hidden or quotes only. For news without a post of its own, the note that came with it: the "
                    + "reason of a move, an ask or a decline, or what changed for an answer.",
                    example = "Yes, nested files work since 0.3.")
            @Nullable String excerpt,
            @Schema(description = "For a move, an ask or a decline, the state the proposal was in; for a change "
                    + "of role, the role the person had; else null.", example = "draft") @Nullable String from,
            @Schema(description = "For a move, an ask or a decline, the state it moved to or was asked for; for a "
                    + "membership, the role the person has now; for someone who accepted the person's invitation "
                    + "(reason joined), the role they joined with; else null.", example = "review")
            @Nullable String to,
            @Schema(description = "For an answer, the version that answers the person's post; else null.",
                    example = "3") @Nullable Integer version,
            @Schema(description = "For an answer, whether the answered post raised a concern.") boolean concern) {
    }

    /**
     * A page of the inbox.
     *
     * @param items      the entries, newest event first
     * @param nextCursor the cursor of the next page, or {@code null} on the last page
     * @param next       the link of the next page, or {@code null} on the last page
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "InboxPage", description = "A page of the inbox, the entry with the newest event first.")
    public record InboxPageView(
            @ArraySchema(schema = @Schema(implementation = InboxEntryView.class)) @NotNull List<InboxEntryView> items,
            @Schema(description = "The cursor of the next page; null on the last page.") @Nullable String nextCursor,
            @Schema(description = "The link of the next page; null on the last page.") @Nullable String next) {
    }

    /**
     * How many entries are unread.
     *
     * @param unread the number
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UnreadCount", description = "How many inbox entries are unread, in projects the person may read.")
    public record UnreadCountView(@Schema(description = "The number of unread entries.", example = "3") int unread) {
    }

    /**
     * How many entries were marked read.
     *
     * @param marked the number
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MarkedRead", description = "How many entries were marked read.")
    public record MarkedView(@Schema(description = "The number of entries marked read.", example = "7") int marked) {
    }

    /**
     * One watch.
     *
     * @param project   the project key
     * @param projectName the project's name
     * @param target    what is watched: project, proposal or discussion
     * @param number    the proposal or discussion number; 0 for the project
     * @param label     the proposal's label, or {@code null} for a project or a topic
     * @param title     the title of the proposal or topic, or {@code null} for a project
     * @param level     all, important or none
     * @param origin    how the watch came about: chosen, authored, posted, mentioned, decided, positioned or member
     * @param createdAt when it began
     * @param updatedAt when it last changed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Subscription", description = "A watch on a project, a proposal or a general topic. The most "
            + "specific watch that covers a post decides: muting a proposal silences it in a watched project.")
    public record SubscriptionView(
            @Schema(description = "The project key.", example = "xini") @NotNull String project,
            @Schema(description = "The project's name.", example = "XINI") @NotNull String projectName,
            @Schema(description = "What is watched: project, proposal or discussion.", example = "proposal")
            @NotNull String target,
            @Schema(description = "The proposal or discussion number; 0 for the project.", example = "4") int number,
            @Schema(description = "The proposal's label; null for a project or a general topic.",
                    example = "XIP-0004") @Nullable String label,
            @Schema(description = "The title of the proposal or general topic; null for a project.",
                    example = "Includes") @Nullable String title,
            @Schema(description = "all: everything; important: mentions and decisions; none: muted.",
                    example = "all") @NotNull String level,
            @Schema(description = "How the watch came about: chosen by the person, or authored, posted, mentioned, "
                    + "decided or positioned for watches that come from taking part, or member for a project the "
                    + "person created, decides or writes in as a member.", example = "posted")
            @NotNull String origin,
            @Schema(description = "When the watch began.") @NotNull Instant createdAt,
            @Schema(description = "When the watch last changed.") @NotNull Instant updatedAt) {
    }

    /**
     * The watch on one item, if any.
     *
     * @param project  the project key
     * @param target   project, proposal or discussion
     * @param number   the proposal or discussion number; 0 for the project
     * @param watching whether there is a watch on exactly this item
     * @param level    the watch's level, or {@code null} without one
     * @param origin   how the watch came about, or {@code null} without one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "WatchState", description = "Whether the person watches exactly this project, proposal or topic. "
            + "Without a watch here, a watch on the project or the proposal may still cover it.")
    public record WatchStateView(
            @Schema(description = "The project key.", example = "xini") @NotNull String project,
            @Schema(description = "project, proposal or discussion.", example = "proposal") @NotNull String target,
            @Schema(description = "The proposal or discussion number; 0 for the project.", example = "4") int number,
            @Schema(description = "Whether there is a watch on exactly this item.") boolean watching,
            @Schema(description = "all, important or none; null without a watch.") @Nullable String level,
            @Schema(description = "How the watch came about; null without a watch.") @Nullable String origin) {
    }

    /**
     * Choosing a watch level.
     *
     * @param level all, important or none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "WatchChoice", description = "Watches an item at a level; none mutes it, also against watches that "
            + "come from taking part.")
    public record WatchBody(
            @Schema(description = "all: everything; important: mentions and decisions; none: muted.", example = "all",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String level) {
    }

    /**
     * Mail settings.
     *
     * @param email                immediate, daily or off
     * @param importantImmediately with daily, whether mentions and decisions still come at once
     * @param language             the language of the mails
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NotificationSettings", description = "How the person gets mail about notifications.")
    public record SettingsView(
            @Schema(description = "immediate: a mail per notification; daily: one digest a day; off: none.",
                    example = "daily") @NotNull String email,
            @Schema(description = "With daily, whether mentions and decisions still come at once.")
            boolean importantImmediately,
            @Schema(description = "The language of the mails, two or three letters.", example = "en")
            @NotNull String language) {
    }

    /**
     * Changing the mail settings.
     *
     * @param email                immediate, daily or off
     * @param importantImmediately with daily, whether mentions and decisions still come at once
     * @param language             the language of the mails
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NotificationSettingsChange", description = "Replaces how the person gets mail about "
            + "notifications.")
    public record SettingsBody(
            @Schema(description = "immediate, daily or off.", example = "daily",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String email,
            @Schema(description = "With daily, whether mentions and decisions still come at once.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Boolean importantImmediately,
            @Schema(description = "The language of the mails, two or three lower-case letters.", example = "de",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String language) {
    }

    /**
     * The state of the personal feed key.
     *
     * @param active    whether the person has a key
     * @param createdAt when the key was made, or {@code null} without one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FeedKey", description = "Whether the person has a personal feed key. The key itself is shown "
            + "only once, when it is made.")
    public record FeedKeyView(
            @Schema(description = "Whether the person has a key.") boolean active,
            @Schema(description = "When the key was made; null without one.") @Nullable Instant createdAt) {
    }

    /**
     * A new personal feed key.
     *
     * @param key       the key; it cannot be shown again
     * @param projects  the address of a project's feed with the key, with {@code {project}} for the project key
     * @param proposals the address of a proposal's feed with the key, with {@code {project}} and {@code {number}}
     * @param createdAt when the key was made
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewFeedKey", description = "A new personal feed key, replacing the old one, whose addresses stop "
            + "working. Keep the addresses secret: they show what the person may read.")
    public record NewFeedKeyView(
            @Schema(description = "The key; it cannot be shown again.") @NotNull String key,
            @Schema(description = "The address of a project's feed, with {project} for the project key; a path "
                    + "alone (resolve it against the server's address) while the instance has no public address.")
            @NotNull String projects,
            @Schema(description = "The address of a proposal's feed, with {project} and {number}; a path alone "
                    + "while the instance has no public address.")
            @NotNull String proposals,
            @Schema(description = "When the key was made.") @NotNull Instant createdAt) {
    }
}
