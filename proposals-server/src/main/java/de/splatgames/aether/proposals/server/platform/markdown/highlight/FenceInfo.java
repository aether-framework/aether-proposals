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

package de.splatgames.aether.proposals.server.platform.markdown.highlight;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The info string of a fenced code block, read as a language and its options.
 *
 * <p>The language is the info string up to the first blank or comma, in lower case; the options are the words after
 * it, separated by blanks or commas. Both spellings in use work: {@code ```xini no-check} and
 * {@code ```xini,fails=XINI1143}. The info string itself is never changed; it stays in the text exactly as written.
 *
 * <h2>Skipping the check</h2>
 * Some examples are wrong on purpose, to show an error. The options {@code invalid}, {@code no-check} and
 * {@code ignore}, and an option starting with {@code fails=}, mark such a block: it is still colored, but its
 * language check does not run, so it never carries a "does not parse" marker.
 *
 * @param info     the info string as written, trimmed
 * @param language the language in lower case, or {@code null} for a block without an info string
 * @param options  the options after the language, in order, as written
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeHighlighting
 */
public record FenceInfo(@NotNull String info, @Nullable String language, @NotNull @Unmodifiable List<String> options) {

    /**
     * What separates the language and the options.
     */
    @NotNull
    private static final Pattern SEPARATOR = Pattern.compile("[\\s,]+");

    /**
     * The options that mark a block as wrong on purpose.
     */
    @NotNull
    private static final List<String> NO_CHECK = List.of("invalid", "no-check", "ignore");

    /**
     * Copies the options.
     *
     * @param info     the info string as written, trimmed
     * @param language the language in lower case, or {@code null} for a block without an info string
     * @param options  the options after the language, in order, as written
     * @throws NullPointerException if {@code info}, {@code options} or an option is {@code null}
     */
    public FenceInfo {
        Objects.requireNonNull(info, "info");
        options = List.copyOf(Objects.requireNonNull(options, "options"));
    }

    /**
     * Reads an info string.
     *
     * @param info the info string after the opening fence, or {@code null} for none
     * @return the language and the options
     */
    @NotNull
    public static FenceInfo parse(@Nullable final String info) {
        final String trimmed = info == null ? "" : info.strip();
        if (trimmed.isEmpty()) {
            return new FenceInfo("", null, List.of());
        }
        final List<String> words = new ArrayList<>();
        for (final String word : SEPARATOR.splitAsStream(trimmed).toList()) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        if (words.isEmpty() || trimmed.charAt(0) == ',') {
            return new FenceInfo(trimmed, null, words);
        }
        return new FenceInfo(trimmed, words.getFirst().toLowerCase(Locale.ROOT), words.subList(1, words.size()));
    }

    /**
     * Tells whether the block asks not to be checked, because it is wrong on purpose.
     *
     * @return {@code true} if an option is {@code invalid}, {@code no-check}, {@code ignore} or starts with
     *         {@code fails=}
     */
    public boolean skipsCheck() {
        for (final String option : this.options) {
            final String lower = option.toLowerCase(Locale.ROOT);
            if (NO_CHECK.contains(lower) || lower.startsWith("fails=")) {
                return true;
            }
        }
        return false;
    }
}
