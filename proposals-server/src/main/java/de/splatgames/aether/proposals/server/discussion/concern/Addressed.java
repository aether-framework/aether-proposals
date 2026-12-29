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

package de.splatgames.aether.proposals.server.discussion.concern;

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * An author's mark that a post was answered in a version of the proposal ("resolved in version 4"). The mark tells
 * readers where to look; it does not resolve a concern, which only its raiser does.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param revision the version that answers the post
 * @param note     what changed, empty if nothing was written
 * @param by       who marked it, and whether an agent did it for them
 * @param at       when
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Addressed(int revision, @NotNull String note, @NotNull Actor by, @NotNull Instant at) {

    /**
     * Checks the values.
     *
     * @param revision the version that answers the post
     * @param note     what changed, empty if nothing was written
     * @param by       who marked it, and whether an agent did it for them
     * @param at       when
     * @throws NullPointerException if a required argument is {@code null}
     */
    public Addressed {
        Objects.requireNonNull(note, "note");
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(at, "at");
    }
}
