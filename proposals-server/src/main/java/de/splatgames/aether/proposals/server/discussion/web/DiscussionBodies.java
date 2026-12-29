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

package de.splatgames.aether.proposals.server.discussion.web;

import de.splatgames.aether.proposals.server.discussion.DiscussionKind;
import de.splatgames.aether.proposals.server.discussion.DiscussionPhase;
import de.splatgames.aether.proposals.server.discussion.anchor.AnchorPosition;
import de.splatgames.aether.proposals.server.discussion.concern.Addressed;
import de.splatgames.aether.proposals.server.discussion.concern.Concern;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionAnswer;
import de.splatgames.aether.proposals.server.discussion.post.ModerationEntry;
import de.splatgames.aether.proposals.server.discussion.post.PostKind;
import de.splatgames.aether.proposals.server.discussion.post.PostVersion;
import de.splatgames.aether.proposals.server.discussion.read.ReadMarker;
import de.splatgames.aether.proposals.server.discussion.review.ReviewExtension;
import de.splatgames.aether.proposals.server.discussion.review.ReviewRound;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the discussion API.
 *
 * <p>The class only groups the records; every record is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DiscussionBodies {

    /**
     * Not to be created: the class only groups records.
     */
    private DiscussionBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A new general topic.
     *
     * @param title its title
     * @param body  its first post, as Markdown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewTopic", description = "A general topic: a discussion before or without a proposal. It opens "
            + "with a title and a first post.")
    public record NewTopicBody(
            @Schema(description = "The title, 1 to 200 characters.", example = "Should XINI support includes?",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String title,
            @Schema(description = "The first post, as Markdown, at most 100,000 characters.",
                    example = "Several projects split their configuration...",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String body) {
    }

    /**
     * Resolving a topic or opening it again.
     *
     * @param resolved {@code true} to resolve, {@code false} to open again
     * @param note     a closing line, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TopicResolution", description = "Resolves a topic or opens it again.")
    public record ResolveTopicBody(
            @Schema(description = "True to resolve, false to open again.", requiredMode =
                    Schema.RequiredMode.REQUIRED) @Nullable Boolean resolved,
            @Schema(description = "A closing line, at most 2,000 characters.", example = "Answered by XIP-0009.")
            @Nullable String note) {
    }

    /**
     * Turning a topic into a proposal.
     *
     * @param title the proposal's title, or {@code null} for the topic's title
     * @param group the proposal's group key, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Promotion", description = "Turns a topic into a proposal. The proposal's discussion links back to "
            + "the topic, which takes no new posts afterwards.")
    public record PromoteBody(
            @Schema(description = "The proposal's title; left out, the topic's title.", example = "Includes")
            @Nullable String title,
            @Schema(description = "The key of one of the template's groups.", example = "bonsai")
            @Nullable String group) {
    }

    /**
     * A topic that became a proposal.
     *
     * @param proposal the number of the new proposal
     * @param topic    the topic, now linked to it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Promoted", description = "The proposal a topic became, and the topic.")
    public record PromotedView(
            @Schema(description = "The number of the new proposal.", example = "9") int proposal,
            @Schema(description = "The topic, now linked to the proposal.") @NotNull DiscussionView topic) {
    }

    /**
     * How a topic was resolved.
     *
     * @param at   when
     * @param by   who resolved it, and whether an agent did it for them
     * @param note the closing line; may be empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TopicResolved", description = "How a topic was resolved.")
    public record ResolutionView(
            @Schema(description = "When.") @NotNull Instant at,
            @Schema(description = "Who resolved it, and whether an agent did it for them.") @NotNull Actor by,
            @Schema(description = "The closing line; may be empty.") @NotNull String note) {
    }

    /**
     * One resolve or reopen of a topic.
     *
     * @param seq      the number of the line, from 1
     * @param resolved {@code true} if the topic was resolved, {@code false} if it was opened again
     * @param at       when
     * @param by       who did it, and whether an agent did it for them
     * @param note     the note; may be empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TopicResolutionLine", description = "One resolve or reopen of a topic, never changed afterwards.")
    public record ResolutionLineView(
            @Schema(description = "The number of the line, from 1.", example = "1") int seq,
            @Schema(description = "True if the topic was resolved, false if it was opened again.") boolean resolved,
            @Schema(description = "When.") @NotNull Instant at,
            @Schema(description = "Who did it, and whether an agent did it for them.") @NotNull Actor by,
            @Schema(description = "The note; may be empty.") @NotNull String note) {
    }

    /**
     * A discussion.
     *
     * @param number     its number, shared by topics and proposal discussions
     * @param kind       a general topic or the discussion of a proposal
     * @param title      the topic's title, {@code null} for a proposal discussion
     * @param proposal   the proposal's number, {@code null} for a topic
     * @param phase      where a proposal discussion stands with respect to its decisions
     * @param lastSeq    the number of the newest post; 0 if there is none
     * @param resolution how a topic was resolved, {@code null} while open
     * @param promotedTo the number of the proposal a topic became, or {@code null}
     * @param origin     the number of the topic a proposal discussion grew out of, or {@code null}
     * @param createdAt  when it was opened
     * @param createdBy  who opened it
     * @param pinned     the numbers of the posts pinned on top: the announcement of the open review round, then the
     *                   decision posts, newest first
     * @param reviews    the review rounds, oldest first; empty for a topic
     * @param decisions  the decisions, oldest first; empty for a topic
     * @param read       what the asker has read, {@code null} without a sign-in
     * @param mayPost    whether the asker may post here now: signed in, not added to the project only as a reader,
     *                   and the discussion neither closed nor turned into a proposal
     * @param mayResolve whether the asker may resolve this topic or open it again: its creator or a moderator who may
     *                   post; always {@code false} for a proposal discussion
     * @param mayPromote whether the asker may turn this topic into a proposal now: allowed to resolve it, allowed to
     *                   create proposals, and the topic not promoted yet; always {@code false} for a proposal
     *                   discussion
     * @param mayModerate whether the asker moderates the discussion: hides posts and shows hidden ones again
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Discussion", description = "A general topic or the discussion of a proposal, with its pinned "
            + "posts, review rounds and decisions.")
    public record DiscussionView(
            @Schema(description = "The number, shared by topics and proposal discussions.", example = "12") int number,
            @Schema(description = "A general topic or the discussion of a proposal.") @NotNull DiscussionKind kind,
            @Schema(description = "The topic's title; null for a proposal discussion.") @Nullable String title,
            @Schema(description = "The proposal's number; null for a topic.", example = "4") @Nullable Integer proposal,
            @Schema(description = "open, decided (posts after it are marked) or closed (no new posts).")
            @NotNull DiscussionPhase phase,
            @Schema(description = "The number of the newest post; 0 if there is none.", example = "17") int lastSeq,
            @Schema(description = "How a topic was resolved; null while open.") @Nullable ResolutionView resolution,
            @Schema(description = "The proposal a topic became; null if none.") @Nullable Integer promotedTo,
            @Schema(description = "The topic a proposal discussion grew out of; null if none.")
            @Nullable Integer origin,
            @Schema(description = "When it was opened.") @NotNull Instant createdAt,
            @Schema(description = "Who opened it.") @NotNull Actor createdBy,
            @Schema(description = "Posts pinned on top: the open review round's announcement, then the decisions, "
                    + "newest first.") @NotNull List<Integer> pinned,
            @Schema(description = "The review rounds, oldest first.") @NotNull List<ReviewRoundView> reviews,
            @Schema(description = "The decisions, oldest first.") @NotNull List<DecisionView> decisions,
            @Schema(description = "What the asker has read; null without a sign-in.") @Nullable ReadMarker read,
            @Schema(description = "Whether the asker may post here now, so that a client offers the composer only to "
                    + "those who may use it: signed in, not added to the project only as a reader, and the "
                    + "discussion neither closed nor turned into a proposal.") boolean mayPost,
            @Schema(description = "Whether the asker may resolve this topic or open it again: its creator or a "
                    + "moderator. Always false for a proposal discussion.") boolean mayResolve,
            @Schema(description = "Whether the asker may turn this topic into a proposal now: allowed to resolve it, "
                    + "allowed to create proposals, and the topic not promoted yet. Always false for a proposal "
                    + "discussion.") boolean mayPromote,
            @Schema(description = "Whether the asker moderates the discussion: hides posts and shows hidden ones "
                    + "again.") boolean mayModerate) {
    }

    /**
     * A page of topics.
     *
     * @param items      the topics, highest number first
     * @param nextCursor the cursor of the next page, or {@code null} on the last page
     * @param next       the link of the next page, or {@code null} on the last page
     * @param mayOpen    whether the asker may open a topic in the project: signed in and not added only as a reader
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TopicPage", description = "A page of general topics, highest number first.")
    public record TopicPageView(
            @Schema(description = "The topics.") @NotNull List<DiscussionView> items,
            @Schema(description = "The cursor of the next page; null on the last page.") @Nullable String nextCursor,
            @Schema(description = "The link of the next page; null on the last page.") @Nullable String next,
            @Schema(description = "Whether the asker may open a topic in the project, so that a client offers it "
                    + "only to those who may: signed in and not added to the project only as a reader.")
            boolean mayOpen) {
    }

    /**
     * A quote in a new post.
     *
     * @param section  the key of the section
     * @param revision the version quoted from
     * @param text     the quoted words
     * @param start    where the client saw them start in the section text, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewQuote", description = "A passage of the proposal a post quotes. The words must be in the "
            + "section of that version; white space may differ.")
    public record QuoteBody(
            @Schema(description = "The key of the section.", example = "design",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String section,
            @Schema(description = "The version quoted from.", example = "3",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Integer revision,
            @Schema(description = "The quoted words, at most 5,000 characters.", example = "Attribute names are "
                    + "case-sensitive.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String text,
            @Schema(description = "Where the words start in the section text, in UTF-16 units; picks among several "
                    + "places with the same words.", example = "120") @Nullable Integer start) {
    }

    /**
     * What a new post quotes of an earlier post of the same discussion.
     *
     * @param seq     the number of the quoted post
     * @param excerpt the words picked from it, or {@code null} to quote the whole post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "QuotedPostRequest", description = "An earlier post of the same discussion to quote: the whole "
            + "post, or words picked from its newest wording. The words are copied into the new post and stay as "
            + "they were when the quoted post is edited later.")
    public record QuotedPostBody(
            @Schema(description = "The number of the quoted post.", example = "4",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Integer seq,
            @Schema(description = "Words picked from the quoted post's newest wording, at most 5,000 characters; "
                    + "differences in white space do not count. Leave it out to quote the whole post.",
                    example = "Attribute names should stay case-sensitive.") @Nullable String excerpt) {
    }

    /**
     * A new post.
     *
     * @param body       the words, as Markdown
     * @param replyTo    the post it answers, or {@code null}
     * @param quote      the passage it quotes, or {@code null}
     * @param concern    whether it raises a concern, {@code null} for no
     * @param quotedPost the earlier post it quotes, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewPost", description = "A new post. Replies are one level deep: a reply to a reply answers its "
            + "post. Passage quotes and concerns belong to proposal discussions; any post may quote an earlier post "
            + "of its discussion, which tells that post's author.")
    public record NewPostBody(
            @Schema(description = "The words, as Markdown, at most 100,000 characters. Raw HTML shows as text; "
                    + "@username mentions are announced.", example = "I'd rather keep names case-insensitive.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String body,
            @Schema(description = "The number of the post it answers.", example = "3") @Nullable Integer replyTo,
            @Schema(description = "The passage of the proposal it quotes.") @Nullable QuoteBody quote,
            @Schema(description = "Whether it raises a concern a decision must answer.") @Nullable Boolean concern,
            @Schema(description = "The earlier post of the discussion it quotes.")
            @Nullable QuotedPostBody quotedPost) {
    }

    /**
     * An edit of a post.
     *
     * @param body    the new words
     * @param version the wording the edit started from
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PostEdit", description = "A new wording of a post. The earlier wording is kept.")
    public record EditPostBody(
            @Schema(description = "The new words, as Markdown.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String body,
            @Schema(description = "The number of the wording the edit started from.", example = "1",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Integer version) {
    }

    /**
     * A reason.
     *
     * @param reason why
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Reason", description = "Why a moderator hides or restores a post.")
    public record ReasonBody(
            @Schema(description = "Why, at most 2,000 characters; required for hiding.", example = "Personal attack")
            @Nullable String reason) {
    }

    /**
     * Resolving a concern.
     *
     * @param revision the version that settled it, or {@code null}
     * @param note     a closing line, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ConcernResolution", description = "The raiser resolves their concern, optionally naming the "
            + "version that settled it.")
    public record ResolveConcernBody(
            @Schema(description = "The version that settled it.", example = "4") @Nullable Integer revision,
            @Schema(description = "A closing line, at most 2,000 characters.") @Nullable String note) {
    }

    /**
     * Marking a post as answered in a version.
     *
     * @param revision the version that answers it
     * @param note     what changed, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Addressing", description = "An author marks a post as answered in a version.")
    public record AddressBody(
            @Schema(description = "The version that answers it.", example = "4",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Integer revision,
            @Schema(description = "What changed, at most 2,000 characters.") @Nullable String note) {
    }

    /**
     * Marking a discussion as read.
     *
     * @param upTo the number of the last post read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReadMark", description = "Marks a discussion as read up to a post. A marker only moves forward.")
    public record MarkReadBody(
            @Schema(description = "The number of the last post read.", example = "17",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Integer upTo) {
    }

    /**
     * A quote as it was written and where it stands now.
     *
     * @param section  the key of the section quoted
     * @param revision the version quoted
     * @param text     the quoted words, exactly as that version held them; never changed
     * @param prefix   the text before them in that version
     * @param suffix   the text after them in that version
     * @param position where they stand in the newest version, {@code null} in a discussion without versions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Quote", description = "A quoted passage: the original words, kept forever, and where they stand "
            + "in the newest version (unchanged, moved, changed or outdated).")
    public record QuoteView(
            @Schema(description = "The key of the section quoted.", example = "design") @NotNull String section,
            @Schema(description = "The version quoted.", example = "3") int revision,
            @Schema(description = "The quoted words as that version held them.") @NotNull String text,
            @Schema(description = "Up to 32 characters before them.") @NotNull String prefix,
            @Schema(description = "Up to 32 characters after them.") @NotNull String suffix,
            @Schema(description = "Where they stand in the newest version.") @Nullable AnchorPosition position) {
    }

    /**
     * That a post is hidden.
     *
     * @param at     when
     * @param by     who hid it
     * @param reason why
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PostHidden", description = "The visible trace of a hidden post.")
    public record HiddenView(
            @Schema(description = "When.") @NotNull Instant at,
            @Schema(description = "Who hid it.") @NotNull PersonId by,
            @Schema(description = "Why.") @NotNull String reason) {
    }

    /**
     * What a post quotes of an earlier post, and how that post stands now.
     *
     * @param seq     the number of the quoted post
     * @param author  who wrote the quoted post
     * @param version the wording of the quoted post the words were taken from
     * @param excerpt the quoted words as they were taken; {@code null} when the quoted post is hidden and the asker
     *                may not read it
     * @param changed whether the quoted post was edited since
     * @param hidden  whether a moderator hid the quoted post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "QuotedPost", description = "An earlier post a post quotes. The words stay as they were taken; "
            + "changed tells that the original reads differently now, hidden that a moderator hid it.")
    public record QuotedPostView(
            @Schema(description = "The number of the quoted post.", example = "4") int seq,
            @Schema(description = "Who wrote the quoted post.") @NotNull PersonId author,
            @Schema(description = "The wording the words were taken from.", example = "1") int version,
            @Schema(description = "The quoted words as they were taken; null when the quoted post is hidden and the "
                    + "asker may not read it.") @Nullable String excerpt,
            @Schema(description = "Whether the quoted post was edited since.") boolean changed,
            @Schema(description = "Whether a moderator hid the quoted post.") boolean hidden) {
    }

    /**
     * The words a reply answers: the wording of the answered post that stood when the reply was written.
     *
     * @param version the wording of the answered post the reply answers
     * @param excerpt the start of that wording, at most 300 characters; {@code null} when the answered post is hidden
     *                and the asker may not read it
     * @param changed whether the answered post was edited since
     * @param hidden  whether a moderator hid the answered post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RepliedWording", description = "The words a reply answers, as they stood when the reply was "
            + "written. An edit of the answered post leaves them as they were; changed tells that the answered post "
            + "reads differently now, hidden that a moderator hid it.")
    public record RepliedView(
            @Schema(description = "The wording of the answered post the reply answers.", example = "1") int version,
            @Schema(description = "The start of that wording, at most 300 characters; null when the answered post is "
                    + "hidden and the asker may not read it.") @Nullable String excerpt,
            @Schema(description = "Whether the answered post was edited since.") boolean changed,
            @Schema(description = "Whether a moderator hid the answered post.") boolean hidden) {
    }

    /**
     * A post.
     *
     * @param seq           its number within the discussion
     * @param kind          comment, review announcement or decision
     * @param replyTo       the top-level post it answers, or {@code null}
     * @param author        who wrote it, and whether through an agent
     * @param body          the newest wording as Markdown; {@code null} for a hidden post the asker may not read
     * @param html          the newest wording as safe HTML; {@code null} when the body is or cannot be rendered
     * @param version       the number of the newest wording
     * @param createdAt     when it was written
     * @param editedAt      when it was last edited, or {@code null}
     * @param afterDecision whether it was written after the discussion's decision
     * @param quote         the passage it quotes, or {@code null}
     * @param concern       the concern it raises, or {@code null}
     * @param addressed     an author's mark that a version answers it, or {@code null}
     * @param hidden        that a moderator hid it, or {@code null}
     * @param replies       how many replies it has; 0 for a reply
     * @param quotedPost    the earlier post it quotes, or {@code null}
     * @param replied       the words it answers, for a reply; {@code null} for a top-level post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Post", description = "A post in its newest wording. A hidden post keeps its words; they are shown "
            + "only to its author and the moderators, everybody sees the trace.")
    public record PostView(
            @Schema(description = "Its number within the discussion.", example = "5") int seq,
            @Schema(description = "comment, review (announcement of a round) or decision.") @NotNull PostKind kind,
            @Schema(description = "The top-level post it answers.") @Nullable Integer replyTo,
            @Schema(description = "Who wrote it.") @NotNull Actor author,
            @Schema(description = "The newest wording as Markdown; null for a hidden post the asker may not read.")
            @Nullable String body,
            @Schema(description = "The newest wording as safe HTML.") @Nullable String html,
            @Schema(description = "The number of the newest wording.", example = "2") int version,
            @Schema(description = "When it was written.") @NotNull Instant createdAt,
            @Schema(description = "When it was last edited.") @Nullable Instant editedAt,
            @Schema(description = "Whether it was written after the discussion's decision.") boolean afterDecision,
            @Schema(description = "The passage it quotes.") @Nullable QuoteView quote,
            @Schema(description = "The concern it raises.") @Nullable Concern concern,
            @Schema(description = "That a version answers it.") @Nullable Addressed addressed,
            @Schema(description = "That a moderator hid it.") @Nullable HiddenView hidden,
            @Schema(description = "How many replies it has.") int replies,
            @Schema(description = "The earlier post it quotes.") @Nullable QuotedPostView quotedPost,
            @Schema(description = "The words it answers, as they stood when it was written; null for a top-level "
                    + "post.") @Nullable RepliedView replied) {
    }

    /**
     * A page of posts.
     *
     * @param items      the posts, in the order they were written
     * @param nextCursor the cursor of the next page, or {@code null} on the last page
     * @param next       the link of the next page, or {@code null} on the last page
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PostPage", description = "A page of posts in the order they were written. Posts are numbered "
            + "without gaps and never deleted, so a page continues exactly where the previous one ended.")
    public record PostPageView(
            @Schema(description = "The posts.") @NotNull List<PostView> items,
            @Schema(description = "The cursor of the next page; null on the last page.") @Nullable String nextCursor,
            @Schema(description = "The link of the next page; null on the last page.") @Nullable String next) {
    }

    /**
     * Every wording of a post, its moderation trace and its "answered in version" marks.
     *
     * @param post       the post
     * @param versions   every wording, oldest first
     * @param moderation every moderation line, oldest first
     * @param addressed  every "answered in version" mark, oldest first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PostHistory", description = "Every wording of a post, none ever lost, its moderation trace and "
            + "every \"answered in version\" mark.")
    public record HistoryView(
            @Schema(description = "The post.") @NotNull PostView post,
            @Schema(description = "Every wording, oldest first.") @NotNull List<PostVersion> versions,
            @Schema(description = "Every moderation line, oldest first.") @NotNull List<ModerationEntry> moderation,
            @Schema(description = "Every \"answered in version\" mark with its note, oldest first; the post shows "
                    + "the newest.") @NotNull List<Addressed> addressed) {
    }

    /**
     * Extending a review round.
     *
     * @param endsOn the new last day
     * @param reason why
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReviewExtension", description = "Moves the last day of the open round later; the trail keeps a "
            + "line.")
    public record ExtendReviewBody(
            @Schema(description = "The new last day.", example = "2027-01-22",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable LocalDate endsOn,
            @Schema(description = "Why, at most 2,000 characters.", example = "Holidays",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String reason) {
    }

    /**
     * A review round.
     *
     * @param round      its number
     * @param post       the number of its announcement post, or {@code null} for a round that opened with the state
     * @param revision   the version under review, or {@code null} when nothing was published yet
     * @param openedAt   when it was opened
     * @param openedBy   who opened it, and whether an agent did it for them
     * @param endsOn     its last day
     * @param endsAt     the moment the minimum review time runs out, or {@code null} for a closed round or a state
     *                   without one
     * @param closed     whether it is over
     * @param extensions every extension, oldest first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReviewRound", description = "A review round. It opens when the proposal enters a review state and "
            + "closes when it leaves; its end is the template's minimum review time, moved by its extensions.")
    public record ReviewRoundView(
            @Schema(description = "Its number.", example = "1") int round,
            @Schema(description = "The number of its announcement post; only rounds opened by hand in older "
                    + "versions have one.", example = "6") @Nullable Integer post,
            @Schema(description = "The version under review when it opened; absent while nothing is published.",
                    example = "4") @Nullable Integer revision,
            @Schema(description = "When it was opened.") @NotNull Instant openedAt,
            @Schema(description = "Who opened it, by moving the proposal to review, and whether an agent did it for "
                    + "them.") @NotNull Actor openedBy,
            @Schema(description = "Its last day, in the server's time zone.", example = "2027-01-15")
            @NotNull LocalDate endsOn,
            @Schema(description = "The moment the minimum review time runs out and a decision may be made; absent "
                    + "for a closed round and where the state has no minimum review time.") @Nullable Instant endsAt,
            @Schema(description = "Whether it is over.") boolean closed,
            @Schema(description = "Every extension, oldest first.") @NotNull List<ReviewExtension> extensions) {

        /**
         * Builds the view of a round.
         *
         * @param round the round
         * @return the view
         * @throws NullPointerException if {@code round} is {@code null}
         */
        @NotNull
        public static ReviewRoundView of(@NotNull final ReviewRound round) {
            return new ReviewRoundView(round.round(), round.postSeq(), round.revision(), round.openedAt(),
                    round.openedBy(), round.endsOn(), round.endsAt(), round.closed(), round.extensions());
        }
    }

    /**
     * One answer of a decision request.
     *
     * @param post   the concern post answered, or {@code null}
     * @param person the person whose held position is answered, or {@code null}
     * @param answer the answer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DecisionAnswerInput", description = "An answer to a concern post or to a person's held concern "
            + "or objection; exactly one of post and person.")
    public record AnswerBody(
            @Schema(description = "The concern post answered.", example = "5") @Nullable Integer post,
            @Schema(description = "The person whose position is answered.") @Nullable PersonId person,
            @Schema(description = "The answer.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String answer) {
    }

    /**
     * A decision.
     *
     * @param from     the state the decider saw
     * @param to       the state the decision moves to
     * @param revision the version decided on
     * @param reason   why, or {@code null} where the template asks for no note on the move
     * @param answers  the answers, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewDecision", description = "Decides a proposal: moves it to another state and writes the "
            + "decision post, together or not at all. Every open concern post needs an answer; one an author marked "
            + "as answered takes the author's note unless the decider answers it.")
    public record DecisionBody(
            @Schema(description = "The state the decider saw.", example = "review",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String from,
            @Schema(description = "The state to move to.", example = "accepted",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String to,
            @Schema(description = "The version decided on; the newest.", example = "4",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Integer revision,
            @Schema(description = "Why; required where the template asks for a note on the move, otherwise it may "
                    + "be left out or empty.") @Nullable String reason,
            @Schema(description = "The answers to concern posts and held positions.") @Nullable List<AnswerBody>
                    answers) {
    }

    /**
     * A decision as it was made.
     *
     * @param post      the number of the decision post
     * @param trailSeq  the number of the trail line of its state change
     * @param decidedAt when
     * @param decidedBy who
     * @param from      the state before
     * @param to        the state after
     * @param revision  the version decided on
     * @param reviewed  what was reviewed
     * @param outcome   the outcome: the name of the state after
     * @param reason    why; {@code null} if the decision post is hidden and the reader may not read it
     * @param answers   the objections weighed and their answers; empty if the reason is left out
     * @param hidden    whether a moderator hid the decision post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Decision", description = "A decision in its fixed shape. It never changes.")
    public record DecisionView(
            @Schema(description = "The number of the decision post.", example = "18") int post,
            @Schema(description = "The number of the trail line.", example = "7") int trailSeq,
            @Schema(description = "When.") @NotNull Instant decidedAt,
            @Schema(description = "Who decided.") @NotNull Actor decidedBy,
            @Schema(description = "The state before.", example = "review") @NotNull String from,
            @Schema(description = "The state after.", example = "accepted") @NotNull String to,
            @Schema(description = "The version decided on.", example = "4") int revision,
            @Schema(description = "What was reviewed: the title as of that version.") @NotNull String reviewed,
            @Schema(description = "The outcome: the name of the state after.", example = "Accepted")
            @NotNull String outcome,
            @Schema(description = "Why; null if a moderator hid the decision post and the reader is neither its author "
                    + "nor a moderator.") @Nullable String reason,
            @Schema(description = "The objections weighed and their answers; empty when the reason is left out.")
            @NotNull List<DecisionAnswer> answers,
            @Schema(description = "Whether a moderator hid the decision post. The decision itself stays in force.")
            boolean hidden) {
    }
}
