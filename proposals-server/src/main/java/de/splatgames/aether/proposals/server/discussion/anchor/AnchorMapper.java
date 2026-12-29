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

import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.diff.BlockChange;
import de.splatgames.aether.proposals.server.proposal.diff.Segment;
import de.splatgames.aether.proposals.server.proposal.diff.TextDiffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Places quotes in the proposal text and follows them through later versions.
 *
 * <h2>Placing</h2>
 * A quote is looked up in the named section of the named version: at the position the client saw if the words are
 * there, else the occurrence closest to it, else the same words with white space taken loosely (runs of spaces, tabs
 * and line breaks count as one space). The anchor stores the exact words found and up to {@value #CONTEXT}
 * characters of context on either side.
 *
 * <h2>Following</h2>
 * Version by version, from the quoted one to the newest:
 * <ol>
 *   <li>If the section is unchanged, the passage stays where it is.</li>
 *   <li>Otherwise its start and last character are mapped through the core's block-and-word diff of the section; if
 *       both land on kept text and the words there are the same, the passage moved with its section's edits
 *       ({@link AnchorStatus#UNCHANGED}).</li>
 *   <li>Otherwise, if the same words stand in the stretch of the section that took the passage's place, between the
 *       nearest kept text before and after it, with surroundings at least {@value #GAP_SIDE_MATCH} like the
 *       passage's on one side, the passage is still there and the diff only cut through a word or a block at its
 *       edge (status as before).</li>
 *   <li>Otherwise the exact words are searched in the section, then in every other section
 *       ({@link AnchorStatus#MOVED}). Every place found this way must stand in surroundings like the passage's: the
 *       likeness of the text before and after it to the stored context, or to the passage's context in the previous
 *       version, is at least {@value #SIDE_MATCH} on each side and at least {@value #CONTEXT_MATCH} of 2
 *       together. A word that merely occurs again elsewhere is therefore never taken for the quoted one. The only
 *       exception is a quote of at least {@value #IDENTIFYING} characters that occurs exactly once in the whole
 *       version: words that long identify their passage by themselves. Of several places, the one with the most
 *       alike surroundings wins, then the one nearest to where the passage was.</li>
 *   <li>Otherwise a strict approximate search runs in the changed block of the section the passage stood in, and
 *       nowhere else: quotes of {@value #FUZZY_SHORTEST} to {@value #FUZZY_LONGEST} characters may be matched with
 *       edits of at most {@value #ERROR_PERCENT} percent of their length, always measured against the original
 *       quote, so small edits never add up to a different passage, and the match must pass the same context check
 *       ({@link AnchorStatus#CHANGED}).</li>
 *   <li>Otherwise the passage is {@link AnchorStatus#OUTDATED} from that version on: it is not searched for again,
 *       and its last known place and the original quote are kept.</li>
 * </ol>
 * Following is a pure function of the anchor and the versions, which never change, so the browser, mail and agents
 * always see the same answer for the same version.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AnchorMapper {

    /**
     * How many characters of context are kept on each side of a quote.
     */
    public static final int CONTEXT = 32;

    /**
     * The most edits an approximate match may need, in percent of the quote's length.
     */
    public static final int ERROR_PERCENT = 15;

    /**
     * The shortest quote that is searched approximately; shorter ones are found exactly or not at all, because a few
     * edits make a short quote match too many places.
     */
    public static final int FUZZY_SHORTEST = 12;

    /**
     * The longest quote that is searched approximately, which bounds the cost of the search.
     */
    public static final int FUZZY_LONGEST = 2_000;

    /**
     * The least likeness of a place's surroundings to the passage's context, prefix and suffix together out of 2,
     * for a place that the diff did not map to be taken for the passage.
     */
    public static final double CONTEXT_MATCH = 1.5;

    /**
     * The least likeness of each side of a place's surroundings on its own: a place must resemble the passage both
     * before and after it, so a repeated list or phrase that shares only one neighbor with the passage does not count.
     */
    public static final double SIDE_MATCH = 0.6;

    /**
     * The least likeness of the better side of the surroundings for unchanged words found in the stretch that took a
     * passage's place: an edit may have rewritten the other side, but one side must still be the passage's.
     */
    public static final double GAP_SIDE_MATCH = 0.8;

    /**
     * The shortest quote that identifies its passage by its words alone when it occurs exactly once in a version, so
     * that a passage moved on its own into new surroundings is still found.
     */
    public static final int IDENTIFYING = 40;

    /**
     * Not to be created: the class has only static methods.
     */
    private AnchorMapper() {
        throw new AssertionError("No instances");
    }

    /**
     * Places a quote in a section's text.
     *
     * @param section  the key of the section
     * @param text     the section's text in the quoted version
     * @param revision the number of the quoted version
     * @param quote    what the client quoted
     * @return the anchor, empty if the words are not in the text or are blank
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<Anchor> place(@NotNull final String section,
                                         @NotNull final String text,
                                         final int revision,
                                         @NotNull final Quote quote) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(text, "text");
        final String words = quote.text();
        if (words.isBlank()) {
            return Optional.empty();
        }
        final int hint = quote.start() == null ? 0 : quote.start();
        if (quote.start() != null && hint >= 0 && text.startsWith(words, hint)) {
            return Optional.of(anchor(section, text, revision, hint, hint + words.length()));
        }
        int found = -1;
        for (int at = text.indexOf(words); at >= 0; at = text.indexOf(words, at + 1)) {
            if (found < 0 || Math.abs(at - hint) < Math.abs(found - hint)) {
                found = at;
            }
        }
        if (found >= 0) {
            return Optional.of(anchor(section, text, revision, found, found + words.length()));
        }
        return loosely(text, words, hint).map(range -> anchor(section, text, revision, range[0], range[1]));
    }

    /**
     * Finds words in a text with white space taken loosely.
     *
     * @param text  the text
     * @param words the words
     * @param hint  where they are expected
     * @return the start and end in the text, empty if not found
     */
    @NotNull
    private static Optional<int[]> loosely(@NotNull final String text, @NotNull final String words, final int hint) {
        final StringBuilder flat = new StringBuilder(text.length());
        final List<Integer> origin = new ArrayList<>(text.length());
        boolean space = false;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (Character.isWhitespace(character)) {
                if (!space) {
                    flat.append(' ');
                    origin.add(index);
                }
                space = true;
            } else {
                flat.append(character);
                origin.add(index);
                space = false;
            }
        }
        final String target = words.strip().replaceAll("\\s+", " ");
        if (target.isEmpty()) {
            return Optional.empty();
        }
        final String haystack = flat.toString();
        int found = -1;
        for (int at = haystack.indexOf(target); at >= 0; at = haystack.indexOf(target, at + 1)) {
            if (found < 0 || Math.abs(origin.get(at) - hint) < Math.abs(origin.get(found) - hint)) {
                found = at;
            }
        }
        if (found < 0) {
            return Optional.empty();
        }
        return Optional.of(new int[] {origin.get(found), origin.get(found + target.length() - 1) + 1});
    }

    /**
     * Builds the anchor of a range.
     *
     * @param section  the section key
     * @param text     the section text
     * @param revision the version
     * @param start    the start
     * @param end      the end
     * @return the anchor with its words and context
     */
    @NotNull
    private static Anchor anchor(@NotNull final String section, @NotNull final String text, final int revision,
                                 final int start, final int end) {
        return new Anchor(section, revision, start, end, text.substring(start, end),
                text.substring(Math.max(0, start - CONTEXT), start),
                text.substring(end, Math.min(text.length(), end + CONTEXT)));
    }

    /**
     * Follows an anchor to the newest of the given versions.
     *
     * @param anchor   the anchor
     * @param versions the proposal's versions by number, each in the shape of the current template; must hold the
     *                 anchor's version, and every later one up to the newest without gaps
     * @return where the passage stands in the newest version
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the anchor's version is missing
     */
    @NotNull
    public static AnchorPosition follow(@NotNull final Anchor anchor,
                                        @NotNull final NavigableMap<Integer, ProposalContent> versions) {
        Objects.requireNonNull(anchor, "anchor");
        final ProposalContent first = versions.get(anchor.revision());
        if (first == null) {
            throw new IllegalArgumentException("The versions lack the quoted version " + anchor.revision());
        }
        final Map<String, List<BlockChange>> diffs = new HashMap<>();
        Place place = initial(anchor, first);
        if (place == null) {
            return new AnchorPosition(AnchorStatus.OUTDATED, versions.lastKey(), anchor.section(), anchor.start(),
                    anchor.end(), anchor.quote(), anchor.revision(), anchor.revision());
        }
        ProposalContent previous = first;
        int foundIn = anchor.revision();
        for (final Map.Entry<Integer, ProposalContent> entry : versions.tailMap(anchor.revision(), false)
                .entrySet()) {
            final Place next = step(anchor, place, previous, entry.getValue(), diffs, entry.getKey());
            if (next == null) {
                return new AnchorPosition(AnchorStatus.OUTDATED, versions.lastKey(), place.section(), place.start(),
                        place.end(), place.text(), foundIn, entry.getKey());
            }
            place = next;
            previous = entry.getValue();
            foundIn = entry.getKey();
        }
        return new AnchorPosition(place.status(), versions.lastKey(), place.section(), place.start(), place.end(),
                place.text(), foundIn, null);
    }

    /**
     * Finds the anchor in its own version. It is normally exactly where it was stored; a template change that renamed
     * the section since makes it searched by its words.
     *
     * @param anchor the anchor
     * @param first  the quoted version
     * @return its place, or {@code null} if its words are not in the version
     */
    @Nullable
    private static Place initial(@NotNull final Anchor anchor, @NotNull final ProposalContent first) {
        final String text = first.sections().get(anchor.section());
        if (text != null && text.startsWith(anchor.quote(), anchor.start())) {
            return new Place(anchor.section(), anchor.start(), anchor.end(), anchor.quote(), AnchorStatus.UNCHANGED);
        }
        return search(Surroundings.of(anchor), anchor.quote(), first, anchor.section(), anchor.start(),
                AnchorStatus.MOVED);
    }

    /**
     * Follows a place from one version to the next.
     *
     * @param anchor   the anchor
     * @param place    where the passage stands in the earlier version
     * @param previous the earlier version
     * @param next     the later version
     * @param diffs    the diffs already computed in this run, by section and version
     * @param revision the number of the later version
     * @return the place in the later version, or {@code null} if the passage is lost
     */
    @Nullable
    private static Place step(@NotNull final Anchor anchor,
                              @NotNull final Place place,
                              @NotNull final ProposalContent previous,
                              @NotNull final ProposalContent next,
                              @NotNull final Map<String, List<BlockChange>> diffs,
                              final int revision) {
        final String before = previous.section(place.section());
        final String after = next.sections().get(place.section());
        final Surroundings context = Surroundings.of(anchor).and(before, place.start(), place.end());
        List<BlockChange> diff = List.of();
        int expected = place.start();
        if (after != null) {
            if (after.equals(before)) {
                return place;
            }
            diff = diffs.computeIfAbsent(place.section() + "@" + revision, key -> TextDiffer.diff(before, after));
            final int start = map(diff, place.start());
            final int last = map(diff, place.end() - 1);
            final int length = place.end() - place.start();
            if (start >= 0 && last + 1 - start == length && after.startsWith(place.text(), start)) {
                return new Place(place.section(), start, last + 1, place.text(), place.status());
            }
            final Place kept = inGap(context, place, after, diff);
            if (kept != null) {
                return kept;
            }
            expected = before.isEmpty() ? 0 : (int) ((long) place.start() * after.length() / before.length());
        }
        final Place moved = search(context, anchor.quote(), next, place.section(), expected, AnchorStatus.MOVED);
        if (moved != null) {
            return moved;
        }
        if (!place.text().equals(anchor.quote())) {
            final Place changedAgain = search(context, place.text(), next, place.section(), expected,
                    AnchorStatus.CHANGED);
            if (changedAgain != null) {
                return changedAgain;
            }
        }
        if (after == null) {
            return null;
        }
        return approximate(anchor.quote(), context, place, after, diff, expected);
    }

    /**
     * Finds the unchanged words of a passage in the stretch of the section that took its place. This catches a
     * passage that is still there although the diff, which compares whole words and blocks, marked a word or block at
     * its edge as replaced because an edit touched it outside the quote. As the diff may align the words at the
     * edges differently, the stretch is widened by the passage's length on each side.
     *
     * @param context the surroundings to resemble on at least one side
     * @param place   where the passage stood in the earlier version
     * @param after   the section's text in the later version
     * @param diff    the diff of the section between the versions
     * @return the place, or {@code null} if the words are not in that stretch
     */
    @Nullable
    private static Place inGap(@NotNull final Surroundings context, @NotNull final Place place,
                               @NotNull final String after, @NotNull final List<BlockChange> diff) {
        int from = 0;
        int to = after.length();
        boolean closed = false;
        for (final BlockChange block : diff) {
            int old = block.beforeOffset();
            int current = block.afterOffset();
            for (final Segment segment : block.segments()) {
                final int size = segment.text().length();
                switch (segment.kind()) {
                    case EQUAL -> {
                        if (old < place.start()) {
                            from = current + Math.min(place.start(), old + size) - old;
                        }
                        if (!closed && old + size > place.end()) {
                            to = current + Math.max(0, place.end() - old);
                            closed = true;
                        }
                        old += size;
                        current += size;
                    }
                    case DELETE -> old += size;
                    case INSERT -> current += size;
                }
            }
        }
        final int length = place.text().length();
        from = Math.max(0, from - length);
        to = Math.min(after.length(), to + length);
        for (int at = after.indexOf(place.text(), from); at >= 0 && at + length <= to;
             at = after.indexOf(place.text(), at + 1)) {
            if (context.oneSide(after, at, at + length) >= GAP_SIDE_MATCH) {
                return new Place(place.section(), at, at + length, place.text(), place.status());
            }
        }
        return null;
    }

    /**
     * Searches a passage approximately in the changed block of the section it stood in.
     *
     * @param quote    the original quote, which is what is matched
     * @param context  the surroundings a match must resemble
     * @param place    where the passage stood in the earlier version
     * @param after    the section's text in the later version
     * @param diff     the diff of the section between the versions
     * @param expected where the passage is expected in the later text
     * @return the place, or {@code null} if nothing in the block is close enough in words and surroundings
     */
    @Nullable
    private static Place approximate(@NotNull final String quote,
                                     @NotNull final Surroundings context,
                                     @NotNull final Place place,
                                     @NotNull final String after,
                                     @NotNull final List<BlockChange> diff,
                                     final int expected) {
        if (quote.length() < FUZZY_SHORTEST || quote.length() > FUZZY_LONGEST) {
            return null;
        }
        final BlockChange block = blockAt(diff, place.start());
        if (block == null || block.afterOffset() < 0) {
            return null;
        }
        final int errors = quote.length() * ERROR_PERCENT / 100;
        final int spill = Math.max(0, place.end() - (block.beforeOffset() + block.before().length()));
        final int[] gap = gap(block, place.start(), place.end());
        final int from = Math.max(block.afterOffset(), gap[0] - errors);
        final int to = Math.min(Math.min(after.length(), block.afterOffset() + block.after().length() + spill),
                gap[1] + spill + errors);
        if (to - from < quote.length() - errors) {
            return null;
        }
        final ApproximateMatch match = ApproximateMatch.find(quote, after, from, to, errors, expected);
        if (match == null || context.score(after, match.start(), match.end()) < CONTEXT_MATCH) {
            return null;
        }
        final String text = after.substring(match.start(), match.end());
        return new Place(place.section(), match.start(), match.end(), text,
                text.equals(quote) ? AnchorStatus.MOVED : AnchorStatus.CHANGED);
    }

    /**
     * Returns the stretch of the later text that took the place of a passage within its changed block: from just
     * after the last kept character before the passage to the first kept character after it. A passage that was only
     * reworded lies in this stretch; one that was deleted with its surroundings leaves it too short to match.
     *
     * @param block the changed block the passage starts in
     * @param start the passage's start in the earlier text
     * @param end   the passage's end in the earlier text
     * @return the stretch's start and end in the later text
     */
    @NotNull
    private static int[] gap(@NotNull final BlockChange block, final int start, final int end) {
        int from = block.afterOffset();
        int to = block.afterOffset() + block.after().length();
        boolean closed = false;
        int old = block.beforeOffset();
        int current = block.afterOffset();
        for (final Segment segment : block.segments()) {
            final int length = segment.text().length();
            switch (segment.kind()) {
                case EQUAL -> {
                    if (old < start) {
                        from = current + Math.min(start, old + length) - old;
                    }
                    if (!closed && old + length > end) {
                        to = current + Math.max(0, end - old);
                        closed = true;
                    }
                    old += length;
                    current += length;
                }
                case DELETE -> old += length;
                case INSERT -> current += length;
            }
        }
        return new int[] {from, to};
    }

    /**
     * Searches exact words in a version: in the given section first, then in every other section. Only places whose
     * surroundings pass the context check count, unless the words identify themselves.
     *
     * @param context  the surroundings a place must resemble, which also rank the candidates
     * @param words    the words to find
     * @param content  the version
     * @param section  the section to search first
     * @param expected where the words are expected in that section
     * @param status   the status a place found gets
     * @return the best place, or {@code null} if the words are nowhere in like surroundings
     */
    @Nullable
    private static Place search(@NotNull final Surroundings context,
                                @NotNull final String words,
                                @NotNull final ProposalContent content,
                                @NotNull final String section,
                                final int expected,
                                @NotNull final AnchorStatus status) {
        final String own = content.sections().get(section);
        if (own != null) {
            final Scored found = best(context, words, section, own, expected, status);
            if (found != null) {
                return found.place();
            }
        }
        Scored best = null;
        for (final Map.Entry<String, String> other : content.sections().entrySet()) {
            if (other.getKey().equals(section)) {
                continue;
            }
            final Scored found = best(context, words, other.getKey(), other.getValue(), -1, status);
            if (found != null && (best == null || found.score() > best.score())) {
                best = found;
            }
        }
        if (best != null) {
            return best.place();
        }
        return words.length() >= IDENTIFYING ? only(words, content, status) : null;
    }

    /**
     * Returns the one place of words that occur exactly once in a version.
     *
     * @param words   the words
     * @param content the version
     * @param status  the status the place gets
     * @return the place, or {@code null} if the words occur nowhere or more than once
     */
    @Nullable
    private static Place only(@NotNull final String words, @NotNull final ProposalContent content,
                              @NotNull final AnchorStatus status) {
        Place found = null;
        for (final Map.Entry<String, String> section : content.sections().entrySet()) {
            final int at = section.getValue().indexOf(words);
            if (at < 0) {
                continue;
            }
            if (found != null || section.getValue().indexOf(words, at + 1) >= 0) {
                return null;
            }
            found = new Place(section.getKey(), at, at + words.length(), words, status);
        }
        return found;
    }

    /**
     * Returns the occurrence of words in a text whose surroundings are most like the passage's, among those that pass
     * the context check.
     *
     * @param context  the surroundings to resemble
     * @param words    the words
     * @param section  the section key
     * @param text     the section text
     * @param expected where the words are expected, or -1 if nowhere in particular
     * @param status   the status a place found gets
     * @return the best occurrence with its context score, or {@code null} if none passes
     */
    @Nullable
    private static Scored best(@NotNull final Surroundings context, @NotNull final String words,
                               @NotNull final String section, @NotNull final String text, final int expected,
                               @NotNull final AnchorStatus status) {
        int found = -1;
        double bestRank = -1;
        double bestScore = -1;
        for (int at = text.indexOf(words); at >= 0; at = text.indexOf(words, at + 1)) {
            final double score = context.score(text, at, at + words.length());
            if (score < CONTEXT_MATCH) {
                continue;
            }
            double rank = score;
            if (expected >= 0) {
                rank += 0.1 * (1.0 - Math.min(1.0, (double) Math.abs(at - expected) / Math.max(1, text.length())));
            }
            if (rank > bestRank) {
                found = at;
                bestRank = rank;
                bestScore = score;
            }
        }
        return found < 0 ? null : new Scored(new Place(section, found, found + words.length(), words, status),
                bestScore);
    }

    /**
     * Maps a position of the earlier text through a diff.
     *
     * @param diff     the diff
     * @param position the position in the earlier text
     * @return the position in the later text, or -1 if the character there was deleted or lies between blocks
     */
    static int map(@NotNull final List<BlockChange> diff, final int position) {
        final BlockChange block = blockAt(diff, position);
        if (block == null || block.afterOffset() < 0) {
            return -1;
        }
        int old = block.beforeOffset();
        int current = block.afterOffset();
        for (final Segment segment : block.segments()) {
            final int length = segment.text().length();
            switch (segment.kind()) {
                case EQUAL -> {
                    if (position < old + length) {
                        return current + position - old;
                    }
                    old += length;
                    current += length;
                }
                case DELETE -> {
                    if (position < old + length) {
                        return -1;
                    }
                    old += length;
                }
                case INSERT -> current += length;
            }
        }
        return -1;
    }

    /**
     * Returns the block of the earlier text a position lies in.
     *
     * @param diff     the diff
     * @param position the position
     * @return the block's change, or {@code null} if the position lies between blocks
     */
    @Nullable
    private static BlockChange blockAt(@NotNull final List<BlockChange> diff, final int position) {
        for (final BlockChange change : diff) {
            if (change.beforeOffset() >= 0 && position >= change.beforeOffset()
                    && position < change.beforeOffset() + change.before().length()) {
                return change;
            }
        }
        return null;
    }

    /**
     * Where a passage stands in one version while it is followed.
     *
     * @param section the section key
     * @param start   the start
     * @param end     the end, exclusive
     * @param text    the words there
     * @param status  what happened to it so far
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Place(@NotNull String section, int start, int end, @NotNull String text,
                         @NotNull AnchorStatus status) {
    }

    /**
     * A place with the likeness of its surroundings.
     *
     * @param place the place
     * @param score the likeness of its surroundings, from 0 to 2
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scored(@NotNull Place place, double score) {
    }

    /**
     * The surroundings a passage is known by: the context stored with the anchor and, while it is followed, its
     * context in the previous version. A place is scored against each and keeps the better score.
     *
     * @param prefixes the known texts before the passage
     * @param suffixes the known texts after the passage, in the same order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Surroundings(@NotNull List<String> prefixes, @NotNull List<String> suffixes) {

        /**
         * Returns the surroundings stored with an anchor.
         *
         * @param anchor the anchor
         * @return its surroundings
         */
        @NotNull
        static Surroundings of(@NotNull final Anchor anchor) {
            return new Surroundings(List.of(anchor.prefix()), List.of(anchor.suffix()));
        }

        /**
         * Adds the surroundings of a range in a text.
         *
         * @param text  the text
         * @param start the range's start
         * @param end   the range's end
         * @return the surroundings with the range's added
         */
        @NotNull
        Surroundings and(@NotNull final String text, final int start, final int end) {
            final List<String> before = new ArrayList<>(this.prefixes);
            final List<String> after = new ArrayList<>(this.suffixes);
            before.add(text.substring(Math.max(0, start - CONTEXT), start));
            after.add(text.substring(end, Math.min(text.length(), end + CONTEXT)));
            return new Surroundings(before, after);
        }

        /**
         * Scores how alike the surroundings of a range are to these. Known surroundings that the range resembles on
         * one side only, less than {@link #SIDE_MATCH} on the other, do not count.
         *
         * @param text  the text
         * @param start the range's start
         * @param end   the range's end
         * @return the best score over the known surroundings, from 0 to 2; 0 if none counts
         */
        double score(@NotNull final String text, final int start, final int end) {
            return this.measure(text, start, end, false);
        }

        /**
         * Scores how alike the better side of a range's surroundings is to these.
         *
         * @param text  the text
         * @param start the range's start
         * @param end   the range's end
         * @return the best likeness of either side over the known surroundings, from 0 to 1
         */
        double oneSide(@NotNull final String text, final int start, final int end) {
            return this.measure(text, start, end, true);
        }

        /**
         * Measures a range's surroundings against these.
         *
         * @param text   the text
         * @param start  the range's start
         * @param end    the range's end
         * @param either {@code true} for the better side alone, {@code false} for both sides together
         * @return the best measure over the known surroundings
         */
        private double measure(@NotNull final String text, final int start, final int end, final boolean either) {
            double best = 0;
            for (int index = 0; index < this.prefixes.size(); index++) {
                final String prefix = this.prefixes.get(index);
                final String suffix = this.suffixes.get(index);
                final String before = text.substring(Math.max(0, start - prefix.length()), start);
                final String after = text.substring(end, Math.min(text.length(), end + suffix.length()));
                final double front = ApproximateMatch.likeness(prefix, before);
                final double back = ApproximateMatch.likeness(suffix, after);
                if (either) {
                    best = Math.max(best, Math.max(front, back));
                } else if (front >= SIDE_MATCH && back >= SIDE_MATCH) {
                    best = Math.max(best, front + back);
                }
            }
            return best;
        }
    }
}
