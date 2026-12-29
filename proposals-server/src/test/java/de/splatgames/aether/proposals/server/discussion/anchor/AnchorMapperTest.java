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

package de.splatgames.aether.proposals.server.discussion.anchor;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.XipFixture;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Quotes of the real text of XIP-0004 followed through edited versions: edits around them, moves, rewording and
 * deletion. A quote is never lost: it is found, or marked outdated with its last place and original words.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnchorMapperTest {

    /**
     * How many seeds run by default.
     */
    private static final int DEFAULT_SEEDS = 6;

    /**
     * How many seeds run with {@code all}.
     */
    private static final int ALL_SEEDS = 200;

    /**
     * The first version.
     */
    private static final ProposalContent XIP = XipFixture.xip4();

    @Test
    @DisplayName("a quote is placed where it stands, and a quote not in the text is not placed")
    void place() {
        final String design = XIP.section("design");
        final Anchor anchor = place("design", "runs nothing, expands to nothing");
        assertThat(design.substring(anchor.start(), anchor.end())).isEqualTo("runs nothing, expands to nothing");
        assertThat(anchor.prefix()).isNotEmpty();
        assertThat(AnchorMapper.place("design", design, 1, new Quote("design", 1, "not in XIP-0004 at all", null)))
                .isEmpty();
    }

    @Test
    @DisplayName("a paragraph added before a quote shifts it without changing its status")
    void editsAround() {
        final Anchor anchor = place("design", "`#[unsafe]` is an error");
        final ProposalContent next = with(XIP, "design", "### Preface\n\nA new paragraph.\n\n" + XIP.section("design"));
        final AnchorPosition position = AnchorMapper.follow(anchor, versions(XIP, next));
        assertThat(position.status()).isEqualTo(AnchorStatus.UNCHANGED);
        assertThat(position.start()).isEqualTo(anchor.start() + "### Preface\n\nA new paragraph.\n\n".length());
        assertThat(position.revision()).isEqualTo(2);
    }

    @Test
    @DisplayName("a sentence moved into another section is found there")
    void movedToAnotherSection() {
        final String sentence = "Attributes never run code, change no value";
        final Anchor anchor = place("summary", sentence);
        final ProposalContent next = with(with(XIP, "summary", XIP.section("summary").replace(sentence, "They")),
                "security", XIP.section("security") + "\n\n" + sentence + ".");
        final AnchorPosition position = AnchorMapper.follow(anchor, versions(XIP, next));
        assertThat(position.status()).isEqualTo(AnchorStatus.MOVED);
        assertThat(position.section()).isEqualTo("security");
        assertThat(next.section("security").substring(position.start(), position.end())).isEqualTo(sentence);
    }

    @Test
    @DisplayName("a lightly reworded passage is found as changed; a rewritten one is outdated from that version on")
    void rewordedAndRewritten() {
        final String passage = "The member table of XIP-0001 and XIP-0003 is generated from them when XINI is built.";
        final Anchor anchor = place("design", passage);
        final String reworded = "The member table of XIP-0001 and XIP-0003 is derived from them when XINI is built.";
        final ProposalContent second = with(XIP, "design", XIP.section("design").replace(passage, reworded));
        final AnchorPosition changed = AnchorMapper.follow(anchor, versions(XIP, second));
        assertThat(changed.status()).isEqualTo(AnchorStatus.CHANGED);
        assertThat(changed.text()).isEqualTo(reworded);

        final ProposalContent third = with(second, "design", second.section("design").replace(reworded,
                "Stages come from a generated table."));
        final AnchorPosition outdated = AnchorMapper.follow(anchor, versions(XIP, second, third));
        assertThat(outdated.status()).isEqualTo(AnchorStatus.OUTDATED);
        assertThat(outdated.outdatedIn()).isEqualTo(3);
        assertThat(outdated.foundIn()).isEqualTo(2);
        assertThat(outdated.text()).isEqualTo(reworded);
        assertThat(anchor.quote()).isEqualTo(passage);
    }

    @Test
    @DisplayName("a deleted section makes its quotes outdated, keeping their last place")
    void sectionDeleted() {
        final Anchor anchor = place("prior-art", XIP.section("prior-art").substring(0, 40));
        final Map<String, String> sections = new LinkedHashMap<>(XIP.sections());
        sections.remove("prior-art");
        final ProposalContent next = new ProposalContent(XIP.title(), XIP.group(), XIP.fields(), sections, null);
        final AnchorPosition position = AnchorMapper.follow(anchor, versions(XIP, next));
        assertThat(position.status()).isEqualTo(AnchorStatus.OUTDATED);
        assertThat(position.section()).isEqualTo("prior-art");
    }

    @Test
    @DisplayName("a word repeated in the text is followed to the occurrence that was quoted")
    void repeatedWords() {
        final String design = XIP.section("design");
        final int second = design.indexOf("attribute", design.indexOf("attribute") + 1);
        final Anchor anchor = AnchorMapper.place("design", design, 1, new Quote("design", 1, "attribute", second))
                .orElseThrow();
        assertThat(anchor.start()).isEqualTo(second);
        final ProposalContent next = with(XIP, "design", "Intro.\n\n" + design);
        assertThat(AnchorMapper.follow(anchor, versions(XIP, next)).start()).isEqualTo(second + "Intro.\n\n".length());
    }

    /**
     * Returns the seeds to run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random edits: an untouched quote is followed to its true offset, a touched one stays on its words")
    void randomEdits(final long seed) {
        final Random random = new Random(seed);
        final List<String> keys = List.copyOf(XIP.sections().keySet());
        final List<Anchor> anchors = new ArrayList<>();
        final List<Truth> truths = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            final String key = keys.get(random.nextInt(keys.size()));
            final String text = XIP.section(key);
            final int start = random.nextInt(Math.max(1, text.length() - 60));
            final String words = text.substring(start, Math.min(text.length(), start + 5 + random.nextInt(50)));
            if (!words.isBlank()) {
                final Anchor anchor = AnchorMapper.place(key, text, 1, new Quote(key, 1, words, start))
                        .orElseThrow();
                anchors.add(anchor);
                truths.add(new Truth(key, anchor.start(), anchor.end()));
            }
        }
        final NavigableMap<Integer, ProposalContent> versions = new TreeMap<>(Map.of(1, XIP));
        for (int revision = 2; revision <= 5; revision++) {
            final Edit edit = edit(versions.lastEntry().getValue(), keys, random);
            versions.put(revision, edit.result());
            truths.replaceAll(truth -> truth.through(edit));
            final ProposalContent newest = versions.lastEntry().getValue();
            for (int index = 0; index < anchors.size(); index++) {
                final Anchor anchor = anchors.get(index);
                final Truth truth = truths.get(index);
                final AnchorPosition position = AnchorMapper.follow(anchor, versions);
                assertThat(position.revision()).isEqualTo(revision);
                if (!truth.touched()) {
                    assertThat(position.status()).as("untouched quote %s", truth).isNotEqualTo(AnchorStatus.OUTDATED);
                    assertThat(position.section()).isEqualTo(truth.section());
                    assertThat(position.start()).as("true offset of %s", truth).isEqualTo(truth.start());
                    assertThat(position.text()).isEqualTo(anchor.quote());
                    continue;
                }
                if (position.status() == AnchorStatus.OUTDATED) {
                    assertThat(position.outdatedIn()).isBetween(2, revision);
                    assertThat(position.text()).isNotEmpty();
                    continue;
                }
                assertThat(truth.gone()).as("a deleted quote %s is shown at %s", truth, position).isFalse();
                assertThat(position.section()).isEqualTo(truth.section());
                assertThat(position.start()).as("found range overlaps the true one %s", truth)
                        .isLessThan(truth.end());
                assertThat(position.end()).as("found range overlaps the true one %s", truth)
                        .isGreaterThan(truth.start());
                assertThat(newest.section(position.section()).substring(position.start(), position.end()))
                        .isEqualTo(position.text());
                if (position.status() != AnchorStatus.CHANGED) {
                    assertThat(position.text()).isEqualTo(anchor.quote());
                }
            }
        }
    }

    @Test
    @DisplayName("a repeated word whose sentence was rewritten is outdated, never moved to another occurrence")
    void rewrittenRepeatedWord() {
        final String design = XIP.section("design");
        final String sentence = "XINI has no attribute that transforms its target.";
        final int at = design.indexOf(sentence) + "XINI has no ".length();
        final Anchor anchor = AnchorMapper.place("design", design, 1, new Quote("design", 1, "attribute", at))
                .orElseThrow();
        assertThat(anchor.start()).isEqualTo(at);
        assertThat(design).contains("the Java view lists the attribute");
        final ProposalContent next = with(XIP, "design",
                design.replace(sentence, "Nothing in XINI rewrites what it is written on."));
        final AnchorPosition position = AnchorMapper.follow(anchor, versions(XIP, next));
        assertThat(position.status()).isEqualTo(AnchorStatus.OUTDATED);
        assertThat(position.outdatedIn()).isEqualTo(2);
        assertThat(position.start()).isEqualTo(at);
    }

    @Test
    @DisplayName("words replaced in their section are outdated, never moved to the same words in another section")
    void replacedWordsDoNotJumpSections() {
        final String design = XIP.section("design");
        final Anchor anchor = place("design", "the stage");
        assertThat(XIP.section("conformance")).contains("the stage");
        final ProposalContent next = with(XIP, "design", design.replace("the stage", "its phase"));
        final AnchorPosition position = AnchorMapper.follow(anchor, versions(XIP, next));
        assertThat(position.status()).isEqualTo(AnchorStatus.OUTDATED);
        assertThat(position.section()).isEqualTo("design");
    }

    @Test
    @DisplayName("short quotes whose passage was deleted with its surroundings are outdated, never found elsewhere")
    void deletedShortQuotesSweep() {
        final String design = XIP.section("design");
        final List<String> wrong = new ArrayList<>();
        final int stride = "all".equals(System.getProperty("proposals.seeds")) ? 37 : 401;
        int checked = 0;
        for (final int length : new int[] {12, 14, 16, 20}) {
            for (int start = 0; start + length <= design.length(); start += stride) {
                final String words = design.substring(start, start + length);
                if (words.isBlank() || design.indexOf(words) != start || design.indexOf(words, start + 1) >= 0) {
                    continue;
                }
                final Anchor anchor = AnchorMapper.place("design", design, 1, new Quote("design", 1, words, start))
                        .orElseThrow();
                final String cut = design.substring(0, Math.max(0, start - 100))
                        + design.substring(Math.min(design.length(), start + length + 100));
                final AnchorPosition position = AnchorMapper.follow(anchor, versions(XIP, with(XIP, "design", cut)));
                checked++;
                if (position.status() != AnchorStatus.OUTDATED) {
                    wrong.add(words + " -> " + position.status() + " " + position.section() + " " + position.text());
                }
            }
        }
        assertThat(checked).isGreaterThan(design.length() * 4 / stride / 2);
        assertThat(wrong).isEmpty();
    }

    /**
     * Makes a random edit to one section: an insertion, a deletion or a replacement of a short run.
     *
     * @param content the version
     * @param keys    the section keys
     * @param random  the source of randomness
     * @return the edit and the next version
     */
    @NotNull
    private static Edit edit(@NotNull final ProposalContent content, @NotNull final List<String> keys,
                             @NotNull final Random random) {
        final String key = keys.get(random.nextInt(keys.size()));
        final String text = content.section(key);
        if (text.length() < 10) {
            return new Edit(key, text.length(), 0, " more words", with(content, key, text + " more words"));
        }
        final int at = random.nextInt(text.length() - 5);
        final int length = 1 + random.nextInt(Math.min(40, text.length() - at - 1));
        final int kind = random.nextInt(3);
        final int removed = kind == 0 ? 0 : length;
        final String inserted = switch (kind) {
            case 0 -> " inserted words ";
            case 1 -> "";
            default -> "replacement";
        };
        final String changed = text.substring(0, at) + inserted + text.substring(at + removed);
        if (changed.isBlank()) {
            return new Edit(key, 0, text.length(), "x", with(content, key, "x"));
        }
        return new Edit(key, at, removed, inserted, with(content, key, changed));
    }

    /**
     * One edit of a section.
     *
     * @param section  the section edited
     * @param at       where the edit starts
     * @param removed  how many characters it removed from there
     * @param inserted what it inserted there
     * @param result   the version after the edit
     */
    private record Edit(@NotNull String section, int at, int removed, @NotNull String inserted,
                        @NotNull ProposalContent result) {
    }

    /**
     * Where a quoted passage truly stands, tracked through every edit independently of the mapper.
     *
     * @param section the section
     * @param start   the start
     * @param end     the end, exclusive
     * @param touched whether an edit has changed the passage itself
     */
    private record Truth(@NotNull String section, int start, int end, boolean touched) {

        /**
         * Creates the truth of a passage no edit touched yet.
         *
         * @param section the section
         * @param start   the start
         * @param end     the end, exclusive
         */
        Truth(@NotNull final String section, final int start, final int end) {
            this(section, start, end, false);
        }

        /**
         * Whether the passage was deleted completely.
         *
         * @return {@code true} if nothing of it is left
         */
        boolean gone() {
            return this.start >= this.end;
        }

        /**
         * Moves the passage through an edit.
         *
         * @param edit the edit
         * @return where the passage stands after it
         */
        @NotNull
        Truth through(@NotNull final Edit edit) {
            if (!edit.section().equals(this.section)) {
                return this;
            }
            final int at = edit.at();
            final int until = at + edit.removed();
            final int delta = edit.inserted().length() - edit.removed();
            final boolean hit = edit.removed() > 0 ? at < this.end && until > this.start
                    : at > this.start && at < this.end;
            final int start = this.start < at ? this.start : this.start >= until ? this.start + delta : at;
            final int end = this.end <= at ? this.end : this.end >= until ? this.end + delta
                    : at + edit.inserted().length();
            return new Truth(this.section, start, hit ? end : start + (this.end - this.start), this.touched || hit);
        }
    }
    /**
     * Places a quote of the first version.
     *
     * @param section the section
     * @param words   the words
     * @return the anchor
     */
    @NotNull
    private static Anchor place(@NotNull final String section, @NotNull final String words) {
        assertThat(XIP.section(section)).contains(words);
        return AnchorMapper.place(section, XIP.section(section), 1, new Quote(section, 1, words, null)).orElseThrow();
    }

    /**
     * Returns a version with one section replaced.
     *
     * @param content the version
     * @param section the section
     * @param text    its new text
     * @return the new version
     */
    @NotNull
    private static ProposalContent with(@NotNull final ProposalContent content, @NotNull final String section,
                                        @NotNull final String text) {
        final Map<String, String> sections = new LinkedHashMap<>(content.sections());
        sections.put(section, text);
        return new ProposalContent(content.title(), content.group(), content.fields(), sections, null);
    }

    /**
     * Numbers versions from 1.
     *
     * @param contents the versions in order
     * @return the versions by number
     */
    @NotNull
    private static NavigableMap<Integer, ProposalContent> versions(@NotNull final ProposalContent... contents) {
        final NavigableMap<Integer, ProposalContent> versions = new TreeMap<>();
        for (int index = 0; index < contents.length; index++) {
            versions.put(index + 1, contents[index]);
        }
        return versions;
    }
}
