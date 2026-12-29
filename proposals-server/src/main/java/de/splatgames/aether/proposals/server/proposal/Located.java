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

import de.splatgames.aether.proposals.server.project.Project;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A proposal together with its project, as found for an actor.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param project  the project
 * @param proposal the proposal
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Located(@NotNull Project project, @NotNull Proposal proposal) {

    /**
     * Checks that no reference is missing.
     *
     * @param project  the project
     * @param proposal the proposal
     * @throws NullPointerException if an argument is {@code null}
     */
    public Located {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(proposal, "proposal");
    }

    /**
     * Returns the proposal's number as readers see it.
     *
     * @return for example {@code XIP-0007}
     */
    @NotNull
    public String displayNumber() {
        return this.project.formatNumber(this.proposal.number());
    }
}
