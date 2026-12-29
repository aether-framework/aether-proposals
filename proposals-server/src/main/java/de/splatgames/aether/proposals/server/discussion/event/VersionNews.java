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

package de.splatgames.aether.proposals.server.discussion.event;

import de.splatgames.aether.proposals.server.discussion.Discussion;
import de.splatgames.aether.proposals.server.discussion.DiscussionRepository;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.position.PositionRepository;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.revision.VersionListener;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Tells of every newly published version of a proposal, inside the version's transaction: everyone who holds a
 * position on the proposal and its followers hear of the version with its number and the author's note.
 *
 * <p>Only the news is raised here; whether a position carries over to the new version is not touched. The people who
 * hold a position are those with a stance on any version up to the new one that they have not withdrawn.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class VersionNews implements VersionListener {

    /**
     * Finds the proposals' discussions.
     */
    @NotNull
    private final DiscussionRepository discussions;

    /**
     * Reads who holds a position.
     */
    @NotNull
    private final PositionRepository positions;

    /**
     * Raises the news.
     */
    @NotNull
    private final DiscussionEvents events;

    /**
     * Creates the listener.
     *
     * @param discussions finds the proposals' discussions
     * @param positions   reads who holds a position
     * @param events      raises the news
     * @throws NullPointerException if an argument is {@code null}
     */
    public VersionNews(@NotNull final DiscussionRepository discussions, @NotNull final PositionRepository positions,
                       @NotNull final DiscussionEvents events) {
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Raises the news of the version for the people who hold a position and the proposal's followers. A proposal
     * without a discussion has nobody to tell.
     *
     * @param located  the proposal, locked
     * @param revision the new version
     */
    @Override
    public void published(@NotNull final Located located, @NotNull final Revision revision) {
        final Optional<Discussion> found = this.discussions.findByProposal(located.proposal().id());
        if (found.isEmpty()) {
            return;
        }
        final Discussion discussion = found.get();
        final PersonId actor = revision.author().person();
        final List<PersonId> holders = this.positions.list(located.proposal().id(), revision.number()).stream()
                .map(position -> position.actor().person()).filter(person -> !person.equals(actor)).distinct()
                .toList();
        this.events.raise(new DiscussionEvent.VersionPublished(located.project().key(), discussion.number(),
                located.proposal().number(), Math.max(1, discussion.lastSeq()), revision.author(),
                revision.createdAt(), revision.number(), revision.message().isBlank() ? null : revision.message(),
                holders));
    }
}
