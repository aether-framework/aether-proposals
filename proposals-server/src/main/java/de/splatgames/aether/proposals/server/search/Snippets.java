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


package de.splatgames.aether.proposals.server.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Finds the searched words in a text and cuts the short stretch around the first one.
 *
 * <p>A word matches where a word of the text starts with it, ignoring case, and the mark covers the whole word of the
 * text; a phrase matches where it stands in the text, ignoring case and the width of white space. The HTML form
 * escapes every character HTML gives meaning before it adds the {@code <mark>} elements, so a proposal's text can
 * never become markup.
 *
 * <p>Usage:
 * {@snippet :
 * Snippet snippet = Snippets.snippet("Make every match exhaustive.", List.of("exhaust"), List.of());
 * // snippet.html() is "Make every match <mark>exhaustive</mark>."
 * }
 *
 * <p>Thread safety: stateless; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Snippets {

    /**
     * How many characters a snippet shows before the first match at most.
     */
    static final int BEFORE = 60;

    /**
     * How many characters a snippet holds at most, ellipses aside.
     */
    static final int LENGTH = 220;

    /**
     * The most marks one text carries.
     */
    static final int MAX_MARKS = 64;

    /**
     * Prevents instances.
     */
    private Snippets() {
        throw new AssertionError("No instances");
    }

    /**
     * Finds where the searched words and phrases occur in a text.
     *
     * @param text    the text
     * @param words   the words, each matched as the start of a word
     * @param phrases the phrases, each matched where it stands
     * @return the marks in order, never overlapping, at most {@value #MAX_MARKS}
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Mark> marks(@NotNull final String text,
                                   @NotNull final List<String> words,
                                   @NotNull final List<String> phrases) {
        Objects.requireNonNull(text, "text");
        final List<Mark> found = new ArrayList<>();
        for (final String word : words) {
            final String needle = word.strip();
            if (needle.isEmpty()) {
                continue;
            }
            for (int at = find(text, needle, 0); at >= 0 && found.size() < MAX_MARKS * 4;
                 at = find(text, needle, at + 1)) {
                int end = at + needle.length();
                while (end < text.length() && Character.isLetterOrDigit(text.charAt(end))) {
                    end++;
                }
                found.add(new Mark(at, end));
            }
        }
        for (final String phrase : phrases) {
            final String needle = String.join(" ", phrase.strip().split("\\s+"));
            if (needle.isEmpty()) {
                continue;
            }
            for (int at = find(text, needle, 0); at >= 0 && found.size() < MAX_MARKS * 4;
                 at = find(text, needle, at + 1)) {
                found.add(new Mark(at, at + needle.length()));
            }
        }
        found.sort(Comparator.comparingInt(Mark::start).thenComparingInt(Mark::end));
        final List<Mark> merged = new ArrayList<>();
        for (final Mark mark : found) {
            if (!merged.isEmpty() && mark.start() < merged.getLast().end()) {
                final Mark last = merged.removeLast();
                merged.add(new Mark(last.start(), Math.max(last.end(), mark.end())));
            } else if (merged.size() < MAX_MARKS) {
                merged.add(mark);
            }
        }
        return List.copyOf(merged);
    }

    /**
     * Cuts the stretch of a text around the first match.
     *
     * @param text    the text, white space already collapsed
     * @param words   the words searched for
     * @param phrases the phrases searched for
     * @return the stretch, or {@code null} if nothing searched for occurs in the text
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @Nullable
    public static Snippet snippet(@NotNull final String text,
                                  @NotNull final List<String> words,
                                  @NotNull final List<String> phrases) {
        final List<Mark> all = marks(text, words, phrases);
        if (all.isEmpty()) {
            return null;
        }
        final int first = all.getFirst().start();
        int start = Math.max(0, first - BEFORE);
        if (start > 0) {
            final int space = text.indexOf(' ', start);
            start = space >= 0 && space < first ? space + 1 : start;
        }
        int end = Math.min(text.length(), start + LENGTH);
        if (end < text.length()) {
            final int space = text.lastIndexOf(' ', end);
            end = space > first ? space : end;
        }
        if (start > 0 && Character.isLowSurrogate(text.charAt(start))) {
            start--;
        }
        if (end < text.length() && end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end++;
        }
        final String lead = start > 0 ? "\u2026 " : "";
        final String plain = lead + text.substring(start, end) + (end < text.length() ? " \u2026" : "");
        final List<Mark> marks = new ArrayList<>();
        for (final Mark mark : all) {
            final int from = Math.max(mark.start(), start);
            final int to = Math.min(mark.end(), end);
            if (from < to) {
                marks.add(new Mark(from - start + lead.length(), to - start + lead.length()));
            }
        }
        return new Snippet(plain, marks, html(plain, marks));
    }

    /**
     * Escapes a text for HTML and wraps the marked stretches in {@code <mark>}.
     *
     * @param text  the text
     * @param marks the marks, in order and never overlapping
     * @return the HTML
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String html(@NotNull final String text, @NotNull final List<Mark> marks) {
        final StringBuilder html = new StringBuilder(text.length() + marks.size() * 13);
        int at = 0;
        for (final Mark mark : marks) {
            escape(html, text, at, mark.start());
            html.append("<mark>");
            escape(html, text, mark.start(), mark.end());
            html.append("</mark>");
            at = mark.end();
        }
        escape(html, text, at, text.length());
        return html.toString();
    }

    /**
     * Appends a stretch of a text with HTML escaped.
     *
     * @param html  where to append
     * @param text  the text
     * @param start where the stretch starts
     * @param end   where it ends, exclusive
     */
    private static void escape(@NotNull final StringBuilder html,
                               @NotNull final String text,
                               final int start,
                               final int end) {
        for (int index = start; index < end; index++) {
            final char c = text.charAt(index);
            switch (c) {
                case '&' -> html.append("&amp;");
                case '<' -> html.append("&lt;");
                case '>' -> html.append("&gt;");
                case '"' -> html.append("&quot;");
                case '\'' -> html.append("&#39;");
                default -> html.append(c);
            }
        }
    }

    /**
     * Finds where a needle starts a word of the text, ignoring case.
     *
     * @param text   the text
     * @param needle the needle
     * @param from   where to start looking
     * @return the offset, or {@code -1} if the needle starts no word from there on
     */
    private static int find(@NotNull final String text, @NotNull final String needle, final int from) {
        final int last = text.length() - needle.length();
        for (int at = from; at <= last; at++) {
            if ((at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1)))
                    && text.regionMatches(true, at, needle, 0, needle.length())) {
                return at;
            }
        }
        return -1;
    }
}
