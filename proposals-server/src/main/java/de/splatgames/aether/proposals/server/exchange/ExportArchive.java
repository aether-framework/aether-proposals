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
 * An exported project: the zip archive, the name to save it under, and what the files cannot carry back.
 *
 * <p>Instances are immutable and thread-safe: the bytes are copied in and out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportArchive {

    /**
     * The name to save the archive under.
     */
    @NotNull
    private final String fileName;

    /**
     * The archive's bytes.
     */
    @NotNull
    private final byte[] bytes;

    /**
     * What an import of these files would not read back as the server holds it, or could not take at all.
     */
    @NotNull
    @Unmodifiable
    private final List<String> warnings;

    /**
     * Creates an export.
     *
     * @param fileName the name to save the archive under, such as {@code xini-proposals.zip}
     * @param bytes    the archive's bytes; copied
     * @param warnings what an import of these files would not read back as the server holds it, or could not take
     *                 at all; copied
     * @throws NullPointerException if an argument is {@code null}
     */
    public ExportArchive(@NotNull final String fileName,
                         @NotNull final byte[] bytes,
                         @NotNull final List<String> warnings) {
        this.fileName = Objects.requireNonNull(fileName, "fileName");
        this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
        this.warnings = List.copyOf(warnings);
    }

    /**
     * Returns the name to save the archive under.
     *
     * @return the file name
     */
    @NotNull
    public String fileName() {
        return this.fileName;
    }

    /**
     * Returns the archive.
     *
     * @return a copy of the bytes
     */
    @NotNull
    public byte[] bytes() {
        return this.bytes.clone();
    }

    /**
     * Returns what an import of these files would not read back as the server holds it, or could not take at all:
     * a value equal to its row's empty text, which an import reads as empty, and an archive beyond the import's
     * limits. An import never overwrites such a value with the empty one; the warnings say where a person who edits
     * the files should look.
     *
     * @return the warnings, each a sentence; empty if the files carry everything
     */
    @NotNull
    @Unmodifiable
    public List<String> warnings() {
        return this.warnings;
    }
}
