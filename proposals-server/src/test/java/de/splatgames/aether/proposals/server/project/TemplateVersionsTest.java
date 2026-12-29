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


package de.splatgames.aether.proposals.server.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.DraftView;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.proposal.XipFixture;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.diff.ChangeStatus;
import de.splatgames.aether.proposals.server.proposal.diff.ProposalDiff;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import de.splatgames.aether.proposals.server.template.change.ChangeKind;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks projects under the XINI template, and how proposals follow when the template gets a new version.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class TemplateVersionsTest {

    /**
     * The owner.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.fromString(
            "00000000-0000-0000-0000-0000000000e1")));

    /**
     * The database of the test server.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Its transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

    /**
     * The services under test.
     */
    private ProposalRig rig;

    /**
     * The XINI project with XIP-0007 published once and in review.
     */
    private Project project;

    /**
     * Creates the project and the proposal.
     */
    @BeforeEach
    void xini() {
        this.rig = new ProposalRig(this.database, this.transactions, new TestClock(Instant.parse(
                "2026-12-17T09:00:00Z")));
        this.project = this.rig.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("xini"), "XINI",
                Visibility.PUBLIC, "XIP", 4, Set.of(), XiniTemplate.definition()));
        final ProposalContent xip = XipFixture.xip7();
        this.rig.proposals.create(OWNER, this.project.key(), xip.title(), xip.group());
        this.rig.proposals.saveDraft(OWNER, this.project.key(), 1, new DraftEdit(1, 1, xip.title(), xip.group(),
                xip.fields(), xip.sections()));
        this.rig.proposals.publish(OWNER, this.project.key(), 1, 2, "");
        this.rig.states.change(OWNER, this.project.key(), 1, "draft", "review", "");
    }

    /**
     * Returns the XINI template with design renamed to specification, prior art retired, and review renamed to
     * discussion.
     *
     * @return the template
     */
    @NotNull
    private static TemplateDefinition next() {
        final TemplateDefinition base = XiniTemplate.definition();
        final List<SectionDefinition> sections = new ArrayList<>();
        for (final SectionDefinition section : base.sections()) {
            if (section.key().equals("prior-art")) {
                continue;
            }
            sections.add(section.key().equals("design") ? new SectionDefinition("specification", "Specification",
                    null, "discussion") : new SectionDefinition(section.key(), section.title(), section.help(),
                    "discussion"));
        }
        final List<StateDefinition> states = base.states().stream().map(state -> state.key().equals("review")
                ? new StateDefinition("discussion", "Discussion", state.kind(), state.text(), null) : state).toList();
        final List<TransitionDefinition> transitions = base.transitions().stream().map(transition ->
                new TransitionDefinition(rename(transition.from()), rename(transition.to()), transition.who(),
                        transition.guards(), transition.ask())).toList();
        return new TemplateDefinition(base.name(), states, transitions, base.fields(), sections, base.groups());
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
     * The changes from the XINI template to {@link #next()}.
     */
    private static final List<TemplateChange> CHANGES = List.of(
            TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "specification"),
            TemplateChange.retire(ChangeKind.RETIRE_SECTION, "prior-art"),
            TemplateChange.rename(ChangeKind.RENAME_STATE, "review", "discussion"));

    @Test
    @DisplayName("XIP numbers are formatted with prefix and width")
    void numbers() {
        assertThat(this.project.formatNumber(7)).isEqualTo("XIP-0007");
        assertThat(this.project.formatNumber(12_345)).isEqualTo("XIP-12345");
    }

    @Test
    @DisplayName("a new version moves the draft's text, keeps retired text, renames the state with a trail entry")
    void evolve() {
        final Project evolved = this.rig.projects.publishTemplate(OWNER, this.project.key(), 1, next(), CHANGES);

        assertThat(evolved.templateVersion()).isEqualTo(2);
        final DraftView draft = this.rig.proposals.draft(OWNER, this.project.key(), 1);
        final ProposalContent xip = XipFixture.xip7();
        assertThat(draft.templateVersion()).isEqualTo(2);
        assertThat(draft.content().section("specification")).isEqualTo(xip.section("design"));
        assertThat(draft.content().sections()).doesNotContainKeys("design", "prior-art");
        assertThat(draft.content().retired().sections()).isEqualTo(Map.of("prior-art", xip.section("prior-art")));
        final Proposal stored = this.rig.proposalRows.find(this.project.id(), 1).orElseThrow();
        assertThat(stored.state()).isEqualTo("discussion");
        final List<TrailEntry> trail = this.rig.trailRows.list(stored.id());
        assertThat(trail.getLast()).satisfies(entry -> {
            assertThat(entry.kind()).isEqualTo(TrailKind.RENAMED);
            assertThat(entry.from()).isEqualTo("review");
            assertThat(entry.to()).isEqualTo("discussion");
            assertThat(entry.templateVersion()).isEqualTo(2);
        });
        assertThat(this.rig.revisionRows.find(stored.id(), 1).orElseThrow().content()).isEqualTo(xip);
    }

    @Test
    @DisplayName("a save written for the old template version is refused once the template moved on")
    void staleTemplate() {
        this.rig.projects.publishTemplate(OWNER, this.project.key(), 1, next(), CHANGES);

        assertThatThrownBy(() -> this.rig.proposals.saveDraft(OWNER, this.project.key(), 1, new DraftEdit(2, 1,
                "T", "origami", Map.of(), Map.of()))).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.TEMPLATE_CHANGED));
    }

    @Test
    @DisplayName("versions written for different template versions compare section by section under the new one")
    void diffAcrossVersions() {
        this.rig.projects.publishTemplate(OWNER, this.project.key(), 1, next(), CHANGES);
        final DraftView draft = this.rig.proposals.draft(OWNER, this.project.key(), 1);
        final String changed = draft.content().section("specification").replaceFirst("receiver", "target");
        final Map<String, String> sections = new TreeMap<>(draft.content().sections());
        sections.put("specification", changed);
        this.rig.proposals.saveDraft(OWNER, this.project.key(), 1, new DraftEdit(draft.draftVersion(), 2,
                draft.content().title(), draft.content().group(), draft.content().fields(), sections));
        this.rig.proposals.publish(OWNER, this.project.key(), 1, draft.draftVersion() + 1, "");

        final ProposalDiff diff = this.rig.proposals.diff(OWNER, this.project.key(), 1, 1, 2);

        assertThat(diff.sections()).filteredOn(section -> section.status() != ChangeStatus.UNCHANGED)
                .singleElement().satisfies(section -> assertThat(section.key()).isEqualTo("specification"));
        assertThat(diff.header()).isEmpty();
    }

    @Test
    @DisplayName("a stale base version, a step that loses text, a dropped state in use and a non-owner are refused")
    void refusals() {
        assertThatThrownBy(() -> this.rig.projects.publishTemplate(OWNER, this.project.key(), 0, next(), CHANGES))
                .isInstanceOfSatisfying(ApiException.class, refusal ->
                        assertThat(refusal.type()).isEqualTo(ProblemType.VERSION_CONFLICT));
        assertThatThrownBy(() -> this.rig.projects.publishTemplate(OWNER, this.project.key(), 1, next(),
                List.of(CHANGES.get(2)))).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.TEMPLATE_INVALID));
        assertThatThrownBy(() -> this.rig.projects.publishTemplate(OWNER, this.project.key(), 1, next(),
                CHANGES.subList(0, 2))).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.STATE_IN_USE));
        assertThatThrownBy(() -> this.rig.projects.publishTemplate(Actor.person(new PersonId(UUID.randomUUID())),
                this.project.key(), 1, next(), CHANGES)).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(this.rig.projectRows.find(this.project.key()).orElseThrow().templateVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("a taken key is refused with its own problem type")
    void keyTaken() {
        assertThatThrownBy(() -> this.rig.projects.create(OWNER, new NewProject(this.project.key(), "Again",
                Visibility.PRIVATE, "XIP", 4, Set.of(), XiniTemplate.definition())))
                .isInstanceOfSatisfying(ApiException.class, refusal ->
                        assertThat(refusal.type()).isEqualTo(ProblemType.PROJECT_KEY_TAKEN));
    }
}
