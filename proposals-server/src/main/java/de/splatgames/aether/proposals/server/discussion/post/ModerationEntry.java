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

package de.splatgames.aether.proposals.server.discussion.post;

import com.fasterxml.jackson.annotation.JsonProperty;
import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One line of a post's moderation trace. Lines are written once and never changed.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param seq    the number within the post, from 1
 * @param action whether the post was hidden or restored
 * @param at     when
 * @param actor  who, and whether through an agent
 * @param reason why; required for hiding, may be empty for restoring
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ModerationEntry(int seq, @NotNull Action action, @NotNull Instant at, @NotNull Actor actor,
                              @NotNull String reason) {

    /**
     * Checks the values.
     *
     * @param seq    the number within the post, from 1
     * @param action whether the post was hidden or restored
     * @param at     when
     * @param actor  who, and whether through an agent
     * @param reason why; required for hiding, may be empty for restoring
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModerationEntry {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(reason, "reason");
    }

    /**
     * What a moderator did.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Action {

        /**
         * Hid the post.
         */
        @JsonProperty("hidden")
        HIDDEN,

        /**
         * Restored it.
         */
        @JsonProperty("restored")
        RESTORED;

        /**
         * Returns the name in the database and in JSON.
         *
         * @return {@code hidden} or {@code restored}
         */
        @NotNull
        public String code() {
            return this == HIDDEN ? "hidden" : "restored";
        }

        /**
         * Returns the action with a stored name.
         *
         * @param code the stored name
         * @return the action
         * @throws IllegalArgumentException if the name is unknown
         */
        @NotNull
        public static Action fromCode(@NotNull final String code) {
            return switch (code) {
                case "hidden" -> HIDDEN;
                case "restored" -> RESTORED;
                default -> throw new IllegalArgumentException("Unknown moderation action " + code);
            };
        }
    }
}
