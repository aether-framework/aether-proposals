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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import de.splatgames.aether.proposals.server.template.change.ChangeKind;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that proposal text moves to later template versions without loss.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TemplateMigrationTest {

    /**
     * A text with two sections, a field and a group.
     */
    private static final ProposalContent TEXT = new ProposalContent("Typed sections", "bonsai",
            Map.of("target", "0.2.0"), Map.of("design", "The design.", "summary", "In short."), null);

    @Test
    @DisplayName("retire-invalid-values moves a value the new field refuses to the retired part and keeps one it "
            + "accepts")
    void retireInvalidValues() {
        final TemplateDefinition target = new TemplateDefinition("T", XiniTemplate.definition().states(),
                XiniTemplate.definition().transitions(), List.of(new FieldDefinition("target", "Target",
                FieldType.CHOICE, List.of("1.0"), null, null)), XiniTemplate.definition().sections(), List.of());
        final TemplateMigration migration = new TemplateMigration(List.of(List.of(
                TemplateChange.retire(ChangeKind.RETIRE_INVALID_VALUES, "target"))), List.of(target));

        final ProposalContent refused = migration.migrate(TEXT, 1, 2);
        assertThat(refused.fields()).isEmpty();
        assertThat(refused.retired().fields()).isEqualTo(Map.of("target", "0.2.0"));

        final ProposalContent fitting = migration.migrate(new ProposalContent("T", null, Map.of("target", "1.0"),
                Map.of(), null), 1, 2);
        assertThat(fitting.fields()).isEqualTo(Map.of("target", "1.0"));
        assertThat(fitting.retired().isEmpty()).isTrue();

        assertThatIllegalArgumentException().isThrownBy(() -> new TemplateMigration(List.of(List.of(
                TemplateChange.retire(ChangeKind.RETIRE_INVALID_VALUES, "target")))));
    }

    @Test
    @DisplayName("a renamed section carries its text to the new key")
    void renameSection() {
        final ProposalContent moved = new TemplateMigration(List.of(List.of(
                TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "specification")))).migrate(TEXT, 1, 2);

        assertThat(moved.sections()).isEqualTo(Map.of("specification", "The design.", "summary", "In short."));
        assertThat(moved.retired().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("a retired section keeps its text as retired text")
    void retireSection() {
        final ProposalContent moved = new TemplateMigration(List.of(List.of(
                TemplateChange.retire(ChangeKind.RETIRE_SECTION, "design")))).migrate(TEXT, 1, 2);

        assertThat(moved.sections()).isEqualTo(Map.of("summary", "In short."));
        assertThat(moved.retired().sections()).isEqualTo(Map.of("design", "The design."));
    }

    @Test
    @DisplayName("a key retired a second time is kept under a numbered key")
    void retireTwice() {
        final TemplateMigration migration = new TemplateMigration(List.of(
                List.of(TemplateChange.retire(ChangeKind.RETIRE_SECTION, "design")),
                List.of(TemplateChange.rename(ChangeKind.RENAME_SECTION, "summary", "design")),
                List.of(TemplateChange.retire(ChangeKind.RETIRE_SECTION, "design"))));

        final ProposalContent moved = migration.migrate(TEXT, 1, 4);

        assertThat(moved.sections()).isEmpty();
        assertThat(moved.retired().sections()).isEqualTo(Map.of("design", "The design.", "design~2", "In short."));
    }

    @Test
    @DisplayName("a rename onto a key that holds text moves the renamed text to the retired part")
    void renameOntoText() {
        final ProposalContent moved = new TemplateMigration(List.of(List.of(
                TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "summary")))).migrate(TEXT, 1, 2);

        assertThat(moved.sections()).isEqualTo(Map.of("summary", "In short."));
        assertThat(moved.retired().sections()).isEqualTo(Map.of("design", "The design."));
    }

    @Test
    @DisplayName("fields move like sections")
    void fields() {
        final TemplateMigration migration = new TemplateMigration(List.of(
                List.of(TemplateChange.rename(ChangeKind.RENAME_FIELD, "target", "release")),
                List.of(TemplateChange.retire(ChangeKind.RETIRE_FIELD, "release"))));

        assertThat(migration.migrate(TEXT, 1, 2).fields()).isEqualTo(Map.of("release", "0.2.0"));
        assertThat(migration.migrate(TEXT, 1, 3).retired().fields()).isEqualTo(Map.of("release", "0.2.0"));
    }

    @Test
    @DisplayName("a renamed group moves the proposal along; a retired one leaves it without a group and remembers it")
    void groups() {
        final TemplateMigration migration = new TemplateMigration(List.of(
                List.of(TemplateChange.rename(ChangeKind.RENAME_GROUP, "bonsai", "garden")),
                List.of(TemplateChange.retire(ChangeKind.RETIRE_GROUP, "garden"))));

        assertThat(migration.migrate(TEXT, 1, 2).group()).isEqualTo("garden");
        final ProposalContent retired = migration.migrate(TEXT, 1, 3);
        assertThat(retired.group()).isNull();
        assertThat(retired.retired().groups()).containsExactly("garden");
    }

    @Test
    @DisplayName("a step from a later version starts there, and equal versions return the text itself")
    void partialSteps() {
        final TemplateMigration migration = new TemplateMigration(List.of(
                List.of(TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "specification")),
                List.of(TemplateChange.rename(ChangeKind.RENAME_SECTION, "summary", "abstract"))));

        assertThat(migration.migrate(TEXT, 2, 3).sections()).containsOnlyKeys("design", "abstract");
        assertThat(migration.migrate(TEXT, 3, 3)).isSameAs(TEXT);
        assertThat(migration.latest()).isEqualTo(3);
    }

    @Test
    @DisplayName("versions out of order or out of range are refused")
    void outOfRange() {
        final TemplateMigration migration = new TemplateMigration(List.of(List.of()));

        assertThatIllegalArgumentException().isThrownBy(() -> migration.migrate(TEXT, 2, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> migration.migrate(TEXT, 1, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> migration.migrate(TEXT, 0, 1));
    }

    @Test
    @DisplayName("random template histories never lose or duplicate a text (seeded)")
    void neverLosesText() {
        final List<String> keys = List.of("a", "b", "c", "d", "e");
        final ChangeKind[] kinds = {ChangeKind.RENAME_SECTION, ChangeKind.RETIRE_SECTION, ChangeKind.RENAME_FIELD,
            ChangeKind.RETIRE_FIELD};
        for (long seed = 0; seed < 300; seed++) {
            final Random random = new Random(seed);
            final Map<String, String> sections = new HashMap<>();
            final Map<String, String> fields = new HashMap<>();
            for (final String key : keys) {
                if (random.nextBoolean()) {
                    sections.put(key, "section " + key + " " + seed);
                }
                if (random.nextBoolean()) {
                    fields.put(key, "field " + key + " " + seed);
                }
            }
            final ProposalContent start = new ProposalContent("T", null, fields, sections, null);
            final List<List<TemplateChange>> steps = new ArrayList<>();
            final int versions = 1 + random.nextInt(6);
            for (int version = 0; version < versions; version++) {
                final List<TemplateChange> step = new ArrayList<>();
                final List<String> free = new ArrayList<>(keys);
                final int count = random.nextInt(3);
                for (int index = 0; index < count && free.size() >= 2; index++) {
                    final ChangeKind kind = kinds[random.nextInt(kinds.length)];
                    final String from = free.remove(random.nextInt(free.size()));
                    step.add(kind.renames() ? TemplateChange.rename(kind, from, free.remove(random.nextInt(
                            free.size()))) : TemplateChange.retire(kind, from));
                }
                steps.add(step);
            }

            final ProposalContent end = new TemplateMigration(steps).migrate(start, 1, versions + 1);

            assertThat(texts(end)).as("seed %d, steps %s", seed, steps).containsExactlyInAnyOrderElementsOf(
                    texts(start));
        }
    }

    /**
     * Returns every non-empty text of a proposal, wherever it is held.
     *
     * @param content the text
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final ProposalContent content) {
        final List<String> texts = new ArrayList<>();
        texts.addAll(content.sections().values());
        texts.addAll(content.fields().values());
        texts.addAll(content.retired().sections().values());
        texts.addAll(content.retired().fields().values());
        return texts;
    }
}
