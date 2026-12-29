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

package de.splatgames.aether.proposals.server.discussion;

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * How a topic was resolved.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param at   when
 * @param by   who resolved it, and whether an agent did it for them
 * @param note the closing line, empty if none was written
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Resolution(@NotNull Instant at, @NotNull Actor by, @NotNull String note) {

    /**
     * Checks the values.
     *
     * @param at   when
     * @param by   who resolved it, and whether an agent did it for them
     * @param note the closing line, empty if none was written
     * @throws NullPointerException if an argument is {@code null}
     */
    public Resolution {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(note, "note");
    }
}
