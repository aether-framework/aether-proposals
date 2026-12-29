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

package de.splatgames.aether.proposals.server.proposal.position;

import de.splatgames.aether.proposals.server.proposal.Located;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Takes part in every position set on a proposal's version, inside its transaction: what a listener writes commits
 * or rolls back together with the position. A failure refuses the position.
 *
 * <p>The discussions write the reason given with a position into the proposal's discussion and tell the proposal's
 * authors this way. Listeners are Spring beans; the {@link PositionService} asks for them at every position.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface PositionListener {

    /**
     * Reacts to a position that was just written, before its transaction commits.
     *
     * @param located  the proposal, locked
     * @param position the position, with who holds it, the version and the stance
     * @param reason   the reason given with it, stripped, or {@code null} for none
     */
    void taken(@NotNull final Located located, @NotNull final Position position, @Nullable final String reason);
}
