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


package de.splatgames.aether.proposals.server.search.query;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Parses the text a person types into the search box into a {@link SearchQuery}.
 *
 * <h2>Syntax</h2>
 * <ul>
 *   <li>A word matches proposals whose number, title, header fields or text contain a word starting with it; a
 *       {@code "quoted phrase"} matches the words standing together in that order.</li>
 *   <li>A leading {@code -} negates a word, a phrase, a filter or a range: {@code -draft}, {@code -is:draft}.</li>
 *   <li>Filters: {@code is:} a state (its key, its name, its kind or {@code open}/{@code decided}),
 *       {@code group:} a group, {@code by:me} or {@code by:<username>} an author, {@code decided:2026} or
 *       {@code decided:2025..2026} the year of the decision, {@code number:10..20} a range of numbers, and
 *       {@code <field>:<value>} for every header field of the template, such as {@code target:0.3.0}. A value with
 *       spaces is quoted: {@code is:"Stage 1: Proposal"}.</li>
 *   <li>{@code 10..20}, {@code 100..} and {@code ..9} alone are number ranges too.</li>
 *   <li>{@code sort:recent}, {@code sort:number} or {@code sort:decided} picks the order.</li>
 *   <li>A number alone, as {@code 4}, {@code #4} or {@code XIP-0004}, finds that proposal first, then the numbers
 *       starting with it.</li>
 * </ul>
 *
 * <h2>Contract</h2>
 * <p>An unknown key ({@code foo:bar}) is refused with a {@link QueryException} naming it, never ignored: a filter that
 * does nothing would show wrong results without a word. A word ending in a colon ({@code Note:}) whose stem is no key
 * stays a word, and a value starting with {@code :} or {@code /} ({@code std::vector}, {@code http://x}) is a word
 * too. An opening quote without a closing one runs to the end of the query, so a search typed live never fails in
 * the middle of a phrase.
 *
 * <p>Usage:
 * {@snippet :
 * SearchQuery query = QueryParser.parse("is:review group:kabuki attributes", Set.of("target"));
 * // query.filters() holds is:review and group:kabuki, query.text() the word "attributes"
 * }
 *
 * <p>Thread safety: stateless; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QueryParser {

    /**
     * The longest query, in UTF-16 units.
     */
    public static final int MAX_LENGTH = 500;

    /**
     * The most words, phrases, filters and ranges in one query.
     */
    public static final int MAX_TERMS = 24;

    /**
     * The longest filter value, in UTF-16 units.
     */
    public static final int MAX_VALUE = 100;

    /**
     * The keys every project knows, besides its header fields.
     */
    @NotNull
    @Unmodifiable
    public static final Set<String> KEYS = Set.of("is", "group", "by", "sort", "decided", "number");

    /**
     * What a key looks like.
     */
    @NotNull
    private static final Pattern KEY = Pattern.compile("[A-Za-z][A-Za-z0-9-]{0,39}");

    /**
     * A number alone: {@code 4} or {@code #4}.
     */
    @NotNull
    private static final Pattern NUMBER = Pattern.compile("#?0*([1-9][0-9]{0,8})");

    /**
     * A number with its prefix: {@code XIP-0004}.
     */
    @NotNull
    private static final Pattern PREFIXED = Pattern.compile("([A-Za-z][A-Za-z0-9]{0,9})-0*([1-9][0-9]{0,8})");

    /**
     * A number range: {@code 10..20}, {@code 10..} or {@code ..20}.
     */
    @NotNull
    private static final Pattern RANGE = Pattern.compile("([0-9]{1,9})?\\.\\.([0-9]{1,9})?");

    /**
     * A year or a range of years.
     */
    @NotNull
    private static final Pattern YEARS = Pattern.compile("([0-9]{4})(?:\\.\\.([0-9]{4}))?");

    /**
     * Prevents instances.
     */
    private QueryParser() {
        throw new AssertionError("No instances");
    }

    /**
     * Parses a query.
     *
     * @param text      the query as typed; may be empty
     * @param fieldKeys the keys of the template's header fields, which work as filter keys besides {@link #KEYS}
     * @return the query
     * @throws NullPointerException if an argument is {@code null}
     * @throws QueryException       if the query is longer than {@value #MAX_LENGTH} characters or has more than
     *                              {@value #MAX_TERMS} parts, names an unknown key, gives a known key no value or a
     *                              value of the wrong form, or asks for two sorts
     */
    @NotNull
    public static SearchQuery parse(@NotNull final String text, @NotNull final Set<String> fieldKeys) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(fieldKeys, "fieldKeys");
        if (text.length() > MAX_LENGTH) {
            throw new QueryException("A search is at most " + MAX_LENGTH + " characters long; this one has "
                    + text.length() + ".", QueryException.Reason.TOO_LONG, null, MAX_LENGTH, text.length());
        }
        return new Scan(text, fieldKeys).run();
    }

    /**
     * Tells whether a character separates terms.
     *
     * @param c the character
     * @return {@code true} for white space
     */
    private static boolean space(final char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    /**
     * One run of the parser over one query.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Scan {

        /**
         * The query.
         */
        @NotNull
        private final String text;

        /**
         * The keys known besides {@link #KEYS}, in lower case.
         */
        @NotNull
        private final Set<String> fields;

        /**
         * The words and phrases found so far.
         */
        @NotNull
        private final List<TextTerm> terms = new ArrayList<>();

        /**
         * The filters found so far.
         */
        @NotNull
        private final List<Filter> filters = new ArrayList<>();

        /**
         * The ranges found so far.
         */
        @NotNull
        private final List<NumberRange> ranges = new ArrayList<>();

        /**
         * The sort, once found.
         */
        @Nullable
        private SortOrder sort;

        /**
         * The parts found so far, sort included.
         */
        private int parts;

        /**
         * Prepares a run.
         *
         * @param text   the query
         * @param fields the keys of the header fields
         */
        Scan(@NotNull final String text, @NotNull final Set<String> fields) {
            this.text = text;
            final Set<String> lower = new TreeSet<>();
            fields.forEach(key -> lower.add(key.toLowerCase(Locale.ROOT)));
            this.fields = lower;
        }

        /**
         * Runs over the query.
         *
         * @return the query
         * @throws QueryException if the query is refused
         */
        @NotNull
        SearchQuery run() {
            final String query = this.text;
            final int length = query.length();
            int at = 0;
            while (at < length) {
                if (space(query.charAt(at))) {
                    at++;
                    continue;
                }
                final int start = at;
                boolean negated = false;
                if (query.charAt(at) == '-' && at + 1 < length && !space(query.charAt(at + 1))) {
                    negated = true;
                    at++;
                }
                if (query.charAt(at) == '"') {
                    final int close = query.indexOf('"', at + 1);
                    final int end = close < 0 ? length : close;
                    final String phrase = query.substring(at + 1, end).strip();
                    at = close < 0 ? length : close + 1;
                    if (!phrase.isEmpty()) {
                        this.count(start, at);
                        this.terms.add(new TextTerm(phrase, true, negated, null, null, start, at));
                    }
                    continue;
                }
                at = this.token(start, at, negated);
            }
            return new SearchQuery(this.terms, this.filters, this.ranges, this.sort);
        }

        /**
         * Reads one unquoted token.
         *
         * @param start   where the token starts, its minus sign included
         * @param from    where its text starts
         * @param negated whether it has a minus sign
         * @return where the next token may start
         * @throws QueryException if the token is refused
         */
        private int token(final int start, final int from, final boolean negated) {
            final String query = this.text;
            final int length = query.length();
            int at = from;
            while (at < length && !space(query.charAt(at))) {
                final char c = query.charAt(at);
                if (c == ':' && at + 1 < length && query.charAt(at + 1) == '"'
                        && KEY.matcher(query.substring(from, at)).matches()) {
                    final int close = query.indexOf('"', at + 2);
                    final String value = query.substring(at + 2, close < 0 ? length : close);
                    final int end = close < 0 ? length : close + 1;
                    this.filter(query.substring(from, at), value, negated, start, end);
                    return end;
                }
                at++;
            }
            this.classify(query.substring(from, at), negated, start, at);
            return at;
        }

        /**
         * Sorts an unquoted token into a filter, a range or a word.
         *
         * @param token   the token without its minus sign
         * @param negated whether it has a minus sign
         * @param start   where it starts in the query
         * @param end     where it ends
         * @throws QueryException if the token is refused
         */
        private void classify(@NotNull final String token, final boolean negated, final int start, final int end) {
            final int colon = token.indexOf(':');
            if (colon > 0 && KEY.matcher(token.substring(0, colon)).matches()) {
                final String key = token.substring(0, colon);
                final String value = token.substring(colon + 1);
                if (value.isEmpty()) {
                    if (this.known(key.toLowerCase(Locale.ROOT))) {
                        this.filter(key, value, negated, start, end);
                        return;
                    }
                } else if (value.charAt(0) != ':' && value.charAt(0) != '/') {
                    this.filter(key, value, negated, start, end);
                    return;
                }
            }
            final Matcher range = RANGE.matcher(token);
            if (range.matches() && (range.group(1) != null || range.group(2) != null)) {
                this.count(start, end);
                this.ranges.add(range(range, negated, null, start, end));
                return;
            }
            this.count(start, end);
            final Matcher number = NUMBER.matcher(token);
            if (number.matches()) {
                this.terms.add(new TextTerm(token, false, negated, Integer.valueOf(number.group(1)), null, start,
                        end));
                return;
            }
            final Matcher prefixed = PREFIXED.matcher(token);
            if (prefixed.matches()) {
                this.terms.add(new TextTerm(token, false, negated, Integer.valueOf(prefixed.group(2)),
                        prefixed.group(1), start, end));
                return;
            }
            this.terms.add(new TextTerm(token, false, negated, null, null, start, end));
        }

        /**
         * Tells whether a key is known.
         *
         * @param key the key in lower case
         * @return {@code true} for a key of {@link #KEYS} or a header field
         */
        private boolean known(@NotNull final String key) {
            return KEYS.contains(key) || this.fields.contains(key);
        }

        /**
         * Adds a filter after checking its key and value.
         *
         * @param written the key as written
         * @param value   the value without quotes
         * @param negated whether it has a minus sign
         * @param start   where it starts in the query
         * @param end     where it ends
         * @throws QueryException if the key is unknown or the value has the wrong form
         */
        private void filter(@NotNull final String written,
                            @NotNull final String value,
                            final boolean negated,
                            final int start,
                            final int end) {
            final String key = written.toLowerCase(Locale.ROOT);
            if (!this.known(key)) {
                final List<String> all = new ArrayList<>(new TreeSet<>(KEYS));
                all.addAll(this.fields.stream().filter(field -> !KEYS.contains(field)).toList());
                throw new QueryException("There is no filter " + key + ": here. Known filters: "
                        + String.join(", ", all.stream().map(name -> name + ":").toList())
                        + ". To search for the text, put it in quotes: \"" + written + ":" + value + "\".",
                        QueryException.Reason.UNKNOWN_KEY, key, start, end);
            }
            final String stripped = value.strip();
            if (stripped.isEmpty()) {
                throw new QueryException(key + ": needs a value, such as " + example(key) + ".", key, start, end);
            }
            if (stripped.length() > MAX_VALUE) {
                throw new QueryException("The value of " + key + ": is at most " + MAX_VALUE + " characters long.",
                        key, start, end);
            }
            this.count(start, end);
            switch (key) {
                case "sort" -> {
                    if (negated) {
                        throw new QueryException("A sort cannot be negated; write sort:" + stripped + ".", key, start,
                                end);
                    }
                    if (this.sort != null) {
                        throw new QueryException("A search has one sort; this one asks for two.", key, start, end);
                    }
                    this.sort = SortOrder.find(stripped).orElseThrow(() -> new QueryException("sort: takes recent, "
                            + "number or decided, not " + stripped + ".", key, start, end));
                }
                case "number" -> {
                    final Matcher range = RANGE.matcher(stripped);
                    final Matcher single = NUMBER.matcher(stripped);
                    if (range.matches() && (range.group(1) != null || range.group(2) != null)) {
                        this.ranges.add(range(range, negated, key, start, end));
                    } else if (single.matches()) {
                        final int number = Integer.parseInt(single.group(1));
                        this.ranges.add(new NumberRange(number, number, negated));
                    } else {
                        throw new QueryException("number: takes a number or a range such as 10..20, not " + stripped
                                + ".", key, start, end);
                    }
                }
                case "decided" -> {
                    final Matcher years = YEARS.matcher(stripped);
                    if (!years.matches()) {
                        throw new QueryException("decided: takes a year or a range of years such as 2025..2026, not "
                                + stripped + ".", key, start, end);
                    }
                    final int from = Integer.parseInt(years.group(1));
                    final int to = years.group(2) == null ? from : Integer.parseInt(years.group(2));
                    if (from < 1970 || to < from) {
                        throw new QueryException("decided: takes years from 1970 on, the earlier one first.", key,
                                start, end);
                    }
                    this.filters.add(new Filter(key, stripped, negated, start, end));
                }
                default -> this.filters.add(new Filter(key, stripped, negated, start, end));
            }
        }

        /**
         * Builds a range.
         *
         * @param range   the matched range
         * @param negated whether it has a minus sign
         * @param key     the key it was written with, or {@code null} if written alone
         * @param start   where it starts in the query
         * @param end     where it ends
         * @return the range
         * @throws QueryException if it runs backwards
         */
        @NotNull
        private static NumberRange range(@NotNull final Matcher range,
                                         final boolean negated,
                                         @Nullable final String key,
                                         final int start,
                                         final int end) {
            final int from = range.group(1) == null ? 1 : Math.max(1, Integer.parseInt(range.group(1)));
            final int to = range.group(2) == null ? Integer.MAX_VALUE : Integer.parseInt(range.group(2));
            if (to < from) {
                throw new QueryException("The range " + range.group() + " runs backwards; write the lower number "
                        + "first.", key, start, end);
            }
            return new NumberRange(from, to, negated);
        }

        /**
         * Counts a part and refuses one too many.
         *
         * @param start where the part starts
         * @param end   where it ends
         * @throws QueryException if the query has more than {@value #MAX_TERMS} parts
         */
        private void count(final int start, final int end) {
            this.parts++;
            if (this.parts > MAX_TERMS) {
                throw new QueryException("A search has at most " + MAX_TERMS + " words and filters.",
                        QueryException.Reason.TOO_MANY, null, start, end);
            }
        }

        /**
         * Returns an example value for a key.
         *
         * @param key the key
         * @return the key with a value
         */
        @NotNull
        private static String example(@NotNull final String key) {
            return switch (key) {
                case "is" -> "is:review";
                case "group" -> "group:core";
                case "by" -> "by:me";
                case "sort" -> "sort:recent";
                case "decided" -> "decided:2026";
                case "number" -> "number:10..20";
                default -> key + ":1.0";
            };
        }
    }
}
