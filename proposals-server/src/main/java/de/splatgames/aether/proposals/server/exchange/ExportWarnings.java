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

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What an export's files cannot carry back into the project, for a client to show before the person edits them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param warnings the warnings, each a sentence; empty if the files carry everything
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportArchive#warnings()
 */
@Schema(description = "What an export's files cannot carry back into the project.")
public record ExportWarnings(
        @ArraySchema(arraySchema = @Schema(description = "The warnings, each a sentence: a value that equals its "
                + "row's empty text, which an import reads as empty and so never changes, or an archive beyond "
                + "the import's limits. Empty if the files carry everything."))
        @NotNull @Unmodifiable List<String> warnings) {

    /**
     * Copies the warnings.
     *
     * @param warnings the warnings, each a sentence; empty if the files carry everything
     * @throws NullPointerException if {@code warnings} is {@code null}
     */
    public ExportWarnings {
        warnings = List.copyOf(warnings);
    }
}
