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
import org.jetbrains.annotations.NotNull;

/**
 * A proposal's shared draft as a reader sees it: always in the shape of the project's current template.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param located         the proposal and its project
 * @param content         the draft's text under the current template
 * @param templateVersion the current template version; a save names it
 * @param draftVersion    the draft's save count; a save names it
 * @param updatedAt       when the draft was last saved
 * @param updatedBy       who saved it last
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DraftView(@NotNull Located located,
                        @NotNull ProposalContent content,
                        int templateVersion,
                        long draftVersion,
                        @NotNull Instant updatedAt,
                        @NotNull PersonId updatedBy) {

    /**
     * Checks that no reference is missing.
     *
     * @param located         the proposal
     * @param content         the text
     * @param templateVersion the template version
     * @param draftVersion    the save count
     * @param updatedAt       the time
     * @param updatedBy       the person
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public DraftView {
        Objects.requireNonNull(located, "located");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(updatedAt, "updatedAt");
        Objects.requireNonNull(updatedBy, "updatedBy");
    }
}
