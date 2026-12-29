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


package de.splatgames.aether.proposals.server.template.preset;

import com.fasterxml.jackson.annotation.JsonProperty;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.Guards;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TextPolicy;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A ready-made template.
 *
 * <ul>
 *   <li>{@link #SIMPLE}: Draft, Review, Accepted, Implemented, Rejected, Withdrawn. Authors take their draft to
 *       review; deciders accept or reject with a written reason.</li>
 *   <li>{@link #REVIEWED}: like Simple, plus a review of at least 14 days, no open objection before acceptance, and
 *       "Returned for revision" as a parked state.</li>
 *   <li>{@link #STAGED}: maturity stages 0 to 4 in the manner of TC39, each with its entry criteria as required
 *       sections; deciders advance a proposal one stage at a time, and its authors may ask them to.</li>
 * </ul>
 *
 * <p>Every preset is a valid template, written in each of {@link #LANGUAGES}: the keys, kinds, steps and guards
 * are the same in every language, only the texts a person reads differ. A project created from a preset is given
 * the template in its creator's language and owns its texts from then on. The constants are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Preset {

    /**
     * Draft, review, a decision with a reason, delivery.
     */
    @JsonProperty("simple")
    SIMPLE,

    /**
     * Simple with a fixed review period, objections that block acceptance and a state for revision.
     */
    @JsonProperty("reviewed")
    REVIEWED,

    /**
     * Maturity stages with entry criteria.
     */
    @JsonProperty("staged")
    STAGED;

    /**
     * Authors and the owner.
     */
    @NotNull
    private static final Set<TransitionRole> AUTHORS = Set.of(TransitionRole.AUTHOR, TransitionRole.OWNER);

    /**
     * Deciders and the owner.
     */
    @NotNull
    private static final Set<TransitionRole> DECIDERS = Set.of(TransitionRole.DECIDER, TransitionRole.OWNER);

    /**
     * The authors, who ask the deciders to advance a staged proposal.
     */
    @NotNull
    private static final Set<TransitionRole> ASKERS = Set.of(TransitionRole.AUTHOR);

    /**
     * The languages the presets are written in, English first. English is also the language of any other tag.
     */
    @NotNull
    public static final @Unmodifiable List<Locale> LANGUAGES = List.of(Locale.ENGLISH, Locale.GERMAN);

    /**
     * The base name of the resource bundle that holds the texts.
     */
    @NotNull
    private static final String BUNDLE = "de.splatgames.aether.proposals.server.template.preset.presets";

    /**
     * Returns the language a preset is written in for somebody who asks in a given language: the language of the tag
     * if the presets speak it, otherwise English.
     *
     * @param asked the language somebody wants, such as {@code de-AT}, or {@code null} if nobody knows
     * @return one of {@link #LANGUAGES}
     */
    @NotNull
    public static Locale language(@Nullable final Locale asked) {
        if (asked == null) {
            return Locale.ENGLISH;
        }
        for (final Locale language : LANGUAGES) {
            if (language.getLanguage().equals(asked.getLanguage())) {
                return language;
            }
        }
        return Locale.ENGLISH;
    }

    /**
     * Returns the template in English.
     *
     * @return a new definition
     * @see #definition(Locale)
     */
    @NotNull
    public TemplateDefinition definition() {
        return this.definition(Locale.ENGLISH);
    }

    /**
     * Returns the template written in a language. Only the texts a person reads depend on it: the template's name,
     * the states' names and descriptions, the fields' names and help texts, the sections' titles and help texts.
     * Every key, kind, text policy, step, guard and requirement is the same in every language, so that a project
     * created in one language works exactly like one created in another, and the texts belong to the project from
     * then on like any it writes itself.
     *
     * @param language the language; one the presets do not speak gives English (see {@link #language(Locale)})
     * @return a new definition
     * @throws NullPointerException if {@code language} is {@code null}
     */
    @NotNull
    public TemplateDefinition definition(@NotNull final Locale language) {
        final Words words = new Words(ResourceBundle.getBundle(BUNDLE, language(Objects.requireNonNull(language,
                "language")), ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)));
        return switch (this) {
            case SIMPLE -> simple(false, words);
            case REVIEWED -> simple(true, words);
            case STAGED -> staged(words);
        };
    }

    /**
     * Returns the Simple template, or the Reviewed one built on it.
     *
     * @param reviewed whether to add the review period, the objection guard and the revision state
     * @param words    the texts
     * @return the definition
     */
    @NotNull
    private static TemplateDefinition simple(final boolean reviewed, @NotNull final Words words) {
        final List<StateDefinition> states = new ArrayList<>(List.of(
                words.state("simple", "draft", StateKind.DRAFT, TextPolicy.EDITABLE),
                words.state("simple", "review", StateKind.REVIEW, TextPolicy.EDITABLE)));
        if (reviewed) {
            states.add(words.state("simple", "revision", StateKind.PARKED, TextPolicy.EDITABLE));
        }
        states.addAll(List.of(
                words.state("simple", "accepted", StateKind.ACCEPTED, TextPolicy.AMENDMENT),
                words.state("simple", "implemented", StateKind.DELIVERED, TextPolicy.AMENDMENT),
                words.state("simple", "rejected", StateKind.CLOSED, TextPolicy.FROZEN),
                words.state("simple", "withdrawn", StateKind.CLOSED, TextPolicy.FROZEN)));
        final Guards accept = reviewed ? new Guards(true, true, true, 14) : new Guards(true, true, false, 0);
        final List<TransitionDefinition> transitions = new ArrayList<>(List.of(
                new TransitionDefinition("draft", "review", AUTHORS, new Guards(true, false, false, 0)),
                new TransitionDefinition("review", "draft", AUTHORS, Guards.note()),
                new TransitionDefinition("review", "accepted", DECIDERS, accept),
                new TransitionDefinition("review", "rejected", DECIDERS, Guards.note()),
                new TransitionDefinition("accepted", "implemented", DECIDERS, Guards.NONE)));
        if (reviewed) {
            transitions.add(new TransitionDefinition("review", "revision", DECIDERS, Guards.note()));
            transitions.add(new TransitionDefinition("revision", "review", AUTHORS,
                    new Guards(true, false, false, 0)));
        }
        transitions.addAll(TransitionDefinition.fromEach(reviewed ? List.of("draft", "review", "revision", "accepted")
                : List.of("draft", "review", "accepted"), "withdrawn", AUTHORS, Guards.note()));
        return new TemplateDefinition(words.say(reviewed ? "reviewed.name" : "simple.name"), states, transitions,
                List.of(words.field("simple", "target", FieldType.VERSION, null)),
                List.of(words.section("simple", "summary", "review"),
                        words.section("simple", "motivation", "review"),
                        words.section("simple", "design", "review"),
                        words.section("simple", "alternatives", null),
                        words.section("simple", "open-questions", null)),
                List.of());
    }

    /**
     * Returns the Staged template.
     *
     * @param words the texts
     * @return the definition
     */
    @NotNull
    private static TemplateDefinition staged(@NotNull final Words words) {
        final List<StateDefinition> states = List.of(
                words.state("staged", "stage-0", StateKind.DRAFT, TextPolicy.EDITABLE),
                words.state("staged", "stage-1", StateKind.REVIEW, TextPolicy.EDITABLE),
                words.state("staged", "stage-2", StateKind.REVIEW, TextPolicy.EDITABLE),
                words.state("staged", "stage-3", StateKind.ACCEPTED, TextPolicy.AMENDMENT),
                words.state("staged", "stage-4", StateKind.DELIVERED, TextPolicy.FROZEN),
                words.state("staged", "withdrawn", StateKind.CLOSED, TextPolicy.FROZEN));
        final Guards advance = new Guards(true, true, false, 0);
        final List<TransitionDefinition> transitions = new ArrayList<>(List.of(
                new TransitionDefinition("stage-0", "stage-1", DECIDERS, advance, ASKERS),
                new TransitionDefinition("stage-1", "stage-2", DECIDERS, advance, ASKERS),
                new TransitionDefinition("stage-2", "stage-3", DECIDERS, new Guards(true, true, true, 0), ASKERS),
                new TransitionDefinition("stage-3", "stage-4", DECIDERS, advance, ASKERS),
                new TransitionDefinition("stage-1", "stage-0", DECIDERS, Guards.note()),
                new TransitionDefinition("stage-2", "stage-1", DECIDERS, Guards.note()),
                new TransitionDefinition("stage-3", "stage-2", DECIDERS, Guards.note())));
        transitions.addAll(TransitionDefinition.fromEach(List.of("stage-0", "stage-1", "stage-2", "stage-3"),
                "withdrawn", Set.of(TransitionRole.AUTHOR, TransitionRole.DECIDER, TransitionRole.OWNER),
                Guards.note()));
        return new TemplateDefinition(words.say("staged.name"), states, transitions,
                List.of(words.field("staged", "champion", FieldType.PERSON, "stage-1")),
                List.of(words.section("staged", "problem", "stage-1"),
                        words.section("staged", "sketch", "stage-1"),
                        words.section("staged", "specification", "stage-2"),
                        words.section("staged", "tests", "stage-3"),
                        words.section("staged", "implementations", "stage-4")),
                List.of());
    }

    /**
     * The texts of the presets in one language, and the parts built from them.
     *
     * <p>A text's key is the template family ({@code simple}, which the Reviewed template shares, or
     * {@code staged}), the kind of part, the part's key and the text's role, such as
     * {@code simple.state.draft.name}. A missing text is a broken build, not a case to handle: the tests read every
     * preset in every language.
     *
     * @param bundle the texts of the language
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Words(@NotNull ResourceBundle bundle) {

        /**
         * Returns a text.
         *
         * @param key the key
         * @return the text
         * @throws java.util.MissingResourceException if the language has no such text
         */
        @NotNull
        String say(@NotNull final String key) {
            return this.bundle.getString(key);
        }

        /**
         * Returns a state with its name and description.
         *
         * @param family the template family
         * @param key    the state's key
         * @param kind   the kind
         * @param text   the text policy
         * @return the state
         */
        @NotNull
        StateDefinition state(@NotNull final String family,
                              @NotNull final String key,
                              @NotNull final StateKind kind,
                              @NotNull final TextPolicy text) {
            final String prefix = family + ".state." + key;
            return new StateDefinition(key, this.say(prefix + ".name"), kind, text, this.say(prefix + ".description"));
        }

        /**
         * Returns a field with its name and help text, without choices.
         *
         * @param family       the template family
         * @param key          the field's key
         * @param type         the type
         * @param requiredFrom the first state in which it must be filled, or {@code null} for never
         * @return the field
         */
        @NotNull
        FieldDefinition field(@NotNull final String family,
                              @NotNull final String key,
                              @NotNull final FieldType type,
                              @Nullable final String requiredFrom) {
            final String prefix = family + ".field." + key;
            return new FieldDefinition(key, this.say(prefix + ".name"), type, null, requiredFrom,
                    this.say(prefix + ".help"));
        }

        /**
         * Returns a section with its title and help text.
         *
         * @param family       the template family
         * @param key          the section's key
         * @param requiredFrom the first state in which it must be filled, or {@code null} for never
         * @return the section
         */
        @NotNull
        SectionDefinition section(@NotNull final String family,
                                  @NotNull final String key,
                                  @Nullable final String requiredFrom) {
            final String prefix = family + ".section." + key;
            return new SectionDefinition(key, this.say(prefix + ".title"), this.say(prefix + ".help"), requiredFrom);
        }
    }
}
