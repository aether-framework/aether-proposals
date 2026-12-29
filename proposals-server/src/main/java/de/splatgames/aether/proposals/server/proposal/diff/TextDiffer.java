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

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.Chunk;
import com.github.difflib.patch.DeltaType;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Node;
import org.commonmark.node.SourceSpan;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Compares two Markdown texts block by block, and changed blocks word by word.
 *
 * <h2>Method</h2>
 * <ol>
 *   <li>Both texts are split into their top-level blocks by CommonMark's source positions.</li>
 *   <li>The block lists are compared with the Myers algorithm; equal blocks are kept as they are.</li>
 *   <li>Where blocks were replaced, an old and a new block are paired in order when they share at least
 *       {@value #PAIRING} of their words; a pair is compared token by token (words for prose, lines for code blocks and
 *       tables). Blocks without a partner count as removed or added.</li>
 * </ol>
 * The result satisfies the contract of {@link BlockChange}: the segments of every block rebuild both of its sources.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TextDiffer {

    /**
     * The share of common words from which an old and a new block count as one changed block.
     */
    static final double PAIRING = 0.3;

    /**
     * Splits Markdown into blocks and tells where each one is.
     */
    @NotNull
    private static final Parser PARSER = Parser.builder().extensions(List.of(TablesExtension.create()))
            .includeSourceSpans(IncludeSourceSpans.BLOCKS).maxOpenBlockParsers(100).build();

    /**
     * Not to be created: the class has only static methods.
     */
    private TextDiffer() {
        throw new AssertionError("No instances");
    }

    /**
     * Compares two Markdown texts.
     *
     * @param before the older text
     * @param after  the newer text
     * @return the blocks of both texts in order, each with what happened to it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<BlockChange> diff(@NotNull final String before, @NotNull final String after) {
        final List<Block> old = blocks(Objects.requireNonNull(before, "before"));
        final List<Block> current = blocks(Objects.requireNonNull(after, "after"));
        final List<BlockChange> changes = new ArrayList<>();
        int oldIndex = 0;
        int newIndex = 0;
        final List<AbstractDelta<String>> deltas = DiffUtils.diff(old.stream().map(Block::text).toList(),
                current.stream().map(Block::text).toList()).getDeltas();
        for (final AbstractDelta<String> delta : deltas) {
            final Chunk<String> source = delta.getSource();
            final Chunk<String> target = delta.getTarget();
            while (oldIndex < source.getPosition()) {
                changes.add(unchanged(old.get(oldIndex), current.get(newIndex)));
                oldIndex++;
                newIndex++;
            }
            final List<Block> removed = delta.getType() == DeltaType.INSERT ? List.of()
                    : old.subList(source.getPosition(), source.getPosition() + source.size());
            final List<Block> added = delta.getType() == DeltaType.DELETE ? List.of()
                    : current.subList(target.getPosition(), target.getPosition() + target.size());
            replaced(changes, removed, added);
            oldIndex = source.getPosition() + source.size();
            newIndex = target.getPosition() + target.size();
        }
        while (oldIndex < old.size()) {
            changes.add(unchanged(old.get(oldIndex), current.get(newIndex)));
            oldIndex++;
            newIndex++;
        }
        return List.copyOf(changes);
    }

    /**
     * Returns the top-level blocks of a Markdown text.
     *
     * @param markdown the text
     * @return the blocks in order, with their source and position
     */
    @NotNull
    static List<Block> blocks(@NotNull final String markdown) {
        final List<Block> blocks = new ArrayList<>();
        final Node document = PARSER.parse(markdown);
        for (Node node = document.getFirstChild(); node != null; node = node.getNext()) {
            final List<SourceSpan> spans = node.getSourceSpans();
            if (spans.isEmpty()) {
                continue;
            }
            final int start = spans.getFirst().getInputIndex();
            final SourceSpan last = spans.getLast();
            final int end = Math.min(markdown.length(), last.getInputIndex() + last.getLength());
            if (end > start) {
                blocks.add(new Block(markdown.substring(start, end), start, node instanceof FencedCodeBlock
                        || node instanceof IndentedCodeBlock || node instanceof TableBlock));
            }
        }
        return blocks;
    }

    /**
     * Adds the changes for a run of old blocks replaced by a run of new ones.
     *
     * @param changes where the changes go
     * @param removed the old blocks
     * @param added   the new blocks
     */
    private static void replaced(@NotNull final List<BlockChange> changes,
                                 @NotNull final List<Block> removed,
                                 @NotNull final List<Block> added) {
        int newIndex = 0;
        for (final Block old : removed) {
            int partner = -1;
            for (int candidate = newIndex; candidate < added.size(); candidate++) {
                if (similarity(old.text(), added.get(candidate).text()) >= PAIRING) {
                    partner = candidate;
                    break;
                }
            }
            if (partner < 0) {
                changes.add(new BlockChange(ChangeStatus.REMOVED, old.text(), "", old.offset(), -1,
                        List.of(new Segment(SegmentKind.DELETE, old.text()))));
                continue;
            }
            while (newIndex < partner) {
                changes.add(addedBlock(added.get(newIndex)));
                newIndex++;
            }
            final Block current = added.get(partner);
            changes.add(new BlockChange(ChangeStatus.CHANGED, old.text(), current.text(), old.offset(),
                    current.offset(), segments(old.text(), current.text(), old.lineWise() || current.lineWise())));
            newIndex = partner + 1;
        }
        while (newIndex < added.size()) {
            changes.add(addedBlock(added.get(newIndex)));
            newIndex++;
        }
    }

    /**
     * Returns the change for an added block.
     *
     * @param block the block
     * @return the change
     */
    @NotNull
    private static BlockChange addedBlock(@NotNull final Block block) {
        return new BlockChange(ChangeStatus.ADDED, "", block.text(), -1, block.offset(),
                List.of(new Segment(SegmentKind.INSERT, block.text())));
    }

    /**
     * Returns the change for a block that stayed the same.
     *
     * @param old     the block in the older text
     * @param current the block in the newer text
     * @return the change
     */
    @NotNull
    private static BlockChange unchanged(@NotNull final Block old, @NotNull final Block current) {
        return new BlockChange(ChangeStatus.UNCHANGED, old.text(), current.text(), old.offset(), current.offset(),
                List.of(new Segment(SegmentKind.EQUAL, old.text())));
    }

    /**
     * Compares two texts token by token.
     *
     * @param before   the older text
     * @param after    the newer text
     * @param lineWise whether to compare lines instead of words
     * @return the segments, neighbors of different kinds
     */
    @NotNull
    static List<Segment> segments(@NotNull final String before, @NotNull final String after, final boolean lineWise) {
        final List<String> old = lineWise ? lines(before) : words(before);
        final List<String> current = lineWise ? lines(after) : words(after);
        final List<Segment> segments = new ArrayList<>();
        int oldIndex = 0;
        for (final AbstractDelta<String> delta : DiffUtils.diff(old, current).getDeltas()) {
            final Chunk<String> source = delta.getSource();
            add(segments, SegmentKind.EQUAL, old.subList(oldIndex, source.getPosition()));
            add(segments, SegmentKind.DELETE, source.getLines());
            add(segments, SegmentKind.INSERT, delta.getTarget().getLines());
            oldIndex = source.getPosition() + source.size();
        }
        add(segments, SegmentKind.EQUAL, old.subList(oldIndex, old.size()));
        return segments;
    }

    /**
     * Appends tokens as a segment, merging with the last segment if it has the same kind.
     *
     * @param segments the segments so far
     * @param kind     the kind of the tokens
     * @param tokens   the tokens; nothing happens if they are empty
     */
    private static void add(@NotNull final List<Segment> segments,
                            @NotNull final SegmentKind kind,
                            @NotNull final List<String> tokens) {
        final String text = String.join("", tokens);
        if (text.isEmpty()) {
            return;
        }
        if (!segments.isEmpty() && segments.getLast().kind() == kind) {
            segments.set(segments.size() - 1, new Segment(kind, segments.getLast().text() + text));
        } else {
            segments.add(new Segment(kind, text));
        }
    }

    /**
     * Splits a text into words, runs of white space and single other characters, so that joining them gives the text.
     *
     * @param text the text
     * @return the tokens
     */
    @NotNull
    static List<String> words(@NotNull final String text) {
        final List<String> tokens = new ArrayList<>();
        final BreakIterator boundaries = BreakIterator.getWordInstance(Locale.ROOT);
        boundaries.setText(text);
        int start = boundaries.first();
        for (int end = boundaries.next(); end != BreakIterator.DONE; start = end, end = boundaries.next()) {
            tokens.add(text.substring(start, end));
        }
        return tokens;
    }

    /**
     * Splits a text into lines, each with its line ending ({@code \n}, {@code \r\n} or {@code \r}), so that joining
     * them gives the text.
     *
     * @param text the text
     * @return the lines
     */
    @NotNull
    static List<String> lines(@NotNull final String text) {
        final List<String> lines = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                final int end = character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n'
                        ? index + 2 : index + 1;
                lines.add(text.substring(start, end));
                start = end;
                index = end - 1;
            }
        }
        if (start < text.length()) {
            lines.add(text.substring(start));
        }
        return lines;
    }

    /**
     * Returns how much two texts share: twice the number of common word tokens divided by the number of word tokens
     * of both (the Dice coefficient). White space does not count.
     *
     * @param first  one text
     * @param second the other text
     * @return the share from 0 to 1; 1 for two texts without words
     */
    static double similarity(@NotNull final String first, @NotNull final String second) {
        final Map<String, Integer> counts = new HashMap<>();
        int firstWords = 0;
        for (final String token : words(first)) {
            if (!token.isBlank()) {
                counts.merge(token, 1, Integer::sum);
                firstWords++;
            }
        }
        int secondWords = 0;
        int common = 0;
        for (final String token : words(second)) {
            if (token.isBlank()) {
                continue;
            }
            secondWords++;
            final Integer left = counts.get(token);
            if (left != null && left > 0) {
                counts.put(token, left - 1);
                common++;
            }
        }
        if (firstWords + secondWords == 0) {
            return 1;
        }
        return 2.0 * common / (firstWords + secondWords);
    }

    /**
     * A top-level block of a Markdown text.
     *
     * @param text     its source
     * @param offset   where it starts in the text
     * @param lineWise whether it is compared by line (code blocks and tables)
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Block(@NotNull String text, int offset, boolean lineWise) {
    }
}
