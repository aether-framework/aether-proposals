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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import de.splatgames.aether.proposals.server.platform.web.RuleBreach;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks the template rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TemplateValidatorTest {

    /**
     * Returns a template with only the given states and transitions.
     *
     * @param states      the states
     * @param transitions the transitions
     * @return the template
     */
    @NotNull
    private static TemplateDefinition with(@NotNull final List<StateDefinition> states,
                                           @NotNull final List<TransitionDefinition> transitions) {
        return new TemplateDefinition("Test", states, transitions, List.of(), List.of(), List.of());
    }

    /**
     * Returns a state.
     *
     * @param key  the key
     * @param kind the kind
     * @return the state
     */
    @NotNull
    private static StateDefinition state(@NotNull final String key, @NotNull final StateKind kind) {
        return new StateDefinition(key, key, kind, TextPolicy.EDITABLE, null);
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    @DisplayName("every preset is a valid template")
    void presetsAreValid(@NotNull final Preset preset) {
        assertThat(TemplateValidator.validate(preset.definition())).isEmpty();
    }

    @Test
    @DisplayName("the XINI process is a valid template")
    void xiniIsValid() {
        assertThat(TemplateValidator.validate(XiniTemplate.definition())).isEmpty();
    }

    @Test
    @DisplayName("a template without states is refused")
    void noStates() {
        assertThat(TemplateValidator.validate(with(List.of(), List.of())))
                .anyMatch(problem -> problem.contains("states"));
    }

    @Test
    @DisplayName("a closed first state is refused, since every proposal starts there")
    void closedFirstState() {
        assertThat(TemplateValidator.validate(with(List.of(state("gone", StateKind.CLOSED),
                state("draft", StateKind.DRAFT)), List.of()))).anyMatch(problem -> problem.contains("first state"));
    }

    @Test
    @DisplayName("transitions to unknown states, loops, duplicates and empty role sets are each reported")
    void badTransitions() {
        final List<StateDefinition> states = List.of(state("draft", StateKind.DRAFT),
                state("review", StateKind.REVIEW));
        final Set<TransitionRole> owner = Set.of(TransitionRole.OWNER);
        final List<String> problems = TemplateValidator.validate(with(states, List.of(
                new TransitionDefinition("draft", "nowhere", owner, Guards.NONE),
                new TransitionDefinition("nowhere", "draft", owner, Guards.NONE),
                new TransitionDefinition("draft", "draft", owner, Guards.NONE),
                new TransitionDefinition("draft", "review", owner, Guards.NONE),
                new TransitionDefinition("draft", "review", owner, Guards.NONE),
                new TransitionDefinition("review", "draft", Set.of(), Guards.NONE))));

        assertThat(problems).anyMatch(problem -> problem.contains("leads to a state the template does not have"))
                .anyMatch(problem -> problem.contains("starts at a state the template does not have"))
                .anyMatch(problem -> problem.contains("does not change the state"))
                .anyMatch(problem -> problem.contains("more than once"))
                .anyMatch(problem -> problem.contains("names nobody"));
    }

    @Test
    @DisplayName("every broken rule carries a stable code and the values its sentence names, in the order of the "
            + "sentences")
    void codes() {
        final List<StateDefinition> states = List.of(state("draft", StateKind.DRAFT),
                new StateDefinition("review", " ", StateKind.REVIEW, TextPolicy.EDITABLE, null));
        final Set<TransitionRole> owner = Set.of(TransitionRole.OWNER);
        final List<RuleBreach> breaches = TemplateValidator.check(with(states, List.of(
                new TransitionDefinition("draft", "nowhere", owner, Guards.NONE),
                new TransitionDefinition("review", "draft", Set.of(), Guards.NONE))));

        assertThat(breaches).extracting(RuleBreach::rule)
                .containsExactly("name-length", "transition-to-unknown", "transition-nobody");
        assertThat(breaches.getFirst().asMember()).containsExactly(Map.entry("rule", "name-length"),
                Map.entry("part", "state"), Map.entry("key", "review"),
                Map.entry("max", TemplateValidator.NAME_LENGTH));
        assertThat(breaches.get(1).values()).containsExactly(Map.entry("from", "draft"), Map.entry("to", "nowhere"));
        assertThat(RuleBreach.texts(breaches)).as("the sentences stay as they were")
                .isEqualTo(TemplateValidator.validate(with(states, List.of(
                        new TransitionDefinition("draft", "nowhere", owner, Guards.NONE),
                        new TransitionDefinition("review", "draft", Set.of(), Guards.NONE)))))
                .first().isEqualTo("The state review needs a name of 1 to 120 characters");
    }

    @Test
    @DisplayName("a review period is allowed up to 365 days and refused one day over")
    void reviewPeriodLimit() {
        final List<StateDefinition> states = List.of(state("draft", StateKind.DRAFT),
                state("review", StateKind.REVIEW));
        final Set<TransitionRole> owner = Set.of(TransitionRole.OWNER);

        assertThat(TemplateValidator.validate(with(states, List.of(new TransitionDefinition("draft", "review", owner,
                new Guards(false, false, false, 365)))))).isEmpty();
        assertThat(TemplateValidator.validate(with(states, List.of(new TransitionDefinition("draft", "review", owner,
                new Guards(false, false, false, 366)))))).anyMatch(problem -> problem.contains("review period"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Draft", "1draft", "draft_x", "", "a-very-long-key-that-goes-beyond-forty-chars"})
    @DisplayName("keys that are not lower-case words with hyphens of at most 40 characters are refused")
    void badKeys(@NotNull final String key) {
        assertThat(TemplateValidator.validate(with(List.of(state(key, StateKind.DRAFT)), List.of())))
                .anyMatch(problem -> problem.contains("must start with a lower-case letter"));
    }

    @Test
    @DisplayName("a key of exactly 40 characters is accepted")
    void longestKey() {
        final String key = "a" + "b".repeat(39);

        assertThat(TemplateValidator.validate(with(List.of(state(key, StateKind.DRAFT)), List.of()))).isEmpty();
    }

    @Test
    @DisplayName("a section key used twice is refused")
    void duplicateSection() {
        final TemplateDefinition base = XiniTemplate.definition();
        final List<SectionDefinition> sections = new ArrayList<>(base.sections());
        sections.add(new SectionDefinition("summary", "Summary again", null, null));

        assertThat(TemplateValidator.validate(new TemplateDefinition(base.name(), base.states(), base.transitions(),
                base.fields(), sections, base.groups()))).anyMatch(problem -> problem.contains("used twice"));
    }

    @Test
    @DisplayName("a required-from state the template does not have is refused")
    void unknownRequiredFrom() {
        final TemplateDefinition base = XiniTemplate.definition();

        assertThat(TemplateValidator.validate(new TemplateDefinition(base.name(), base.states(), base.transitions(),
                base.fields(), List.of(new SectionDefinition("summary", "Summary", null, "nowhere")), base.groups())))
                .anyMatch(problem -> problem.contains("required from the state"));
    }

    @Test
    @DisplayName("a header field called title or group is refused, since every proposal has those")
    void reservedFieldKeys() {
        final TemplateDefinition base = XiniTemplate.definition();

        assertThat(TemplateValidator.validate(new TemplateDefinition(base.name(), base.states(), base.transitions(),
                List.of(new FieldDefinition("title", "Title", FieldType.TEXT, null, null, null)), base.sections(),
                base.groups()))).anyMatch(problem -> problem.contains("cannot be called title"));
    }

    @Test
    @DisplayName("a choice field needs choices, and other fields take none")
    void choices() {
        final TemplateDefinition base = XiniTemplate.definition();

        assertThat(TemplateValidator.validate(new TemplateDefinition(base.name(), base.states(), base.transitions(),
                List.of(new FieldDefinition("kind", "Kind", FieldType.CHOICE, List.of(), null, null),
                        new FieldDefinition("note", "Note", FieldType.TEXT, List.of("a"), null, null)),
                base.sections(), base.groups())))
                .anyMatch(problem -> problem.contains("needs 1 to"))
                .anyMatch(problem -> problem.contains("takes no choices"));
    }

    @Test
    @DisplayName("a NUL character in a name is refused, since it cannot be stored")
    void nul() {
        assertThat(TemplateValidator.validate(with(List.of(new StateDefinition("draft", "Dr\0aft", StateKind.DRAFT,
                TextPolicy.EDITABLE, null)), List.of()))).anyMatch(problem -> problem.contains("NUL"));
    }

    @Test
    @DisplayName("null is rejected")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> TemplateValidator.validate(null));
    }
}
