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

package de.splatgames.aether.proposals.server.notification.mail;

import de.splatgames.aether.proposals.server.notification.inbox.InboxReason;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What one notification mail tells.
 *
 * <p>Immutable and thread-safe.
 *
 * @param reason      why the person is told
 * @param project     the project key
 * @param projectName the project's name
 * @param discussion  the discussion number
 * @param proposal    the proposal number, or {@code null} for a general topic
 * @param post        the post number
 * @param item        how the proposal or topic is named, such as {@code AP-0004 Dark mode}
 * @param actor       who acted
 * @param agent       the agent that acted for {@code actor}, or {@code null}
 * @param excerpt     the start of the post; for news without a post of its own, such as a move or an answer, the
 *                    note that came with it; or {@code null} if there is none to show
 * @param from        for a decision or a move, the state before; for an ask or its decline, the state the proposal
 *                    is in; otherwise {@code null}
 * @param to          for a decision or a move, the state after; for an ask or its decline, the state asked for;
 *                    otherwise {@code null}
 * @param version     for an answered post, the version that answers it; otherwise {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Notice(@NotNull InboxReason reason, @NotNull String project, @NotNull String projectName,
                     int discussion, @Nullable Integer proposal, int post, @NotNull String item,
                     @NotNull PersonId actor, @Nullable String agent, @Nullable String excerpt, @Nullable String from,
                     @Nullable String to, @Nullable Integer version) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component that may not be {@code null} is
     * @throws IllegalArgumentException if a decision, a move, an ask or a decline lacks {@code from} or {@code to},
     *                                  or an answer lacks its version
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Notice {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(projectName, "projectName");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(actor, "actor");
        final boolean moves = reason == InboxReason.DECISION || reason == InboxReason.MOVED
                || reason == InboxReason.GRANTED || reason == InboxReason.REQUEST || reason == InboxReason.DECLINED;
        if (moves && (from == null || to == null)) {
            throw new IllegalArgumentException("a decision, a move or an ask names the state before and after");
        }
        if (reason == InboxReason.ANSWERED && version == null) {
            throw new IllegalArgumentException("an answer names its version");
        }
    }
}
