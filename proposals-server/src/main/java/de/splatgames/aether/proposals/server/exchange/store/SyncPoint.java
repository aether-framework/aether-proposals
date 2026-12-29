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


package de.splatgames.aether.proposals.server.exchange.store;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Where the last import that wrote a proposal, or found it equal to its file, left it.
 *
 * <p>A later import compares both sides with this point: a file whose hash is still {@link #fileHash()} is unchanged
 * since; a proposal whose newest version, draft save count and state are still these is unchanged in the tool since.
 * Only when one side alone changed does an import know which text is newer.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param proposal     the proposal
 * @param fileName     the file name of that import
 * @param fileHash     the SHA-256 of the file's text (UTF-8, line feeds), in lower-case hex
 * @param revision     the proposal's newest version right after
 * @param draftVersion its draft save count right after
 * @param state        its state right after
 * @param at           when the import ran
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SyncPoint(@NotNull UUID proposal,
                        @NotNull String fileName,
                        @NotNull String fileHash,
                        int revision,
                        long draftVersion,
                        @NotNull String state,
                        @NotNull Instant at) {

    /**
     * Checks the values.
     *
     * @param proposal     the proposal
     * @param fileName     the file name of that import
     * @param fileHash     the SHA-256 of the file's text (UTF-8, line feeds), in lower-case hex
     * @param revision     the proposal's newest version right after
     * @param draftVersion its draft save count right after
     * @param state        its state right after
     * @param at           when the import ran
     * @throws NullPointerException if a reference is {@code null}
     */
    public SyncPoint {
        Objects.requireNonNull(proposal, "proposal");
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(fileHash, "fileHash");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(at, "at");
    }

    /**
     * Tells whether another point names the same file text and proposal state, whenever it was taken.
     *
     * @param other the other point
     * @return whether only the time may differ
     * @throws NullPointerException if {@code other} is {@code null}
     */
    public boolean sameAs(@NotNull final SyncPoint other) {
        return this.proposal.equals(other.proposal) && this.fileName.equals(other.fileName)
                && this.fileHash.equals(other.fileHash) && this.revision == other.revision
                && this.draftVersion == other.draftVersion && this.state.equals(other.state);
    }
}
