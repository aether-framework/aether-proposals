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


package de.splatgames.aether.proposals.server.project.access;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The permissions of the people a project names: a public project is readable by everyone and open to every
 * signed-in person except those its owner added with the role {@code reader}; a private project is readable by its
 * owner, deciders and members, and open to its owner, deciders and members with the role {@code member}. A reader
 * reads and writes nothing, in a public project as in a private one. An archived project is read only for everyone,
 * and its owner still configures it.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class OwnerAndDeciderPermissions implements ProposalPermissions {

    /**
     * Creates the permissions; Spring calls it.
     */
    public OwnerAndDeciderPermissions() {
        // Nothing to set up: the answer depends only on the arguments.
    }

    /**
     * {@inheritDoc}
     *
     * @param actor who asks, or {@code null}
     * @return {@code true} for every signed-in person
     */
    @Override
    public boolean mayCreateProject(@Nullable final Actor actor) {
        return actor != null;
    }

    /**
     * {@inheritDoc}
     *
     * @param actor   who asks, or {@code null}
     * @param action  what the person wants to do
     * @param project the project
     * @return for an archived project: {@code false} for writing, taking positions and changing states; for a public
     *         project: {@code true} for reading, and for everything else if someone is signed in who was not added
     *         only as a reader; for a private
     *         project: reading for its owner, deciders and members, everything else for its owner, deciders and
     *         members with the role {@code member}
     * @throws NullPointerException if {@code action} or {@code project} is {@code null}
     */
    @Override
    public boolean allows(@Nullable final Actor actor,
                          @NotNull final ProposalAction action,
                          @NotNull final Project project) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(project, "project");
        if (project.archived() && action != ProposalAction.READ && action != ProposalAction.CONFIGURE) {
            return false;
        }
        if (project.visibility() == Visibility.PRIVATE) {
            if (actor == null) {
                return false;
            }
            return action == ProposalAction.READ ? project.names(actor.person()) : project.takesPart(actor.person());
        }
        if (action == ProposalAction.READ) {
            return true;
        }
        return actor != null && !project.readsOnly(actor.person());
    }
}
