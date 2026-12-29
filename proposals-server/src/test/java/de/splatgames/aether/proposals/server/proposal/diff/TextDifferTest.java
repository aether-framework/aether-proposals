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


package de.splatgames.aether.proposals.server.proposal.diff;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.XipFixture;
import java.util.List;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks block and word differences between two Markdown texts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextDifferTest {

    /**
     * Checks the contract of a diff: segments rebuild both sides, neighbors differ in kind, offsets point at the
     * blocks, and the blocks of each side appear in order.
     *
     * @param before  the older text
     * @param after   the newer text
     * @param changes the diff
     */
    static void assertContract(@NotNull final String before,
                               @NotNull final String after,
                               @NotNull final List<BlockChange> changes) {
        int lastBefore = -1;
        int lastAfter = -1;
        for (final BlockChange change : changes) {
            assertThat(join(change.segments(), SegmentKind.INSERT)).isEqualTo(change.before());
            assertThat(join(change.segments(), SegmentKind.DELETE)).isEqualTo(change.after());
            for (int index = 1; index < change.segments().size(); index++) {
                assertThat(change.segments().get(index).kind()).isNotEqualTo(change.segments().get(index - 1).kind());
            }
            if (change.status() == ChangeStatus.ADDED) {
                assertThat(change.before()).isEmpty();
                assertThat(change.beforeOffset()).isEqualTo(-1);
            } else {
                assertThat(change.beforeOffset()).isGreaterThan(lastBefore);
                assertThat(before.substring(change.beforeOffset(), change.beforeOffset() + change.before().length()))
                        .isEqualTo(change.before());
                lastBefore = change.beforeOffset();
            }
            if (change.status() == ChangeStatus.REMOVED) {
                assertThat(change.after()).isEmpty();
                assertThat(change.afterOffset()).isEqualTo(-1);
            } else {
                assertThat(change.afterOffset()).isGreaterThan(lastAfter);
                assertThat(after.substring(change.afterOffset(), change.afterOffset() + change.after().length()))
                        .isEqualTo(change.after());
                lastAfter = change.afterOffset();
            }
            if (change.status() == ChangeStatus.UNCHANGED) {
                assertThat(change.before()).isEqualTo(change.after());
            }
        }
    }

    /**
     * Joins the segments of a block, leaving out one kind.
     *
     * @param segments the segments
     * @param skipped  the kind to leave out
     * @return the joined text
     */
    @NotNull
    private static String join(@NotNull final List<Segment> segments, @NotNull final SegmentKind skipped) {
        return segments.stream().filter(segment -> segment.kind() != skipped).map(Segment::text)
                .collect(Collectors.joining());
    }

    @Test
    @DisplayName("equal texts give only unchanged blocks")
    void equal() {
        final String text = "One.\n\nTwo.\n";
        final List<BlockChange> changes = TextDiffer.diff(text, text);

        assertThat(changes).extracting(BlockChange::status).containsExactly(ChangeStatus.UNCHANGED,
                ChangeStatus.UNCHANGED);
        assertContract(text, text, changes);
    }

    @Test
    @DisplayName("one changed word in a paragraph is one deletion and one insertion of that word")
    void oneWord() {
        final String before = "The value is kept.";
        final String after = "The value is dropped.";
        final List<BlockChange> changes = TextDiffer.diff(before, after);

        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.status()).isEqualTo(ChangeStatus.CHANGED);
            assertThat(change.segments()).containsExactly(new Segment(SegmentKind.EQUAL, "The value is "),
                    new Segment(SegmentKind.DELETE, "kept"), new Segment(SegmentKind.INSERT, "dropped"),
                    new Segment(SegmentKind.EQUAL, "."));
        });
    }

    @Test
    @DisplayName("a new paragraph is added, a dropped one removed, and the rest unchanged")
    void addedAndRemoved() {
        final String before = "Keep.\n\nDrop me entirely, it is gone.\n\nEnd.\n";
        final String after = "Keep.\n\nEnd.\n\nA brand new closing remark.\n";
        final List<BlockChange> changes = TextDiffer.diff(before, after);

        assertThat(changes).extracting(BlockChange::status).containsExactly(ChangeStatus.UNCHANGED,
                ChangeStatus.REMOVED, ChangeStatus.UNCHANGED, ChangeStatus.ADDED);
        assertContract(before, after, changes);
    }

    @Test
    @DisplayName("a changed code block is compared line by line")
    void codeLines() {
        final String before = "```\nlet a = 1\nlet b = 2\n```\n";
        final String after = "```\nlet a = 1\nlet b = 3\n```\n";
        final List<BlockChange> changes = TextDiffer.diff(before, after);

        assertThat(changes).singleElement().satisfies(change -> assertThat(change.segments()).contains(
                new Segment(SegmentKind.DELETE, "let b = 2\n"), new Segment(SegmentKind.INSERT, "let b = 3\n")));
        assertContract(before, after, changes);
    }

    @Test
    @DisplayName("CRLF line ends and characters outside the BMP keep the contract")
    void edgeText() {
        final String before = "Smile \uD83D\uDE00 here.\r\n\r\nCafe\u0301 open.\r\n";
        final String after = "Smile \uD83D\uDE01 here.\r\n\r\nCafe\u0301 closed.\r\n";

        assertContract(before, after, TextDiffer.diff(before, after));
    }

    @Test
    @DisplayName("on the real text of XIP-0007, one changed word shows up as exactly that word in one block")
    void realXipWord() {
        final String before = XipFixture.xip7().section("design");
        final String after = before.replaceFirst("receiver", "target");
        final List<BlockChange> changes = TextDiffer.diff(before, after);

        assertContract(before, after, changes);
        final List<BlockChange> changed = changes.stream().filter(change -> change.status() != ChangeStatus.UNCHANGED)
                .toList();
        assertThat(changed).singleElement().satisfies(change -> {
            assertThat(change.status()).isEqualTo(ChangeStatus.CHANGED);
            assertThat(change.segments()).filteredOn(segment -> segment.kind() != SegmentKind.EQUAL)
                    .containsExactly(new Segment(SegmentKind.DELETE, "receiver"),
                            new Segment(SegmentKind.INSERT, "target"));
        });
    }

    @Test
    @DisplayName("on the real text of XIP-0007, moving sections around keeps the contract in every section pair")
    void realXipPairs() {
        final List<String> texts = XipFixture.xip7().sections().values().stream().toList();
        for (int first = 0; first < texts.size(); first++) {
            final String before = texts.get(first);
            final String after = texts.get((first + 1) % texts.size());
            assertContract(before, after, TextDiffer.diff(before, after));
        }
    }
}
