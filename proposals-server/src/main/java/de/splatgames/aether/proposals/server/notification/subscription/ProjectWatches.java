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

package de.splatgames.aether.proposals.server.notification.subscription;

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.MemberRole;
import de.splatgames.aether.proposals.server.project.ProjectCreated;
import de.splatgames.aether.proposals.server.project.settings.MemberAdded;
import de.splatgames.aether.proposals.server.project.settings.MemberRoleChanged;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Lets the people who work on a project watch all of it without asking: the person who creates it, the deciders it
 * is created with, and everyone who becomes a member who writes in it, also by a change of role. Readers are left
 * out; they read, and choose for themselves what to follow.
 *
 * <p>Such a watch is {@link WatchLevel#ALL} with the origin {@link WatchOrigin#MEMBER} and never replaces a watch the
 * person has for the project already, so a level someone chose, muting included, stays. Each watch is written in the
 * transaction that published the event, so a creation or membership that rolls back leaves no watch behind.
 *
 * <p>Thread-safe; it holds no state of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Subscriptions#watchFor(PersonId, UUID, WatchTarget, int, WatchOrigin, Instant)
 */
@Component
public class ProjectWatches {

    /**
     * The subscriptions.
     */
    @NotNull
    private final Subscriptions subscriptions;

    /**
     * Creates the listener.
     *
     * @param subscriptions writes the watches
     * @throws NullPointerException if {@code subscriptions} is {@code null}
     */
    public ProjectWatches(@NotNull final Subscriptions subscriptions) {
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions");
    }

    /**
     * Lets the owner and the first deciders of a new project watch it.
     *
     * @param created the creation, published inside the transaction that wrote it
     * @throws NullPointerException if {@code created} is {@code null}
     */
    @EventListener
    public void created(@NotNull final ProjectCreated created) {
        Objects.requireNonNull(created, "created");
        final Set<PersonId> people = new LinkedHashSet<>();
        people.add(created.owner());
        people.addAll(created.deciders());
        for (final PersonId person : people) {
            this.watch(person, created.project(), created.at());
        }
    }

    /**
     * Lets a new member who writes in the project watch it.
     *
     * @param added the membership, published inside the transaction that wrote it
     * @throws NullPointerException if {@code added} is {@code null}
     */
    @EventListener
    public void joined(@NotNull final MemberAdded added) {
        if (Objects.requireNonNull(added, "added").role() == MemberRole.MEMBER) {
            this.watch(added.person(), added.project(), added.at());
        }
    }

    /**
     * Lets a reader who becomes a member who writes watch the project. A member who becomes a reader keeps the
     * watch; they can end it themselves.
     *
     * @param changed the change, published inside the transaction that wrote it
     * @throws NullPointerException if {@code changed} is {@code null}
     */
    @EventListener
    public void roleChanged(@NotNull final MemberRoleChanged changed) {
        if (Objects.requireNonNull(changed, "changed").to() == MemberRole.MEMBER) {
            this.watch(changed.person(), changed.project(), changed.at());
        }
    }

    /**
     * Watches the whole project for a person, unless they have a watch for it.
     *
     * @param person  the person
     * @param project the project's id
     * @param at      when
     */
    private void watch(@NotNull final PersonId person, @NotNull final UUID project, @NotNull final Instant at) {
        this.subscriptions.watchFor(person, project, WatchTarget.PROJECT, 0, WatchOrigin.MEMBER, at);
    }
}
