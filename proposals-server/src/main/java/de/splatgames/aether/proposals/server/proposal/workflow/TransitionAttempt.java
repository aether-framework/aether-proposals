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


package de.splatgames.aether.proposals.server.proposal.workflow;

import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The facts a state change is judged on: where the proposal is, where it should go, who asks, and what holds at this
 * moment.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param from           the key of the current state
 * @param to             the key of the target state
 * @param roles          the roles the person holds; {@link TransitionRole#PARTICIPANT} is always added
 * @param reason         the reason the person wrote, or {@code null}
 * @param head           the newest published version's text, or {@code null} if none is published
 * @param openObjections how many people hold an objection on the newest published version, taken on it or carried
 *                       over
 * @param stateEnteredAt when the proposal entered its current state
 * @param now            the moment of the attempt
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TransitionRules
 */
public record TransitionAttempt(@NotNull String from,
                                @NotNull String to,
                                @NotNull @Unmodifiable Set<TransitionRole> roles,
                                @Nullable String reason,
                                @Nullable ProposalContent head,
                                int openObjections,
                                @NotNull Instant stateEnteredAt,
                                @NotNull Instant now) {

    /**
     * Checks the values and adds the participant role.
     *
     * @param from           the current state
     * @param to             the target state
     * @param roles          the roles
     * @param reason         the reason, or {@code null}
     * @param head           the newest version's text, or {@code null}
     * @param openObjections the number of objections
     * @param stateEnteredAt when the current state was entered
     * @param now            the moment of the attempt
     * @throws NullPointerException if an argument other than {@code reason} or {@code head} is {@code null}
     */
    public TransitionAttempt {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(stateEnteredAt, "stateEnteredAt");
        Objects.requireNonNull(now, "now");
        final EnumSet<TransitionRole> held = EnumSet.of(TransitionRole.PARTICIPANT);
        held.addAll(Objects.requireNonNull(roles, "roles"));
        roles = Collections.unmodifiableSet(held);
    }
}
