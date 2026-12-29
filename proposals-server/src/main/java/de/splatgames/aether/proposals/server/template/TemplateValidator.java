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


package de.splatgames.aether.proposals.server.template;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import de.splatgames.aether.proposals.server.platform.web.RuleBreach;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Tells whether a template definition is usable, and if not, every reason why, in words a project owner can act on.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The name is not blank and at most {@value #NAME_LENGTH} characters long; so is every state name, field label,
 *       section title and group name.</li>
 *   <li>Every key matches {@code [a-z][a-z0-9-]{0,39}} and is unique among its kind; a field is never called
 *       {@code title} or {@code group}, which every proposal has anyway.</li>
 *   <li>There are 1 to {@value #STATES} states, the first of them not {@link StateKind#CLOSED}; at most
 *       {@value #TRANSITIONS} transitions, {@value #FIELDS} fields, {@value #SECTIONS} sections and {@value #GROUPS}
 *       groups.</li>
 *   <li>A transition leads between two different known states, names at least one role, appears once per pair of
 *       states, and asks for a minimum review period between 0 and {@value Guards#MAXIMUM_REVIEW_DAYS} days.</li>
 *   <li>Every {@code requiredFrom} names a known state.</li>
 *   <li>A choice field has 1 to {@value #CHOICES} distinct, non-blank choices; other fields have none.</li>
 * </ul>
 *
 * <p>Invalid data is a result, not an exception: {@link #check(TemplateDefinition)} returns the broken rules, each
 * with a stable code, the values its sentence names and the English sentence, and {@link #validate(TemplateDefinition)}
 * only the sentences; both are empty for a valid template. A value {@code part} names the kind of part a problem is
 * about ({@code template}, {@code state}, {@code transition}, {@code header-field}, {@code section} or
 * {@code group}), so a client says the problem in its own words. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TemplateValidator {

    /**
     * The longest name, label or title, in characters.
     */
    public static final int NAME_LENGTH = 120;

    /**
     * The longest description or help text, in characters.
     */
    public static final int HELP_LENGTH = 2000;

    /**
     * The most states a template may have.
     */
    public static final int STATES = 30;

    /**
     * The most transitions a template may have.
     */
    public static final int TRANSITIONS = 200;

    /**
     * The most header fields a template may have.
     */
    public static final int FIELDS = 40;

    /**
     * The most sections a template may have.
     */
    public static final int SECTIONS = 40;

    /**
     * The most groups a template may have.
     */
    public static final int GROUPS = 60;

    /**
     * The most choices a choice field may have.
     */
    public static final int CHOICES = 60;

    /**
     * What every key looks like.
     */
    @NotNull
    public static final Pattern KEY = Pattern.compile("[a-z][a-z0-9-]{0,39}");

    /**
     * The keys no field may take, because every proposal has these values outside its header fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> RESERVED_FIELDS = Set.of("title", "group");

    /**
     * Not to be created: the class has only static methods.
     */
    private TemplateValidator() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns every reason a template is not usable, as English sentences.
     *
     * @param template the template
     * @return the problems in the order the template's parts are listed; empty if the template is valid
     * @throws NullPointerException if {@code template} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<String> validate(@NotNull final TemplateDefinition template) {
        return RuleBreach.texts(check(template));
    }

    /**
     * Returns every rule a template breaks, each with its code, the values its sentence names and the sentence.
     *
     * @param template the template
     * @return the broken rules in the order the template's parts are listed; empty if the template is valid
     * @throws NullPointerException if {@code template} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<RuleBreach> check(@NotNull final TemplateDefinition template) {
        Objects.requireNonNull(template, "template");
        final List<RuleBreach> problems = new ArrayList<>();
        if (template.name().isBlank() || template.name().length() > NAME_LENGTH) {
            problems.add(RuleBreach.of("template-name-length", "The template needs a name of 1 to " + NAME_LENGTH
                    + " characters", "max", NAME_LENGTH));
        }
        count(problems, "states", template.states().size(), 1, STATES);
        count(problems, "transitions", template.transitions().size(), 0, TRANSITIONS);
        count(problems, "header fields", template.fields().size(), 0, FIELDS);
        count(problems, "sections", template.sections().size(), 0, SECTIONS);
        count(problems, "groups", template.groups().size(), 0, GROUPS);
        final Set<String> states = new HashSet<>();
        for (final StateDefinition state : template.states()) {
            key(problems, "state", state.key(), states);
            name(problems, "state", state.key(), state.name());
            help(problems, "state", "The description of the state ", state.key(), state.description());
        }
        if (!template.states().isEmpty() && template.states().getFirst().kind() == StateKind.CLOSED) {
            final String first = template.states().getFirst().key();
            problems.add(RuleBreach.of("first-state-closed", "The first state " + first + " is where every proposal "
                    + "starts, so it cannot be of kind closed", "key", shortened(first)));
        }
        final Set<String> pairs = new HashSet<>();
        for (final TransitionDefinition transition : template.transitions()) {
            transition(problems, transition, states, pairs);
        }
        final Set<String> fields = new HashSet<>();
        for (final FieldDefinition field : template.fields()) {
            field(problems, field, states, fields);
        }
        final Set<String> sections = new HashSet<>();
        for (final SectionDefinition section : template.sections()) {
            key(problems, "section", section.key(), sections);
            name(problems, "section", section.key(), section.title());
            help(problems, "section", "The help of the section ", section.key(), section.help());
            requiredFrom(problems, "section", section.key(), section.requiredFrom(), states);
        }
        final Set<String> groups = new HashSet<>();
        for (final GroupDefinition group : template.groups()) {
            key(problems, "group", group.key(), groups);
            name(problems, "group", group.key(), group.name());
            help(problems, "group", "The description of the group ", group.key(), group.description());
        }
        if (TemplateCodec.write(template).contains("\\u0000")) {
            problems.add(RuleBreach.of("template-nul", "The template holds a NUL character (U+0000), which cannot "
                    + "be stored; remove it"));
        }
        return List.copyOf(problems);
    }

    /**
     * Checks one transition.
     *
     * @param problems where the broken rules go
     * @param transition the transition
     * @param states   the keys of the known states
     * @param pairs    the pairs of states seen so far, written as {@code from>to}; the transition's pair is added
     */
    private static void transition(@NotNull final List<RuleBreach> problems,
                                   @NotNull final TransitionDefinition transition,
                                   @NotNull final Set<String> states,
                                   @NotNull final Set<String> pairs) {
        final String label = "The transition from " + transition.from() + " to " + transition.to();
        final String from = shortened(transition.from());
        final String to = shortened(transition.to());
        if (!states.contains(transition.from())) {
            problems.add(RuleBreach.of("transition-from-unknown", label + " starts at a state the template does not "
                    + "have", "from", from, "to", to));
        }
        if (!states.contains(transition.to())) {
            problems.add(RuleBreach.of("transition-to-unknown", label + " leads to a state the template does not "
                    + "have", "from", from, "to", to));
        }
        if (transition.from().equals(transition.to())) {
            problems.add(RuleBreach.of("transition-unchanged", label + " does not change the state; remove it",
                    "from", from, "to", to));
        }
        if (!pairs.add(transition.from() + ">" + transition.to())) {
            problems.add(RuleBreach.of("transition-duplicate", label + " is listed more than once; keep one",
                    "from", from, "to", to));
        }
        if (transition.who().isEmpty()) {
            problems.add(RuleBreach.of("transition-nobody", label + " names nobody who may make it; add at least "
                    + "one role", "from", from, "to", to));
        }
        final int days = transition.guards().minimumReviewDays();
        if (days < 0 || days > Guards.MAXIMUM_REVIEW_DAYS) {
            problems.add(RuleBreach.of("transition-review-days", label + " asks for a review period of " + days
                    + " days; allowed are 0 to " + Guards.MAXIMUM_REVIEW_DAYS, "from", from, "to", to, "days", days,
                    "max", Guards.MAXIMUM_REVIEW_DAYS));
        }
    }

    /**
     * Checks one header field.
     *
     * @param problems where the broken rules go
     * @param field    the field
     * @param states   the keys of the known states
     * @param seen     the field keys seen so far; the field's key is added
     */
    private static void field(@NotNull final List<RuleBreach> problems,
                              @NotNull final FieldDefinition field,
                              @NotNull final Set<String> states,
                              @NotNull final Set<String> seen) {
        final String key = shortened(field.key());
        key(problems, "header field", field.key(), seen);
        if (RESERVED_FIELDS.contains(field.key())) {
            problems.add(RuleBreach.of("field-reserved", "A header field cannot be called " + field.key()
                    + ": every proposal has a " + field.key() + " anyway", "key", key));
        }
        name(problems, "header field", field.key(), field.name());
        help(problems, "header field", "The help of the header field ", field.key(), field.help());
        requiredFrom(problems, "header field", field.key(), field.requiredFrom(), states);
        if (field.type() == FieldType.CHOICE) {
            final Set<String> distinct = new HashSet<>(field.choices());
            if (field.choices().isEmpty() || field.choices().size() > CHOICES) {
                problems.add(RuleBreach.of("choices-count", "The choice field " + field.key() + " needs 1 to "
                        + CHOICES + " choices", "key", key, "max", CHOICES));
            }
            if (distinct.size() != field.choices().size()
                    || field.choices().stream().anyMatch(choice -> choice.isBlank()
                    || choice.length() > NAME_LENGTH)) {
                problems.add(RuleBreach.of("choices-invalid", "The choices of the field " + field.key()
                        + " must be distinct, not blank and at most " + NAME_LENGTH + " characters long",
                        "key", key, "max", NAME_LENGTH));
            }
        } else if (!field.choices().isEmpty()) {
            problems.add(RuleBreach.of("choices-unexpected", "The header field " + field.key()
                    + " is not a choice field, so it takes no choices", "key", key));
        }
    }

    /**
     * Checks a key and records it.
     *
     * @param problems where the broken rules go
     * @param kind     what the key names, for example {@code section}
     * @param key      the key
     * @param seen     the keys of this kind seen so far; the key is added
     */
    private static void key(@NotNull final List<RuleBreach> problems,
                            @NotNull final String kind,
                            @NotNull final String key,
                            @NotNull final Set<String> seen) {
        if (!KEY.matcher(key).matches()) {
            problems.add(RuleBreach.of("key-invalid", "The " + kind + " key \"" + shortened(key) + "\" must start "
                    + "with a lower-case letter and consist of up to 40 lower-case letters, digits and hyphens",
                    "part", part(kind), "key", shortened(key)));
        }
        if (!seen.add(key)) {
            problems.add(RuleBreach.of("key-duplicate", "The " + kind + " key " + shortened(key) + " is used twice; "
                    + "keys must be unique", "part", part(kind), "key", shortened(key)));
        }
    }

    /**
     * Checks a name, label or title.
     *
     * @param problems where the broken rules go
     * @param kind     the kind of part the name belongs to, for example {@code header field}
     * @param key      the part's key
     * @param name     the name
     */
    private static void name(@NotNull final List<RuleBreach> problems,
                             @NotNull final String kind,
                             @NotNull final String key,
                             @NotNull final String name) {
        if (name.isBlank() || name.length() > NAME_LENGTH) {
            problems.add(RuleBreach.of("name-length", "The " + kind + " " + key + " needs a name of 1 to "
                    + NAME_LENGTH + " characters", "part", part(kind), "key", shortened(key), "max", NAME_LENGTH));
        }
    }

    /**
     * Checks a description or help text.
     *
     * @param problems where the broken rules go
     * @param kind     the kind of part the text belongs to, for example {@code section}
     * @param owner    what the text belongs to, as the start of a sentence that the key completes, for example
     *                 {@code "The help of the section "}
     * @param key      the part's key
     * @param help     the text
     */
    private static void help(@NotNull final List<RuleBreach> problems,
                             @NotNull final String kind,
                             @NotNull final String owner,
                             @NotNull final String key,
                             @NotNull final String help) {
        if (help.length() > HELP_LENGTH) {
            problems.add(RuleBreach.of("help-too-long", owner + key + " is longer than " + HELP_LENGTH
                    + " characters", "part", part(kind), "key", shortened(key), "max", HELP_LENGTH));
        }
    }

    /**
     * Checks a "required from" state.
     *
     * @param problems     where the broken rules go
     * @param kind         the kind of part the requirement belongs to, for example {@code section}
     * @param key          the part's key
     * @param requiredFrom the state key, or {@code null}
     * @param states       the keys of the known states
     */
    private static void requiredFrom(@NotNull final List<RuleBreach> problems,
                                     @NotNull final String kind,
                                     @NotNull final String key,
                                     @Nullable final String requiredFrom,
                                     @NotNull final Set<String> states) {
        if (requiredFrom != null && !states.contains(requiredFrom)) {
            problems.add(RuleBreach.of("required-from-unknown", "The " + kind + " " + key
                    + " is required from the state " + shortened(requiredFrom) + ", which the template does not have",
                    "part", part(kind), "key", shortened(key), "state", shortened(requiredFrom)));
        }
    }

    /**
     * Checks how many parts of a kind there are.
     *
     * @param problems where the broken rules go
     * @param what     the parts, for example {@code states}
     * @param count    how many there are
     * @param minimum  the fewest allowed
     * @param maximum  the most allowed
     */
    private static void count(@NotNull final List<RuleBreach> problems,
                              @NotNull final String what,
                              final int count,
                              final int minimum,
                              final int maximum) {
        if (count < minimum || count > maximum) {
            problems.add(RuleBreach.of("part-count", "A template has " + minimum + " to " + maximum + " " + what
                    + ", not " + count, "parts", part(what), "min", minimum, "max", maximum, "count", count));
        }
    }

    /**
     * Turns the words for a kind of part into the code a client translates.
     *
     * @param kind the words, such as {@code header field} or {@code sections}
     * @return the code, such as {@code header-field} or {@code sections}
     */
    @NotNull
    private static String part(@NotNull final String kind) {
        return kind.replace(' ', '-');
    }

    /**
     * Returns a key short enough to quote in a sentence.
     *
     * @param key the key
     * @return the key, cut after 50 characters
     */
    @NotNull
    private static String shortened(@NotNull final String key) {
        return key.length() <= 50 ? key : key.substring(0, 50) + "...";
    }
}
