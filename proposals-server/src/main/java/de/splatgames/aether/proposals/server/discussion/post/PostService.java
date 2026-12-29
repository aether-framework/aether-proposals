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

package de.splatgames.aether.proposals.server.discussion.post;

import de.splatgames.aether.proposals.server.discussion.Discussion;
import de.splatgames.aether.proposals.server.discussion.DiscussionAccess;
import de.splatgames.aether.proposals.server.discussion.DiscussionKind;
import de.splatgames.aether.proposals.server.discussion.DiscussionPhase;
import de.splatgames.aether.proposals.server.discussion.DiscussionRepository;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.anchor.Anchor;
import de.splatgames.aether.proposals.server.discussion.anchor.AnchorTracker;
import de.splatgames.aether.proposals.server.discussion.concern.Addressed;
import de.splatgames.aether.proposals.server.discussion.concern.Concern;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvents;
import de.splatgames.aether.proposals.server.discussion.event.Mentions;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes, edits, hides and reads posts.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>No words are lost.</b> An edit keeps the earlier wording as a version; hiding keeps the words and writes a
 *       visible trace with its reason; nothing is ever deleted. The database refuses any other change.</li>
 *   <li>Posts are numbered from 1 per discussion in the order they were written, without gaps, also when people
 *       write at the same time.</li>
 *   <li>Replies are one level deep: a reply to a reply answers that reply's post.</li>
 *   <li>Quotes and concerns belong to the discussion of a proposal; a quote is placed in the named version or
 *       refused.</li>
 *   <li>A closed discussion takes no new posts; a decided one does, marked as written after the decision. Posts of
 *       a closed or promoted discussion are no longer edited, nor is a settled concern: the record stays as it was
 *       decided.</li>
 *   <li>Only the author edits a post, and only the newest wording they saw ({@link ProblemType#VERSION_CONFLICT}
 *       otherwise). A decision post never changes; a hidden post is restored before it is edited.</li>
 *   <li>Every write checks the permission again on the locked project before it writes.</li>
 *   <li>Events are published after the commit.</li>
 * </ul>
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PostService {

    /**
     * The longest post, in characters.
     */
    public static final int BODY_LENGTH = 100_000;

    /**
     * The longest moderation reason, in characters.
     */
    public static final int REASON_LENGTH = 2_000;

    /**
     * The most posts one page holds.
     */
    public static final int PAGE_LIMIT = 200;

    /**
     * Finds discussions and checks permissions.
     */
    @NotNull
    private final DiscussionAccess access;

    /**
     * Stores discussions.
     */
    @NotNull
    private final DiscussionRepository discussions;

    /**
     * Stores posts.
     */
    @NotNull
    private final PostRepository posts;

    /**
     * Finds proposals.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Places quotes.
     */
    @NotNull
    private final AnchorTracker anchors;

    /**
     * Publishes events after the commit.
     */
    @NotNull
    private final DiscussionEvents events;

    /**
     * Runs the writes in transactions.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Runs reads in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service with the application's clock, or UTC without one.
     *
     * @param access       finds discussions and checks permissions
     * @param discussions  stores discussions
     * @param posts        stores posts
     * @param proposals    finds proposals
     * @param anchors      places quotes
     * @param events       publishes events after the commit
     * @param transactions runs the writes in transactions
     * @param snapshot     runs reads in one snapshot
     * @param clock        the application's clock, if any
     */
    @Autowired
    public PostService(@NotNull final DiscussionAccess access,
                       @NotNull final DiscussionRepository discussions,
                       @NotNull final PostRepository posts,
                       @NotNull final ProposalRepository proposals,
                       @NotNull final AnchorTracker anchors,
                       @NotNull final DiscussionEvents events,
                       @NotNull final TransactionTemplate transactions,
                       @NotNull final ReadSnapshot snapshot,
                       @NotNull final ObjectProvider<Clock> clock) {
        this(access, discussions, posts, proposals, anchors, events, transactions, snapshot,
                clock.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Creates the service with a given clock.
     *
     * @param access       finds discussions and checks permissions
     * @param discussions  stores discussions
     * @param posts        stores posts
     * @param proposals    finds proposals
     * @param anchors      places quotes
     * @param events       publishes events after the commit
     * @param transactions runs the writes in transactions
     * @param snapshot     runs reads in one snapshot
     * @param clock        tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public PostService(@NotNull final DiscussionAccess access,
                       @NotNull final DiscussionRepository discussions,
                       @NotNull final PostRepository posts,
                       @NotNull final ProposalRepository proposals,
                       @NotNull final AnchorTracker anchors,
                       @NotNull final DiscussionEvents events,
                       @NotNull final TransactionTemplate transactions,
                       @NotNull final ReadSnapshot snapshot,
                       @NotNull final Clock clock) {
        this.access = Objects.requireNonNull(access, "access");
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.posts = Objects.requireNonNull(posts, "posts");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.anchors = Objects.requireNonNull(anchors, "anchors");
        this.events = Objects.requireNonNull(events, "events");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Writes a post.
     *
     * @param actor  who writes, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param post   what they write
     * @return the stored post
     * @throws NullPointerException if {@code key} or {@code post} is {@code null}
     * @throws ApiException         {@code 404} if the discussion is missing or hidden; {@code 401}/{@code 403} if the
     *                              actor may not post; {@code 409} with {@link ProblemType#DISCUSSION_CLOSED} if it
     *                              is closed or its topic became a proposal; {@code 422} for an empty or too long
     *                              body, a missing reply target, a quote or concern outside a proposal discussion,
     *                              a quote that is not in the named version, or a quoted post that does not exist
     *                              or does not hold the quoted words ({@link ProblemType#QUOTE_NOT_FOUND});
     *                              {@code 403} with {@link ProblemType#POST_HIDDEN} for a quoted post the actor may
     *                              not read
     */
    @NotNull
    public Post create(@Nullable final Actor actor, @NotNull final String key, final int number,
                       @NotNull final NewPost post) {
        Objects.requireNonNull(post, "post");
        final String body = requireBody(post.body());
        this.access.find(actor, key, number, DiscussionAction.POST);
        final Actor author = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(author, key, number, DiscussionAction.POST);
            final Discussion discussion = locked.discussion();
            requireOpen(locked);
            final Post answered = post.replyTo() == null ? null : this.root(discussion, post.replyTo());
            Anchor anchor = null;
            if (post.quote() != null || post.concern()) {
                final Located located = this.located(locked, "Quotes and concerns");
                anchor = post.quote() == null ? null : this.anchors.place(located, post.quote());
            }
            final QuotedPost quoted = post.quotedPost() == null ? null
                    : this.quoted(locked, author, post.quotedPost());
            final Instant now = this.clock.instant();
            final Post stored = new Post(UUID.randomUUID(), discussion.id(), this.discussions.nextSeq(discussion.id()),
                    PostKind.COMMENT, answered == null ? null : answered.seq(), author, body, 1, now, null,
                    discussion.phase() == DiscussionPhase.DECIDED, anchor, post.concern() ? Concern.OPEN : null, null,
                    null, quoted, answered == null ? null : new RepliedWording(answered.author().person(),
                    answered.version(), answered.body(), answered.version(), answered.hidden() != null));
            this.posts.insert(stored);
            this.raise(locked, stored, Set.of());
            return stored;
        }));
    }

    /**
     * Writes a post of a fixed shape on behalf of another write in the same transaction: a review announcement or a
     * decision. The caller has locked the discussion and checked every rule.
     *
     * @param locked the discussion, locked by the caller
     * @param kind   what the post is
     * @param author who writes it
     * @param body   its words
     * @param now    when
     * @return the stored post
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Post insertFixed(@NotNull final ProjectDiscussion locked, @NotNull final PostKind kind,
                            @NotNull final Actor author, @NotNull final String body, @NotNull final Instant now) {
        final Discussion discussion = locked.discussion();
        final Post stored = new Post(UUID.randomUUID(), discussion.id(), this.discussions.nextSeq(discussion.id()),
                kind, null, author, body, 1, now, null,
                kind == PostKind.COMMENT && discussion.phase() == DiscussionPhase.DECIDED, null, null, null, null,
                null, null);
        this.posts.insert(stored);
        this.raise(locked, stored, Set.of());
        return stored;
    }

    /**
     * Edits a post. The earlier wording is kept as a version.
     *
     * @param actor    who edits, or {@code null}
     * @param key      the project key
     * @param number   the discussion number
     * @param seq      the post number
     * @param body     the new words
     * @param expected the number of the wording the actor edited
     * @return the post in its new wording; unchanged if the words are the same
     * @throws NullPointerException if {@code key} or {@code body} is {@code null}
     * @throws ApiException         {@code 404} if the discussion or post is missing or hidden; {@code 401}/{@code 403}
     *                              if the actor may not post or is not the author
     *                              ({@link ProblemType#NOT_THE_AUTHOR}); {@code 409} for a decision post, a settled
     *                              concern, a discussion that takes no posts ({@link ProblemType#DISCUSSION_CLOSED}),
     *                              a hidden post ({@link ProblemType#POST_HIDDEN}) or a newer wording
     *                              ({@link ProblemType#VERSION_CONFLICT}); {@code 422} for an empty or too long body
     */
    @NotNull
    public Post edit(@Nullable final Actor actor, @NotNull final String key, final int number, final int seq,
                     @NotNull final String body, final int expected) {
        final String words = requireBody(body);
        this.access.find(actor, key, number, DiscussionAction.POST);
        final Actor editor = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(editor, key, number, DiscussionAction.POST);
            final Post post = this.posts.lock(locked.discussion().id(), seq).orElseThrow(() -> missing(locked, seq));
            if (!post.author().person().equals(editor.person())) {
                throw ApiException.forbidden(ProblemType.NOT_THE_AUTHOR, "Only the author edits post " + seq);
            }
            if (post.kind() == PostKind.DECISION) {
                throw ApiException.conflict("A decision post never changes; post " + seq + " is one");
            }
            requireOpen(locked);
            if (post.concern() != null && post.concern().state() != ConcernState.OPEN) {
                throw ApiException.conflict("The concern in post " + seq + " is " + post.concern().state().code()
                        + "; its words stay as they were when it was settled");
            }
            if (post.hidden() != null) {
                throw ApiException.conflict(ProblemType.POST_HIDDEN, "Post " + seq + " is hidden; it is restored "
                        + "before it is edited");
            }
            if (post.version() != expected) {
                throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "Post " + seq + " was edited since; its "
                        + "newest wording is version " + post.version()).with("currentVersion", post.version());
            }
            if (post.body().equals(words)) {
                return post;
            }
            final Instant now = this.clock.instant();
            this.posts.edit(post.id(), new PostVersion(post.version() + 1, words, now, editor));
            final Post edited = this.posts.find(locked.discussion().id(), seq).orElseThrow();
            this.mentions(locked, edited, Mentions.in(post.body()));
            return edited;
        }));
    }

    /**
     * Hides a post. Its words are kept; readers see who hid it, when and why.
     *
     * @param actor  who hides, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @param reason why, required
     * @return the hidden post
     * @throws NullPointerException if {@code key} or {@code reason} is {@code null}
     * @throws ApiException         {@code 404} if the discussion or post is missing or hidden from the actor;
     *                              {@code 401}/{@code 403} if the actor may not moderate; {@code 409} for a decision
     *                              post or a post already hidden; {@code 422} for a missing or too long reason
     */
    @NotNull
    public Post hide(@Nullable final Actor actor, @NotNull final String key, final int number, final int seq,
                     @NotNull final String reason) {
        final String why = requireReason(reason, true);
        this.access.find(actor, key, number, DiscussionAction.MODERATE);
        final Actor moderator = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(moderator, key, number, DiscussionAction.MODERATE);
            final Post post = this.posts.lock(locked.discussion().id(), seq).orElseThrow(() -> missing(locked, seq));
            if (post.kind() == PostKind.DECISION) {
                throw ApiException.conflict("A decision is part of the record and is never hidden; post " + seq
                        + " is one");
            }
            if (post.hidden() != null) {
                throw ApiException.conflict(ProblemType.POST_HIDDEN, "Post " + seq + " is already hidden");
            }
            this.posts.hide(post.id(), new ModerationEntry(this.posts.moderation(post.id()).size() + 1,
                    ModerationEntry.Action.HIDDEN, this.clock.instant(), moderator, why));
            return this.posts.find(locked.discussion().id(), seq).orElseThrow();
        }));
    }

    /**
     * Shows a hidden post again.
     *
     * @param actor  who restores, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @param reason why; may be empty
     * @return the visible post
     * @throws NullPointerException if {@code key} or {@code reason} is {@code null}
     * @throws ApiException         {@code 404} if the discussion or post is missing or hidden from the actor;
     *                              {@code 401}/{@code 403} if the actor may not moderate; {@code 409} if the post is
     *                              not hidden; {@code 422} for a too long reason
     */
    @NotNull
    public Post restore(@Nullable final Actor actor, @NotNull final String key, final int number, final int seq,
                        @NotNull final String reason) {
        final String why = requireReason(reason, false);
        this.access.find(actor, key, number, DiscussionAction.MODERATE);
        final Actor moderator = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(moderator, key, number, DiscussionAction.MODERATE);
            final Post post = this.posts.lock(locked.discussion().id(), seq).orElseThrow(() -> missing(locked, seq));
            if (post.hidden() == null) {
                throw ApiException.conflict("Post " + seq + " is not hidden");
            }
            this.posts.restore(post.id(), new ModerationEntry(this.posts.moderation(post.id()).size() + 1,
                    ModerationEntry.Action.RESTORED, this.clock.instant(), moderator, why));
            return this.posts.find(locked.discussion().id(), seq).orElseThrow();
        }));
    }

    /**
     * Reads one post.
     *
     * @param actor  who reads, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @return the post and its discussion
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the discussion or post is missing or hidden from the actor
     */
    @NotNull
    public Found get(@Nullable final Actor actor, @NotNull final String key, final int number, final int seq) {
        return this.snapshot.read(() -> {
            final ProjectDiscussion found = this.access.find(actor, key, number, DiscussionAction.READ);
            return new Found(found, this.posts.find(found.discussion().id(), seq).orElseThrow(() ->
                    missing(found, seq)));
        });
    }

    /**
     * Reads a page of posts in the order they were written.
     *
     * @param actor  who reads, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param after  only posts with a higher number than this; 0 to start at the first
     * @param limit  the most posts, from 1 to {@value #PAGE_LIMIT}
     * @return the page
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the discussion is missing or hidden; {@code 422} for a limit out of
     *                              range or a negative cursor
     */
    @NotNull
    public PostPage page(@Nullable final Actor actor, @NotNull final String key, final int number, final int after,
                         final int limit) {
        if (limit < 1 || limit > PAGE_LIMIT || after < 0) {
            throw ApiException.invalid("A page holds 1 to " + PAGE_LIMIT + " posts and starts after post 0 or "
                    + "later");
        }
        return this.snapshot.read(() -> {
            final ProjectDiscussion found = this.access.find(actor, key, number, DiscussionAction.READ);
            final List<Post> page = this.posts.page(found.discussion().id(), after, limit + 1);
            final List<Post> shown = page.size() > limit ? page.subList(0, limit) : page;
            final Integer next = page.size() > limit ? shown.getLast().seq() : null;
            return new PostPage(found, shown, this.posts.replyCounts(found.discussion().id(),
                    shown.stream().map(Post::seq).toList()), next);
        });
    }

    /**
     * Reads every wording of a post. The words of a hidden post are kept, but shown only to its author and to those
     * who may moderate.
     *
     * @param actor  who reads, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @return the wordings, oldest first, and the moderation trace
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the discussion or post is missing or hidden from the actor;
     *                              {@code 403} with {@link ProblemType#POST_HIDDEN} for the history of a hidden post
     *                              the actor may not see
     */
    @NotNull
    public History history(@Nullable final Actor actor, @NotNull final String key, final int number,
                           final int seq) {
        return this.snapshot.read(() -> {
            final ProjectDiscussion found = this.access.find(actor, key, number, DiscussionAction.READ);
            final Post post = this.posts.find(found.discussion().id(), seq).orElseThrow(() -> missing(found, seq));
            if (post.hidden() != null && !this.mayReadHidden(actor, found.project(), post)) {
                throw ApiException.forbidden(ProblemType.POST_HIDDEN, "Post " + seq + " is hidden; its words are "
                        + "kept for its author and the moderators");
            }
            return new History(post, this.posts.versions(post.id()), this.posts.moderation(post.id()),
                    this.posts.addressed(post.id()));
        });
    }

    /**
     * Tells whether a person may read the words of a hidden post: its author and those who may moderate.
     *
     * @param actor   who reads, or {@code null}
     * @param project the project
     * @param post    the post
     * @return {@code true} if they may
     * @throws NullPointerException if {@code project} or {@code post} is {@code null}
     */
    public boolean mayReadHidden(@Nullable final Actor actor, @NotNull final Project project,
                                 @NotNull final Post post) {
        return actor != null && (post.author().person().equals(actor.person())
                || this.access.allows(actor, DiscussionAction.MODERATE, project));
    }

    /**
     * Refuses a post in a discussion that takes none.
     *
     * @param locked the discussion
     * @throws ApiException {@code 409} with {@link ProblemType#DISCUSSION_CLOSED}
     */
    public static void requireOpen(@NotNull final ProjectDiscussion locked) {
        final Discussion discussion = locked.discussion();
        if (!discussion.takesPosts()) {
            throw ApiException.conflict(ProblemType.DISCUSSION_CLOSED, locked.label() + " was closed with its "
                    + "decision and takes no new posts");
        }
        if (discussion.promotedTo() != null) {
            throw ApiException.conflict(ProblemType.DISCUSSION_CLOSED, locked.label() + " became "
                    + locked.project().formatNumber(Objects.requireNonNull(discussion.promotedToNumber()))
                    + "; the discussion goes on there").with("proposal", discussion.promotedToNumber());
        }
    }

    /**
     * Checks a post's words.
     *
     * @param body the words
     * @return the words
     * @throws ApiException {@code 422} if they are blank, too long or hold a NUL character
     */
    @NotNull
    public static String requireBody(@NotNull final String body) {
        Objects.requireNonNull(body, "body");
        if (body.isBlank() || body.length() > BODY_LENGTH || body.indexOf('\0') >= 0) {
            throw ApiException.invalid("A post needs words, at most " + BODY_LENGTH + " characters and no NUL "
                    + "character");
        }
        return body;
    }

    /**
     * Checks a reason.
     *
     * @param reason   the reason
     * @param required whether it may be empty
     * @return the reason, stripped
     * @throws ApiException {@code 422} if it is missing though required, or too long
     */
    @NotNull
    public static String requireReason(@NotNull final String reason, final boolean required) {
        final String stripped = Objects.requireNonNull(reason, "reason").strip();
        if ((required && stripped.isEmpty()) || stripped.length() > REASON_LENGTH || stripped.indexOf('\0') >= 0) {
            throw ApiException.invalid(required ? "A reason is required, at most " + REASON_LENGTH + " characters"
                    : "A reason has at most " + REASON_LENGTH + " characters");
        }
        return stripped;
    }

    /**
     * Returns the answer for a post that is missing.
     *
     * @param found the discussion
     * @param seq   the post number
     * @return the {@code 404}
     */
    @NotNull
    public static ApiException missing(@NotNull final ProjectDiscussion found, final int seq) {
        return ApiException.notFound(found.label() + " has no post " + seq);
    }

    /**
     * Returns the proposal of a proposal discussion.
     *
     * @param found the discussion
     * @param what  what needs the proposal, for the refusal
     * @return the proposal
     * @throws ApiException {@code 422} for a general topic
     */
    @NotNull
    public Located located(@NotNull final ProjectDiscussion found, @NotNull final String what) {
        final Discussion discussion = found.discussion();
        if (discussion.kind() != DiscussionKind.PROPOSAL) {
            throw ApiException.invalid(what + " belong to the discussion of a proposal; " + found.label()
                    + " is a general topic");
        }
        final int number = Objects.requireNonNull(discussion.proposalNumber());
        return new Located(found.project(), this.proposals.find(found.project().id(), number).orElseThrow(() ->
                ProposalLookup.missing(found.project(), number)));
    }

    /**
     * Returns the top-level post a reply attaches to, in its newest wording, which the reply answers.
     *
     * @param discussion the discussion
     * @param seq        the post the reply answers
     * @return the top-level post
     * @throws ApiException {@code 422} if the post does not exist
     */
    @NotNull
    private Post root(@NotNull final Discussion discussion, final int seq) {
        final Post target = this.posts.find(discussion.id(), seq).orElseThrow(() ->
                ApiException.invalid("There is no post " + seq + " to answer"));
        if (target.replyTo() == null) {
            return target;
        }
        final int top = target.replyTo();
        return this.posts.find(discussion.id(), top).orElseThrow(() ->
                new IllegalStateException("Post " + top + " that a reply answers is missing"));
    }

    /**
     * Takes the quote of an earlier post: the post must be in the same discussion and readable by the writer, and
     * picked words must be in its newest wording. Without picked words the whole post is quoted, cut at a word
     * before {@link QuotedPost#MAX_EXCERPT} characters.
     *
     * @param locked the discussion, locked
     * @param author who writes
     * @param quote  what they quote
     * @return the quote as it is stored
     * @throws ApiException {@code 422} if the post does not exist or the words are blank, too long or not in it
     *                      ({@link ProblemType#QUOTE_NOT_FOUND}); {@code 403} with {@link ProblemType#POST_HIDDEN}
     *                      if a moderator hid the post and the writer may not read it
     */
    @NotNull
    private QuotedPost quoted(@NotNull final ProjectDiscussion locked, @NotNull final Actor author,
                              @NotNull final QuoteOfPost quote) {
        final Post source = this.posts.find(locked.discussion().id(), quote.seq()).orElseThrow(() ->
                ApiException.invalid(ProblemType.QUOTE_NOT_FOUND, "There is no post " + quote.seq() + " to quote"));
        if (source.hidden() != null && !this.mayReadHidden(author, locked.project(), source)) {
            throw ApiException.forbidden(ProblemType.POST_HIDDEN, "Post " + quote.seq() + " is hidden; only what "
                    + "you can read can be quoted");
        }
        final String excerpt;
        if (quote.excerpt() == null) {
            excerpt = cut(source.body());
        } else {
            excerpt = quote.excerpt().strip();
            if (excerpt.isEmpty() || excerpt.length() > QuotedPost.MAX_EXCERPT || excerpt.indexOf('\0') >= 0) {
                throw ApiException.invalid(ProblemType.QUOTE_NOT_FOUND, "The quoted words must be 1 to "
                        + QuotedPost.MAX_EXCERPT + " characters");
            }
            if (!spaced(source.body()).contains(spaced(excerpt))) {
                throw ApiException.invalid(ProblemType.QUOTE_NOT_FOUND, "Post " + quote.seq() + " does not hold "
                        + "the quoted words in its newest wording");
            }
        }
        return new QuotedPost(source.seq(), source.author().person(), source.version(), excerpt, source.version(),
                source.hidden() != null);
    }

    /**
     * Cuts a whole post to the length of an excerpt, at the last white space before the limit.
     *
     * @param body the post's words
     * @return the words, whole if they fit
     */
    @NotNull
    static String cut(@NotNull final String body) {
        final String words = body.strip();
        if (words.length() <= QuotedPost.MAX_EXCERPT) {
            return words;
        }
        final int limit = QuotedPost.MAX_EXCERPT - 1;
        int end = limit;
        while (end > limit / 2 && !Character.isWhitespace(words.charAt(end))) {
            end--;
        }
        if (end <= limit / 2) {
            end = limit;
        }
        if (Character.isHighSurrogate(words.charAt(end - 1))) {
            end--;
        }
        return words.substring(0, end).stripTrailing() + "…";
    }

    /**
     * Folds every run of white space to one space, so picked words match however the lines were broken.
     *
     * @param text the text
     * @return the text with single spaces
     */
    @NotNull
    private static String spaced(@NotNull final String text) {
        return String.join(" ", text.strip().split("\\s+"));
    }

    /**
     * Raises the events of a new post.
     *
     * @param found  the discussion
     * @param post   the post
     * @param before names its earlier wording mentioned, which are not raised again
     */
    private void raise(@NotNull final ProjectDiscussion found, @NotNull final Post post,
                       @NotNull final Set<String> before) {
        final Discussion discussion = found.discussion();
        this.events.raise(new DiscussionEvent.PostCreated(found.project().key(), discussion.number(),
                discussion.proposalNumber(), post.seq(), post.author(), post.createdAt(), post.id(), post.replyTo()));
        if (post.concern() != null) {
            this.events.raise(new DiscussionEvent.ConcernRaised(found.project().key(), discussion.number(),
                    discussion.proposalNumber(), post.seq(), post.author(), post.createdAt()));
        }
        final QuotedPost quoted = post.quotedPost();
        if (quoted != null && !quoted.author().equals(post.author().person())) {
            this.events.raise(new DiscussionEvent.Quoted(found.project().key(), discussion.number(),
                    discussion.proposalNumber(), post.seq(), post.author(), post.createdAt(), quoted.seq(),
                    quoted.author()));
        }
        this.mentions(found, post, before);
    }

    /**
     * Raises a mention event for every name a post's wording newly mentions. A name is resolved to a person only if
     * that person may read the project's discussions; a stranger's name stays unresolved, so a mention never tells
     * an outsider about a private project.
     *
     * @param found  the discussion
     * @param post   the post in its newest wording
     * @param before the names its earlier wording mentioned
     */
    private void mentions(@NotNull final ProjectDiscussion found, @NotNull final Post post,
                          @NotNull final Set<String> before) {
        final Set<String> added = new LinkedHashSet<>(Mentions.in(post.body()));
        added.removeAll(before);
        final Discussion discussion = found.discussion();
        final Instant at = post.editedAt() == null ? post.createdAt() : post.editedAt();
        for (final String name : added) {
            this.events.raise(new DiscussionEvent.Mentioned(found.project().key(), discussion.number(),
                    discussion.proposalNumber(), post.seq(), post.author(), at, name,
                    this.events.person(name).filter(person -> this.access.allows(Actor.person(person),
                            DiscussionAction.READ, found.project())).orElse(null)));
        }
    }

    /**
     * One post and its discussion.
     *
     * @param discussion the discussion and its project
     * @param post       the post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@NotNull ProjectDiscussion discussion, @NotNull Post post) {

        /**
         * Checks the values.
         *
         * @param discussion the discussion and its project
         * @param post       the post
         * @throws NullPointerException if an argument is {@code null}
         */
        public Found {
            Objects.requireNonNull(discussion, "discussion");
            Objects.requireNonNull(post, "post");
        }
    }

    /**
     * Every wording of a post, its moderation trace and its "answered in version" marks.
     *
     * @param post       the post in its newest wording
     * @param versions   every wording, oldest first
     * @param moderation every moderation line, oldest first
     * @param addressed  every "answered in version" mark, oldest first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record History(@NotNull Post post, @NotNull @Unmodifiable List<PostVersion> versions,
                          @NotNull @Unmodifiable List<ModerationEntry> moderation,
                          @NotNull @Unmodifiable List<Addressed> addressed) {

        /**
         * Checks the values and copies the lists.
         *
         * @param post       the post in its newest wording
         * @param versions   every wording, oldest first
         * @param moderation every moderation line, oldest first
         * @param addressed  every "answered in version" mark, oldest first
         * @throws NullPointerException if an argument is {@code null}
         */
        public History {
            Objects.requireNonNull(post, "post");
            versions = List.copyOf(versions);
            moderation = List.copyOf(moderation);
            addressed = List.copyOf(addressed);
        }
    }
}
