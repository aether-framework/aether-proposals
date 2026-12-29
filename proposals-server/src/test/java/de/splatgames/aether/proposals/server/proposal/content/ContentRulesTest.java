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

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the rules a proposal text must follow.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContentRulesTest {

    /**
     * The XINI template with one field of every type.
     */
    private static final TemplateDefinition TEMPLATE = typed();

    /**
     * Returns the XINI template with one field of every type.
     *
     * @return the template
     */
    @NotNull
    private static TemplateDefinition typed() {
        final TemplateDefinition base = XiniTemplate.definition();
        return new TemplateDefinition(base.name(), base.states(), base.transitions(), List.of(
                new FieldDefinition("kind", "Kind", FieldType.CHOICE, List.of("feature", "fix"), null, null),
                new FieldDefinition("champion", "Champion", FieldType.PERSON, null, null, null),
                new FieldDefinition("due", "Due", FieldType.DATE, null, null, null),
                new FieldDefinition("target", "Target", FieldType.VERSION, null, null, null),
                new FieldDefinition("replaces", "Replaces", FieldType.PROPOSAL_LINK, null, null, null),
                new FieldDefinition("note", "Note", FieldType.TEXT, null, null, null)),
                base.sections(), base.groups());
    }

    @Test
    @DisplayName("a text with valid values of every type passes")
    void valid() {
        assertThat(ContentRules.check(TEMPLATE, new ProposalContent("Title", "bonsai", Map.of("kind", "fix",
                "champion", "1b4e28ba-2fa1-11d2-883f-0016d3cca427", "due", "2026-12-26", "target", "0.2.0-rc.1",
                "replaces", "7", "note", "anything"), Map.of("summary", "x"), null))).isEmpty();
    }

    @Test
    @DisplayName("values that do not fit their type are each reported")
    void wrongValues() {
        assertThat(ContentRules.check(TEMPLATE, new ProposalContent("Title", null, Map.of("kind", "chore",
                "champion", "erik", "due", "26.12.2026", "target", "v1", "replaces", "XIP-7"), Map.of(), null)))
                .hasSize(5);
    }

    @Test
    @DisplayName("unknown sections, fields and groups are refused")
    void unknownParts() {
        assertThat(ContentRules.check(TEMPLATE, new ProposalContent("Title", "nowhere", Map.of("ghost", "x"),
                Map.of("ghost", "x"), null))).hasSize(3);
    }

    @Test
    @DisplayName("the title is required, one line, and at most 200 characters")
    void title() {
        assertThat(ContentRules.check(TEMPLATE, ProposalContent.titled(" "))).hasSize(1);
        assertThat(ContentRules.check(TEMPLATE, ProposalContent.titled("a\nb"))).hasSize(1);
        assertThat(ContentRules.check(TEMPLATE, ProposalContent.titled("x".repeat(200)))).isEmpty();
        assertThat(ContentRules.check(TEMPLATE, ProposalContent.titled("x".repeat(201)))).hasSize(1);
    }

    @Test
    @DisplayName("a section may hold 200,000 characters and not one more")
    void sectionLength() {
        assertThat(ContentRules.tooLong(new ProposalContent("T", null, null,
                Map.of("summary", "x".repeat(200_000)), null))).isEmpty();
        assertThat(ContentRules.tooLong(new ProposalContent("T", null, null,
                Map.of("summary", "x".repeat(200_001), "design", "short"), null))).containsExactly("summary");
        final String astral = new String(Character.toChars(0x1F600));
        assertThat(ContentRules.tooLong(new ProposalContent("T", null, null,
                Map.of("summary", astral.repeat(200_000)), null))).isEmpty();
        assertThat(ContentRules.tooLong(new ProposalContent("T", null, null,
                Map.of("summary", astral.repeat(200_001)), null))).containsExactly("summary");
    }

    @Test
    @DisplayName("a field may hold 2,000 characters on one line and not one more")
    void fieldLength() {
        assertThat(ContentRules.check(TEMPLATE, new ProposalContent("T", null, Map.of("note", "x".repeat(2_000)),
                null, null))).isEmpty();
        assertThat(ContentRules.check(TEMPLATE, new ProposalContent("T", null, Map.of("note", "x".repeat(2_001)),
                null, null))).hasSize(1);
        assertThat(ContentRules.check(TEMPLATE, new ProposalContent("T", null, Map.of("note", "a\nb"),
                null, null))).hasSize(1);
    }

    @Test
    @DisplayName("a NUL character anywhere is refused, since the database cannot store it")
    void nul() {
        assertThat(ContentRules.check(TEMPLATE, new ProposalContent("T", null, null,
                Map.of("summary", "a\0b"), null))).singleElement().asString().contains("NUL");
    }
}
