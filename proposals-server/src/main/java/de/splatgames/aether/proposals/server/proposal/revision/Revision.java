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

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * A published version of a proposal.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param proposal        the proposal's identifier
 * @param number          the version number, from 1
 * @param templateVersion the template version the text is written for
 * @param content         the full text
 * @param message         what the version changes, in the author's words; may be empty
 * @param author          who published it, and whether through an agent
 * @param createdAt       when it was published
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Revision(@NotNull UUID proposal,
                       int number,
                       int templateVersion,
                       @NotNull ProposalContent content,
                       @NotNull String message,
                       @NotNull Actor author,
                       @NotNull Instant createdAt) {

    /**
     * Checks that no reference is missing.
     *
     * @param proposal        the proposal
     * @param number          the number
     * @param templateVersion the template version
     * @param content         the text
     * @param message         the message
     * @param author          the author
     * @param createdAt       the time
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public Revision {
        Objects.requireNonNull(proposal, "proposal");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
