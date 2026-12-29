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


package de.splatgames.aether.proposals.server.proposal;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A page of a project's proposals, highest number first.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param items the proposals on the page
 * @param below the number the next page starts below, or {@code null} if this is the last page
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProposalPage(@NotNull @Unmodifiable List<Located> items, @Nullable Integer below) {

    /**
     * Copies the items.
     *
     * @param items the proposals
     * @param below where the next page starts, or {@code null}
     * @throws NullPointerException if {@code items} is or holds {@code null}
     */
    public ProposalPage {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }
}
