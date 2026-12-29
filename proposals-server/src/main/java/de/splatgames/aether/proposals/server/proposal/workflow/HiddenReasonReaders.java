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

package de.splatgames.aether.proposals.server.proposal.workflow;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells who may read the reason of a trail entry whose decision post a moderator hid.
 *
 * <p>Discussions own posts and moderation, so they decide; the trail asks for every such entry it shows. Without an
 * implementation nobody reads a hidden reason.
 *
 * <p>Implementations must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface HiddenReasonReaders {

    /**
     * The rule when no implementation is present: nobody reads a hidden reason.
     */
    @NotNull
    HiddenReasonReaders NOBODY = (actor, project, entry) -> false;

    /**
     * Tells whether a reader may read the reason of an entry whose decision post is hidden.
     *
     * @param actor   who reads, or {@code null} if nobody is signed in
     * @param project the proposal's project
     * @param entry   the entry
     * @return {@code true} if the reader sees the reason
     */
    boolean mayRead(@Nullable final Actor actor, @NotNull final Project project, @NotNull final TrailEntry entry);
}
