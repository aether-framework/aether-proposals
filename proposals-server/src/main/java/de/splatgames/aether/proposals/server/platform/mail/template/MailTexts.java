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

package de.splatgames.aether.proposals.server.platform.mail.template;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Writes mails from their templates, in plain text and in HTML, in the language of who gets them.
 *
 * <h2>Text files</h2>
 * Every file {@code mail/<language>.properties} on the class path holds texts of that language, in UTF-8. Several
 * files of one language (one per feature or jar) are merged; a key in two of them stops the start. English
 * ({@code en}) must exist, and every other language must have exactly the keys of English, with the same places in
 * each text; otherwise the server does not start, naming the keys.
 *
 * <p>A template {@code T} is every set of keys with {@code T.subject}:
 * <ul>
 *   <li>{@code T.subject}: the subject and the heading.</li>
 *   <li>{@code T.1}, {@code T.2} and so on: the paragraphs, at least one. A paragraph that names a value the mail does
 *       not have is left out, so optional lines need no code.</li>
 *   <li>A paragraph that is exactly <code>{link}</code> becomes the button, with the words of {@code T.button}; one
 *       exactly <code>{code}</code> shows that value large; one exactly <code>{items}</code> becomes a list of the
 *       lines of that value.</li>
 * </ul>
 * The common keys {@code footer} and {@code unsubscribe} write the foot. A mail with the value {@code unsubscribe}
 * gets a link with these words there.
 *
 * <h2>Escaping</h2>
 * Values are plain text. In HTML every value is escaped, the texts of the files too, and the template is filled in
 * one pass, so a value that looks like a place stays as it is. Links ({@code link}, {@code unsubscribe}) must be
 * absolute {@code http} or {@code https} addresses, and {@code unsubscribe} at most
 * {@value #LONGEST_UNSUBSCRIBE} characters, since it also stands in the {@code List-Unsubscribe} header, whose lines
 * mail servers limit. The subject is one line: control and line-separator characters in it become spaces, so no value
 * can add a header.
 *
 * <h2>Thread safety</h2>
 * Immutable after construction; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class MailTexts {

    /**
     * The language of everybody whose own has no texts.
     */
    @NotNull
    public static final String FALLBACK = "en";

    /**
     * A place for a value in a text.
     */
    @NotNull
    private static final Pattern PLACE = Pattern.compile("\\{([a-z][A-Za-z0-9]*)}");

    /**
     * The name of a text file: the language tag, then the ending.
     */
    @NotNull
    private static final Pattern FILE = Pattern.compile("([a-z]{2,3}(?:-[a-z0-9]{2,8})*)\\.properties");

    /**
     * What ends the key of a subject; it also marks a template.
     */
    @NotNull
    private static final String SUBJECT = ".subject";

    /**
     * The longest unsubscribe link; it stands in a header line too, and those have a limit of 998 characters.
     */
    public static final int LONGEST_UNSUBSCRIBE = 900;

    /**
     * The paragraph that becomes the button.
     */
    @NotNull
    private static final String LINK = "{link}";

    /**
     * The paragraph that shows a code large.
     */
    @NotNull
    private static final String CODE = "{code}";

    /**
     * The paragraph that becomes a list.
     */
    @NotNull
    private static final String ITEMS = "{items}";

    /**
     * Characters that may not stand in a subject: they would end the header line or hide text.
     */
    @NotNull
    private static final Pattern NOT_IN_SUBJECT = Pattern.compile("[\\p{Cntrl}\\u2028\\u2029\\u0085]+");

    /**
     * The texts by language, each with every key it has.
     */
    @NotNull
    private final SortedMap<String, Map<String, String>> languages;

    /**
     * The names of the templates.
     */
    @NotNull
    private final SortedSet<String> templates;

    /**
     * The address people type to reach the server, empty if unknown.
     */
    @NotNull
    private final String publicAddress;

    /**
     * Reads the text files of the class path; Spring instantiates the class while scanning components.
     *
     * @param publicAddress the address of the server for the foot of every mail, empty to leave the link out
     * @throws IOException           if a file cannot be read
     * @throws IllegalStateException if the files are incomplete or contradict each other
     */
    @Autowired
    public MailTexts(@Value("${proposals.public-address:}") @NotNull final String publicAddress) throws IOException {
        this(publicAddress, List.of(new PathMatchingResourcePatternResolver()
                .getResources("classpath*:/mail/*.properties")));
    }

    /**
     * Reads the given text files.
     *
     * @param publicAddress the address of the server for the foot of every mail, empty to leave the link out
     * @param files         the files, each named {@code <language>.properties}
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code publicAddress} is neither empty nor an http or https address
     * @throws IOException              if a file cannot be read
     * @throws IllegalStateException    if the files are incomplete or contradict each other
     */
    public MailTexts(@NotNull final String publicAddress, @NotNull final List<Resource> files) throws IOException {
        Objects.requireNonNull(publicAddress, "publicAddress");
        Objects.requireNonNull(files, "files");
        final String address = publicAddress.strip();
        if (!address.isEmpty() && !isWebAddress(address)) {
            throw new IllegalArgumentException("proposals.public-address must be an http or https address such as "
                    + "https://proposals.example.org");
        }
        this.publicAddress = address;
        final SortedMap<String, Map<String, String>> read = new TreeMap<>();
        for (final Resource file : files) {
            final String name = Objects.requireNonNullElse(file.getFilename(), "");
            final Matcher matcher = FILE.matcher(name.toLowerCase(Locale.ROOT));
            if (!matcher.matches()) {
                throw new IllegalStateException("mail/" + name + " is not named after a language, such as "
                        + "mail/de.properties");
            }
            final Properties texts = new Properties();
            try (Reader reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8)) {
                texts.load(reader);
            }
            final Map<String, String> merged = read.computeIfAbsent(matcher.group(1), language -> new TreeMap<>());
            for (final String key : new TreeSet<>(texts.stringPropertyNames())) {
                if (merged.putIfAbsent(key, texts.getProperty(key)) != null) {
                    throw new IllegalStateException("the mail text " + key + " stands in two files of language "
                            + matcher.group(1) + "; one of them must use another key");
                }
            }
        }
        this.languages = Collections.unmodifiableSortedMap(read);
        this.templates = Collections.unmodifiableSortedSet(check(read));
    }

    /**
     * Returns the languages there are texts for.
     *
     * @return their tags in lower case, sorted
     */
    @NotNull
    public @Unmodifiable Set<String> languages() {
        return this.languages.keySet();
    }

    /**
     * Returns the names of the templates.
     *
     * @return the names, sorted
     */
    @NotNull
    public @Unmodifiable SortedSet<String> templates() {
        return this.templates;
    }

    /**
     * Chooses the language of a mail.
     *
     * @param asked the tag somebody wants, such as {@code de-AT}, or {@code null} if nobody knows
     * @return the tag of a language that has texts: the tag itself, else its language, else {@link #FALLBACK}
     */
    @NotNull
    public String language(@Nullable final String asked) {
        if (asked == null || asked.isBlank()) {
            return FALLBACK;
        }
        final Locale locale = Locale.forLanguageTag(asked.strip());
        for (final String tag : List.of(locale.toLanguageTag().toLowerCase(Locale.ROOT), locale.getLanguage())) {
            if (this.languages.containsKey(tag)) {
                return tag;
            }
        }
        return FALLBACK;
    }

    /**
     * Writes a mail.
     *
     * @param template the name of the template
     * @param language the language somebody wants, {@code null} for English
     * @param values   what stands in the places, plain text
     * @return the mail in plain text and HTML
     * @throws NullPointerException     if {@code template} or {@code values} is {@code null}, or a value is
     * @throws IllegalArgumentException if there is no such template, the subject names a value that is missing, or
     *                                  a link value is no absolute http or https address, or the unsubscribe link is
     *                                  longer than {@value #LONGEST_UNSUBSCRIBE} characters
     */
    @NotNull
    public RenderedMail render(@NotNull final String template, @Nullable final String language,
                               @NotNull final Map<String, String> values) {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(values, "values");
        if (!this.templates.contains(template)) {
            throw new IllegalArgumentException("there is no mail template '" + template + "'; add " + template
                    + ".subject and " + template + ".1 to mail/en.properties and every other language");
        }
        for (final String link : List.of("link", "unsubscribe")) {
            final String value = values.get(link);
            if (value != null && !isWebAddress(value)) {
                throw new IllegalArgumentException("the value '" + link + "' must be an absolute http or https "
                        + "address");
            }
        }
        final String unsubscribe = values.get("unsubscribe");
        if (unsubscribe != null && unsubscribe.length() > LONGEST_UNSUBSCRIBE) {
            throw new IllegalArgumentException("the value 'unsubscribe' must be at most " + LONGEST_UNSUBSCRIBE
                    + " characters long");
        }
        final String chosen = this.language(language);
        final Map<String, String> texts = this.languages.get(chosen);
        final String subjectText = texts.get(template + SUBJECT);
        final Set<String> missing = new TreeSet<>(places(subjectText));
        missing.removeAll(values.keySet());
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("mail template '" + template + "' needs the values " + missing
                    + " for its subject");
        }
        final String subject = NOT_IN_SUBJECT.matcher(filled(subjectText, values, false)).replaceAll(" ").strip();
        final StringBuilder plain = new StringBuilder();
        final StringBuilder html = new StringBuilder();
        for (final String paragraph : paragraphs(template, texts)) {
            if (!values.keySet().containsAll(places(paragraph))) {
                continue;
            }
            switch (paragraph) {
                case LINK -> {
                    final String words = texts.get(template + ".button");
                    plain.append(words).append(":\n").append(values.get("link")).append("\n\n");
                    html.append(MailFrame.button(values.get("link"), words));
                }
                case CODE -> {
                    plain.append(values.get("code")).append("\n\n");
                    html.append(MailFrame.code(values.get("code")));
                }
                case ITEMS -> {
                    final List<String> items = lines(values.get("items"));
                    for (final String item : items) {
                        plain.append("- ").append(item).append('\n');
                    }
                    plain.append('\n');
                    html.append(MailFrame.list(items));
                }
                default -> {
                    plain.append(filled(paragraph, values, false)).append("\n\n");
                    html.append(MailFrame.paragraph(filled(paragraph, values, true)));
                }
            }
        }
        final String footer = texts.get("footer");
        plain.append("-- \n").append(footer).append('\n');
        final StringBuilder foot = new StringBuilder(MailFrame.escape(footer));
        if (!this.publicAddress.isEmpty()) {
            plain.append(this.publicAddress).append('\n');
            foot.append("<br>\n").append(MailFrame.footLink(this.publicAddress,
                    this.publicAddress.replaceFirst("^https?://", "")));
        }
        if (unsubscribe != null) {
            plain.append(texts.get("unsubscribe")).append(": ").append(unsubscribe).append('\n');
            foot.append("<br>\n").append(MailFrame.footLink(unsubscribe, texts.get("unsubscribe")));
        }
        return new RenderedMail(chosen, subject, plain.toString(),
                MailFrame.document(chosen, subject, html.toString(), foot.toString()));
    }

    /**
     * Checks the texts of every language against English and finds the templates.
     *
     * @param languages the texts by language
     * @return the names of the templates
     * @throws IllegalStateException if something is missing or contradicts English
     */
    @NotNull
    private static SortedSet<String> check(@NotNull final SortedMap<String, Map<String, String>> languages) {
        final Map<String, String> english = languages.get(FALLBACK);
        if (english == null) {
            throw new IllegalStateException("mail/en.properties is missing from the class path");
        }
        final SortedSet<String> templates = new TreeSet<>();
        for (final String key : english.keySet()) {
            if (key.endsWith(SUBJECT)) {
                templates.add(key.substring(0, key.length() - SUBJECT.length()));
            }
        }
        final SortedSet<String> wrong = new TreeSet<>();
        for (final String common : List.of("footer", "unsubscribe")) {
            if (!english.containsKey(common)) {
                wrong.add(common);
            }
        }
        for (final String template : templates) {
            final List<String> paragraphs = paragraphs(template, english);
            if (paragraphs.isEmpty()) {
                wrong.add(template + ".1");
            }
            if (paragraphs.contains(LINK) && !english.containsKey(template + ".button")) {
                wrong.add(template + ".button");
            }
        }
        if (!wrong.isEmpty()) {
            throw new IllegalStateException("mail/en.properties lacks " + wrong);
        }
        languages.forEach((language, texts) -> {
            final SortedSet<String> differences = new TreeSet<>();
            final Set<String> keys = new TreeSet<>(english.keySet());
            keys.addAll(texts.keySet());
            for (final String key : keys) {
                final String expected = english.get(key);
                final String actual = texts.get(key);
                if (expected == null || actual == null || actual.isBlank()
                        || !places(expected).equals(places(actual))) {
                    differences.add(key);
                }
            }
            if (!differences.isEmpty()) {
                throw new IllegalStateException("mail/" + language + ".properties must have the same texts with the "
                        + "same values as mail/en.properties; look at " + differences);
            }
        });
        return templates;
    }

    /**
     * Collects the paragraphs of a template.
     *
     * @param template the name of the template
     * @param texts    the texts of a language
     * @return the paragraphs in order
     */
    @NotNull
    private static List<String> paragraphs(@NotNull final String template, @NotNull final Map<String, String> texts) {
        final List<String> paragraphs = new ArrayList<>();
        for (int number = 1; texts.containsKey(template + "." + number); number++) {
            paragraphs.add(texts.get(template + "." + number));
        }
        return paragraphs;
    }

    /**
     * Finds the values a text names.
     *
     * @param text the text
     * @return their names
     */
    @NotNull
    private static Set<String> places(@NotNull final String text) {
        final Set<String> places = new TreeSet<>();
        final Matcher matcher = PLACE.matcher(text);
        while (matcher.find()) {
            places.add(matcher.group(1));
        }
        return places;
    }

    /**
     * Puts values into a text in one pass, so nothing in a value is taken for a place.
     *
     * @param text   the text, plain
     * @param values the values, plain
     * @param html   whether text and values are to be escaped for HTML
     * @return the filled text
     */
    @NotNull
    private static String filled(@NotNull final String text, @NotNull final Map<String, String> values,
                                 final boolean html) {
        final Matcher matcher = PLACE.matcher(text);
        final StringBuilder result = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            final String before = text.substring(last, matcher.start());
            final String value = Objects.requireNonNull(values.get(matcher.group(1)), matcher.group(1));
            result.append(html ? MailFrame.escape(before) : before).append(html ? MailFrame.escape(value) : value);
            last = matcher.end();
        }
        final String rest = text.substring(last);
        return result.append(html ? MailFrame.escape(rest) : rest).toString();
    }

    /**
     * Splits a value into its non-blank lines, on LF, CRLF and CR.
     *
     * @param value the value
     * @return the stripped lines that are not blank
     */
    @NotNull
    private static List<String> lines(@NotNull final String value) {
        final List<String> lines = new ArrayList<>();
        for (final String line : value.split("\r\n|\r|\n", -1)) {
            if (!line.isBlank()) {
                lines.add(line.strip());
            }
        }
        return lines;
    }

    /**
     * Tells whether a text is an absolute http or https address with a host.
     *
     * @param text the text
     * @return {@code true} if a mail may link it
     */
    private static boolean isWebAddress(@NotNull final String text) {
        if (text.length() > 2_000 || text.chars().anyMatch(c -> c <= ' ' || c == 0x7f)) {
            return false;
        }
        try {
            final URI uri = new URI(text);
            final String scheme = uri.getScheme();
            return uri.isAbsolute() && uri.getHost() != null
                    && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme));
        } catch (final URISyntaxException exception) {
            return false;
        }
    }
}
