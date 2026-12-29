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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Feeds arbitrary bytes to the archive reader and checks that it either refuses them or returns only safe paths
 * within its bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArchiveReaderFuzzTest {

    /**
     * Small bounds, so that the fuzzer reaches them.
     */
    private static final ArchiveLimits LIMITS = new ArchiveLimits(20, 4_096, 16_384);

    @FuzzTest(maxDuration = "2m")
    void onlySafePathsWithinBounds(@NotNull final FuzzedDataProvider data) {
        final byte[] archive = data.consumeRemainingAsBytes();
        final List<ArchiveEntry> files;
        try {
            files = ArchiveReader.read(archive, LIMITS);
        } catch (final ArchiveRefusedException refused) {
            assertThat(refused.getMessage()).isNotBlank();
            return;
        }
        assertThat(files).isNotEmpty();
        assertThat(files.size()).isLessThanOrEqualTo(LIMITS.entries());
        final Set<String> names = new HashSet<>();
        long total = 0;
        for (final ArchiveEntry file : files) {
            final String name = file.name();
            assertThat(names.add(name)).as(name).isTrue();
            assertThat(name).doesNotStartWith("/").doesNotContain("\\").doesNotContain("//")
                    .doesNotContain(":");
            assertThat(name.split("/", -1)).doesNotContain("..", ".", "");
            assertThat(name.chars().allMatch(c -> c >= 0x20 && c != 0x7f)).isTrue();
            assertThat(ArchiveReader.isSystemFile(name)).as(name).isFalse();
            assertThat(file.size()).isLessThanOrEqualTo(LIMITS.entryBytes());
            total += file.size();
        }
        assertThat(total).isLessThanOrEqualTo(LIMITS.totalBytes());
        final List<ArchiveEntry> sorted = files.stream().sorted(Comparator.comparing(ArchiveEntry::name)).toList();
        final List<ArchiveEntry> again = ArchiveReader.read(ArchiveWriter.write(files), LIMITS);
        assertThat(again).hasSameSizeAs(sorted);
        for (int index = 0; index < again.size(); index++) {
            assertThat(again.get(index).bytes()).isEqualTo(sorted.get(index).bytes());
            assertThat(sorted.get(index).name()).endsWith(again.get(index).name());
        }
    }
}
