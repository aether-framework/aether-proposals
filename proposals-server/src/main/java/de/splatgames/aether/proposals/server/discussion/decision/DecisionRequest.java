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

import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a decider sends to decide a proposal.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param from     the state the decider saw
 * @param to       the state the decision moves the proposal to
 * @param revision the version the decider decided on; must be the newest
 * @param reason   why; may be empty where the template asks for no note on the move
 * @param answers  the answers to the objections: one for every open concern post, and any for held positions
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DecisionRequest(@NotNull String from,
                              @NotNull String to,
                              int revision,
                              @NotNull String reason,
                              @NotNull @Unmodifiable List<Answer> answers) {

    /**
     * Checks the values and copies the answers.
     *
     * @param from     the state the decider saw
     * @param to       the state the decision moves the proposal to
     * @param revision the version the decider decided on; must be the newest
     * @param reason   why; may be empty where the template asks for no note on the move
     * @param answers  the answers to the objections: one for every open concern post, and any for held positions
     * @throws NullPointerException if an argument is {@code null}
     */
    public DecisionRequest {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(reason, "reason");
        answers = List.copyOf(answers);
    }

    /**
     * One answer: to the concern of a post, or to the position a person holds.
     *
     * @param post   the number of the concern post, or {@code null}
     * @param person the person holding a concern or objection as their position, or {@code null}
     * @param answer the answer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Answer(@Nullable Integer post, @Nullable PersonId person, @NotNull String answer) {

        /**
         * Checks the values.
         *
         * @param post   the number of the concern post, or {@code null}
         * @param person the person holding a concern or objection as their position, or {@code null}
         * @param answer the answer
         * @throws NullPointerException if {@code answer} is {@code null}
         */
        public Answer {
            Objects.requireNonNull(answer, "answer");
        }
    }
}
