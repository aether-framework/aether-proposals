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


package de.splatgames.aether.proposals.server.proposal.content;

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Checks a proposal text against its template: known parts only, bounded lengths, no NUL characters, and field
 * values that match their type. Whether a part is required is not checked here; that is a guard of the state change.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ContentRules {

    /**
     * The longest title, in characters.
     */
    public static final int TITLE_LENGTH = 200;

    /**
     * The longest section text, in characters (Unicode code points, so that a character outside the Basic
     * Multilingual Plane counts once).
     */
    public static final int SECTION_LENGTH = 200_000;

    /**
     * The longest field value, in characters.
     */
    public static final int FIELD_LENGTH = 2_000;

    /**
     * What a version value looks like.
     */
    @NotNull
    private static final Pattern VERSION = Pattern.compile("[0-9]+(\\.[0-9]+)*(-[A-Za-z0-9.]+)?");

    /**
     * What a proposal number looks like.
     */
    @NotNull
    private static final Pattern NUMBER = Pattern.compile("[1-9][0-9]{0,8}");

    /**
     * Not to be created: the class has only static methods.
     */
    private ContentRules() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the sections that are longer than {@value #SECTION_LENGTH} characters.
     *
     * @param content the text
     * @return the keys of the sections that are too long, in key order; empty if none is
     * @throws NullPointerException if {@code content} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<String> tooLong(@NotNull final ProposalContent content) {
        return Objects.requireNonNull(content, "content").sections().entrySet().stream()
                .filter(entry -> entry.getValue().length() > SECTION_LENGTH
                        && entry.getValue().codePointCount(0, entry.getValue().length()) > SECTION_LENGTH)
                .map(Map.Entry::getKey).sorted().toList();
    }

    /**
     * Checks the parts a person edits: title, group, fields and sections. Retired text is carried along and not
     * checked. The length of sections is checked apart, by {@link #tooLong(ProposalContent)}.
     *
     * @param template the template the text is written for
     * @param content  the text
     * @return every broken rule as a sentence; empty if the text is fine
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<String> check(@NotNull final TemplateDefinition template,
                                     @NotNull final ProposalContent content) {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(content, "content");
        final List<String> problems = new ArrayList<>();
        if (content.title().isBlank()) {
            problems.add("The title must not be empty");
        } else if (content.title().length() > TITLE_LENGTH || content.title().contains("\n")) {
            problems.add("The title must be one line of at most " + TITLE_LENGTH + " characters");
        }
        if (content.group() != null && !template.hasGroup(content.group())) {
            problems.add("The template has no group " + content.group());
        }
        content.sections().forEach((key, text) -> {
            if (template.findSection(key).isEmpty()) {
                problems.add("The template has no section " + key);
            }
        });
        content.fields().forEach((key, value) -> {
            final Optional<FieldDefinition> field = template.findField(key);
            if (field.isEmpty()) {
                problems.add("The template has no field " + key);
            } else if (value.length() > FIELD_LENGTH || value.contains("\n")) {
                problems.add("The field " + key + " must be one line of at most " + FIELD_LENGTH + " characters");
            } else if (!value.isBlank()) {
                fieldProblem(field.get(), value).ifPresent(problems::add);
            }
        });
        if (hasNul(content)) {
            problems.add("The text holds a NUL character (U+0000), which cannot be stored; remove it");
        }
        return List.copyOf(problems);
    }

    /**
     * Tells whether any editable part of a text holds a NUL character, which the database cannot store in JSON.
     *
     * @param content the text
     * @return {@code true} if one does
     */
    private static boolean hasNul(@NotNull final ProposalContent content) {
        if (content.title().indexOf('\0') >= 0
                || (content.group() != null && content.group().indexOf('\0') >= 0)) {
            return true;
        }
        return content.fields().entrySet().stream().anyMatch(entry -> entry.getKey().indexOf('\0') >= 0
                || entry.getValue().indexOf('\0') >= 0)
                || content.sections().entrySet().stream().anyMatch(entry -> entry.getKey().indexOf('\0') >= 0
                || entry.getValue().indexOf('\0') >= 0);
    }

    /**
     * Checks a non-blank field value against its type.
     *
     * @param field the field
     * @param value the value
     * @return the broken rule, empty if the value fits
     */
    @NotNull
    static Optional<String> fieldProblem(@NotNull final FieldDefinition field, @NotNull final String value) {
        return switch (field.type()) {
            case TEXT -> Optional.empty();
            case CHOICE -> field.choices().contains(value) ? Optional.empty()
                    : Optional.of("The field " + field.key() + " must be one of " + String.join(", ", field.choices()));
            case PERSON -> isUuid(value) ? Optional.empty()
                    : Optional.of("The field " + field.key() + " must name a person by identifier");
            case DATE -> isDate(value) ? Optional.empty()
                    : Optional.of("The field " + field.key() + " must be a date such as 2026-12-26");
            case VERSION -> VERSION.matcher(value).matches() ? Optional.empty()
                    : Optional.of("The field " + field.key() + " must be a version such as 0.2.0");
            case PROPOSAL_LINK -> NUMBER.matcher(value).matches() ? Optional.empty()
                    : Optional.of("The field " + field.key() + " must be a proposal number such as 7");
        };
    }

    /**
     * Tells whether a text is a UUID.
     *
     * @param value the text
     * @return {@code true} if it parses
     */
    private static boolean isUuid(@NotNull final String value) {
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (final IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Tells whether a text is an ISO date.
     *
     * @param value the text
     * @return {@code true} if it parses
     */
    private static boolean isDate(@NotNull final String value) {
        try {
            LocalDate.parse(value);
            return true;
        } catch (final DateTimeParseException exception) {
            return false;
        }
    }
}
