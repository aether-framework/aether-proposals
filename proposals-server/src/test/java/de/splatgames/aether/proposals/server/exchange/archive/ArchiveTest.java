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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks reading uploaded archives within bounds and writing deterministic ones.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArchiveTest {

    /**
     * Small bounds for the tests.
     */
    private static final ArchiveLimits SMALL = new ArchiveLimits(5, 1_000, 2_000);

    /**
     * Zips files by hand, with any names, in the given order.
     *
     * @param entries alternating names and contents
     * @return the archive
     * @throws IOException never, the archive is in memory
     */
    @NotNull
    static byte[] zip(@NotNull final String... entries) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (int index = 0; index < entries.length; index += 2) {
                zip.putNextEntry(new ZipEntry(entries[index]));
                zip.write(entries[index + 1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /**
     * Returns the message of a refusal.
     *
     * @param archive the archive
     * @param limits  the bounds
     * @return the refusal
     */
    @NotNull
    private static ArchiveRefusedException refusal(@NotNull final byte[] archive,
                                                   @NotNull final ArchiveLimits limits) {
        try {
            ArchiveReader.read(archive, limits);
        } catch (final ArchiveRefusedException refused) {
            return refused;
        }
        throw new AssertionError("expected a refusal");
    }

    @Test
    @DisplayName("files come back in archive order; folders are skipped and a common top folder is taken off")
    void readsFiles() throws IOException {
        final List<ArchiveEntry> files = ArchiveReader.read(zip("proposals/", "", "proposals/a.md", "A",
                "proposals/research/b.md", "B"), SMALL);
        assertThat(files).containsExactly(new ArchiveEntry("a.md", "A".getBytes(StandardCharsets.UTF_8)),
                new ArchiveEntry("research/b.md", "B".getBytes(StandardCharsets.UTF_8)));
        assertThat(ArchiveReader.read(zip("a.md", "A", "x/b.md", "B"), SMALL)).extracting(ArchiveEntry::name)
                .containsExactly("a.md", "x/b.md");
    }

    @Test
    @DisplayName("what macOS adds to a zipped folder is left out before the common folder is found")
    void systemFilesLeftOut() throws IOException {
        final List<ArchiveEntry> files = ArchiveReader.read(zip("__MACOSX/proposals/._a.md", "junk",
                "proposals/a.md", "A", "proposals/._a.md", "junk", "proposals/.DS_Store", "junk"), SMALL);
        assertThat(files).containsExactly(new ArchiveEntry("a.md", "A".getBytes(StandardCharsets.UTF_8)));
        assertThat(refusal(zip("__MACOSX/._a.md", "junk", ".DS_Store", "junk"), SMALL).getMessage())
                .contains("no file");
    }

    @Test
    @DisplayName("paths that leave the archive or hold forbidden characters refuse the archive")
    void traversalRefused() throws IOException {
        for (final String bad : List.of("../evil.md", "a/../../evil.md", "/etc/passwd", "C:/x.md", "a\\b.md",
                "a//b.md", "./a.md", "a\u0001.md", "x".repeat(300))) {
            final ArchiveRefusedException refused = refusal(zip(bad, "x"), SMALL);
            assertThat(refused.tooLarge()).as(bad).isFalse();
            assertThat(refused.getMessage()).doesNotContain("\u0001");
        }
    }

    @Test
    @DisplayName("a zip bomb is stopped at the bound on bytes really unpacked, per file and in all")
    void bombStopped() throws IOException {
        final String big = "0".repeat(1_001);
        final ArchiveRefusedException file = refusal(zip("a.md", big), SMALL);
        assertThat(file.tooLarge()).isTrue();
        assertThat(file.getMessage()).contains("a.md");
        final String part = "0".repeat(900);
        assertThat(refusal(zip("a.md", part, "b.md", part, "c.md", part), SMALL).getMessage())
                .contains("archive unpacks");
        final byte[] bomb = zip("bomb.md", "0".repeat(ArchiveLimits.IMPORT.entryBytes() + 1));
        assertThat(bomb.length).isLessThan(10_000);
        assertThat(refusal(bomb, ArchiveLimits.IMPORT).tooLarge()).isTrue();
    }

    @Test
    @DisplayName("too many entries, a name twice, an empty archive and bytes that are no zip are refused")
    void shapeRefused() throws IOException {
        assertThat(refusal(zip("1", "", "2", "", "3", "", "4", "", "5", "", "6", ""), SMALL).tooLarge()).isTrue();
        final byte[] twice = zip("top/a.md", "1", "top/b.md", "2");
        final String latin = new String(twice, StandardCharsets.ISO_8859_1).replace("top/b.md", "top/a.md");
        assertThat(refusal(latin.getBytes(StandardCharsets.ISO_8859_1), SMALL).getMessage()).contains("twice");
        assertThat(refusal(zip("only/", ""), SMALL).getMessage()).contains("no file");
        assertThat(refusal(new byte[0], SMALL).getMessage()).contains("no file");
        assertThat(refusal("not a zip at all".getBytes(StandardCharsets.UTF_8), SMALL).tooLarge()).isFalse();
    }

    @Test
    @DisplayName("the same files give the same archive bytes in any order, and read back as they were")
    void writerDeterministic() {
        final ArchiveEntry a = new ArchiveEntry("a.md", "A".getBytes(StandardCharsets.UTF_8));
        final ArchiveEntry b = new ArchiveEntry("README.md", "B".getBytes(StandardCharsets.UTF_8));
        final byte[] first = ArchiveWriter.write(List.of(a, b));
        assertThat(ArchiveWriter.write(List.of(b, a))).isEqualTo(first);
        assertThat(ArchiveReader.read(first, SMALL)).containsExactly(b, a);
        assertThatThrownBy(() -> ArchiveWriter.write(List.of(a, a))).isInstanceOf(IllegalArgumentException.class);
    }
}
