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

package de.splatgames.aether.proposals.server.notification.inbox;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One page of an inbox, newest first.
 *
 * <p>Immutable and thread-safe.
 *
 * @param entries the entries
 * @param next    the cursor of the next page, or {@code null} after the last
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record InboxPage(@NotNull @Unmodifiable List<InboxEntry> entries, @Nullable String next) {

    /**
     * Copies the entries.
     *
     * @throws NullPointerException if {@code entries} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public InboxPage {
        entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
    }
}
