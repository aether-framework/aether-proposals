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

import de.splatgames.aether.proposals.server.discussion.Discussion;
import de.splatgames.aether.proposals.server.discussion.DiscussionAccess;
import de.splatgames.aether.proposals.server.discussion.DiscussionKind;
import de.splatgames.aether.proposals.server.discussion.DiscussionPhase;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.anchor.Anchor;
import de.splatgames.aether.proposals.server.discussion.anchor.AnchorPosition;
import de.splatgames.aether.proposals.server.discussion.anchor.AnchorTracker;
import de.splatgames.aether.proposals.server.discussion.decision.Decision;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRepository;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostRepository;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.discussion.post.QuotedPost;
import de.splatgames.aether.proposals.server.discussion.post.RepliedWording;
import de.splatgames.aether.proposals.server.discussion.read.ReadRepository;
import de.splatgames.aether.proposals.server.discussion.review.ReviewService;
import de.splatgames.aether.proposals.server.discussion.review.ReviewRound;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.DecisionView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.DiscussionView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.HiddenView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.PostView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.QuoteView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.QuotedPostView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.RepliedView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.ResolutionView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.ReviewRoundView;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.platform.markdown.MarkdownRenderer;
import de.splatgames.aether.proposals.server.platform.markdown.UnrenderableMarkdownException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Builds the response bodies of the discussion API from stored discussions and posts. Called inside one read
 * snapshot.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DiscussionViews {

    /**
     * Tells who may moderate.
     */
    @NotNull
    private final DiscussionAccess access;

    /**
     * Reads posts.
     */
    @NotNull
    private final PostRepository posts;

    /**
     * Finds the proposal of a discussion.
     */
    @NotNull
    private final PostService postService;

    /**
     * Reads review rounds.
     */
    @NotNull
    private final ReviewService reviews;

    /**
     * Reads decisions.
     */
    @NotNull
    private final DecisionRepository decisions;

    /**
     * Reads read markers.
     */
    @NotNull
    private final ReadRepository reads;

    /**
     * Follows quotes to the newest version.
     */
    @NotNull
    private final AnchorTracker anchors;

    /**
     * Renders Markdown.
     */
    @NotNull
    private final MarkdownRenderer markdown;

    /**
     * Creates the builder.
     *
     * @param access      tells who may moderate
     * @param posts       reads posts
     * @param postService finds the proposal of a discussion
     * @param reviews     reads review rounds
     * @param decisions   reads decisions
     * @param reads       reads read markers
     * @param anchors     follows quotes to the newest version
     * @param markdown    renders Markdown
     * @throws NullPointerException if an argument is {@code null}
     */
    public DiscussionViews(@NotNull final DiscussionAccess access,
                           @NotNull final PostRepository posts,
                           @NotNull final PostService postService,
                           @NotNull final ReviewService reviews,
                           @NotNull final DecisionRepository decisions,
                           @NotNull final ReadRepository reads,
                           @NotNull final AnchorTracker anchors,
                           @NotNull final MarkdownRenderer markdown) {
        this.access = Objects.requireNonNull(access, "access");
        this.posts = Objects.requireNonNull(posts, "posts");
        this.postService = Objects.requireNonNull(postService, "postService");
        this.reviews = Objects.requireNonNull(reviews, "reviews");
        this.decisions = Objects.requireNonNull(decisions, "decisions");
        this.reads = Objects.requireNonNull(reads, "reads");
        this.anchors = Objects.requireNonNull(anchors, "anchors");
        this.markdown = Objects.requireNonNull(markdown, "markdown");
    }

    /**
     * Tells whether a person may open a topic in a project, without refusing.
     *
     * @param actor   who asks, or {@code null}
     * @param project the project
     * @return {@code true} if they may post in the project's discussions
     */
    public boolean mayOpenTopic(@Nullable final Actor actor, @NotNull final Project project) {
        return actor != null && this.access.allows(actor, DiscussionAction.POST, project);
    }

    /**
     * Builds the view of a discussion.
     *
     * @param actor who reads, or {@code null}
     * @param found the discussion and its project
     * @return the view with pinned posts, rounds, decisions, the asker's read marker, and whether they may post,
     *         resolve, promote and moderate
     */
    @NotNull
    public DiscussionView discussion(@Nullable final Actor actor, @NotNull final ProjectDiscussion found) {
        final Discussion discussion = found.discussion();
        final List<ReviewRoundView> rounds = new ArrayList<>();
        final List<DecisionView> decided = new ArrayList<>();
        final List<Integer> pinned = new ArrayList<>();
        if (discussion.kind() == DiscussionKind.PROPOSAL) {
            for (final ReviewRound round : this.reviews.rounds(found)) {
                rounds.add(ReviewRoundView.of(round));
                // Rounds of older versions carry an announcement post; a round that opened with the state has none.
                if (!round.closed() && round.postSeq() != null) {
                    pinned.add(round.postSeq());
                }
            }
            decided.addAll(this.decisions(actor, found));
            for (int index = decided.size() - 1; index >= 0; index--) {
                pinned.add(decided.get(index).post());
            }
        }
        final boolean moderates = this.access.allows(actor, DiscussionAction.MODERATE, found.project());
        // The same rule the service applies when a topic is resolved or promoted.
        final boolean resolves = discussion.kind() == DiscussionKind.TOPIC && actor != null
                && this.access.allows(actor, DiscussionAction.POST, found.project())
                && (discussion.createdBy().person().equals(actor.person()) || moderates);
        return new DiscussionView(discussion.number(), discussion.kind(), discussion.title(),
                discussion.proposalNumber(), discussion.phase(), discussion.lastSeq(),
                discussion.resolution() == null ? null : new ResolutionView(discussion.resolution().at(),
                        discussion.resolution().by(), discussion.resolution().note()),
                discussion.promotedToNumber(), discussion.originNumber(), discussion.createdAt(),
                discussion.createdBy(), pinned, rounds, decided,
                actor == null ? null : this.reads.marker(discussion.id(), actor.person(), discussion.lastSeq()),
                discussion.phase() != DiscussionPhase.CLOSED && discussion.promotedTo() == null
                        && this.access.allows(actor, DiscussionAction.POST, found.project()),
                resolves, resolves && discussion.promotedTo() == null && this.access.mayCreateProposal(actor,
                        found.project()), moderates);
    }

    /**
     * Builds the views of the decisions of a discussion, as a reader may see them.
     *
     * <p>A decision whose post was hidden keeps its shape for everybody; its reason and answers stay with those who
     * may read the hidden post.
     *
     * @param actor who reads, or {@code null}
     * @param found the discussion and its project
     * @return the decisions, oldest first
     */
    @NotNull
    public List<DecisionView> decisions(@Nullable final Actor actor, @NotNull final ProjectDiscussion found) {
        final Discussion discussion = found.discussion();
        final List<Decision> made = this.decisions.list(discussion.id());
        final Map<Integer, Post> byPost = this.posts.bySeq(discussion.id(), made.stream().map(Decision::postSeq)
                .toList()).stream().collect(Collectors.toMap(Post::seq, Function.identity()));
        return made.stream().map(decision -> {
            final Post post = byPost.get(decision.postSeq());
            return this.decision(decision, post, post.hidden() == null
                    || this.postService.mayReadHidden(actor, found.project(), post));
        }).toList();
    }

    /**
     * Builds the view of a decision.
     *
     * @param decision the decision
     * @param post     its post
     * @param readable whether the reader may read the decision's words; if not, reason and answers are left out
     * @return the view
     */
    @NotNull
    public DecisionView decision(@NotNull final Decision decision, @NotNull final Post post, final boolean readable) {
        return new DecisionView(decision.postSeq(), decision.trailSeq(), post.createdAt(), post.author(),
                decision.from(), decision.to(), decision.revision(), decision.reviewed(), decision.outcome(),
                readable ? decision.reason() : null, readable ? decision.answers() : List.of(),
                post.hidden() != null);
    }

    /**
     * Builds the views of posts.
     *
     * @param actor   who reads, or {@code null}
     * @param found   the discussion and its project
     * @param list    the posts
     * @param replies how many replies each top-level post has, by number
     * @return the views, in the order given
     */
    @NotNull
    public List<PostView> posts(@Nullable final Actor actor, @NotNull final ProjectDiscussion found,
                                @NotNull final List<Post> list, @NotNull final Map<Integer, Integer> replies) {
        final Map<UUID, Anchor> quoted = new LinkedHashMap<>();
        for (final Post post : list) {
            if (post.anchor() != null) {
                quoted.put(post.id(), post.anchor());
            }
        }
        final Map<UUID, AnchorPosition> positions = quoted.isEmpty() ? Map.of()
                : this.anchors.positions(this.postService.located(found, "Quotes"), quoted);
        final boolean moderator = actor != null && list.stream().anyMatch(post -> post.hidden() != null
                || (post.quotedPost() != null && post.quotedPost().sourceHidden())
                || (post.replied() != null && post.replied().sourceHidden()))
                && this.access.allows(actor, DiscussionAction.MODERATE, found.project());
        return list.stream().map(post -> this.post(actor, post, positions.get(post.id()),
                replies.getOrDefault(post.seq(), 0), moderator)).toList();
    }

    /**
     * Builds the view of one post.
     *
     * @param actor     who reads, or {@code null}
     * @param post      the post
     * @param position  where its quote stands now, or {@code null}
     * @param replies   how many replies it has
     * @param moderator whether the asker may read every hidden post; the words a post quotes of a hidden post are
     *                  shown only to those who may read that post
     * @return the view
     */
    @NotNull
    private PostView post(@Nullable final Actor actor, @NotNull final Post post,
                          @Nullable final AnchorPosition position, final int replies, final boolean moderator) {
        final boolean readable = post.hidden() == null || moderator
                || (actor != null && post.author().person().equals(actor.person()));
        final Anchor anchor = post.anchor();
        final QuotedPost quoted = post.quotedPost();
        final QuotedPostView quotedView;
        if (quoted == null) {
            quotedView = null;
        } else {
            final boolean source = !quoted.sourceHidden() || moderator
                    || (actor != null && quoted.author().equals(actor.person()));
            quotedView = new QuotedPostView(quoted.seq(), quoted.author(), quoted.version(),
                    readable && source ? quoted.excerpt() : null, quoted.changed(), quoted.sourceHidden());
        }
        final RepliedWording replied = post.replied();
        final RepliedView repliedView;
        if (replied == null) {
            repliedView = null;
        } else {
            final boolean source = !replied.sourceHidden() || moderator
                    || (actor != null && replied.author().equals(actor.person()));
            repliedView = new RepliedView(replied.version(), readable && source ? replied.excerpt() : null,
                    replied.changed(), replied.sourceHidden());
        }
        return new PostView(post.seq(), post.kind(), post.replyTo(), post.author(), readable ? post.body() : null,
                readable ? this.render(post.body()) : null, post.version(), post.createdAt(), post.editedAt(),
                post.afterDecision(), anchor == null ? null : new QuoteView(anchor.section(), anchor.revision(),
                anchor.quote(), anchor.prefix(), anchor.suffix(), position), post.concern(), post.addressed(),
                post.hidden() == null ? null : new HiddenView(post.hidden().at(), post.hidden().by(),
                        post.hidden().reason()), replies, quotedView, repliedView);
    }

    /**
     * Renders Markdown.
     *
     * @param text the Markdown
     * @return the HTML, or {@code null} if it cannot be rendered
     */
    @Nullable
    private String render(@NotNull final String text) {
        try {
            return this.markdown.render(text);
        } catch (final UnrenderableMarkdownException exception) {
            return null;
        }
    }
}
