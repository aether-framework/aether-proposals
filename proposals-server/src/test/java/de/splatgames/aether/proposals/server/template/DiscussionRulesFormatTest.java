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

import de.splatgames.aether.proposals.server.template.preset.Preset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The discussion rules of a template: stored with it, and added with their default to definitions stored before they
 * existed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiscussionRulesFormatTest {

    @Test
    @DisplayName("a definition of the first format reads with discussions kept open after the decision")
    void firstFormat() {
        final JsonMapper json = JsonMapper.builder().build();
        final ObjectNode stored = (ObjectNode) json.readTree(TemplateCodec.write(Preset.SIMPLE.definition()));
        stored.remove("discussion");
        final JsonNode upgraded = TemplateCodec.FORMAT.upgrade(stored.deepCopy(), 1, 2);
        assertThat(upgraded.path("discussion").isObject()).as(upgraded.toString()).isTrue();
        assertThat(upgraded.path("discussion").path("afterDecision").asString()).isEqualTo("open");
        assertThat(upgraded.path("discussion").size()).isEqualTo(1);
        final ObjectNode rest = (ObjectNode) upgraded.deepCopy();
        rest.remove("discussion");
        assertThat(rest).isEqualTo(stored);
        final ObjectNode kept = stored.deepCopy();
        kept.set("discussion", json.createObjectNode().put("afterDecision", "closed"));
        assertThat(TemplateCodec.FORMAT.upgrade(kept.deepCopy(), 1, 2)).isEqualTo(kept);
        final TemplateDefinition read = TemplateCodec.read(json.writeValueAsString(stored), 1);
        assertThat(read.discussion()).isEqualTo(DiscussionRules.DEFAULT);
        assertThat(read.discussion().afterDecision()).isEqualTo(AfterDecision.OPEN);
        assertThat(read).isEqualTo(Preset.SIMPLE.definition());
    }

    @Test
    @DisplayName("closing rules read back equal")
    void closedRoundTrip() {
        final TemplateDefinition closed = Preset.SIMPLE.definition().withDiscussion(new DiscussionRules(
                AfterDecision.CLOSED));
        assertThat(TemplateCodec.read(TemplateCodec.write(closed), TemplateCodec.FORMAT.current()))
                .isEqualTo(closed);
    }
}
