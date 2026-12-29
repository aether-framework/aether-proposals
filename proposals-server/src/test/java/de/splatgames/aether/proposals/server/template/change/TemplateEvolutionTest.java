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


package de.splatgames.aether.proposals.server.template.change;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the step from one template version to the next.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TemplateEvolutionTest {

    /**
     * Returns the XINI template with the design section under another key.
     *
     * @param key the new key
     * @return the template
     */
    @NotNull
    private static TemplateDefinition designAs(@NotNull final String key) {
        final TemplateDefinition base = XiniTemplate.definition();
        final List<SectionDefinition> sections = new ArrayList<>();
        for (final SectionDefinition section : base.sections()) {
            sections.add(section.key().equals("design") ? new SectionDefinition(key, "Specification", null,
                    "review") : section);
        }
        return new TemplateDefinition(base.name(), base.states(), base.transitions(), base.fields(), sections,
                base.groups());
    }

    @Test
    @DisplayName("an unchanged template is a valid step with no changes")
    void unchanged() {
        final EvolutionCheck check = TemplateEvolution.check(XiniTemplate.definition(), XiniTemplate.definition(),
                List.of());

        assertThat(check.acceptable()).isTrue();
        assertThat(check.stateRenames()).isEmpty();
        assertThat(check.droppedStates()).isEmpty();
    }

    @Test
    @DisplayName("a section that disappears without a rename or retirement is refused, so no text is lost")
    void missingSection() {
        final EvolutionCheck check = TemplateEvolution.check(XiniTemplate.definition(), designAs("specification"),
                List.of());

        assertThat(check.acceptable()).isFalse();
        assertThat(check.problems()).anyMatch(problem -> problem.contains("design is missing"));
    }

    /**
     * Returns the XINI template with its fields replaced.
     *
     * @param fields the fields
     * @return the template
     */
    @NotNull
    private static TemplateDefinition withFields(@NotNull final List<FieldDefinition> fields) {
        final TemplateDefinition base = XiniTemplate.definition();
        return new TemplateDefinition(base.name(), base.states(), base.transitions(), fields, base.sections(),
                base.groups());
    }

    @Test
    @DisplayName("a field whose type changes or which loses a choice is reported as narrowed unless a "
            + "retire-invalid-values change names it; widening needs nothing")
    void narrowedFields() {
        final TemplateDefinition versioned = withFields(List.of(new FieldDefinition("target", "Target",
                FieldType.VERSION, null, null, null), new FieldDefinition("size", "Size", FieldType.CHOICE,
                List.of("s", "m"), null, null)));
        final TemplateDefinition narrowed = withFields(List.of(new FieldDefinition("target", "Target",
                FieldType.DATE, null, null, null), new FieldDefinition("size", "Size", FieldType.CHOICE,
                List.of("m"), null, null)));
        final TemplateDefinition widened = withFields(List.of(new FieldDefinition("target", "Target",
                FieldType.TEXT, null, null, null), new FieldDefinition("size", "Size", FieldType.CHOICE,
                List.of("s", "m", "l"), null, null)));

        final EvolutionCheck plain = TemplateEvolution.check(versioned, narrowed, List.of());
        assertThat(plain.acceptable()).isTrue();
        assertThat(plain.narrowedFields()).containsExactly("target", "size");

        final EvolutionCheck named = TemplateEvolution.check(versioned, narrowed, List.of(
                TemplateChange.retire(ChangeKind.RETIRE_INVALID_VALUES, "size")));
        assertThat(named.acceptable()).isTrue();
        assertThat(named.narrowedFields()).containsExactly("target");

        assertThat(TemplateEvolution.check(versioned, widened, List.of()).narrowedFields()).isEmpty();
        assertThat(TemplateEvolution.check(versioned, widened, List.of(TemplateChange.retire(
                ChangeKind.RETIRE_INVALID_VALUES, "size"))).problems()).singleElement()
                .satisfies(problem -> assertThat(problem).contains("accepts every value"));
        assertThat(TemplateEvolution.check(versioned, narrowed, List.of(TemplateChange.retire(
                ChangeKind.RETIRE_INVALID_VALUES, "ghost"))).problems()).singleElement()
                .satisfies(problem -> assertThat(problem).contains("both versions must have"));
    }

    @Test
    @DisplayName("a renamed section is a valid step")
    void renamedSection() {
        assertThat(TemplateEvolution.check(XiniTemplate.definition(), designAs("specification"),
                List.of(TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "specification"))).acceptable())
                .isTrue();
    }

    @Test
    @DisplayName("a rename to a key the new version does not have, or from one the old version lacks, is refused")
    void badRenames() {
        final EvolutionCheck check = TemplateEvolution.check(XiniTemplate.definition(), designAs("specification"),
                List.of(TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "nowhere"),
                        TemplateChange.rename(ChangeKind.RENAME_SECTION, "ghost", "specification")));

        assertThat(check.problems()).anyMatch(problem -> problem.contains("which the new version does not have"))
                .anyMatch(problem -> problem.contains("the current version does not have"));
    }

    @Test
    @DisplayName("a renamed state is reported as a rename, a state left out as dropped")
    void states() {
        final TemplateDefinition base = XiniTemplate.definition();
        final List<StateDefinition> states = new ArrayList<>();
        for (final StateDefinition state : base.states()) {
            if (state.key().equals("withdrawn")) {
                continue;
            }
            states.add(state.key().equals("review") ? new StateDefinition("discussion", "Discussion", state.kind(),
                    state.text(), null) : state);
        }
        final List<TransitionDefinition> transitions = base.transitions().stream()
                .filter(transition -> !transition.to().equals("withdrawn"))
                .map(transition -> new TransitionDefinition(rename(transition.from()), rename(transition.to()),
                        transition.who(), transition.guards(), transition.ask())).toList();
        final TemplateDefinition next = new TemplateDefinition(base.name(), states, transitions, base.fields(),
                base.sections(), base.groups());

        final EvolutionCheck check = TemplateEvolution.check(base, next,
                List.of(TemplateChange.rename(ChangeKind.RENAME_STATE, "review", "discussion")));

        assertThat(check.acceptable()).isTrue();
        assertThat(check.stateRenames()).isEqualTo(Map.of("review", "discussion"));
        assertThat(check.droppedStates()).isEqualTo(Set.of("withdrawn"));
    }

    /**
     * Renames review to discussion.
     *
     * @param state a state key
     * @return the key in the new version
     */
    @NotNull
    private static String rename(@NotNull final String state) {
        return state.equals("review") ? "discussion" : state;
    }
}
