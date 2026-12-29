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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the place in a text that is closest to a pattern, allowing a bounded number of edits.
 *
 * <h2>Method</h2>
 * Sellers' dynamic programming: the edit distance between the pattern and every substring of the window, with the
 * match free to start anywhere. A forward pass finds the best end; a backward pass from that end, anchored there, finds
 * the start. Among equally good matches the one closest to the expected position wins. Characters are compared as
 * UTF-16 units. The cost is pattern length times window length, so callers bound both.
 *
 * @param start  where the match starts
 * @param end    where it ends, exclusive
 * @param errors how many single-character insertions, deletions and substitutions turn the pattern into the match
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ApproximateMatch(int start, int end, int errors) {

    /**
     * Finds the best approximate match.
     *
     * @param pattern   the words to find, not empty
     * @param text      the text to search
     * @param from      where the window starts, clipped to the text
     * @param to        where it ends, exclusive, clipped to the text
     * @param maxErrors the most edits a match may need
     * @param expected  where the match is expected to start; breaks ties
     * @return the match, or {@code null} if no substring of the window is within {@code maxErrors} edits
     * @throws NullPointerException     if {@code pattern} or {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code pattern} is empty or {@code maxErrors} is negative
     */
    @Nullable
    public static ApproximateMatch find(@NotNull final String pattern,
                                        @NotNull final String text,
                                        final int from,
                                        final int to,
                                        final int maxErrors,
                                        final int expected) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(text, "text");
        if (pattern.isEmpty() || maxErrors < 0) {
            throw new IllegalArgumentException("A match needs a pattern and a bound of at least 0 errors");
        }
        final int lo = Math.max(0, from);
        final int hi = Math.min(text.length(), to);
        final int length = pattern.length();
        final int[] column = new int[length + 1];
        for (int row = 0; row <= length; row++) {
            column[row] = row;
        }
        int best = maxErrors + 1;
        int bestEnd = -1;
        for (int position = lo; position < hi; position++) {
            final char character = text.charAt(position);
            int diagonal = column[0];
            column[0] = 0;
            for (int row = 1; row <= length; row++) {
                final int above = column[row];
                final int cost = pattern.charAt(row - 1) == character ? 0 : 1;
                column[row] = Math.min(Math.min(above + 1, column[row - 1] + 1), diagonal + cost);
                diagonal = above;
            }
            final int end = position + 1;
            if (column[length] < best || (column[length] == best && bestEnd >= 0
                    && Math.abs(end - length - expected) < Math.abs(bestEnd - length - expected))) {
                best = column[length];
                bestEnd = end;
            }
        }
        if (bestEnd < 0) {
            return null;
        }
        return new ApproximateMatch(start(pattern, text, lo, bestEnd, best), bestEnd, best);
    }

    /**
     * Finds where the best match that ends at a given place starts, by aligning the reversed pattern with the text
     * read backwards from that place.
     *
     * @param pattern the pattern
     * @param text    the text
     * @param lo      the window's start
     * @param end     where the match ends
     * @param errors  the edits of the best match
     * @return the start of a match ending at {@code end} with {@code errors} edits; of several, the one whose length is
     *         closest to the pattern's
     */
    private static int start(@NotNull final String pattern, @NotNull final String text, final int lo, final int end,
                             final int errors) {
        final int length = pattern.length();
        final int span = Math.min(end - lo, length + errors);
        final int[] column = new int[length + 1];
        for (int row = 0; row <= length; row++) {
            column[row] = row;
        }
        int start = end - Math.min(span, length);
        int bestGap = Integer.MAX_VALUE;
        if (column[length] == errors) {
            start = end;
            bestGap = length;
        }
        for (int read = 1; read <= span; read++) {
            final char character = text.charAt(end - read);
            int diagonal = column[0];
            column[0] = read;
            for (int row = 1; row <= length; row++) {
                final int above = column[row];
                final int cost = pattern.charAt(length - row) == character ? 0 : 1;
                column[row] = Math.min(Math.min(above + 1, column[row - 1] + 1), diagonal + cost);
                diagonal = above;
            }
            if (column[length] == errors && Math.abs(read - length) < bestGap) {
                bestGap = Math.abs(read - length);
                start = end - read;
            }
        }
        return start;
    }

    /**
     * Returns how alike two short texts are: one minus their edit distance divided by the longer length.
     *
     * @param first  one text
     * @param second the other
     * @return the likeness from 0 to 1; 1 for two empty texts
     * @throws NullPointerException if an argument is {@code null}
     */
    public static double likeness(@NotNull final String first, @NotNull final String second) {
        final int longer = Math.max(first.length(), second.length());
        if (longer == 0) {
            return 1;
        }
        final int[] previous = new int[second.length() + 1];
        final int[] current = new int[second.length() + 1];
        for (int column = 0; column <= second.length(); column++) {
            previous[column] = column;
        }
        for (int row = 1; row <= first.length(); row++) {
            current[0] = row;
            for (int column = 1; column <= second.length(); column++) {
                final int cost = first.charAt(row - 1) == second.charAt(column - 1) ? 0 : 1;
                current[column] = Math.min(Math.min(previous[column] + 1, current[column - 1] + 1),
                        previous[column - 1] + cost);
            }
            System.arraycopy(current, 0, previous, 0, current.length);
        }
        return 1.0 - (double) previous[second.length()] / longer;
    }
}
