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
import de.splatgames.aether.proposals.server.proposal.workflow.StateAsk;
import de.splatgames.aether.proposals.server.proposal.workflow.StateMove;
import de.splatgames.aether.proposals.server.proposal.workflow.StateMoveListener;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Turns plain state changes, asks for a state change and their declines into discussion events, so the notifications
 * tell the people a move concerns, the people an ask waits for, and the asker when it is granted or declined, in the
 * inbox, by mail and in the feeds like any other news.
 *
 * <p>The events belong to the proposal's discussion and name its newest post, because a move or an ask writes no
 * post. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AskNotifications implements StateMoveListener {

    /**
     * The discussions, to find the proposal's discussion.
     */
    @NotNull
    private final DiscussionRepository discussions;

    /**
     * Where the events go.
     */
    @NotNull
    private final DiscussionEvents events;

    /**
     * Creates the listener.
     *
     * @param discussions the discussions
     * @param events      where the events go
     * @throws NullPointerException if an argument is {@code null}
     */
    public AskNotifications(@NotNull final DiscussionRepository discussions, @NotNull final DiscussionEvents events) {
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Raises one event for a move that is no decision, inside the transaction that wrote it, so its authors, those who
     * act next, the people whose ask it granted and the proposal's followers hear of it. A decision raises its own
     * event.
     *
     * @param move the move
     */
    @Override
    public void moved(@NotNull final StateMove move) {
        if (move.decision()) {
            return;
        }
        final Located located = move.located();
        final Optional<Discussion> found = this.discussions.findByProposal(located.proposal().id());
        if (found.isEmpty()) {
            return;
        }
        final Discussion discussion = found.get();
        this.events.raise(new DiscussionEvent.StateMoved(located.project().key(), discussion.number(),
                located.proposal().number(), Math.max(1, discussion.lastSeq()), move.actor(), move.at(),
                move.from().key(), move.to().key(), move.note(), move.told(), move.granted()));
    }

    /**
     * Raises one event per person the ask or the decline concerns, inside the transaction that wrote it.
     *
     * @param ask the ask or the decline
     */
    @Override
    public void asked(@NotNull final StateAsk ask) {
        final Located located = ask.located();
        final Optional<Discussion> found = this.discussions.findByProposal(located.proposal().id());
        if (found.isEmpty() || ask.recipients().isEmpty()) {
            return;
        }
        final Discussion discussion = found.get();
        final TrailEntry entry = ask.entry();
        final String project = located.project().key();
        final int number = located.proposal().number();
        final int post = Math.max(1, discussion.lastSeq());
        final String from = Objects.requireNonNullElse(entry.from(), entry.to());
        for (final PersonId person : ask.recipients()) {
            this.events.raise(entry.kind() == TrailKind.ASKED
                    ? new DiscussionEvent.MoveAsked(project, discussion.number(), number, post, entry.actor(),
                    entry.at(), from, entry.to(), person, note(entry))
                    : new DiscussionEvent.AskDeclined(project, discussion.number(), number, post, entry.actor(),
                    entry.at(), from, entry.to(), person, note(entry)));
        }
    }

    /**
     * Returns the reason of a trail entry, if it has one that is not hidden.
     *
     * @param entry the entry
     * @return the note, or {@code null} for none
     */
    @Nullable
    private static String note(@NotNull final TrailEntry entry) {
        return entry.reasonHidden() || entry.reason().isBlank() ? null : entry.reason();
    }
}
