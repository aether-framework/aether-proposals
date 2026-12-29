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


package de.splatgames.aether.proposals.server.exchange.archive;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;

/**
 * Packs files into a zip archive, the same files always into the same bytes.
 *
 * <p>The files are written sorted by path, compressed, each with the same fixed time (2000-01-01 00:00) and no extra
 * fields, so two exports of an unchanged project are byte-identical archives.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ArchiveWriter {

    /**
     * The time every entry carries.
     */
    @NotNull
    private static final LocalDateTime TIME = LocalDateTime.of(2000, 1, 1, 0, 0);

    /**
     * Not to be created: the class has only static methods.
     */
    private ArchiveWriter() {
        throw new AssertionError("No instances");
    }

    /**
     * Packs files.
     *
     * @param files the files; paths must be unique
     * @return the archive's bytes
     * @throws NullPointerException     if {@code files} is {@code null} or holds {@code null}
     * @throws IllegalArgumentException if a path is named twice
     */
    @NotNull
    public static byte[] write(@NotNull final List<ArchiveEntry> files) {
        final List<ArchiveEntry> sorted = new ArrayList<>(Objects.requireNonNull(files, "files"));
        sorted.sort(Comparator.comparing(ArchiveEntry::name));
        for (int index = 1; index < sorted.size(); index++) {
            if (sorted.get(index).name().equals(sorted.get(index - 1).name())) {
                throw new IllegalArgumentException("The path " + sorted.get(index).name() + " is named twice");
            }
        }
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (final ArchiveEntry file : sorted) {
                final ZipEntry entry = new ZipEntry(file.name());
                entry.setTimeLocal(TIME);
                entry.setMethod(ZipEntry.DEFLATED);
                zip.putNextEntry(entry);
                zip.write(file.bytes());
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("Writing to memory failed", exception);
        }
        return bytes.toByteArray();
    }
}
