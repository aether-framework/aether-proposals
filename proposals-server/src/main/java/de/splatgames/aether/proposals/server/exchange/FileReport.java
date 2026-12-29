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


package de.splatgames.aether.proposals.server.exchange;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The outcome of one file of an import.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name    the file's path inside the archive
 * @param outcome what the import did with it
 * @param number  the number of the proposal it belongs to, or {@code null} for files that are no proposal
 * @param line    the line a refusal points at, counted from 1, or {@code null} if it concerns the whole file
 * @param reason  why, in a sentence that says what to do; empty for created, unchanged and stored files
 * @param notes   what the import adjusted without changing the text, such as line endings
 * @param differences for a conflict, what the file and the server say in each part they disagree on; empty
 *                    otherwise
 * @param takeable    for a conflict, whether the person may take the file over the server's text: an import that
 *                    names the file in its choices makes a new version from it, and the server's text stays as the
 *                    version before; the draft of a proposal never published becomes that version first.
 *                    {@code false} while a published proposal has draft changes that are not published, which no
 *                    version keeps
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FileReport(@NotNull String name,
                         @NotNull FileOutcome outcome,
                         @Nullable Integer number,
                         @Nullable Integer line,
                         @NotNull String reason,
                         @NotNull @Unmodifiable List<String> notes,
                         @NotNull @Unmodifiable List<Difference> differences,
                         boolean takeable) {

    /**
     * Checks the values and copies the notes.
     *
     * @param name    the file's path inside the archive
     * @param outcome what the import did with it
     * @param number  the number of the proposal it belongs to, or {@code null} for files that are no proposal
     * @param line    the line a refusal points at, counted from 1, or {@code null} if it concerns the whole file
     * @param reason  why, in a sentence that says what to do; empty for created, unchanged and stored files
     * @param notes   what the import adjusted without changing the text, such as line endings
     * @param differences for a conflict, what the file and the server say in each part they disagree on
     * @param takeable    for a conflict, whether the person may take the file over the server's text
     * @throws NullPointerException if a reference other than {@code number} or {@code line} is {@code null}
     */
    public FileReport {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(reason, "reason");
        notes = List.copyOf(Objects.requireNonNull(notes, "notes"));
        differences = List.copyOf(Objects.requireNonNull(differences, "differences"));
    }

    /**
     * Creates a report of a file that is no conflict.
     *
     * @param name    the file's path inside the archive
     * @param outcome what the import did with it
     * @param number  the number of the proposal it belongs to, or {@code null} for files that are no proposal
     * @param line    the line a refusal points at, counted from 1, or {@code null} if it concerns the whole file
     * @param reason  why, in a sentence that says what to do; empty for created, unchanged and stored files
     * @param notes   what the import adjusted without changing the text, such as line endings
     * @throws NullPointerException if a reference other than {@code number} or {@code line} is {@code null}
     */
    public FileReport(@NotNull final String name,
                      @NotNull final FileOutcome outcome,
                      @Nullable final Integer number,
                      @Nullable final Integer line,
                      @NotNull final String reason,
                      @NotNull final List<String> notes) {
        this(name, outcome, number, line, reason, notes, List.of(), false);
    }
}
