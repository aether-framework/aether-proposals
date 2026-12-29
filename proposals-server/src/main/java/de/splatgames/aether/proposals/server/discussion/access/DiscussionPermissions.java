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

package de.splatgames.aether.proposals.server.discussion.access;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides whether a person may read, write or moderate in the discussions of a project.
 *
 * <p>The discussion services ask this before each read and write, and once more inside the write's transaction on the
 * project row they hold locked, so a permission taken away in between is honored and nothing is written. A
 * {@code false} for {@link DiscussionAction#READ} makes a discussion look as if it did not exist ({@code 404}); a
 * {@code false} for anything else refuses the request ({@code 401} without a sign-in, {@code 403} with one). The
 * project's own read permission is checked first and independently, so an implementation never widens what a person
 * may see. The discussion's own rules (only the author edits a post, only the raiser resolves a concern, a closed
 * discussion takes no posts) are checked after a {@code true}, so an implementation decides access, never the rules.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The answer depends only on the arguments and the stored membership; it has no side effects.</li>
 *   <li>An agent acts with its person's permissions: implementations judge {@link Actor#person()}.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Implementations are called by many request threads at once and must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MemberDiscussionPermissions
 */
public interface DiscussionPermissions {

    /**
     * Tells whether a person may do something in the discussions of a project.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param action  what the person wants to do
     * @param project the project
     * @return {@code true} if the person may
     */
    boolean allows(@Nullable final Actor actor, @NotNull final DiscussionAction action,
                   @NotNull final Project project);
}
