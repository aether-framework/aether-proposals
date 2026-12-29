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

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * A proposal file text the server handed out in an export or took in by an import, and where the proposal stood at
 * that moment.
 *
 * <p>An import compares an edited file with every known text of its proposal: a part the file changes may replace
 * the proposal's text only while all known texts agree with the proposal in that part. An unchanged file whose hash
 * is {@link #fileHash()} comes exactly from this moment.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param proposal     the proposal
 * @param fileHash     the SHA-256 of the text's UTF-8 bytes with LF line endings, in lower-case hex
 * @param text         the file text with LF line endings
 * @param revision     the proposal's newest version at that moment, {@code 0} before the first
 * @param draftVersion the proposal's draft save count at that moment
 * @param state        the proposal's state key at that moment
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record KnownText(@NotNull UUID proposal,
                        @NotNull String fileHash,
                        @NotNull String text,
                        int revision,
                        long draftVersion,
                        @NotNull String state) {

    /**
     * Checks the references.
     *
     * @param proposal     the proposal
     * @param fileHash     the SHA-256 of the text's UTF-8 bytes with LF line endings, in lower-case hex
     * @param text         the file text with LF line endings
     * @param revision     the proposal's newest version at that moment, {@code 0} before the first
     * @param draftVersion the proposal's draft save count at that moment
     * @param state        the proposal's state key at that moment
     * @throws NullPointerException if a reference is {@code null}
     */
    public KnownText {
        Objects.requireNonNull(proposal, "proposal");
        Objects.requireNonNull(fileHash, "fileHash");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(state, "state");
    }

    /**
     * Tells whether the proposal stood exactly where it stands now when this text was handed out or taken in.
     *
     * @param revision     the proposal's newest version now
     * @param draftVersion its draft save count now
     * @param state        its state key now
     * @return whether nothing changed on the proposal since
     * @throws NullPointerException if {@code state} is {@code null}
     */
    public boolean stillAt(final int revision, final long draftVersion, @NotNull final String state) {
        return this.revision == revision && this.draftVersion == draftVersion
                && this.state.equals(Objects.requireNonNull(state, "state"));
    }
}
