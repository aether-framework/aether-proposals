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

package de.splatgames.aether.proposals.server.project.listing;

import de.splatgames.aether.proposals.server.project.Visibility;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A project as the list of projects shows it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key           the key in addresses
 * @param name          the name readers see
 * @param description   what the project is about, or {@code null} if it has no description
 * @param visibility    who can read it
 * @param openProposals how many of its proposals are still undecided: not accepted, delivered or closed, drafts
 *                      included
 * @param inReview      how many of its proposals are in a review state
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ListedProject(@NotNull String key,
                            @NotNull String name,
                            @Nullable String description,
                            @NotNull Visibility visibility,
                            int openProposals,
                            int inReview) {

    /**
     * Checks that no required value is missing.
     *
     * @param key           the key
     * @param name          the name
     * @param description   the description, or {@code null}
     * @param visibility    the visibility
     * @param openProposals the open proposals
     * @param inReview      the proposals in review
     * @throws NullPointerException if {@code key}, {@code name} or {@code visibility} is {@code null}
     */
    public ListedProject {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(visibility, "visibility");
    }
}
