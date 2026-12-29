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
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The discussion permissions of the instance: whoever may read the project reads its discussions, whoever may take a
 * position on its proposals may post, and the project's owner and deciders moderate.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class MemberDiscussionPermissions implements DiscussionPermissions {

    /**
     * Decides who may read and take part in the project.
     */
    @NotNull
    private final ProposalPermissions proposals;

    /**
     * Creates the permissions.
     *
     * @param proposals decides who may read and take part in the project
     * @throws NullPointerException if {@code proposals} is {@code null}
     */
    public MemberDiscussionPermissions(@NotNull final ProposalPermissions proposals) {
        this.proposals = Objects.requireNonNull(proposals, "proposals");
    }

    /**
     * {@inheritDoc}
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param action  what the person wants to do
     * @param project the project
     * @return for reading, the project's read permission; for posting, the permission to take a position; for
     *         moderating, whether the person owns the project or decides in it
     * @throws NullPointerException if {@code action} or {@code project} is {@code null}
     */
    @Override
    public boolean allows(@Nullable final Actor actor,
                          @NotNull final DiscussionAction action,
                          @NotNull final Project project) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(project, "project");
        return switch (action) {
            case READ -> this.proposals.allows(actor, ProposalAction.READ, project);
            case POST -> this.proposals.allows(actor, ProposalAction.TAKE_POSITION, project);
            case MODERATE -> actor != null && (project.owner().equals(actor.person())
                    || project.deciders().contains(actor.person()));
        };
    }
}
