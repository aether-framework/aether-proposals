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

import de.splatgames.aether.proposals.server.person.PersonId;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * That a moderator hid a post, and why. The post's words are kept; readers see this trace in their place.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param at     when
 * @param by     who hid it
 * @param reason why
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Hidden(@NotNull Instant at, @NotNull PersonId by, @NotNull String reason) {

    /**
     * Checks the values.
     *
     * @param at     when
     * @param by     who hid it
     * @param reason why
     * @throws NullPointerException if an argument is {@code null}
     */
    public Hidden {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(reason, "reason");
    }
}
