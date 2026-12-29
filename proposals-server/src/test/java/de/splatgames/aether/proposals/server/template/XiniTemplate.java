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
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * The XINI proposal process as a template: the states, owner-only decisions (authors may ask the owner to open the
 * review), header fields, the ten sections and the seven projects as groups, as the XINI repository describes them.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniTemplate {

    /**
     * The section keys in order, as the XIP files head them.
     */
    public static final List<String> SECTIONS = List.of("summary", "motivation", "design", "versioning",
            "compatibility", "security", "conformance", "alternatives", "prior-art", "open-questions");

    /**
     * The section titles in order.
     */
    public static final List<String> TITLES = List.of("Summary", "Motivation", "Design", "Versioning",
            "Compatibility", "Security", "Conformance", "Alternatives", "Prior art", "Open questions");

    /**
     * Not to be created: the class has only static methods.
     */
    private XiniTemplate() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the template.
     *
     * @return a new definition
     */
    @NotNull
    public static TemplateDefinition definition() {
        final Set<TransitionRole> owner = Set.of(TransitionRole.OWNER);
        final List<TransitionDefinition> transitions = new ArrayList<>(List.of(
                new TransitionDefinition("draft", "review", owner, new Guards(true, false, false, 0),
                        Set.of(TransitionRole.AUTHOR)),
                new TransitionDefinition("review", "draft", owner, Guards.note()),
                new TransitionDefinition("review", "accepted", owner, new Guards(true, true, false, 0)),
                new TransitionDefinition("review", "rejected", owner, Guards.note()),
                new TransitionDefinition("accepted", "implemented", owner, Guards.NONE)));
        transitions.addAll(TransitionDefinition.fromEach(List.of("draft", "review", "accepted"), "withdrawn", owner,
                Guards.note()));
        final List<SectionDefinition> sections = new ArrayList<>();
        for (int index = 0; index < SECTIONS.size(); index++) {
            sections.add(new SectionDefinition(SECTIONS.get(index), TITLES.get(index), null, "review"));
        }
        return new TemplateDefinition("XINI", List.of(
                new StateDefinition("draft", "Draft", StateKind.DRAFT, TextPolicy.EDITABLE, "Being written."),
                new StateDefinition("review", "Review", StateKind.REVIEW, TextPolicy.EDITABLE, "Complete, under "
                        + "discussion."),
                new StateDefinition("accepted", "Accepted", StateKind.ACCEPTED, TextPolicy.AMENDMENT, "Decided."),
                new StateDefinition("implemented", "Implemented", StateKind.DELIVERED, TextPolicy.AMENDMENT,
                        "Shipped."),
                new StateDefinition("rejected", "Rejected", StateKind.CLOSED, TextPolicy.FROZEN, "Declined."),
                new StateDefinition("withdrawn", "Withdrawn", StateKind.CLOSED, TextPolicy.FROZEN, "Dropped.")),
                transitions,
                List.of(new FieldDefinition("target", "Target", FieldType.TEXT, null, "draft", null),
                        new FieldDefinition("language-level", "Language level", FieldType.TEXT, null, null, null),
                        new FieldDefinition("issues", "Issues", FieldType.TEXT, null, null, null)),
                sections,
                List.of(new GroupDefinition("bonsai", "Bonsai", null),
                        new GroupDefinition("origami", "Origami", null),
                        new GroupDefinition("samurai", "Samurai", null),
                        new GroupDefinition("kanji", "Kanji", null),
                        new GroupDefinition("kabuki", "Kabuki", null),
                        new GroupDefinition("kanna", "Kanna", null),
                        new GroupDefinition("kaizen", "Kaizen", null)));
    }
}
