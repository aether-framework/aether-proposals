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

package de.splatgames.aether.proposals.server.discussion.decision;

import de.splatgames.aether.proposals.server.discussion.DiscussionAccess;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.workflow.HiddenReasonReaders;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Lets the same people read the reason of a hidden decision in the trail who may read the hidden decision post: the
 * decider who wrote it and those who may moderate the project's discussions.
 *
 * <p>The decider is the trail entry's actor, because a decision post and its trail entry are written by the same
 * person in one step.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DecisionReasonReaders implements HiddenReasonReaders {

    /**
     * Tells who may moderate.
     */
    @NotNull
    private final DiscussionAccess access;

    /**
     * Creates the rule.
     *
     * @param access tells who may moderate
     * @throws NullPointerException if {@code access} is {@code null}
     */
    public DecisionReasonReaders(@NotNull final DiscussionAccess access) {
        this.access = Objects.requireNonNull(access, "access");
    }

    /**
     * {@inheritDoc}
     *
     * @param actor   who reads, or {@code null} if nobody is signed in
     * @param project the proposal's project
     * @param entry   the entry
     * @return {@code true} for the decider and for those who may moderate
     */
    @Override
    public boolean mayRead(@Nullable final Actor actor, @NotNull final Project project,
                           @NotNull final TrailEntry entry) {
        return actor != null && (entry.actor().person().equals(actor.person())
                || this.access.allows(actor, DiscussionAction.MODERATE, project));
    }
}
