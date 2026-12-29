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

package de.splatgames.aether.proposals.server.notification.inbox;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One event told to one person, as {@link Inbox#fold} takes it.
 *
 * <p>Immutable and thread-safe.
 *
 * @param person     who is told
 * @param project    the project's id
 * @param discussion the discussion number
 * @param proposal   the proposal number, or {@code null} for a general topic
 * @param post       the post the event is about
 * @param counted    whether the post counts as new for the entry: {@code false} for an event about an older post,
 *                   such as an answered concern
 * @param reason     why the person is told
 * @param actor      who caused the event
 * @param at         when it happened
 * @param digest     whether the entry waits for the person's daily digest mail
 * @param mailed     whether a mail about this event went out at once, so the entry no longer waits for the digest
 * @param from       for news without a post: the state the proposal was in; otherwise {@code null}
 * @param to         for news without a post: the state asked for or entered, or the role of a new member; otherwise
 *                   {@code null}
 * @param note       for news without a post: the reason or note given with it, or {@code null} for none
 * @param version    for an answer in a version: that version; otherwise {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Fold(@NotNull PersonId person, @NotNull UUID project, int discussion, @Nullable Integer proposal,
                   int post, boolean counted, @NotNull InboxReason reason, @NotNull Actor actor, @NotNull Instant at,
                   boolean digest, boolean mailed, @Nullable String from, @Nullable String to,
                   @Nullable String note, @Nullable Integer version) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a required component is {@code null}
     * @throws IllegalArgumentException if {@code discussion} or {@code post} is below 1, or, for a membership, not 0
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Fold {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(at, "at");
        final boolean membership = reason == InboxReason.MEMBER || reason == InboxReason.JOINED;
        if (membership ? discussion != 0 || post != 0 : discussion < 1 || post < 1) {
            throw new IllegalArgumentException(membership ? "a membership names no discussion"
                    : "discussion and post numbers start at 1");
        }
    }

    /**
     * Creates a fold of an event about a post, which carries no states, note or version.
     *
     * @param person     who is told
     * @param project    the project's id
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null} for a general topic
     * @param post       the post the event is about
     * @param counted    whether the post counts as new for the entry
     * @param reason     why the person is told
     * @param actor      who caused the event
     * @param at         when it happened
     * @param digest     whether the entry waits for the person's daily digest mail
     * @param mailed     whether a mail about this event went out at once
     * @throws NullPointerException     if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code discussion} or {@code post} is below 1
     */
    public Fold(@NotNull final PersonId person, @NotNull final UUID project, final int discussion,
                @Nullable final Integer proposal, final int post, final boolean counted,
                @NotNull final InboxReason reason, @NotNull final Actor actor, @NotNull final Instant at,
                final boolean digest, final boolean mailed) {
        this(person, project, discussion, proposal, post, counted, reason, actor, at, digest, mailed, null, null,
                null, null);
    }

    /**
     * Creates the fold of a new membership: an entry of its own that names the project and the role, no discussion.
     *
     * @param person  who was added
     * @param project the project's id
     * @param role    the role, such as {@code member}
     * @param actor   who added them
     * @param at      when
     * @return the fold
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Fold member(@NotNull final PersonId person, @NotNull final UUID project, @NotNull final String role,
                              @NotNull final Actor actor, @NotNull final Instant at) {
        return new Fold(person, project, 0, null, 0, false, InboxReason.MEMBER, actor, at, false, false, null,
                Objects.requireNonNull(role, "role"), null, null);
    }

    /**
     * Creates the fold of a change of role: the membership's entry, which now names the role the person had and the
     * one they have.
     *
     * @param person  the member
     * @param project the project's id
     * @param from    the role they had, such as {@code reader}
     * @param to      the role they have now, such as {@code member}
     * @param actor   who changed it
     * @param at      when
     * @return the fold
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Fold roleChanged(@NotNull final PersonId person, @NotNull final UUID project,
                                   @NotNull final String from, @NotNull final String to, @NotNull final Actor actor,
                                   @NotNull final Instant at) {
        return new Fold(person, project, 0, null, 0, false, InboxReason.MEMBER, actor, at, false, false,
                Objects.requireNonNull(from, "from"), Objects.requireNonNull(to, "to"), null, null);
    }

    /**
     * Creates the fold that tells whoever sent an invitation that the person joined the project: an entry of its own
     * that names the project, the newcomer as actor and their role, no discussion.
     *
     * @param inviter who sent the invitation
     * @param project the project's id
     * @param role    the newcomer's role, such as {@code member}
     * @param joined  the newcomer
     * @param at      when they joined
     * @return the fold
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Fold joined(@NotNull final PersonId inviter, @NotNull final UUID project, @NotNull final String role,
                              @NotNull final Actor joined, @NotNull final Instant at) {
        return new Fold(inviter, project, 0, null, 0, false, InboxReason.JOINED, joined, at, false, false, null,
                Objects.requireNonNull(role, "role"), null, null);
    }

    /**
     * Creates a fold of an event that was not mailed at once.
     *
     * @param person     who is told
     * @param project    the project's id
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null} for a general topic
     * @param post       the post the event is about
     * @param counted    whether the post counts as new for the entry
     * @param reason     why the person is told
     * @param actor      who caused the event
     * @param at         when it happened
     * @param digest     whether the entry waits for the person's daily digest mail
     * @throws NullPointerException     if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code discussion} or {@code post} is below 1
     */
    public Fold(@NotNull final PersonId person, @NotNull final UUID project, final int discussion,
                @Nullable final Integer proposal, final int post, final boolean counted,
                @NotNull final InboxReason reason, @NotNull final Actor actor, @NotNull final Instant at,
                final boolean digest) {
        this(person, project, discussion, proposal, post, counted, reason, actor, at, digest, false);
    }
}
