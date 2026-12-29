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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateValidator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The presets in each language they speak: the same process under every language, every text in the language asked
 * for, and the choice of language for a tag nobody wrote texts for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PresetLanguagesTest {

    /**
     * Returns every text a person reads in a template: its name, the states' names and descriptions, the fields'
     * names and help texts, the sections' titles and help texts.
     *
     * @param template the template
     * @return the texts, in template order
     */
    @NotNull
    private static List<String> texts(@NotNull final TemplateDefinition template) {
        final List<String> texts = new ArrayList<>();
        texts.add(template.name());
        for (final StateDefinition state : template.states()) {
            texts.add(state.name());
            texts.add(state.description());
        }
        for (final FieldDefinition field : template.fields()) {
            texts.add(field.name());
            texts.add(field.help());
        }
        for (final SectionDefinition section : template.sections()) {
            texts.add(section.title());
            texts.add(section.help());
        }
        return texts;
    }

    /**
     * Returns a template without its texts: what the process does, whatever language it is written in.
     *
     * @param template the template
     * @return the template with every text replaced by a dash
     */
    @NotNull
    private static TemplateDefinition skeleton(@NotNull final TemplateDefinition template) {
        return new TemplateDefinition("-",
                template.states().stream().map(state -> new StateDefinition(state.key(), "-", state.kind(),
                        state.text(), "-")).toList(),
                template.transitions(),
                template.fields().stream().map(field -> new FieldDefinition(field.key(), "-", field.type(),
                        field.choices(), field.requiredFrom(), "-")).toList(),
                template.sections().stream().map(section -> new SectionDefinition(section.key(), "-", "-",
                        section.requiredFrom())).toList(),
                template.groups(),
                template.discussion());
    }

    /**
     * Returns every text of every preset in English.
     *
     * @return the texts
     */
    @NotNull
    private static Set<String> englishTexts() {
        return Arrays.stream(Preset.values()).flatMap(preset -> texts(preset.definition(Locale.ENGLISH)).stream())
                .collect(Collectors.toSet());
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    @DisplayName("a preset is the same process in German and English: keys, kinds, policies, steps, guards, fields "
            + "and sections are equal")
    void sameProcess(@NotNull final Preset preset) {
        assertThat(skeleton(preset.definition(Locale.GERMAN))).isEqualTo(skeleton(preset.definition(Locale.ENGLISH)));
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    @DisplayName("the German preset holds no English text of any preset, and no text is blank")
    void fullyGerman(@NotNull final Preset preset) {
        final List<String> german = texts(preset.definition(Locale.GERMAN));
        assertThat(german).allSatisfy(text -> assertThat(text).isNotBlank());
        assertThat(german).doesNotContainAnyElementsOf(englishTexts());
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    @DisplayName("the English preset is the one without a language, and none of its texts is blank")
    void english(@NotNull final Preset preset) {
        assertThat(preset.definition(Locale.ENGLISH)).isEqualTo(preset.definition());
        assertThat(texts(preset.definition())).allSatisfy(text -> assertThat(text).isNotBlank());
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    @DisplayName("every preset is a valid template in every language")
    void valid(@NotNull final Preset preset) {
        for (final Locale language : Preset.LANGUAGES) {
            assertThat(TemplateValidator.validate(preset.definition(language))).as(language.toString()).isEmpty();
        }
    }

    @Test
    @DisplayName("the German state names are the ones the screens use for the same states")
    void germanStateNames() {
        assertThat(Preset.REVIEWED.definition(Locale.GERMAN).states()).extracting(StateDefinition::name)
                .containsExactly("Entwurf", "In Prüfung", "Zur Überarbeitung", "Angenommen", "Umgesetzt", "Abgelehnt",
                        "Zurückgezogen");
        assertThat(Preset.SIMPLE.definition(Locale.GERMAN).name()).isEqualTo("Einfach");
        assertThat(Preset.REVIEWED.definition(Locale.GERMAN).name()).isEqualTo("Mit Prüfung");
        assertThat(Preset.STAGED.definition(Locale.GERMAN).name()).isEqualTo("In Stufen");
    }

    @Test
    @DisplayName("a tag picks its language's texts, a region falls back to its language, anything else to English")
    void choosesLanguage() {
        assertThat(Preset.language(Locale.forLanguageTag("de-AT"))).isEqualTo(Locale.GERMAN);
        assertThat(Preset.language(Locale.GERMAN)).isEqualTo(Locale.GERMAN);
        assertThat(Preset.language(Locale.forLanguageTag("en-US"))).isEqualTo(Locale.ENGLISH);
        assertThat(Preset.language(Locale.FRENCH)).isEqualTo(Locale.ENGLISH);
        assertThat(Preset.language(Locale.ROOT)).isEqualTo(Locale.ENGLISH);
        assertThat(Preset.language(nothing())).isEqualTo(Locale.ENGLISH);
        assertThat(Preset.SIMPLE.definition(Locale.FRENCH)).isEqualTo(Preset.SIMPLE.definition());
        assertThat(Preset.LANGUAGES).containsExactly(Locale.ENGLISH, Locale.GERMAN);
    }

    /**
     * Returns no language, typed so that the call under test is not flagged for a literal {@code null}.
     *
     * @return {@code null}
     */
    @Nullable
    private static Locale nothing() {
        return null;
    }
}
