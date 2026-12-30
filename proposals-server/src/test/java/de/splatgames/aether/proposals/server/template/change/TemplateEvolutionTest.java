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

import de.splatgames.aether.proposals.server.platform.web.RuleBreach;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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

    /**
     * Returns the one breach of a check with a code.
     *
     * @param check the check
     * @param rule  the code
     * @return the values of the breach, with its code under {@code rule}
     */
    @NotNull
    private static Map<String, Object> rule(@NotNull final EvolutionCheck check, @NotNull final String rule) {
        final List<RuleBreach> found = check.breaches().stream().filter(breach -> breach.rule().equals(rule))
                .toList();
        assertThat(found).as("%s in %s", rule, check.problems()).hasSize(1);
        return found.getFirst().asMember();
    }

    /**
     * Returns the values every breach about a change carries, with the code and further values.
     *
     * @param rule   the code
     * @param change the change kind as the API writes it
     * @param key    the key it names
     * @param part   the part as rules write it
     * @param name   the part's human name
     * @param extra  further values, as name and value in turn
     * @return the expected member
     */
    @NotNull
    private static Map<String, Object> expected(@NotNull final String rule, @NotNull final String change,
                                                @NotNull final String key, @NotNull final String part,
                                                @NotNull final String name, @NotNull final String... extra) {
        final Map<String, Object> member = new LinkedHashMap<>();
        member.put("rule", rule);
        member.put("change", change);
        member.put("key", key);
        member.put("part", part);
        member.put("name", name);
        for (int index = 0; index < extra.length; index += 2) {
            member.put(extra[index], extra[index + 1]);
        }
        return member;
    }

    @Test
    @DisplayName("every problem carries its code and values, and its sentence stands at the same index")
    void breachesMatchProblems() {
        final EvolutionCheck check = TemplateEvolution.check(XiniTemplate.definition(), designAs("specification"),
                List.of(TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "nowhere"),
                        TemplateChange.retire(ChangeKind.RETIRE_FIELD, "target")));

        assertThat(check.problems()).isEqualTo(RuleBreach.texts(check.breaches())).hasSize(2);
        assertThat(check.problems().getFirst()).isEqualTo("The change rename-section of design leads to nowhere, "
                + "which the new version does not have");
        assertThat(check.breaches().getFirst().asMember()).containsExactlyEntriesOf(expected(
                "template-change-target-missing", "rename-section", "design", "section", "Design", "to", "nowhere"));
    }

    @Test
    @DisplayName("too many changes name the limit and the count")
    void tooManyRule() {
        final List<TemplateChange> changes = new ArrayList<>();
        for (int index = 0; index <= TemplateEvolution.CHANGES; index++) {
            changes.add(TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "specification"));
        }

        final EvolutionCheck check = TemplateEvolution.check(XiniTemplate.definition(), designAs("specification"),
                changes);

        assertThat(check.breaches().getFirst().asMember()).isEqualTo(Map.of(
                "rule", "template-changes-too-many", "max", TemplateEvolution.CHANGES,
                "count", TemplateEvolution.CHANGES + 1));
    }

    @Test
    @DisplayName("each problem of a change has its own code, with the change, the key, the part and its name")
    void changeRules() {
        final TemplateDefinition xini = XiniTemplate.definition();
        final TemplateDefinition spec = designAs("specification");

        assertThat(rule(TemplateEvolution.check(xini, spec, List.of(
                TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "specification"),
                TemplateChange.retire(ChangeKind.RETIRE_SECTION, "design"))), "template-change-twice"))
                .isEqualTo(expected("template-change-twice", "retire-section", "design", "section", "Design"));
        assertThat(rule(TemplateEvolution.check(xini, spec, List.of(
                TemplateChange.retire(ChangeKind.RETIRE_SECTION, "specification"))), "template-change-unknown"))
                .as("the name comes from the new version when only it has the key")
                .isEqualTo(expected("template-change-unknown", "retire-section", "specification", "section",
                        "Specification"));
        assertThat(rule(TemplateEvolution.check(xini, xini, List.of(
                TemplateChange.rename(ChangeKind.RENAME_STATE, "ghost", "draft"))), "template-change-unknown"))
                .isEqualTo(expected("template-change-unknown", "rename-state", "ghost", "state", "ghost"));
        assertThat(rule(TemplateEvolution.check(xini, xini, List.of(
                TemplateChange.retire(ChangeKind.RETIRE_FIELD, "target"))), "template-change-still-present"))
                .isEqualTo(expected("template-change-still-present", "retire-field", "target", "header-field",
                        "Target"));
        assertThat(rule(TemplateEvolution.check(xini, xini, List.of(
                new TemplateChange(ChangeKind.RENAME_GROUP, "bonsai", null))), "template-change-needs-key"))
                .isEqualTo(expected("template-change-needs-key", "rename-group", "bonsai", "group", "Bonsai"));
        assertThat(rule(TemplateEvolution.check(xini, spec, List.of(
                TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "specification"),
                TemplateChange.rename(ChangeKind.RENAME_SECTION, "summary", "specification"))),
                "template-change-target-shared"))
                .isEqualTo(expected("template-change-target-shared", "rename-section", "summary", "section",
                        "Summary", "to", "specification"));
        assertThat(rule(TemplateEvolution.check(xini, spec, List.of(
                TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "nowhere"))),
                "template-change-target-missing"))
                .isEqualTo(expected("template-change-target-missing", "rename-section", "design", "section",
                        "Design", "to", "nowhere"));
        assertThat(rule(TemplateEvolution.check(xini, spec, List.of(
                TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "summary"))),
                "template-change-target-taken"))
                .isEqualTo(expected("template-change-target-taken", "rename-section", "design", "section",
                        "Design", "to", "summary"));
        assertThat(rule(TemplateEvolution.check(xini, spec, List.of(
                new TemplateChange(ChangeKind.RETIRE_SECTION, "design", "specification"))),
                "template-change-retire-takes-no-key"))
                .isEqualTo(expected("template-change-retire-takes-no-key", "retire-section", "design", "section",
                        "Design"));
    }

    @Test
    @DisplayName("each problem of a retire-invalid-values change has its own code")
    void retypedRules() {
        final TemplateDefinition xini = XiniTemplate.definition();

        assertThat(rule(TemplateEvolution.check(xini, xini, List.of(
                new TemplateChange(ChangeKind.RETIRE_INVALID_VALUES, "target", "goal"))), "template-change-keeps-key"))
                .isEqualTo(expected("template-change-keeps-key", "retire-invalid-values", "target", "header-field",
                        "Target"));
        assertThat(rule(TemplateEvolution.check(xini, xini, List.of(
                TemplateChange.retire(ChangeKind.RETIRE_INVALID_VALUES, "ghost"))), "template-change-field-missing"))
                .as("the key stands in for the name when neither version has it")
                .isEqualTo(expected("template-change-field-missing", "retire-invalid-values", "ghost",
                        "header-field", "ghost"));
        assertThat(rule(TemplateEvolution.check(xini, xini, List.of(
                TemplateChange.retire(ChangeKind.RETIRE_INVALID_VALUES, "target"))),
                "template-change-field-not-narrowed"))
                .isEqualTo(expected("template-change-field-not-narrowed", "retire-invalid-values", "target",
                        "header-field", "Target"));
    }

    @Test
    @DisplayName("a part missing from the new version names it by its name in the current version")
    void missingRules() {
        final TemplateDefinition xini = XiniTemplate.definition();
        final TemplateDefinition noGroup = new TemplateDefinition(xini.name(), xini.states(), xini.transitions(),
                xini.fields(), xini.sections(), xini.groups().stream()
                .filter(group -> !group.key().equals("kaizen")).toList());

        assertThat(rule(TemplateEvolution.check(xini, noGroup, List.of()), "template-part-missing"))
                .isEqualTo(Map.of("rule", "template-part-missing", "key", "kaizen", "part", "group",
                        "name", "Kaizen"));
        assertThat(rule(TemplateEvolution.check(xini, designAs("specification"), List.of()),
                "template-part-missing"))
                .isEqualTo(Map.of("rule", "template-part-missing", "key", "design", "part", "section",
                        "name", "Design"));
    }
}
