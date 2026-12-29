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

import de.splatgames.aether.proposals.server.person.PersonId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One entry of a person's inbox: everything new about posts in one discussion since the person last read the entry,
 * or the newest news of one kind without a post (an ask, a decline, a state move, an answer in a version, a
 * membership), which keeps an entry of its own.
 *
 * <p>Immutable and thread-safe.
 *
 * @param id          the entry's id, stable while the entry exists
 * @param project     the project key
 * @param projectName the project's name
 * @param discussion  the discussion number
 * @param proposal    the proposal number, or {@code null} for a general topic
 * @param label       the proposal's formatted number such as {@code XIP-0012}, or {@code null} for a general topic
 * @param title       the proposal's or topic's title
 * @param reason      the strongest reason folded in since the entry was last read
 * @param posts       the new posts since then
 * @param firstPost   the first post the person has not seen, which the entry links to
 * @param lastPost    the newest post folded in
 * @param lastActor   who caused the newest event
 * @param lastActorName the display name of {@code lastActor}, or {@code null} if the account is gone
 * @param lastAgent   the agent that acted for {@code lastActor}, or {@code null} if the person acted
 * @param updatedAt   when the newest event happened
 * @param readAt      when the person read the entry, or {@code null} while it is unread
 * @param replyToYou  whether a post folded in since then answers a post of the person
 * @param excerpt     for news about posts, the start of the post the entry is mostly about, on one line and without
 *                    the lines it quotes: for a mention, a quote or a concern the post that gave that reason, else
 *                    the newest answer to the person if there is one, else the newest post;
 *                    {@code null} if that post is hidden or has nothing to quote. For news without a post, the reason
 *                    or note given with it, or {@code null} for none
 * @param from        for an ask, a decline or a state move, the state the proposal was in; otherwise {@code null}
 * @param to          for an ask or a decline, the state asked for; for a state move, the state entered; for a
 *                    membership, the role; otherwise {@code null}
 * @param version     for an answer in a version, that version; otherwise {@code null}
 * @param concern     for an answer in a version, whether the answered post raised a concern; otherwise {@code false}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record InboxEntry(@NotNull UUID id, @NotNull String project, @NotNull String projectName, int discussion,
                         @Nullable Integer proposal, @Nullable String label, @NotNull String title,
                         @NotNull InboxReason reason, int posts, int firstPost, int lastPost,
                         @NotNull PersonId lastActor, @Nullable String lastActorName, @Nullable String lastAgent,
                         @NotNull Instant updatedAt,
                         @Nullable Instant readAt, boolean replyToYou, @Nullable String excerpt,
                         @Nullable String from, @Nullable String to, @Nullable Integer version, boolean concern) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public InboxEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(projectName, "projectName");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(lastActor, "lastActor");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }

    /**
     * Tells whether the entry is unread.
     *
     * @return {@code true} while the person has not read it
     */
    public boolean unread() {
        return this.readAt == null;
    }
}
