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

import de.splatgames.aether.proposals.server.discussion.anchor.Anchor;
import de.splatgames.aether.proposals.server.discussion.concern.Addressed;
import de.splatgames.aether.proposals.server.discussion.concern.Concern;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One post of a discussion, in its newest wording.
 *
 * <p>Earlier wordings are kept as {@link PostVersion}s; a hidden post keeps its words. Instances are immutable and
 * thread-safe.
 *
 * @param id            the identifier
 * @param discussion    the identifier of the discussion
 * @param seq           the number within the discussion, from 1, in the order posts were written
 * @param kind          what the post is
 * @param replyTo       the number of the post this one answers, {@code null} for a post at the top level; replies
 *                      are one level deep, so this is always a top-level post
 * @param author        who wrote it, and whether through an agent
 * @param body          the newest wording, as Markdown
 * @param version       the number of the newest wording, from 1
 * @param createdAt     when it was written
 * @param editedAt      when it was last edited, {@code null} if never
 * @param afterDecision whether it was written after the discussion's decision
 * @param anchor        the passage of the proposal it quotes, or {@code null}
 * @param concern       the concern it raises, or {@code null} if it raises none
 * @param addressed     an author's mark that a version answers it, or {@code null}
 * @param hidden        that a moderator hid it, or {@code null} if it is visible
 * @param quotedPost    what it quotes of an earlier post in the discussion, or {@code null}
 * @param replied       the wording of the answered post the reply answers, {@code null} for a post at the top
 *                      level
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Post(@NotNull UUID id,
                   @NotNull UUID discussion,
                   int seq,
                   @NotNull PostKind kind,
                   @Nullable Integer replyTo,
                   @NotNull Actor author,
                   @NotNull String body,
                   int version,
                   @NotNull Instant createdAt,
                   @Nullable Instant editedAt,
                   boolean afterDecision,
                   @Nullable Anchor anchor,
                   @Nullable Concern concern,
                   @Nullable Addressed addressed,
                   @Nullable Hidden hidden,
                   @Nullable QuotedPost quotedPost,
                   @Nullable RepliedWording replied) {

    /**
     * Checks the values.
     *
     * @param id            the identifier
     * @param discussion    the identifier of the discussion
     * @param seq           the number within the discussion, from 1, in the order posts were written
     * @param kind          what the post is
     * @param replyTo       the number of the post this one answers, {@code null} for a post at the top level; replies
     *                      are one level deep, so this is always a top-level post
     * @param author        who wrote it, and whether through an agent
     * @param body          the newest wording, as Markdown
     * @param version       the number of the newest wording, from 1
     * @param createdAt     when it was written
     * @param editedAt      when it was last edited, {@code null} if never
     * @param afterDecision whether it was written after the discussion's decision
     * @param anchor        the passage of the proposal it quotes, or {@code null}
     * @param concern       the concern it raises, or {@code null} if it raises none
     * @param addressed     an author's mark that a version answers it, or {@code null}
     * @param hidden        that a moderator hid it, or {@code null} if it is visible
     * @param quotedPost    what it quotes of an earlier post in the discussion, or {@code null}
     * @param replied       the wording of the answered post the reply answers, {@code null} for a post at the
     *                      top level
     * @throws NullPointerException     if a required argument is {@code null}
     * @throws IllegalArgumentException if {@code replyTo} and {@code replied} are not both set or both absent
     */
    public Post {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(discussion, "discussion");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(createdAt, "createdAt");
        if ((replyTo == null) != (replied == null)) {
            throw new IllegalArgumentException("A reply names the wording it answers, and only a reply does");
        }
    }

    /**
     * Tells whether the post raises a concern that is still open and visible, which a decision must answer.
     *
     * @return {@code true} for an open concern of a visible post
     */
    public boolean blocks() {
        return this.concern != null && this.concern.state() == ConcernState.OPEN && this.hidden == null;
    }
}
