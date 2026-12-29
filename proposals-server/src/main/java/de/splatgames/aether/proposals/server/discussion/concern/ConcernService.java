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

package de.splatgames.aether.proposals.server.discussion.concern;

import de.splatgames.aether.proposals.server.discussion.DiscussionAccess;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvents;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostRepository;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Settles concerns and marks posts as answered in a version.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Only the person who raised a concern resolves it, optionally naming the version that settled it; a concern
 *       is otherwise settled only by a decision that overrules it with a reason.</li>
 *   <li>A settled concern stays settled; resolving it again is refused.</li>
 *   <li>The proposal's authors and the project owner mark a post as answered in a version; the mark only moves to a
 *       later version and does not resolve the concern.</li>
 *   <li>Both check the permission again on the locked project and lock the post before they write.</li>
 * </ul>
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ConcernService {

    /**
     * Finds discussions and checks permissions.
     */
    @NotNull
    private final DiscussionAccess access;

    /**
     * Stores posts.
     */
    @NotNull
    private final PostRepository posts;

    /**
     * Writes posts and finds the proposal of a discussion.
     */
    @NotNull
    private final PostService postService;

    /**
     * Tells the roles a person holds for a proposal.
     */
    @NotNull
    private final ProposalLookup lookup;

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
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service with the application's clock, or UTC without one.
     *
     * @param access       finds discussions and checks permissions
     * @param posts        stores posts
     * @param postService  writes posts and finds the proposal of a discussion
     * @param lookup       tells the roles a person holds for a proposal
     * @param events       publishes events after the commit
     * @param transactions runs the writes in transactions
     * @param clock        the application's clock, if any
     */
    @Autowired
    public ConcernService(@NotNull final DiscussionAccess access,
                          @NotNull final PostRepository posts,
                          @NotNull final PostService postService,
                          @NotNull final ProposalLookup lookup,
                          @NotNull final DiscussionEvents events,
                          @NotNull final TransactionTemplate transactions,
                          @NotNull final ObjectProvider<Clock> clock) {
        this(access, posts, postService, lookup, events, transactions, clock.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Creates the service with a given clock.
     *
     * @param access       finds discussions and checks permissions
     * @param posts        stores posts
     * @param postService  writes posts and finds the proposal of a discussion
     * @param lookup       tells the roles a person holds for a proposal
     * @param events       publishes events after the commit
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public ConcernService(@NotNull final DiscussionAccess access,
                          @NotNull final PostRepository posts,
                          @NotNull final PostService postService,
                          @NotNull final ProposalLookup lookup,
                          @NotNull final DiscussionEvents events,
                          @NotNull final TransactionTemplate transactions,
                          @NotNull final Clock clock) {
        this.access = Objects.requireNonNull(access, "access");
        this.posts = Objects.requireNonNull(posts, "posts");
        this.postService = Objects.requireNonNull(postService, "postService");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.events = Objects.requireNonNull(events, "events");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Resolves a concern on behalf of the person who raised it.
     *
     * @param actor    who resolves, or {@code null}
     * @param key      the project key
     * @param number   the discussion number
     * @param seq      the number of the post that raised the concern
     * @param revision the version that settled it, or {@code null}
     * @param note     a closing line; may be empty
     * @return the post with its resolved concern
     * @throws NullPointerException if {@code key} or {@code note} is {@code null}
     * @throws ApiException         {@code 404} if the discussion or post is missing; {@code 401}/{@code 403} if the
     *                              actor may not post or did not raise it ({@link ProblemType#NOT_THE_AUTHOR});
     *                              {@code 409} if the concern is settled already or the post is hidden;
     *                              {@code 422} if the post raises no concern, the version does not exist or the
     *                              note is too long
     */
    @NotNull
    public Post resolve(@Nullable final Actor actor, @NotNull final String key, final int number, final int seq,
                        @Nullable final Integer revision, @NotNull final String note) {
        final String line = PostService.requireReason(note, false);
        this.access.find(actor, key, number, DiscussionAction.POST);
        final Actor raiser = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(raiser, key, number, DiscussionAction.POST);
            final Post post = this.posts.lock(locked.discussion().id(), seq).orElseThrow(() ->
                    PostService.missing(locked, seq));
            final Concern concern = requireConcern(post);
            if (!post.author().person().equals(raiser.person())) {
                throw ApiException.forbidden(ProblemType.NOT_THE_AUTHOR, "Only the person who raised the concern "
                        + "in post " + seq + " resolves it; a decision may overrule it");
            }
            if (concern.state() != ConcernState.OPEN) {
                throw ApiException.conflict("The concern in post " + seq + " is already " + concern.state().code());
            }
            if (post.hidden() != null) {
                throw ApiException.conflict(ProblemType.POST_HIDDEN, "Post " + seq + " is hidden");
            }
            if (revision != null) {
                requireRevision(this.postService.located(locked, "Concerns"), revision);
            }
            final Instant now = this.clock.instant();
            this.posts.settle(post.id(), new Concern(ConcernState.RESOLVED, line, revision, now, raiser,
                    null));
            this.events.raise(new DiscussionEvent.ConcernResolved(locked.project().key(),
                    locked.discussion().number(), locked.discussion().proposalNumber(), seq, raiser, now, false,
                    revision));
            return this.posts.find(locked.discussion().id(), seq).orElseThrow();
        }));
    }

    /**
     * Marks a post as answered in a version of the proposal.
     *
     * @param actor    who marks, or {@code null}
     * @param key      the project key
     * @param number   the discussion number
     * @param seq      the post number
     * @param revision the version that answers it
     * @param note     what changed; may be empty
     * @return the marked post
     * @throws NullPointerException if {@code key} or {@code note} is {@code null}
     * @throws ApiException         {@code 404} if the discussion or post is missing; {@code 401}/{@code 403} if the
     *                              actor may not post or is neither an author of the proposal nor the project owner;
     *                              {@code 409} if the post is marked for this or a later version already;
     *                              {@code 422} in a general topic, for a version that does not exist or a too long
     *                              note
     */
    @NotNull
    public Post address(@Nullable final Actor actor, @NotNull final String key, final int number, final int seq,
                        final int revision, @NotNull final String note) {
        final String line = PostService.requireReason(note, false);
        this.access.find(actor, key, number, DiscussionAction.POST);
        final Actor author = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(author, key, number, DiscussionAction.POST);
            final Located located = this.postService.located(locked, "Answers in a version");
            final Set<TransitionRole> roles = this.lookup.roles(located.project(), located.proposal().id(), author);
            if (!roles.contains(TransitionRole.AUTHOR) && !roles.contains(TransitionRole.OWNER)) {
                throw ApiException.forbidden("Only the authors of " + located.displayNumber() + " and the project "
                        + "owner mark a post as answered in a version");
            }
            requireRevision(located, revision);
            final Post post = this.posts.lock(locked.discussion().id(), seq).orElseThrow(() ->
                    PostService.missing(locked, seq));
            if (post.addressed() != null && post.addressed().revision() >= revision) {
                throw ApiException.conflict("Post " + seq + " is marked as answered in version "
                        + post.addressed().revision() + " already");
            }
            final Instant now = this.clock.instant();
            this.posts.address(post.id(), new Addressed(revision, line, author, now));
            if (!post.author().person().equals(author.person()) && post.hidden() == null) {
                // The person who wrote the post hears that a version takes it up, above all a concern they raised.
                this.events.raise(new DiscussionEvent.PostAnswered(locked.project().key(),
                        locked.discussion().number(), locked.discussion().proposalNumber(), seq, author, now,
                        revision, line.isEmpty() ? null : line, post.author().person()));
            }
            return this.posts.find(locked.discussion().id(), seq).orElseThrow();
        }));
    }

    /**
     * Opens a resolved concern again, on behalf of the person who raised it or a moderator of the project. The post
     * stays as it is; its concern counts as open again, so a decision has to answer it, and the closing line of the
     * resolution is cleared. A concern a decision overruled belongs to that decision and is not reopened: raise a new
     * one instead.
     *
     * @param actor  who reopens, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the number of the post that raised the concern
     * @return the post with its open concern
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the discussion or post is missing; {@code 401}/{@code 403} if the
     *                              actor may not post, or neither raised it nor moderates
     *                              ({@link ProblemType#NOT_THE_AUTHOR}); {@code 409} if the concern is open, was
     *                              overruled by a decision, or the post is hidden; {@code 422} if the post raises no
     *                              concern
     */
    @NotNull
    public Post reopen(@Nullable final Actor actor, @NotNull final String key, final int number, final int seq) {
        Objects.requireNonNull(key, "key");
        this.access.find(actor, key, number, DiscussionAction.POST);
        final Actor reopener = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(reopener, key, number, DiscussionAction.POST);
            final Post post = this.posts.lock(locked.discussion().id(), seq).orElseThrow(() ->
                    PostService.missing(locked, seq));
            final Concern concern = requireConcern(post);
            if (!post.author().person().equals(reopener.person())
                    && !this.access.allows(reopener, DiscussionAction.MODERATE, locked.project())) {
                throw ApiException.forbidden(ProblemType.NOT_THE_AUTHOR, "Only the person who raised the concern "
                        + "in post " + seq + " and the moderators reopen it");
            }
            if (concern.state() == ConcernState.OPEN) {
                throw ApiException.conflict("The concern in post " + seq + " is open");
            }
            if (concern.state() == ConcernState.OVERRULED) {
                throw ApiException.conflict("The concern in post " + seq + " was overruled by the decision in post "
                        + concern.decision() + "; raise a new concern instead");
            }
            if (post.hidden() != null) {
                throw ApiException.conflict(ProblemType.POST_HIDDEN, "Post " + seq + " is hidden");
            }
            this.posts.settle(post.id(), Concern.OPEN);
            return this.posts.find(locked.discussion().id(), seq).orElseThrow();
        }));
    }

    /**
     * Returns the concern of a post.
     *
     * @param post the post
     * @return its concern
     * @throws ApiException {@code 422} if it raises none
     */
    @NotNull
    private static Concern requireConcern(@NotNull final Post post) {
        if (post.concern() == null) {
            throw ApiException.invalid("Post " + post.seq() + " raises no concern");
        }
        return post.concern();
    }

    /**
     * Checks that a version of the proposal exists.
     *
     * @param located  the proposal
     * @param revision the version
     * @throws ApiException {@code 422} if it does not
     */
    private static void requireRevision(@NotNull final Located located, final int revision) {
        if (revision < 1 || revision > located.proposal().headRevision()) {
            throw ApiException.invalid(located.displayNumber() + " has no version " + revision);
        }
    }
}
