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

import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Hears of every change to a proposal row, in the transaction that makes it.
 *
 * <p>Anything kept beside a proposal that must never lag behind it (the search index) listens here: the
 * {@link ProposalRepository} calls every listener right after each write, before the transaction commits. A listener
 * that throws rolls the change back with it, so it must only fail where the change itself must not happen.
 *
 * <p>Implementations are called from many threads at once and must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProposalRepository
 */
@FunctionalInterface
public interface ProposalChangeListener {

    /**
     * Hears of a change.
     *
     * @param proposal the id of the changed proposal
     * @param change   what changed
     */
    void changed(@NotNull final UUID proposal, @NotNull final Change change);

    /**
     * What changed in a proposal.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Change {

        /**
         * The proposal was created with its first author.
         */
        CREATED,

        /**
         * Someone became one of its authors.
         */
        AUTHORS,

        /**
         * Its shared draft was saved.
         */
        DRAFT_SAVED,

        /**
         * A new version was published and is now the newest.
         */
        PUBLISHED,

        /**
         * It moved to another state, or its state was renamed by a template change.
         */
        STATE_CHANGED
    }
}
