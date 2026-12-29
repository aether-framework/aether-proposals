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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides whether a person may read a project or act in it at all.
 *
 * <p>The proposal process asks this before each read and write. A {@code false} for {@link ProposalAction#READ} makes
 * a project look as if it did not exist ({@code 404}); a {@code false} for anything else refuses the request
 * ({@code 401} without a sign-in, {@code 403} with one). The process's own rules (only authors and the owner edit a
 * draft, only the roles a transition names move a proposal, only the owner configures) are checked after a
 * {@code true}, so an implementation only decides membership and access, never the process.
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
 */
public interface ProposalPermissions {

    /**
     * Tells whether a person may create a project on this instance.
     *
     * @param actor who asks, or {@code null} if nobody is signed in
     * @return {@code true} if the person may
     */
    boolean mayCreateProject(@Nullable final Actor actor);

    /**
     * Tells whether a person may do something in a project.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param action  what the person wants to do
     * @param project the project
     * @return {@code true} if the person may
     */
    boolean allows(@Nullable final Actor actor, @NotNull final ProposalAction action, @NotNull final Project project);

    /**
     * Tells whether a person may read every unpublished text of a project: the drafts of its proposals and the
     * proposals that have no published version yet.
     *
     * <p>Everyone else who may {@linkplain ProposalAction#READ read} the project sees a proposal only from its first
     * published version on, and only its published versions; to them a proposal without one does not exist. The
     * authors of a proposal always see its draft, whatever this answers; the proposal process adds them. This is the
     * one rule for unpublished text: every read path of the server, from the REST API to search, feeds, exports,
     * public pages and agent tools, asks it.
     *
     * <p>The default answers {@code true} for the people the project names (its owner, deciders and members in any
     * role) and {@code false} for everyone else, signed in or not.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param project the project
     * @return {@code true} if the person sees the unpublished texts of every proposal of the project
     * @throws NullPointerException if {@code project} is {@code null}
     */
    default boolean mayReadDrafts(@Nullable final Actor actor, @NotNull final Project project) {
        Objects.requireNonNull(project, "project");
        return actor != null && project.names(actor.person());
    }
}
