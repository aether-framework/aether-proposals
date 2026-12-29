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

package de.splatgames.aether.proposals.server.discussion.decision;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A decision in its fixed shape: what was reviewed, on which version, the objections and their answers, the outcome
 * and the reason. It is written with the state change it records and never changes. Its post, of kind
 * "decision", holds the reason as its words and carries the author and time.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param discussion the identifier of the discussion
 * @param postSeq    the number of the decision post
 * @param trailSeq   the number of the trail line of the state change
 * @param from       the key of the state before
 * @param to         the key of the state after
 * @param revision   the version decided on; {@code 0} if the proposal had no published version, as when an
 *                   unpublished draft is withdrawn
 * @param reviewed   what was reviewed, in a line: the proposal's title as of that version
 * @param outcome    the outcome as readers see it: the name of the state after
 * @param reason     why
 * @param answers    the objections weighed and their answers: concern posts first by number, then held positions
 *                   by person
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Decision(@NotNull UUID discussion,
                       int postSeq,
                       int trailSeq,
                       @NotNull String from,
                       @NotNull String to,
                       int revision,
                       @NotNull String reviewed,
                       @NotNull String outcome,
                       @NotNull String reason,
                       @NotNull @Unmodifiable List<DecisionAnswer> answers) {

    /**
     * Checks the values and copies the answers.
     *
     * @param discussion the identifier of the discussion
     * @param postSeq    the number of the decision post
     * @param trailSeq   the number of the trail line of the state change
     * @param from       the key of the state before
     * @param to         the key of the state after
     * @param revision   the version decided on, or {@code 0} without a published version
     * @param reviewed   what was reviewed, in a line: the proposal's title as of that version
     * @param outcome    the outcome as readers see it: the name of the state after
     * @param reason     why
     * @param answers    the objections weighed and their answers: concern posts first by number, then held positions by
     *                   person
     * @throws NullPointerException if an argument is {@code null}
     */
    public Decision {
        Objects.requireNonNull(discussion, "discussion");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(reviewed, "reviewed");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(reason, "reason");
        answers = List.copyOf(answers);
    }
}
