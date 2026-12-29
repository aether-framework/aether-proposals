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

package de.splatgames.aether.proposals.server.discussion;

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A discussion of a project: a general topic, or the one discussion of a proposal.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Discussions are numbered per project from 1; topics and proposal discussions share the numbers, which are
 *       never given twice. A discussion is never deleted.</li>
 *   <li>A topic has a title and no proposal; a proposal discussion has its proposal and no title.</li>
 *   <li>Only topics are resolved or promoted; a promoted topic names the proposal it became, and that proposal's
 *       discussion names the topic as its origin.</li>
 *   <li>Posts are numbered from 1 per discussion; {@code lastSeq} is the newest number, 0 before the first post.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id               the identifier
 * @param project          the project's identifier
 * @param number           the number within the project
 * @param kind             topic or proposal discussion
 * @param proposal         the proposal's identifier, {@code null} for a topic
 * @param proposalNumber   the proposal's number, {@code null} for a topic
 * @param title            the topic's title, {@code null} for a proposal discussion
 * @param phase            where a proposal discussion stands with respect to its decisions
 * @param lastSeq          the number of the newest post, 0 if there is none
 * @param resolution       how the topic was resolved, {@code null} while it is open
 * @param promotedTo       the proposal the topic became, {@code null} if it was not promoted
 * @param promotedToNumber that proposal's number, {@code null} if the topic was not promoted
 * @param origin           the topic a proposal discussion grew out of, {@code null} if none
 * @param originNumber     that topic's number, {@code null} if none
 * @param createdAt        when the discussion was opened
 * @param createdBy        who opened it; for a proposal discussion, the proposal's creator
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Discussion(@NotNull UUID id,
                         @NotNull UUID project,
                         int number,
                         @NotNull DiscussionKind kind,
                         @Nullable UUID proposal,
                         @Nullable Integer proposalNumber,
                         @Nullable String title,
                         @NotNull DiscussionPhase phase,
                         int lastSeq,
                         @Nullable Resolution resolution,
                         @Nullable UUID promotedTo,
                         @Nullable Integer promotedToNumber,
                         @Nullable UUID origin,
                         @Nullable Integer originNumber,
                         @NotNull Instant createdAt,
                         @NotNull Actor createdBy) {

    /**
     * Checks the values.
     *
     * @param id               the identifier
     * @param project          the project's identifier
     * @param number           the number within the project
     * @param kind             topic or proposal discussion
     * @param proposal         the proposal's identifier, {@code null} for a topic
     * @param proposalNumber   the proposal's number, {@code null} for a topic
     * @param title            the topic's title, {@code null} for a proposal discussion
     * @param phase            where a proposal discussion stands with respect to its decisions
     * @param lastSeq          the number of the newest post, 0 if there is none
     * @param resolution       how the topic was resolved, {@code null} while it is open
     * @param promotedTo       the proposal the topic became, {@code null} if it was not promoted
     * @param promotedToNumber that proposal's number, {@code null} if the topic was not promoted
     * @param origin           the topic a proposal discussion grew out of, {@code null} if none
     * @param originNumber     that topic's number, {@code null} if none
     * @param createdAt        when the discussion was opened
     * @param createdBy        who opened it; for a proposal discussion, the proposal's creator
     * @throws NullPointerException if a required argument is {@code null}
     */
    public Discussion {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(createdBy, "createdBy");
    }

    /**
     * Tells whether the discussion takes new posts.
     *
     * @return {@code false} only for a proposal discussion closed after a decision
     */
    public boolean takesPosts() {
        return this.phase != DiscussionPhase.CLOSED;
    }
}
