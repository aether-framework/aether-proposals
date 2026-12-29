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
import org.jetbrains.annotations.Unmodifiable;

/**
 * The outcome of an import, file by file.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param applied whether the import was written; {@code false} for a dry run
 * @param files   one entry per file of the archive, sorted by path
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ImportReport(boolean applied, @NotNull @Unmodifiable List<FileReport> files) {

    /**
     * Checks the values and copies the files.
     *
     * @param applied whether the import was written; {@code false} for a dry run
     * @param files   one entry per file of the archive, sorted by path
     * @throws NullPointerException if {@code files} is {@code null} or holds {@code null}
     */
    public ImportReport {
        files = List.copyOf(Objects.requireNonNull(files, "files"));
    }

    /**
     * Counts the files with an outcome.
     *
     * @param outcome the outcome
     * @return how many files had it
     * @throws NullPointerException if {@code outcome} is {@code null}
     */
    public int count(@NotNull final FileOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome");
        return (int) this.files.stream().filter(file -> file.outcome() == outcome).count();
    }
}
