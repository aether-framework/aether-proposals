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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads the files of an uploaded zip archive into memory, within {@link ArchiveLimits}.
 *
 * <h2>Contract</h2>
 * Folders are skipped; files come back in the order of the archive. A path is refused if it is absolute, holds a
 * colon (a drive or a stream name on Windows, wherever it stands), a backslash, a control character, an empty segment,
 * {@code .} or {@code ..}: no file of an archive can name a place outside it. What operating systems add when they
 * zip a folder is left out: anything under {@code __MACOSX/}, files named {@code .DS_Store} and files whose name
 * starts with {@code ._}. When every remaining file lies in the same top-level folder, as when a folder was zipped,
 * that folder is taken off the paths. A path named twice, more entries
 * than allowed, a file or all files unpacking to more bytes than allowed, an archive without files and anything that is
 * no zip archive refuse the whole archive. Nothing is written to disk.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ArchiveReader {

    /**
     * The longest path inside an archive.
     */
    public static final int PATH_LENGTH = 255;

    /**
     * The size of the buffer bytes are unpacked through.
     */
    private static final int BUFFER = 16 * 1024;

    /**
     * Not to be created: the class has only static methods.
     */
    private ArchiveReader() {
        throw new AssertionError("No instances");
    }

    /**
     * Reads an archive.
     *
     * @param archive the archive's bytes
     * @param limits  the bounds
     * @return the files, with the common top-level folder taken off their paths
     * @throws NullPointerException     if an argument is {@code null}
     * @throws ArchiveRefusedException  if the archive breaks a rule of the contract
     */
    @NotNull
    @Unmodifiable
    public static List<ArchiveEntry> read(@NotNull final byte[] archive, @NotNull final ArchiveLimits limits) {
        Objects.requireNonNull(archive, "archive");
        Objects.requireNonNull(limits, "limits");
        final List<ArchiveEntry> files = new ArrayList<>();
        int entries = 0;
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            final byte[] buffer = new byte[BUFFER];
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                entries++;
                if (entries > limits.entries()) {
                    throw new ArchiveRefusedException(true, "The archive has more than " + limits.entries()
                            + " entries; send fewer files at once");
                }
                final String name = entry.getName();
                checkPath(name);
                if (entry.isDirectory() || isSystemFile(name)) {
                    continue;
                }
                final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                for (int read = zip.read(buffer); read >= 0; read = zip.read(buffer)) {
                    total += read;
                    if (bytes.size() + (long) read > limits.entryBytes()) {
                        throw new ArchiveRefusedException(true, "The file " + shown(name) + " unpacks to more than "
                                + limits.entryBytes() + " bytes; files of an import are at most that large");
                    }
                    if (total > limits.totalBytes()) {
                        throw new ArchiveRefusedException(true, "The archive unpacks to more than "
                                + limits.totalBytes() + " bytes; send fewer files at once");
                    }
                    bytes.write(buffer, 0, read);
                }
                files.add(new ArchiveEntry(name, bytes.toByteArray()));
            }
        } catch (final IOException | IllegalArgumentException exception) {
            throw new ArchiveRefusedException(false, "The upload is not a readable zip archive; send the files as "
                    + "one .zip file");
        }
        if (files.isEmpty()) {
            throw new ArchiveRefusedException(false, "The archive holds no file; send the proposal files as one .zip "
                    + "file");
        }
        return withoutCommonFolder(files);
    }

    /**
     * Tells whether a path is what an operating system adds when it zips a folder, not a file a person put there.
     *
     * @param name the path
     * @return whether it lies under {@code __MACOSX/}, or its name is {@code .DS_Store} or starts with {@code ._}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static boolean isSystemFile(@NotNull final String name) {
        final String file = name.substring(name.lastIndexOf('/') + 1);
        return name.startsWith("__MACOSX/") || name.contains("/__MACOSX/") || file.equals(".DS_Store")
                || file.startsWith("._");
    }

    /**
     * Refuses a path that could name a place outside the archive.
     *
     * @param name the path
     * @throws ArchiveRefusedException if the path breaks a rule
     */
    private static void checkPath(@NotNull final String name) {
        boolean bad = name.isEmpty() || name.length() > PATH_LENGTH || name.startsWith("/") || name.indexOf('\\') >= 0
                || name.indexOf(':') >= 0;
        for (int index = 0; index < name.length() && !bad; index++) {
            bad = name.charAt(index) < 0x20 || name.charAt(index) == 0x7f;
        }
        if (!bad) {
            final String path = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            for (final String segment : path.split("/", -1)) {
                if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                    bad = true;
                    break;
                }
            }
        }
        if (bad) {
            throw new ArchiveRefusedException(false, "The archive holds the path " + shown(name) + ", which is "
                    + "absolute, leaves the archive or holds characters a path cannot hold; zip the files with "
                    + "plain relative paths");
        }
    }

    /**
     * Takes the common top-level folder off the paths and refuses a path named twice.
     *
     * @param files the files as read
     * @return the files with shorter paths
     * @throws ArchiveRefusedException if a path is named twice
     */
    @NotNull
    @Unmodifiable
    private static List<ArchiveEntry> withoutCommonFolder(@NotNull final List<ArchiveEntry> files) {
        final String first = files.getFirst().name();
        final int slash = first.indexOf('/');
        final String folder = slash < 0 ? null : first.substring(0, slash + 1);
        final boolean common = folder != null && files.stream().allMatch(file -> file.name().startsWith(folder));
        final List<ArchiveEntry> result = new ArrayList<>();
        final Set<String> names = new HashSet<>();
        for (final ArchiveEntry file : files) {
            final String name = common ? file.name().substring(folder.length()) : file.name();
            if (!names.add(name)) {
                throw new ArchiveRefusedException(false, "The archive holds " + shown(name) + " twice; every file "
                        + "is named once");
            }
            result.add(common ? new ArchiveEntry(name, file.bytes()) : file);
        }
        return List.copyOf(result);
    }

    /**
     * Shows a path in a message, shortened and without control characters.
     *
     * @param name the path
     * @return the quoted path
     */
    @NotNull
    private static String shown(@NotNull final String name) {
        final String clean = name.codePoints().map(c -> c < 0x20 || c == 0x7f ? '?' : c)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
        return "\"" + (clean.length() <= 80 ? clean : clean.substring(0, 80) + "...") + "\"";
    }
}
