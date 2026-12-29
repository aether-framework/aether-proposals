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

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.GroupDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Checks that an {@link ExchangeFormat} fits a template, so that every proposal of the template can be written and
 * read back without losing anything.
 *
 * <p>The rules: the file name pattern ends in {@code .md}, holds {@code {number}} once and only {@code {prefix}},
 * {@code {number}} and {@code {slug}}; the title line holds {@code {title}} once, may hold {@code {prefix}} and
 * {@code {number}}, and no placeholder twice. The header has exactly one state row, at most one number and title row,
 * a group row exactly when the template has groups, and one row for every template field; labels are unique.
 * Labels, names and empty texts are one line without {@code |}, and labels and names are not blank and carry no space
 * at either end. The empty text of the group row is no group's name, and that of a choice field no choice. Every
 * state, group and section is written under a name of its own. The section prefix is one to six
 * {@code #} and a space. The index file and the companions are plain file names that do not look like proposal files.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExchangeFormatValidator {

    /**
     * The most companion files a format keeps.
     */
    public static final int COMPANIONS = 20;

    /**
     * The longest pattern, label, name or empty text.
     */
    public static final int TEXT_LENGTH = 200;

    /**
     * A plain file name: no folder, no hidden file.
     */
    @NotNull
    private static final Pattern PLAIN_FILE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,99}");

    /**
     * A section prefix.
     */
    @NotNull
    private static final Pattern SECTION_PREFIX = Pattern.compile("#{1,6} ");

    /**
     * Not to be created: the class has only static methods.
     */
    private ExchangeFormatValidator() {
        throw new AssertionError("No instances");
    }

    /**
     * Checks a format against a template.
     *
     * @param format   the format
     * @param template the template
     * @param prefix   the project's number prefix
     * @return the problems, each a sentence that says what to change; empty if the format fits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<String> validate(@NotNull final ExchangeFormat format,
                                        @NotNull final TemplateDefinition template,
                                        @NotNull final String prefix) {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(prefix, "prefix");
        final List<String> problems = new ArrayList<>();
        final NamePattern fileName = pattern(format.fileName(), "file name", problems);
        if (fileName != null) {
            final List<String> names = fileName.placeholders();
            if (Collections.frequency(names, NamePattern.NUMBER) != 1) {
                problems.add("The file name pattern must hold {number} exactly once");
            }
            if (names.contains(NamePattern.TITLE)) {
                problems.add("The file name pattern cannot hold {title}; use {slug}");
            }
            if (Collections.frequency(names, NamePattern.SLUG) > 1) {
                problems.add("The file name pattern holds {slug} more than once");
            }
            if (!format.fileName().endsWith(".md") || format.fileName().contains("/")
                    || format.fileName().contains("\\")) {
                problems.add("The file name pattern must end in .md and name no folder");
            }
        }
        final NamePattern titleLine = pattern(format.titleLine(), "title line", problems);
        if (titleLine != null) {
            final List<String> names = titleLine.placeholders();
            if (Collections.frequency(names, NamePattern.TITLE) != 1) {
                problems.add("The title line pattern must hold {title} exactly once");
            }
            if (names.contains(NamePattern.SLUG) || Collections.frequency(names, NamePattern.NUMBER) > 1) {
                problems.add("The title line pattern cannot hold {slug} or {number} twice");
            }
        }
        if (format.headerLabels().size() != 2) {
            problems.add("The header table needs exactly two header labels, such as Field and Value");
        } else {
            format.headerLabels().forEach(label -> label(label, "header label", problems));
        }
        header(format, template, problems);
        if (!SECTION_PREFIX.matcher(format.sectionPrefix()).matches()) {
            problems.add("The section prefix must be one to six # and a space, such as \"## \"");
        }
        names(format.stateNames(), template.states(), StateDefinition::key, format::writtenName, "state",
                problems);
        names(format.groupNames(), template.groups(), GroupDefinition::key, format::writtenName, "group",
                problems);
        names(format.sectionTitles(), template.sections(), SectionDefinition::key, format::writtenTitle, "section",
                problems);
        final String start = fileName == null ? "" : fileName.literalStart(prefix);
        if (format.index() != null) {
            index(format.index(), template, start, problems);
        }
        if (format.companions().size() > COMPANIONS) {
            problems.add("A format keeps at most " + COMPANIONS + " companion files");
        }
        final Set<String> files = new HashSet<>();
        if (format.index() != null) {
            files.add(format.index().file());
        }
        for (final String companion : format.companions()) {
            if (!PLAIN_FILE.matcher(companion).matches()) {
                problems.add("The companion " + companion + " must be a plain file name of letters, digits, dots, "
                        + "hyphens and underscores");
            } else if (!files.add(companion)) {
                problems.add("The file " + companion + " is named twice among the index and the companions");
            } else if (looksLikeProposal(companion, start)) {
                problems.add("The companion " + companion + " looks like a proposal file; choose another name");
            }
        }
        return List.copyOf(problems);
    }

    /**
     * Checks the header rows.
     *
     * @param format   the format
     * @param template the template
     * @param problems collects the problems
     */
    private static void header(@NotNull final ExchangeFormat format,
                               @NotNull final TemplateDefinition template,
                               @NotNull final List<String> problems) {
        final Set<String> labels = new HashSet<>();
        final Set<String> fields = new HashSet<>();
        int states = 0;
        int numbers = 0;
        int titles = 0;
        int groups = 0;
        for (final ValueMapping row : format.header()) {
            label(row.label(), "header label", problems);
            empty(row, problems);
            emptyClash(row, format, template, problems);
            if (!labels.add(row.label())) {
                problems.add("The header label " + row.label() + " is used twice");
            }
            switch (row.source()) {
                case STATE -> states++;
                case NUMBER -> numbers++;
                case TITLE -> titles++;
                case GROUP -> groups++;
                case FIELD -> field(row, template, fields, "header", problems);
                case LINK -> problems.add("The header row " + row.label() + " cannot be a link; links belong to the "
                        + "index");
            }
        }
        if (states != 1) {
            problems.add("The header needs exactly one row with the state");
        }
        if (numbers > 1 || titles > 1) {
            problems.add("The header holds the number and the title at most once each");
        }
        if (template.groups().isEmpty() ? groups > 0 : groups != 1) {
            problems.add(template.groups().isEmpty() ? "The template has no groups, so the header has no group row"
                    : "The header needs exactly one row with the group");
        }
        for (final FieldDefinition field : template.fields()) {
            if (!fields.contains(field.key())) {
                problems.add("The header needs a row for the field " + field.key() + ", or its values are lost on "
                        + "export");
            }
        }
    }

    /**
     * Checks the index.
     *
     * @param index    the index
     * @param template the template
     * @param start    the literal start of proposal file names
     * @param problems collects the problems
     */
    private static void index(@NotNull final IndexFormat index,
                              @NotNull final TemplateDefinition template,
                              @NotNull final String start,
                              @NotNull final List<String> problems) {
        if (!PLAIN_FILE.matcher(index.file()).matches() || !index.file().endsWith(".md")) {
            problems.add("The index file must be a plain file name ending in .md, such as README.md");
        } else if (looksLikeProposal(index.file(), start)) {
            problems.add("The index file " + index.file() + " looks like a proposal file; choose another name");
        }
        if (index.columns().isEmpty()) {
            problems.add("The index needs at least one column");
        }
        final Set<String> labels = new HashSet<>();
        for (final ValueMapping column : index.columns()) {
            label(column.label(), "index label", problems);
            empty(column, problems);
            if (!labels.add(column.label())) {
                problems.add("The index label " + column.label() + " is used twice");
            }
            if (column.source() == ValueSource.FIELD) {
                field(column, template, new HashSet<>(), "index", problems);
            } else if (column.source() == ValueSource.GROUP && template.groups().isEmpty()) {
                problems.add("The template has no groups, so the index has no group column");
            }
        }
        if (index.columns().stream().filter(column -> column.source() == ValueSource.LINK).count() > 1) {
            problems.add("The index holds at most one link column");
        }
        if (index.order() == IndexOrder.GROUP_THEN_NUMBER && template.groups().isEmpty()) {
            problems.add("The template has no groups, so the index cannot be ordered by group");
        }
    }

    /**
     * Checks a field mapping.
     *
     * @param mapping  the mapping
     * @param template the template
     * @param seen     the fields mapped so far
     * @param where    {@code header} or {@code index}
     * @param problems collects the problems
     */
    private static void field(@NotNull final ValueMapping mapping,
                              @NotNull final TemplateDefinition template,
                              @NotNull final Set<String> seen,
                              @NotNull final String where,
                              @NotNull final List<String> problems) {
        final String key = mapping.field();
        if (key == null || template.findField(key).isEmpty()) {
            problems.add("The " + where + " " + mapping.label() + " names the field " + key + ", which the template "
                    + "does not have");
        } else if (!seen.add(key)) {
            problems.add("The field " + key + " has two " + where + " rows");
        }
    }

    /**
     * Refuses an empty text that is also a value the row can hold: a group's written name or a choice of the field,
     * which a file could then not tell from no value.
     *
     * @param row      the header row
     * @param format   the format
     * @param template the template
     * @param problems collects the problems
     */
    private static void emptyClash(@NotNull final ValueMapping row,
                                   @NotNull final ExchangeFormat format,
                                   @NotNull final TemplateDefinition template,
                                   @NotNull final List<String> problems) {
        final String empty = row.empty();
        if (empty.isEmpty()) {
            return;
        }
        if (row.source() == ValueSource.GROUP && format.findGroup(template, empty).isPresent()) {
            problems.add("The empty text of " + row.label() + ", " + empty + ", is also the name of a group; choose "
                    + "an empty text no group has");
        }
        if (row.source() == ValueSource.FIELD && row.field() != null) {
            template.findField(row.field()).filter(field -> field.choices().contains(empty)).ifPresent(field ->
                    problems.add("The empty text of " + row.label() + ", " + empty + ", is also a choice of the "
                            + "field; choose an empty text that is no choice"));
        }
    }

    /**
     * Checks the empty text of a mapping: only fields and groups can be empty.
     *
     * @param mapping  the mapping
     * @param problems collects the problems
     */
    private static void empty(@NotNull final ValueMapping mapping, @NotNull final List<String> problems) {
        if (mapping.empty().isEmpty()) {
            return;
        }
        if (mapping.source() != ValueSource.FIELD && mapping.source() != ValueSource.GROUP) {
            problems.add("Only fields and the group have an empty text; " + mapping.label() + " always has a value");
        } else if (!oneLine(mapping.empty()) || !mapping.empty().strip().equals(mapping.empty())) {
            problems.add("The empty text of " + mapping.label() + " must be one line of at most " + TEXT_LENGTH
                    + " characters without | and without spaces at either end");
        }
    }

    /**
     * Checks the written names of states, groups or sections: the keys exist and every name is unique.
     *
     * @param <T>      the kind of definition
     * @param given    the names the format gives
     * @param all      the definitions of the template
     * @param key      the key of a definition
     * @param written  the name a definition is written under
     * @param what     {@code state}, {@code group} or {@code section}
     * @param problems collects the problems
     */
    private static <T> void names(@NotNull final Map<String, String> given,
                                  @NotNull final List<T> all,
                                  @NotNull final Function<T, String> key,
                                  @NotNull final Function<T, String> written,
                                  @NotNull final String what,
                                  @NotNull final List<String> problems) {
        final Set<String> keys = new HashSet<>();
        all.forEach(definition -> keys.add(key.apply(definition)));
        given.keySet().stream().filter(name -> !keys.contains(name)).forEach(name -> problems.add("The template "
                + "has no " + what + " " + name));
        final Set<String> names = new HashSet<>();
        for (final T definition : all) {
            final String name = written.apply(definition);
            label(name, what + " name", problems);
            if (!names.add(name)) {
                problems.add("Two of the template's " + what + "s are written as " + name + "; give one another "
                        + "name");
            }
        }
    }

    /**
     * Checks a label or name.
     *
     * @param label    the label
     * @param what     what it is, for the message
     * @param problems collects the problems
     */
    private static void label(@NotNull final String label,
                              @NotNull final String what,
                              @NotNull final List<String> problems) {
        if (label.isBlank() || !oneLine(label) || !label.strip().equals(label)) {
            problems.add("The " + what + " \"" + label + "\" must be one line of 1 to " + TEXT_LENGTH
                    + " characters without | and without spaces at either end");
        }
    }

    /**
     * Tells whether a text is one line without a table separator and not too long.
     *
     * @param text the text
     * @return whether it fits in a table cell
     */
    private static boolean oneLine(@NotNull final String text) {
        return text.length() <= TEXT_LENGTH && text.indexOf('|') < 0 && text.indexOf('\n') < 0
                && text.indexOf('\r') < 0 && text.indexOf('\0') < 0;
    }

    /**
     * Parses a pattern and checks its length.
     *
     * @param pattern  the pattern
     * @param what     what it is, for the message
     * @param problems collects the problems
     * @return the pattern, or {@code null} if it cannot be parsed
     */
    @Nullable
    private static NamePattern pattern(@NotNull final String pattern,
                                       @NotNull final String what,
                                       @NotNull final List<String> problems) {
        if (pattern.isEmpty() || pattern.length() > TEXT_LENGTH || pattern.indexOf('\n') >= 0
                || pattern.indexOf('\r') >= 0 || pattern.indexOf('\0') >= 0) {
            problems.add("The " + what + " pattern must be one line of 1 to " + TEXT_LENGTH + " characters");
            return null;
        }
        try {
            return NamePattern.parse(pattern);
        } catch (final IllegalArgumentException exception) {
            problems.add(exception.getMessage());
            return null;
        }
    }

    /**
     * Tells whether a file name could be taken for a proposal file.
     *
     * @param name  the file name
     * @param start the literal start of proposal file names, the prefix left empty
     * @return whether it starts like one
     */
    private static boolean looksLikeProposal(@NotNull final String name, @NotNull final String start) {
        return !start.isEmpty() && name.startsWith(start);
    }
}
