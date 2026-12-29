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
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One objection a decision weighed and what the decider answered: either a concern raised in a post of the
 * discussion, or a concern or objection a person held as their position on the proposal.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param post        the number of the post that raised the concern, or {@code null} for a held position
 * @param postVersion the wording of that post the decider answered, or {@code null} for a held position
 * @param person      the person: the post's author, or the one holding the position
 * @param stance      the stance of a held position, {@code null} for a concern post
 * @param revision    the version the position was taken on, {@code null} for a concern post
 * @param answer      the decider's answer; required for a concern post, may be empty for a held position
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DecisionAnswer(@Nullable Integer post,
                             @Nullable Integer postVersion,
                             @NotNull PersonId person,
                             @Nullable Stance stance,
                             @Nullable Integer revision,
                             @NotNull String answer) {

    /**
     * Checks the values.
     *
     * @param post        the number of the post that raised the concern, or {@code null} for a held position
     * @param postVersion the wording of that post the decider answered, or {@code null} for a held position
     * @param person      the person: the post's author, or the one holding the position
     * @param stance      the stance of a held position, {@code null} for a concern post
     * @param revision    the version the position was taken on, {@code null} for a concern post
     * @param answer      the decider's answer; required for a concern post, may be empty for a held position
     * @throws NullPointerException     if a required argument is {@code null}
     * @throws IllegalArgumentException if it is neither exactly a concern post nor exactly a held position
     */
    public DecisionAnswer {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(answer, "answer");
        final boolean concernPost = post != null && postVersion != null && stance == null && revision == null;
        final boolean heldPosition = post == null && postVersion == null && stance != null && revision != null;
        if (!concernPost && !heldPosition) {
            throw new IllegalArgumentException("An answer is to a concern post or to a held position");
        }
    }
}
