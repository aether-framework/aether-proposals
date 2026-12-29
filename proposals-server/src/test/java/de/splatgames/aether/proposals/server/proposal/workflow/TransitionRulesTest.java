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


package de.splatgames.aether.proposals.server.proposal.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.XipFixture;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the rules of state changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TransitionRulesTest {

    /**
     * When the proposal entered its state.
     */
    private static final Instant ENTERED = Instant.parse("2026-12-01T10:00:00Z");

    /**
     * Judges a change in the XINI template.
     *
     * @param from   the state
     * @param to     the target
     * @param roles  the roles held
     * @param reason the reason
     * @param head   the newest version
     * @return the verdict
     */
    @NotNull
    private static TransitionVerdict xini(@NotNull final String from,
                                          @NotNull final String to,
                                          @NotNull final Set<TransitionRole> roles,
                                          @Nullable final String reason,
                                          @Nullable final ProposalContent head) {
        return TransitionRules.judge(XiniTemplate.definition(), new TransitionAttempt(from, to, roles, reason, head, 0,
                ENTERED, ENTERED));
    }

    @Test
    @DisplayName("the owner moves a complete XIP from draft to review")
    void allowed() {
        final TransitionVerdict verdict = xini("draft", "review", Set.of(TransitionRole.OWNER), null,
                XipFixture.xip7());

        assertThat(verdict.allowed()).isTrue();
        assertThat(verdict.transition()).isNotNull();
    }

    @Test
    @DisplayName("a change the template does not have is refused with the states that can be reached")
    void noSuchTransition() {
        final TransitionVerdict verdict = xini("draft", "accepted", Set.of(TransitionRole.OWNER), "x",
                XipFixture.xip7());

        assertThat(verdict.refusals()).singleElement().satisfies(refusal -> {
            assertThat(refusal.reason()).isEqualTo(RefusalReason.NO_SUCH_TRANSITION);
            assertThat(refusal.detail()).contains("review", "withdrawn");
        });
    }

    @Test
    @DisplayName("an author who is not the owner may not move a XIP; everybody is a participant only")
    void role() {
        assertThat(xini("draft", "review", Set.of(TransitionRole.AUTHOR), null, XipFixture.xip7()).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.ROLE);
        assertThat(xini("draft", "review", Set.of(), null, XipFixture.xip7()).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.ROLE);
    }

    @Test
    @DisplayName("moving to review needs a published version")
    void noVersion() {
        assertThat(xini("draft", "review", Set.of(TransitionRole.OWNER), null, null).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.NO_VERSION);
    }

    @Test
    @DisplayName("empty required sections are listed by key, in template order")
    void requiredMissing() {
        final ProposalContent full = XipFixture.xip7();
        final ProposalContent partial = new ProposalContent(full.title(), full.group(), full.fields(),
                Map.of("summary", "x", "design", "y"), null);

        assertThat(xini("draft", "review", Set.of(TransitionRole.OWNER), null, partial).refusals())
                .singleElement().satisfies(refusal -> {
                    assertThat(refusal.reason()).isEqualTo(RefusalReason.REQUIRED_MISSING);
                    assertThat(refusal.missing()).containsExactly("motivation", "versioning", "compatibility",
                            "security", "conformance", "alternatives", "prior-art", "open-questions");
                });
    }

    @Test
    @DisplayName("a missing group and a blank required field count as missing")
    void requiredHeader() {
        final ProposalContent full = XipFixture.xip7();
        final ProposalContent headless = new ProposalContent(full.title(), null, Map.of("target", " "),
                full.sections(), null);

        assertThat(xini("draft", "review", Set.of(TransitionRole.OWNER), null, headless).refusals())
                .singleElement().satisfies(refusal -> assertThat(refusal.missing()).containsExactly("group",
                        "target"));
    }

    @Test
    @DisplayName("a decision without a reason is refused; white space is no reason")
    void decisionNote() {
        assertThat(xini("review", "rejected", Set.of(TransitionRole.OWNER), "  ", XipFixture.xip7()).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.DECISION_NOTE);
        assertThat(xini("review", "rejected", Set.of(TransitionRole.OWNER), "Out of scope", XipFixture.xip7())
                .allowed()).isTrue();
    }

    @Test
    @DisplayName("open objections block where the template says so, and every failing rule is reported at once")
    void objectionsAndPeriod() {
        final TemplateDefinition reviewed = Preset.REVIEWED.definition();
        final ProposalContent head = new ProposalContent("T", null, null, Map.of("summary", "a", "motivation", "b",
                "design", "c"), null);
        final TransitionVerdict blocked = TransitionRules.judge(reviewed, new TransitionAttempt("review", "accepted",
                Set.of(TransitionRole.DECIDER), null, head, 2, ENTERED, ENTERED.plus(Duration.ofDays(13))));

        assertThat(blocked.refusals()).extracting(Refusal::reason).containsExactly(RefusalReason.DECISION_NOTE,
                RefusalReason.OPEN_OBJECTIONS, RefusalReason.REVIEW_PERIOD);
    }

    @Test
    @DisplayName("the review period ends exactly after its days of 24 hours")
    void periodBoundary() {
        final TemplateDefinition reviewed = Preset.REVIEWED.definition();
        final ProposalContent head = new ProposalContent("T", null, null, Map.of("summary", "a", "motivation", "b",
                "design", "c"), null);
        final Instant end = ENTERED.plus(Duration.ofDays(14));

        assertThat(TransitionRules.judge(reviewed, new TransitionAttempt("review", "accepted",
                Set.of(TransitionRole.DECIDER), "ok", head, 0, ENTERED, end.minusMillis(1))).allowed()).isFalse();
        assertThat(TransitionRules.judge(reviewed, new TransitionAttempt("review", "accepted",
                Set.of(TransitionRole.DECIDER), "ok", head, 0, ENTERED, end)).allowed()).isTrue();
    }

    /**
     * Judges an ask in the XINI template.
     *
     * @param from  the state
     * @param to    the target
     * @param roles the roles held
     * @param head  the newest version
     * @return the verdict
     */
    @NotNull
    private static TransitionVerdict ask(@NotNull final String from,
                                         @NotNull final String to,
                                         @NotNull final Set<TransitionRole> roles,
                                         @Nullable final ProposalContent head) {
        return TransitionRules.judgeAsk(XiniTemplate.definition(), new TransitionAttempt(from, to, roles, null, head,
                3, ENTERED, ENTERED));
    }

    @Test
    @DisplayName("a refused move tells an author who may ask for it to ask, and tells a mere participant nothing of "
            + "the kind")
    void roleRefusalPointsToAsking() {
        assertThat(xini("draft", "review", Set.of(TransitionRole.AUTHOR), null, XipFixture.xip7()).refusals())
                .singleElement().satisfies(refusal -> assertThat(refusal.detail())
                        .startsWith("Only ").endsWith("; ask them for it instead"));
        assertThat(xini("draft", "review", Set.of(), null, XipFixture.xip7()).refusals())
                .singleElement().satisfies(refusal -> assertThat(refusal.detail()).doesNotContain("ask"));
    }

    @Test
    @DisplayName("an author may ask for the review of a complete XIP, ignoring the guards of the move itself")
    void askAllowed() {
        assertThat(ask("draft", "review", Set.of(TransitionRole.AUTHOR), XipFixture.xip7()).allowed()).isTrue();
    }

    @Test
    @DisplayName("the owner, who makes the move, and a mere participant may not ask for it")
    void askRole() {
        assertThat(ask("draft", "review", Set.of(TransitionRole.OWNER), XipFixture.xip7()).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.ROLE);
        assertThat(ask("draft", "review", Set.of(), XipFixture.xip7()).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.ROLE);
    }

    @Test
    @DisplayName("an ask needs a published version with every part the target requires")
    void askRequired() {
        assertThat(ask("draft", "review", Set.of(TransitionRole.AUTHOR), null).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.NO_VERSION);
        final ProposalContent xip = XipFixture.xip7();
        final ProposalContent empty = new ProposalContent(xip.title(), xip.group(), xip.fields(), Map.of(), null);
        assertThat(ask("draft", "review", Set.of(TransitionRole.AUTHOR), empty).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.REQUIRED_MISSING);
    }

    @Test
    @DisplayName("a move nobody may ask for says who makes it; a missing move is refused as such")
    void askNobody() {
        assertThat(ask("review", "accepted", Set.of(TransitionRole.AUTHOR), XipFixture.xip7()).refusals())
                .singleElement().satisfies(refusal -> {
                    assertThat(refusal.reason()).isEqualTo(RefusalReason.ROLE);
                    assertThat(refusal.detail()).contains("Nobody can ask", "the owner");
                });
        assertThat(ask("draft", "accepted", Set.of(TransitionRole.AUTHOR), XipFixture.xip7()).refusals())
                .extracting(Refusal::reason).containsExactly(RefusalReason.NO_SUCH_TRANSITION);
    }
}
