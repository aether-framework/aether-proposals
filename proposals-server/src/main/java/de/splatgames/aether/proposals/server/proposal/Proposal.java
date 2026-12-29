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

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * A proposal as stored: its number, state, newest published version and shared draft.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id                   the identifier
 * @param project              the project's identifier
 * @param number               the number within the project, from 1, never reused
 * @param title                the title of the newest published version, or of the draft before the first one
 * @param state                the key of the current state
 * @param stateEnteredAt       when the proposal entered its current state
 * @param headRevision         the number of the newest published version, 0 before the first
 * @param draft                the shared draft's text
 * @param draftTemplateVersion the template version the draft is stored for
 * @param draftVersion         how many times the draft was saved, from 1; every save names it and increases it
 * @param draftUpdatedAt       when the draft was last saved
 * @param draftUpdatedBy       who saved it last
 * @param createdAt            when the proposal was created
 * @param createdBy            who created it
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Proposal(@NotNull UUID id,
                       @NotNull UUID project,
                       int number,
                       @NotNull String title,
                       @NotNull String state,
                       @NotNull Instant stateEnteredAt,
                       int headRevision,
                       @NotNull ProposalContent draft,
                       int draftTemplateVersion,
                       long draftVersion,
                       @NotNull Instant draftUpdatedAt,
                       @NotNull PersonId draftUpdatedBy,
                       @NotNull Instant createdAt,
                       @NotNull PersonId createdBy) {

    /**
     * Checks that no reference is missing.
     *
     * @param id                   the identifier
     * @param project              the project
     * @param number               the number
     * @param title                the title
     * @param state                the state
     * @param stateEnteredAt       when the state was entered
     * @param headRevision         the newest version number
     * @param draft                the draft
     * @param draftTemplateVersion the draft's template version
     * @param draftVersion         the draft's save count
     * @param draftUpdatedAt       when the draft was saved
     * @param draftUpdatedBy       who saved the draft
     * @param createdAt            when the proposal was created
     * @param createdBy            who created it
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public Proposal {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(stateEnteredAt, "stateEnteredAt");
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(draftUpdatedAt, "draftUpdatedAt");
        Objects.requireNonNull(draftUpdatedBy, "draftUpdatedBy");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(createdBy, "createdBy");
    }
}
