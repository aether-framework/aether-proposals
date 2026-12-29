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


package de.splatgames.aether.proposals.server.testing;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Permissions that allow everything, for tests that look at the proposal process and not at who may take part.
 * Domain roles (author, owner, decider) still apply: they come from the template, not from here.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AllowAllPermissions implements ProposalPermissions {

    /**
     * Allows everybody to create projects.
     *
     * @param actor who asks, or {@code null}
     * @return always {@code true}
     */
    @Override
    public boolean mayCreateProject(@Nullable final Actor actor) {
        return true;
    }

    /**
     * Allows everything.
     *
     * @param actor   who asks, or {@code null}
     * @param action  what they want to do
     * @param project the project
     * @return always {@code true}
     */
    @Override
    public boolean allows(@Nullable final Actor actor,
                          @NotNull final ProposalAction action,
                          @NotNull final Project project) {
        return true;
    }
}
