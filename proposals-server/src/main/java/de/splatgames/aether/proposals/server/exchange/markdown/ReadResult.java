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


package de.splatgames.aether.proposals.server.exchange.markdown;

import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What reading one proposal file gave: the proposal, or the reason it was refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProposalFileReader
 */
public sealed interface ReadResult {

    /**
     * Returns the file name.
     *
     * @return the name as uploaded
     */
    @NotNull
    String name();

    /**
     * A file that reads back byte for byte: writing its proposal gives {@link #text()} again.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name    the file name
     * @param number  the proposal number
     * @param state   the key of the state the file names
     * @param content the text of the proposal
     * @param text    the file's text, with line feeds as line endings and without a byte order mark
     * @param notes   what the reader changed on the way in: line endings or a byte order mark it dropped
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Read(@NotNull String name,
                int number,
                @NotNull String state,
                @NotNull ProposalContent content,
                @NotNull String text,
                @NotNull @Unmodifiable List<String> notes) implements ReadResult {

        /**
         * Checks the values and copies the notes.
         *
         * @param name    the file name
         * @param number  the proposal number
         * @param state   the key of the state the file names
         * @param content the text of the proposal
         * @param text    the file's text, with line feeds as line endings and without a byte order mark
         * @param notes   what the reader changed on the way in: line endings or a byte order mark it dropped
         * @throws NullPointerException if a reference is {@code null}
         */
        public Read {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(content, "content");
            Objects.requireNonNull(text, "text");
            notes = List.copyOf(notes);
        }
    }

    /**
     * A file that cannot be imported.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name   the file name
     * @param line   the line the reason concerns, counted from 1; 0 for the file as a whole
     * @param reason what is wrong and how to fix it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Refused(@NotNull String name, int line, @NotNull String reason) implements ReadResult {

        /**
         * Checks the values.
         *
         * @param name   the file name
         * @param line   the line the reason concerns, counted from 1; 0 for the file as a whole
         * @param reason what is wrong and how to fix it
         * @throws NullPointerException if a reference is {@code null}
         */
        public Refused {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(reason, "reason");
        }
    }
}
