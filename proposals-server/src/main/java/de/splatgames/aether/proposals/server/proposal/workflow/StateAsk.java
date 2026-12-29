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

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.Located;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * An ask for a state change, or the decline of one, that was just written, as the {@link StateMoveListener}s see it
 * inside its transaction.
 *
 * <p>For an ask ({@link TrailKind#ASKED}) the recipients are the people who may make the move, without the asker;
 * for a decline ({@link TrailKind#ASK_DECLINED}) they are the people who had asked, without the one who declined.
 *
 * @param located    the project and the proposal, locked
 * @param entry      the trail entry just written
 * @param recipients the people the ask or the decline concerns, in a stable order, without its actor
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StateAsk(@NotNull Located located,
                       @NotNull TrailEntry entry,
                       @NotNull @Unmodifiable List<PersonId> recipients) {

    /**
     * Checks the values and copies the recipients.
     *
     * @param located    the project and the proposal, locked
     * @param entry      the trail entry, an ask or a decline
     * @param recipients the people it concerns
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the entry is neither an ask nor a decline
     */
    public StateAsk {
        Objects.requireNonNull(located, "located");
        Objects.requireNonNull(entry, "entry");
        recipients = List.copyOf(Objects.requireNonNull(recipients, "recipients"));
        if (entry.kind() != TrailKind.ASKED && entry.kind() != TrailKind.ASK_DECLINED) {
            throw new IllegalArgumentException("an ask or a decline, not " + entry.kind());
        }
    }
}
