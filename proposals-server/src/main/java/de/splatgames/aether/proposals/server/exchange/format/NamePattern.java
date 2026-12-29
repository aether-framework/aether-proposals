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


package de.splatgames.aether.proposals.server.exchange.format;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A file name or title line pattern of an {@link ExchangeFormat}: literal text and placeholders in braces, such as
 * {@code {prefix}-{number}-{slug}.md}.
 *
 * <p>The known placeholders are {@code {prefix}}, {@code {number}}, {@code {slug}} and {@code {title}}. A brace that
 * opens no known placeholder is an error; literal braces cannot be written.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NamePattern {

    /**
     * The placeholder of the project's number prefix.
     */
    public static final String PREFIX = "prefix";

    /**
     * The placeholder of the number.
     */
    public static final String NUMBER = "number";

    /**
     * The placeholder of the title in file-name form.
     */
    public static final String SLUG = "slug";

    /**
     * The placeholder of the title.
     */
    public static final String TITLE = "title";

    /**
     * The slug of a title that has no letter or digit of {@code a-z} and {@code 0-9}.
     */
    public static final String EMPTY_SLUG = "proposal";

    /**
     * The known placeholders.
     */
    @NotNull
    private static final List<String> KNOWN = List.of(PREFIX, NUMBER, SLUG, TITLE);

    /**
     * Parenthesized parts of a title, which the slug leaves out.
     */
    @NotNull
    private static final Pattern PARENTHESIZED = Pattern.compile("\\([^)]*\\)");

    /**
     * Runs of characters a slug does not keep.
     */
    @NotNull
    private static final Pattern NOT_SLUG = Pattern.compile("[^a-z0-9]+");

    /**
     * The parts in order: literal text, or a placeholder name wrapped as {@code {name}}.
     */
    @NotNull
    private final List<String> parts;

    /**
     * Creates a pattern from its parts.
     *
     * @param parts the parts
     */
    private NamePattern(@NotNull final List<String> parts) {
        this.parts = List.copyOf(parts);
    }

    /**
     * Parses a pattern.
     *
     * @param pattern the pattern
     * @return the pattern
     * @throws NullPointerException     if {@code pattern} is {@code null}
     * @throws IllegalArgumentException if a brace opens no known placeholder or is not closed
     */
    @NotNull
    public static NamePattern parse(@NotNull final String pattern) {
        Objects.requireNonNull(pattern, "pattern");
        final List<String> parts = new ArrayList<>();
        final StringBuilder literal = new StringBuilder();
        int index = 0;
        while (index < pattern.length()) {
            final char c = pattern.charAt(index);
            if (c == '}') {
                throw new IllegalArgumentException("The pattern " + pattern + " has a closing brace without an "
                        + "opening one");
            }
            if (c != '{') {
                literal.append(c);
                index++;
                continue;
            }
            final int end = pattern.indexOf('}', index);
            if (end < 0) {
                throw new IllegalArgumentException("The pattern " + pattern + " has a brace that is not closed");
            }
            final String name = pattern.substring(index + 1, end);
            if (!KNOWN.contains(name)) {
                throw new IllegalArgumentException("The pattern " + pattern + " names {" + name + "}; known are "
                        + "{prefix}, {number}, {slug} and {title}");
            }
            if (!literal.isEmpty()) {
                parts.add(literal.toString());
                literal.setLength(0);
            }
            parts.add("{" + name + "}");
            index = end + 1;
        }
        if (!literal.isEmpty()) {
            parts.add(literal.toString());
        }
        return new NamePattern(parts);
    }

    /**
     * Returns the placeholders in the order they appear, repeats included.
     *
     * @return the names, without braces
     */
    @NotNull
    @Unmodifiable
    public List<String> placeholders() {
        return this.parts.stream().filter(NamePattern::isPlaceholder).map(part -> part.substring(1,
                part.length() - 1)).toList();
    }

    /**
     * Writes the pattern with values.
     *
     * @param values the value of every placeholder the pattern names
     * @return the text
     * @throws NullPointerException     if {@code values} is {@code null}
     * @throws IllegalArgumentException if a placeholder has no value
     */
    @NotNull
    public String render(@NotNull final Map<String, String> values) {
        Objects.requireNonNull(values, "values");
        final StringBuilder text = new StringBuilder();
        for (final String part : this.parts) {
            if (isPlaceholder(part)) {
                final String name = part.substring(1, part.length() - 1);
                final String value = values.get(name);
                if (value == null) {
                    throw new IllegalArgumentException("No value for {" + name + "}");
                }
                text.append(value);
            } else {
                text.append(part);
            }
        }
        return text.toString();
    }

    /**
     * Returns a regular expression that matches what {@link #render(Map)} writes, with a named group per placeholder
     * other than the prefix: {@code number} (at least {@code width} digits), {@code slug} and {@code title}.
     *
     * @param prefix the project's number prefix, matched literally
     * @param width  the project's number width
     * @return the expression, to be matched against a whole text
     * @throws NullPointerException     if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if a placeholder other than the prefix appears twice
     */
    @NotNull
    public Pattern regex(@NotNull final String prefix, final int width) {
        Objects.requireNonNull(prefix, "prefix");
        final StringBuilder regex = new StringBuilder();
        for (final String part : this.parts) {
            if (!isPlaceholder(part)) {
                regex.append(Pattern.quote(part));
                continue;
            }
            switch (part) {
                case "{prefix}" -> regex.append(Pattern.quote(prefix));
                case "{number}" -> regex.append("(?<number>[0-9]{").append(width).append(",})");
                case "{slug}" -> regex.append("(?<slug>[a-z0-9]+(?:-[a-z0-9]+)*)");
                default -> regex.append("(?<title>[^\\n]+)");
            }
        }
        return Pattern.compile(regex.toString());
    }

    /**
     * Returns the literal text every rendered name starts with: the parts before the first placeholder other than the
     * prefix, with the prefix filled in.
     *
     * @param prefix the project's number prefix
     * @return the start, possibly empty
     * @throws NullPointerException if {@code prefix} is {@code null}
     */
    @NotNull
    public String literalStart(@NotNull final String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        final StringBuilder start = new StringBuilder();
        for (final String part : this.parts) {
            if (part.equals("{prefix}")) {
                start.append(prefix);
            } else if (isPlaceholder(part)) {
                break;
            } else {
                start.append(part);
            }
        }
        return start.toString();
    }

    /**
     * Returns the file-name form of a title: lower case, parenthesized parts left out, every run of characters other
     * than {@code a-z} and {@code 0-9} turned into one hyphen, hyphens at both ends removed; {@value #EMPTY_SLUG} if
     * nothing is left.
     *
     * @param title the title
     * @return the slug, for example {@code value-objects-on-the-data-level}
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    public static String slug(@NotNull final String title) {
        final String lower = PARENTHESIZED.matcher(Objects.requireNonNull(title, "title")).replaceAll("")
                .toLowerCase(Locale.ROOT);
        final String joined = NOT_SLUG.matcher(lower).replaceAll("-");
        int start = 0;
        int end = joined.length();
        while (start < end && joined.charAt(start) == '-') {
            start++;
        }
        while (end > start && joined.charAt(end - 1) == '-') {
            end--;
        }
        return start == end ? EMPTY_SLUG : joined.substring(start, end);
    }

    /**
     * Tells whether a part is a placeholder.
     *
     * @param part the part
     * @return whether it is wrapped in braces
     */
    private static boolean isPlaceholder(@NotNull final String part) {
        return part.length() > 2 && part.charAt(0) == '{' && part.charAt(part.length() - 1) == '}';
    }

    /**
     * Returns the pattern as it was written.
     *
     * @return the pattern
     */
    @NotNull
    @Override
    public String toString() {
        return String.join("", this.parts);
    }
}
