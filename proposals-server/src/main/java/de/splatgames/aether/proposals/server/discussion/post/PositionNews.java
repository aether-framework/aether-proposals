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
import de.splatgames.aether.proposals.server.discussion.DiscussionRepository;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvents;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalRepository;
import de.splatgames.aether.proposals.server.proposal.position.Position;
import de.splatgames.aether.proposals.server.proposal.position.PositionListener;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Tells of every position taken on a proposal, inside the position's transaction: the reason, if one is given, is
 * written into the proposal's discussion as a post of the person who holds the position, and the proposal's authors
 * hear of the position with its stance, its version and its reason.
 *
 * <p>The reason post is marked as the position's, so the notifications tell it once, as the position, and not again
 * as a plain post. A reason the discussion refuses, such as one that is too long, refuses the position with it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class PositionNews implements PositionListener {

    /**
     * Finds and locks the discussions.
     */
    @NotNull
    private final DiscussionRepository discussions;

    /**
     * Writes the reason posts.
     */
    @NotNull
    private final PostService posts;

    /**
     * Marks the reason posts.
     */
    @NotNull
    private final PostRepository rows;

    /**
     * Names the proposal's authors.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Publishes the news.
     */
    @NotNull
    private final DiscussionEvents events;

    /**
     * Creates the listener.
     *
     * @param discussions finds and locks the discussions
     * @param posts       writes the reason posts
     * @param rows        marks the reason posts
     * @param proposals   names the proposal's authors
     * @param events      publishes the news
     * @throws NullPointerException if an argument is {@code null}
     */
    public PositionNews(@NotNull final DiscussionRepository discussions, @NotNull final PostService posts,
                        @NotNull final PostRepository rows, @NotNull final ProposalRepository proposals,
                        @NotNull final DiscussionEvents events) {
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.posts = Objects.requireNonNull(posts, "posts");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Writes the reason post, if there is a reason, and raises the news of the position.
     *
     * @param located  the proposal, locked
     * @param position the position
     * @param reason   the reason, stripped, or {@code null} for none
     * @throws de.splatgames.aether.proposals.server.platform.web.ApiException {@code 422} if the reason is too long
     *                                                                         or holds a NUL character
     */
    @Override
    public void taken(@NotNull final Located located, @NotNull final Position position,
                      @Nullable final String reason) {
        final String words = reason == null ? null : PostService.requireBody(reason);
        final Optional<Discussion> found = words == null ? this.discussions.findByProposal(located.proposal().id())
                : this.discussions.lockByProposal(located.proposal().id());
        if (found.isEmpty()) {
            return;
        }
        Discussion discussion = found.get();
        int seq = Math.max(1, discussion.lastSeq());
        if (words != null) {
            final Post post = this.posts.insertFixed(new ProjectDiscussion(located.project(), discussion),
                    PostKind.COMMENT, position.actor(), words, position.setAt());
            this.rows.markPosition(post.id(), position.stance().code());
            seq = post.seq();
        }
        this.events.raise(new DiscussionEvent.PositionTaken(located.project().key(), discussion.number(),
                located.proposal().number(), seq, position.actor(), position.setAt(), position.stance().code(),
                position.revision(), words, this.proposals.authors(located.proposal().id())));
    }
}
