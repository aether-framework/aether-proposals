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


package de.splatgames.aether.proposals.server.exchange;

import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.person.Actor;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A project's exchange format as imports and exports use it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param format   the format
 * @param stored   whether the owner stored it; {@code false} if it is derived from the template
 * @param problems why a stored format no longer fits the current template; empty if it fits
 * @param storedBy who last stored it, and whether an agent did it for them; {@code null} for a derived format
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FormatView(@NotNull ExchangeFormat format,
                         boolean stored,
                         @NotNull @Unmodifiable List<String> problems,
                         @Nullable Actor storedBy) {

    /**
     * Checks the values and copies the problems.
     *
     * @param format   the format
     * @param stored   whether the owner stored it; {@code false} if it is derived from the template
     * @param problems why a stored format no longer fits the current template; empty if it fits
     * @param storedBy who last stored it, or {@code null} for a derived format
     * @throws NullPointerException if {@code format} or {@code problems} is {@code null}
     */
    public FormatView {
        Objects.requireNonNull(format, "format");
        problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
    }
}
