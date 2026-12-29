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

package de.splatgames.aether.proposals.server.proposal.revision;

import de.splatgames.aether.proposals.server.proposal.Located;
import org.jetbrains.annotations.NotNull;

/**
 * Takes part in every newly published version of a proposal, inside its transaction: what a listener writes commits
 * or rolls back together with the version. A failure refuses the version.
 *
 * <p>The notifications tell the people who hold a position on the proposal and its followers this way. Listeners
 * are Spring beans; the proposal service asks for them at every publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface VersionListener {

    /**
     * Reacts to a version that was just published, before its transaction commits.
     *
     * @param located  the proposal, locked, as it was before the version
     * @param revision the new version, with its number, its author and the author's note
     */
    void published(@NotNull final Located located, @NotNull final Revision revision);
}
