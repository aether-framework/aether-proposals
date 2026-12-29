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

package de.splatgames.aether.proposals.server.publicpage;

import java.text.MessageFormat;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.ResourceBundle;
import org.jetbrains.annotations.NotNull;

/**
 * The words of the public pages in one language, chosen from what the browser asks for.
 *
 * <p>The pages speak English and German; a browser that asks for neither reads English. Dates are written in the
 * language's own medium form, in UTC, since a page without scripts cannot know the reader's time zone.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PublicPageTexts {

    /**
     * The base name of the bundle.
     */
    @NotNull
    private static final String BUNDLE = "publicpage.texts";

    /**
     * The languages the pages speak, the first one the default.
     */
    @NotNull
    private static final List<String> LANGUAGES = List.of("en", "de");

    /**
     * The language.
     */
    @NotNull
    private final Locale locale;

    /**
     * The words.
     */
    @NotNull
    private final ResourceBundle texts;

    /**
     * The form of a date.
     */
    @NotNull
    private final DateTimeFormatter dates;

    /**
     * Loads the words of a language.
     *
     * @param language one of the languages the pages speak
     * @throws NullPointerException     if {@code language} is {@code null}
     * @throws IllegalArgumentException if the pages do not speak it
     */
    PublicPageTexts(@NotNull final String language) {
        if (!LANGUAGES.contains(Objects.requireNonNull(language, "language"))) {
            throw new IllegalArgumentException("The pages do not speak " + language);
        }
        this.locale = Locale.of(language);
        this.texts = ResourceBundle.getBundle(BUNDLE, this.locale, ResourceBundle.Control.getNoFallbackControl(
                ResourceBundle.Control.FORMAT_PROPERTIES));
        this.dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(this.locale)
                .withZone(ZoneOffset.UTC);
    }

    /**
     * Chooses the language a browser asks for.
     *
     * @param ranges the languages from the request's {@code Accept-Language}, in the order of preference
     * @return the words of the first language the pages speak, English if none
     * @throws NullPointerException if {@code ranges} is {@code null}
     */
    @NotNull
    static PublicPageTexts choose(@NotNull final List<Locale.LanguageRange> ranges) {
        final Locale found = Locale.lookup(ranges, LANGUAGES.stream().map(Locale::of).toList());
        return new PublicPageTexts(found == null ? LANGUAGES.getFirst() : found.getLanguage());
    }

    /**
     * Returns the language code.
     *
     * @return {@code en} or {@code de}
     */
    @NotNull
    String language() {
        return this.locale.getLanguage();
    }

    /**
     * Returns the language as a link preview names it.
     *
     * @return {@code en_US} or {@code de_DE}
     */
    @NotNull
    String previewLocale() {
        return "de".equals(this.language()) ? "de_DE" : "en_US";
    }

    /**
     * Returns a text with its values filled in.
     *
     * @param key    the key
     * @param values the values, in order
     * @return the text, not escaped
     * @throws NullPointerException             if {@code key} is {@code null}
     * @throws java.util.MissingResourceException if there is no such text
     */
    @NotNull
    String text(@NotNull final String key, @NotNull final Object... values) {
        final String pattern = this.texts.getString(Objects.requireNonNull(key, "key"));
        return values.length == 0 ? pattern : new MessageFormat(pattern, this.locale).format(values);
    }

    /**
     * Writes a date.
     *
     * @param at the moment
     * @return its day, in the language's medium form, in UTC
     * @throws NullPointerException if {@code at} is {@code null}
     */
    @NotNull
    String date(@NotNull final Instant at) {
        return this.dates.format(Objects.requireNonNull(at, "at"));
    }
}
