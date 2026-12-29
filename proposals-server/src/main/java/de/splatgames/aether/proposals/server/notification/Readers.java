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

package de.splatgames.aether.proposals.server.notification;

import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionPermissions;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import de.splatgames.aether.proposals.server.proposal.DraftSight;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Tells whether a person may read a project now, the check every notification makes again at the moment it is
 * shown, mailed or put into a feed.
 *
 * <p>A person reads a project if the project's permissions let them read its discussions and their account, if they
 * have one, is not disabled. The answer is never kept between calls of {@link #check()}: a private project can lose
 * a reader at any time. A notification about a proposal also needs the proposal itself to exist for the person: a
 * proposal without a published version exists only for those who see the project's unpublished texts and for its
 * authors (see {@link ProposalPermissions#mayReadDrafts(Actor, Project)}).
 *
 * <h2>Thread safety</h2>
 * Thread-safe; a {@link Check} is for one thread and one task.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class Readers {

    /**
     * Finds the projects.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Decides who may read a project's discussions.
     */
    @NotNull
    private final DiscussionPermissions permissions;

    /**
     * Decides who sees the unpublished proposals of a project.
     */
    @NotNull
    private final ProposalPermissions proposalPermissions;

    /**
     * Reads the state of accounts.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the check.
     *
     * @param projects    finds the projects
     * @param permissions         decides who may read a project's discussions
     * @param proposalPermissions decides who sees the unpublished proposals of a project
     * @param database            reads the state of accounts and proposals
     * @throws NullPointerException if an argument is {@code null}
     */
    public Readers(@NotNull final ProjectRepository projects, @NotNull final DiscussionPermissions permissions,
                   @NotNull final ProposalPermissions proposalPermissions, @NotNull final JdbcClient database) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.proposalPermissions = Objects.requireNonNull(proposalPermissions, "proposalPermissions");
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Starts a check for one task, such as listing one inbox page, which remembers projects and accounts it has read
     * until the task ends.
     *
     * @return a new check
     */
    @NotNull
    public Check check() {
        return new Check();
    }

    /**
     * Answers for one task, remembering what it read so a page of fifty entries reads each project once.
     *
     * <p>Not thread-safe; used by one thread for one task and then dropped.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public final class Check {

        /**
         * The projects read so far, by key; empty for a key without a project.
         */
        @NotNull
        private final Map<String, Optional<Project>> found = new HashMap<>();

        /**
         * Whether each person read so far has an account that is not disabled.
         */
        @NotNull
        private final Map<PersonId, Boolean> usable = new HashMap<>();

        /**
         * Whether each person, project and proposal number asked so far names a proposal the person sees.
         */
        @NotNull
        private final Map<String, Boolean> seen = new HashMap<>();

        /**
         * Creates an empty check.
         */
        Check() {
            // Starts with nothing read.
        }

        /**
         * Finds a project.
         *
         * @param key the project key
         * @return the project, empty if there is none
         * @throws NullPointerException if {@code key} is {@code null}
         */
        @NotNull
        public Optional<Project> project(@NotNull final String key) {
            Objects.requireNonNull(key, "key");
            return this.found.computeIfAbsent(key, Readers.this.projects::find);
        }

        /**
         * Reads the account state of several people in one query, so the checks that follow ask the database no
         * more about them.
         *
         * @param people the people
         * @throws NullPointerException if {@code people} is or holds {@code null}
         */
        public void preload(@NotNull final Collection<PersonId> people) {
            final List<PersonId> unknown = new ArrayList<>();
            for (final PersonId person : people) {
                if (!this.usable.containsKey(Objects.requireNonNull(person, "person"))) {
                    unknown.add(person);
                    this.usable.put(person, true);
                }
            }
            if (unknown.isEmpty()) {
                return;
            }
            Readers.this.database.sql("SELECT id FROM account WHERE state = 'DISABLED' AND id = ANY(?::uuid[])")
                    .param(unknown.stream().map(person -> person.value().toString()).toArray(String[]::new))
                    .query((row, index) -> PersonId.of(row.getObject("id", UUID.class))).list()
                    .forEach(person -> this.usable.put(person, false));
        }

        /**
         * Tells whether anybody, signed in or not, may read a project: whether it is public.
         *
         * @param project the project
         * @return {@code true} if the project can be read without an account
         * @throws NullPointerException if {@code project} is {@code null}
         */
        public boolean anybodyMayRead(@NotNull final Project project) {
            return Readers.this.permissions.allows(null, DiscussionAction.READ, Objects.requireNonNull(project,
                    "project"));
        }

        /**
         * Tells whether a person may read a project now.
         *
         * @param person  the person
         * @param project the project
         * @return {@code true} if the person may read the project's discussions and their account is not disabled
         * @throws NullPointerException if an argument is {@code null}
         */
        public boolean mayRead(@NotNull final PersonId person, @NotNull final Project project) {
            Objects.requireNonNull(person, "person");
            Objects.requireNonNull(project, "project");
            return Readers.this.permissions.allows(Actor.person(person), DiscussionAction.READ, project)
                    && this.usable.computeIfAbsent(person, this::usable);
        }

        /**
         * Tells whether a person may read an item of a project now: the project as {@link #mayRead(PersonId,
         * Project)} answers, and for a proposal also the proposal itself, which does not exist for the person while
         * it has no published version unless the person sees the project's unpublished texts or is one of its
         * authors.
         *
         * @param person   the person
         * @param project  the project
         * @param proposal the number of the proposal the item belongs to, or {@code null} for an item of no proposal
         * @return {@code true} if the person may read the item
         * @throws NullPointerException if {@code person} or {@code project} is {@code null}
         */
        public boolean mayRead(@NotNull final PersonId person, @NotNull final Project project,
                               @Nullable final Integer proposal) {
            if (!this.mayRead(person, project)) {
                return false;
            }
            final DraftSight sight = this.sight(person, project);
            if (proposal == null || sight.drafts()) {
                return true;
            }
            final List<Object> params = new ArrayList<>(List.of(project.id(), proposal));
            params.addAll(sight.params());
            return this.seen.computeIfAbsent(person.value() + "/" + project.id() + "/" + proposal, ignored ->
                    Readers.this.database.sql("SELECT EXISTS (SELECT 1 FROM proposal p WHERE p.project_id = ? "
                                    + "AND p.number = ? AND " + sight.sql("p") + ")")
                            .params(params).query(Boolean.class).single());
        }

        /**
         * Returns which proposals of a project without a published version a reader sees, for queries over many
         * proposals.
         *
         * @param person  the reader, or {@code null} for anybody
         * @param project the project, which the reader may read
         * @return the sight
         * @throws NullPointerException if {@code project} is {@code null}
         */
        @NotNull
        public DraftSight sight(@Nullable final PersonId person, @NotNull final Project project) {
            return new DraftSight(Readers.this.proposalPermissions.mayReadDrafts(person == null ? null
                    : Actor.person(person), project), person);
        }

        /**
         * Tells whether a person may read the project with a key now.
         *
         * @param person the person
         * @param key    the project key
         * @return {@code true} if the project exists and the person may read it
         * @throws NullPointerException if an argument is {@code null}
         */
        public boolean mayRead(@NotNull final PersonId person, @NotNull final String key) {
            return this.project(key).map(project -> this.mayRead(person, project)).orElse(false);
        }

        /**
         * Tells whether a person may read an item of the project with a key now, as
         * {@link #mayRead(PersonId, Project, Integer)} answers.
         *
         * @param person   the person
         * @param key      the project key
         * @param proposal the number of the proposal the item belongs to, or {@code null} for an item of no proposal
         * @return {@code true} if the project exists and the person may read the item
         * @throws NullPointerException if {@code person} or {@code key} is {@code null}
         */
        public boolean mayRead(@NotNull final PersonId person, @NotNull final String key,
                               @Nullable final Integer proposal) {
            return this.project(key).map(project -> this.mayRead(person, project, proposal)).orElse(false);
        }

        /**
         * Reads whether a person's account is usable. A person without an account (an agent's person not yet
         * synchronized, say) is not refused here; the project's permissions decide alone.
         *
         * @param person the person
         * @return {@code false} only for a disabled account
         */
        private boolean usable(@NotNull final PersonId person) {
            return Readers.this.database.sql("SELECT state FROM account WHERE id = ?").param(person.value())
                    .query(String.class).optional().map(state -> !"DISABLED".equals(state)).orElse(true);
        }
    }
}
