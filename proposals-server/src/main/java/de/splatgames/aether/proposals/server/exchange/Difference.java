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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One part of a proposal in which a file and the server say different things: the title, a header value, a section or
 * the state.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param part   the part as the file names it, such as {@code "Summary"}, a header label, {@code "the title"} or
 *               {@code "the state"}
 * @param file   what the file says
 * @param server what the server says
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Difference(@NotNull String part, @NotNull String file, @NotNull String server) {

    /**
     * Checks the references.
     *
     * @param part   the part as the file names it
     * @param file   what the file says
     * @param server what the server says
     * @throws NullPointerException if an argument is {@code null}
     */
    public Difference {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(server, "server");
    }
}
