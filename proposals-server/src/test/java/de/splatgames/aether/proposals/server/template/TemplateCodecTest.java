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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.template.change.ChangeKind;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.core.JacksonException;

/**
 * Checks the stored form of templates and template changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TemplateCodecTest {

    @ParameterizedTest
    @EnumSource(Preset.class)
    @DisplayName("every preset reads back equal to what was written")
    void presetsRoundTrip(@NotNull final Preset preset) {
        final TemplateDefinition definition = preset.definition();

        assertThat(TemplateCodec.read(TemplateCodec.write(definition), TemplateCodec.FORMAT.current()))
                .isEqualTo(definition);
    }

    @Test
    @DisplayName("the XINI template reads back equal, and writing it twice gives the same bytes")
    void xiniRoundTrip() {
        final String json = TemplateCodec.write(XiniTemplate.definition());

        assertThat(TemplateCodec.read(json, 1)).isEqualTo(XiniTemplate.definition());
        assertThat(TemplateCodec.write(TemplateCodec.read(json, 1))).isEqualTo(json);
    }

    @Test
    @DisplayName("an unknown property is refused rather than dropped")
    void unknownProperty() {
        final String json = TemplateCodec.write(XiniTemplate.definition());
        final String extra = "{\"surprise\":1," + json.substring(1);

        assertThatThrownBy(() -> TemplateCodec.read(extra, 1)).isInstanceOf(JacksonException.class);
    }

    @Test
    @DisplayName("an unknown stored format is refused")
    void unknownFormat() {
        assertThatThrownBy(() -> TemplateCodec.read(TemplateCodec.write(XiniTemplate.definition()), 99))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("changes read back equal")
    void changesRoundTrip() {
        final List<TemplateChange> changes = List.of(TemplateChange.rename(ChangeKind.RENAME_SECTION, "design",
                "specification"), TemplateChange.retire(ChangeKind.RETIRE_FIELD, "issues"));

        assertThat(TemplateCodec.readChanges(TemplateCodec.writeChanges(changes))).isEqualTo(changes);
    }
}
