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


package de.splatgames.aether.proposals.server.proposal.web;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeDiagnostic;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightedCode;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenRole;
import de.splatgames.aether.proposals.server.proposal.content.RetiredContent;
import de.splatgames.aether.proposals.server.proposal.position.Position;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.proposal.workflow.Refusal;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.template.Guards;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TextPolicy;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the proposal API.
 *
 * <p>The class only groups the records; every record is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProposalBodies {

    /**
     * Not to be created: the class only groups records.
     */
    private ProposalBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A new proposal.
     *
     * @param title the title
     * @param group the group key, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewProposal", description = "A new proposal: it starts with a title, and its draft is written "
            + "afterwards.")
    public record NewProposalBody(
            @Schema(description = "The title, one line of 1 to 200 characters.", example = "Typed configuration "
                    + "sections", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String title,
            @Schema(description = "The key of one of the template's groups.", example = "bonsai")
            @Nullable String group) {
    }

    /**
     * A page of proposals.
     *
     * @param items      the proposals on the page, highest number first
     * @param nextCursor the cursor of the next page, or {@code null} on the last page
     * @param next       the link of the next page, or {@code null} on the last page
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProposalPage", description = "A page of proposals, highest number first.")
    public record ProposalPageView(
            @Schema(description = "The proposals on the page.") @NotNull List<SummaryView> items,
            @Schema(description = "The cursor of the next page; null on the last page.", example = "57")
            @Nullable String nextCursor,
            @Schema(description = "The link of the next page; null on the last page.",
                    example = "/api/v1/projects/xini/proposals?limit=50&cursor=57") @Nullable String next) {

        /**
         * Copies the items.
         *
         * @param items      the proposals
         * @param nextCursor the cursor of the next page, or {@code null}
         * @param next       the link of the next page, or {@code null}
         * @throws NullPointerException if {@code items} is or holds {@code null}
         */
        public ProposalPageView {
            items = List.copyOf(items);
        }
    }

    /**
     * A proposal in a list.
     *
     * @param number         the number in the project
     * @param displayNumber  the number as readers see it
     * @param title          the title
     * @param state          the key of the current state
     * @param stateName      its name
     * @param stateKind      its kind
     * @param headRevision   the newest version number, 0 before the first
     * @param stateEnteredAt when the proposal entered its state
     * @param createdAt      when it was created
     * @param createdBy      who created it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProposalSummary", description = "A proposal as lists show it.")
    public record SummaryView(
            @Schema(description = "The number in the project, from 1; never reused.", example = "7") int number,
            @Schema(description = "The number as readers see it.", example = "XIP-0007") @NotNull String displayNumber,
            @Schema(description = "The title of the newest version, or of the draft before the first version.")
            @NotNull String title,
            @Schema(description = "The key of the current state.", example = "review") @NotNull String state,
            @Schema(description = "The name of the current state.", example = "Review") @NotNull String stateName,
            @Schema(description = "What the current state means.") @NotNull StateKind stateKind,
            @Schema(description = "The newest version number, 0 before the first.", example = "3") int headRevision,
            @Schema(description = "When the proposal entered its current state.") @NotNull Instant stateEnteredAt,
            @Schema(description = "When the proposal was created.") @NotNull Instant createdAt,
            @Schema(description = "Who created it.") @NotNull PersonId createdBy) {
    }

    /**
     * A state change the template offers.
     *
     * @param to       the target state's key
     * @param name     its name
     * @param kind     its kind
     * @param who      the roles that may take it
     * @param guards   its rules
     * @param allowed     whether the asker may take it now
     * @param refusals    what stands in the way; empty if allowed
     * @param ask         the roles that may ask for it without taking it
     * @param askAllowed  whether the asker's role and the proposal allow asking for it now, open asks aside
     * @param askRefusals what stands in the way of asking; empty if allowed or if nobody may ask
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TransitionOption", description = "A state change the template offers from the current state, "
            + "judged for the asker as things stand. Rules that need a reason are judged as if one will be given.")
    public record TransitionView(
            @Schema(description = "The target state's key.", example = "accepted") @NotNull String to,
            @Schema(description = "The target state's name.", example = "Accepted") @NotNull String name,
            @Schema(description = "What the target state means.") @NotNull StateKind kind,
            @Schema(description = "The roles that may make the change.") @NotNull Set<TransitionRole> who,
            @Schema(description = "The rules of the change.") @NotNull Guards guards,
            @Schema(description = "Whether the asker may make the change now.") boolean allowed,
            @Schema(description = "What stands in the way, each with what to do.") @NotNull List<Refusal> refusals,
            @Schema(description = "The roles that may ask for the change without making it, so that those who may "
                    + "make it act on it; empty if nobody may ask.") @NotNull Set<TransitionRole> ask,
            @Schema(description = "Whether the asker's role and the proposal allow asking for the change now. It "
                    + "does not look at the open asks: while one for the same change is open, from anyone, a second "
                    + "is refused with ask-open; the proposal's asks show whether one is.")
            boolean askAllowed,
            @Schema(description = "What stands in the way of asking; empty if the asker may ask or nobody may.")
            @NotNull List<Refusal> askRefusals) {
    }

    /**
     * A proposal with what the asker can do with it.
     *
     * @param proposal        the proposal
     * @param authors         its authors
     * @param templateVersion the current template version
     * @param text            the current state's text policy
     * @param roles           the roles the asker holds
     * @param transitions     the state changes the template offers from the current state
     * @param asks            the asks for a state change that are still open
     * @param declined        the asks declined since the proposal last moved and not asked again
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Proposal", description = "A proposal with its authors and the state changes it offers the asker.")
    public record ProposalView(
            @Schema(description = "The proposal.") @NotNull SummaryView proposal,
            @Schema(description = "Its authors, in the order they joined.") @NotNull List<PersonId> authors,
            @Schema(description = "The project's current template version.", example = "1") int templateVersion,
            @Schema(description = "Whether the text can change in the current state.") @NotNull TextPolicy text,
            @Schema(description = "The roles the asker holds for this proposal.") @NotNull Set<TransitionRole> roles,
            @Schema(description = "The state changes from the current state.") @NotNull List<TransitionView>
                    transitions,
            @Schema(description = "The asks for a state change that are still open, oldest first: made since the "
                    + "proposal last moved and not declined. Every reader sees them; a new version leaves them "
                    + "open.") @NotNull List<AskView> asks,
            @Schema(description = "The declines of asks since the proposal last moved, oldest first, each a trail "
                    + "entry of kind ask-declined with the reason; a decline drops out once the same state is asked "
                    + "for again.") @NotNull List<TrailEntry> declined) {
    }

    /**
     * An open ask for a state change, with who it waits for.
     *
     * @param seq        the ask's number in the trail
     * @param at         when it was made
     * @param actor      who asked
     * @param from       the state the proposal was in
     * @param to         the state asked for
     * @param reason     the asker's words, empty if none
     * @param revision   the newest version when it was made, or {@code null}
     * @param waitingFor the people who may make the move: the owner, then the deciders, then the authors, as the
     *                   template names them
     * @param mayDecline whether the reader may decline it, holding a role that may make the move
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Ask", description = "An open ask for a state change: who asked for which state, and who may "
            + "make the move. It ends when the proposal changes state or the ask is declined.")
    public record AskView(
            @Schema(description = "The ask's number in the trail.", example = "4") int seq,
            @Schema(description = "When it was made.") @NotNull Instant at,
            @Schema(description = "Who asked.") @NotNull Actor actor,
            @Schema(description = "The state the proposal was in.", example = "draft") @NotNull String from,
            @Schema(description = "The state asked for.", example = "review") @NotNull String to,
            @Schema(description = "The asker's words; empty if none.") @NotNull String reason,
            @Schema(description = "The newest version when it was made; null before the first.", example = "2")
            @Nullable Integer revision,
            @Schema(description = "The people who may make the move, owner first, then the deciders, then the "
                    + "authors.") @NotNull List<PersonId> waitingFor,
            @Schema(description = "Whether the reader may decline the ask: they could make the move.")
            boolean mayDecline) {
    }

    /**
     * The decline of an ask.
     *
     * @param to     the state that was asked for
     * @param reason why, required
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AskDecline", description = "Declines the open ask for a state change, with the reason the asker "
            + "reads.")
    public record AskDeclineBody(
            @Schema(description = "The state that was asked for.", example = "review") @Nullable String to,
            @Schema(description = "Why the move is not made now; required, at most 20000 characters.",
                    example = "The design section is still empty.") @Nullable String reason) {
    }

    /**
     * The shared draft.
     *
     * @param draftVersion    the save count
     * @param templateVersion the template version the draft is shown for
     * @param title           the title
     * @param group           the group key, or {@code null}
     * @param fields          the field values
     * @param sections        the section texts in Markdown
     * @param code            the checked code blocks of each section that has one, by section key
     * @param retired         text the template retired
     * @param updatedAt       when it was last saved
     * @param updatedBy       who saved it last
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Draft", description = "The shared draft, always in the shape of the current template. A save "
            + "names draftVersion and templateVersion.")
    public record DraftBody(
            @Schema(description = "How many times the draft was saved; a save names it.", example = "4")
            long draftVersion,
            @Schema(description = "The template version the draft is shown for; a save names it.", example = "1")
            int templateVersion,
            @Schema(description = "The title.") @NotNull String title,
            @Schema(description = "The group key.", example = "bonsai") @Nullable String group,
            @Schema(description = "The header field values by field key.") @NotNull Map<String, String> fields,
            @Schema(description = "The section texts in Markdown by section key.") @NotNull Map<String, String>
                    sections,
            @Schema(description = "The colored code blocks of each section that has one, by section key, with the "
                    + "outcome of their check: a block whose example does not parse names its first problem.")
            @NotNull Map<String, List<CodeBlockView>> code,
            @Schema(description = "Text of parts the template retired; read-only, kept so nothing is lost.")
            @NotNull RetiredContent retired,
            @Schema(description = "When the draft was last saved.") @NotNull Instant updatedAt,
            @Schema(description = "Who saved it last.") @NotNull PersonId updatedBy) {
    }

    /**
     * A draft save.
     *
     * @param draftVersion    the save count the change started from
     * @param templateVersion the template version the change was written for
     * @param title           the title
     * @param group           the group key, or {@code null}
     * @param fields          the field values
     * @param sections        the section texts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DraftEdit", description = "The complete editable draft. Title, fields and sections are all "
            + "required, so that a client that leaves one out never clears it by mistake; send an empty object to "
            + "clear all fields or all sections, and leave a key out of it to clear that one.")
    public record DraftEditBody(
            @Schema(description = "The save count the change started from; the save is refused if someone saved "
                    + "since.", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Long draftVersion,
            @Schema(description = "The template version the change was written for; the save is refused if the "
                    + "template moved on.", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Integer templateVersion,
            @Schema(description = "The title, one line of 1 to 200 characters.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String title,
            @Schema(description = "The group key.") @Nullable String group,
            @Schema(description = "The header field values by field key, each one line of at most 2,000 "
                    + "characters.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Map<String, String> fields,
            @Schema(description = "The section texts in Markdown by section key, each at most 200,000 characters.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Map<String, String> sections) {
    }

    /**
     * A publish.
     *
     * @param draftVersion the draft save count the publisher saw
     * @param message      what the version changes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Publish", description = "Publishes the draft as the next version.")
    public record PublishBody(
            @Schema(description = "The draft save count the publisher saw; the publish is refused if someone saved "
                    + "since.", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Long draftVersion,
            @Schema(description = "What the version changes, at most 2,000 characters; required while the state "
                    + "only allows amendments.") @Nullable String message) {
    }

    /**
     * A version in a list.
     *
     * @param number          the version number
     * @param title           its title
     * @param message         what it changes
     * @param author          who published it
     * @param templateVersion the template version it was written for
     * @param createdAt       when it was published
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RevisionSummary", description = "A published version as lists show it.")
    public record RevisionSummaryView(
            @Schema(description = "The version number, from 1.", example = "2") int number,
            @Schema(description = "Its title.") @NotNull String title,
            @Schema(description = "What it changes, in the publisher's words; may be empty. A version an import "
                    + "wrote ends with import:FILE, alone or in parentheses after the words, the same in every "
                    + "language.") @NotNull String message,
            @Schema(description = "Who published it, and whether an agent did it for them.") @NotNull Actor author,
            @Schema(description = "The template version it was written for.", example = "1") int templateVersion,
            @Schema(description = "When it was published.") @NotNull Instant createdAt) {
    }

    /**
     * A header field value of a version.
     *
     * @param key   the field key
     * @param name  the field name
     * @param value the value; empty if not filled
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FieldValue", description = "A header field of a version.")
    public record FieldValue(
            @Schema(description = "The field key.", example = "target") @NotNull String key,
            @Schema(description = "The field name.", example = "Target") @NotNull String name,
            @Schema(description = "The value; empty if not filled.", example = "0.2.0") @NotNull String value) {
    }

    /**
     * A section of a version.
     *
     * @param key      the section key
     * @param title    the section title
     * @param markdown the text
     * @param html     the text rendered to HTML, with raw HTML escaped; {@code null} if it could not be rendered
     * @param code     the colored code blocks of the text, in its order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SectionText", description = "A section of a version.")
    public record SectionText(
            @Schema(description = "The section key.", example = "motivation") @NotNull String key,
            @Schema(description = "The section title.", example = "Motivation") @NotNull String title,
            @Schema(description = "The text in Markdown; empty if not filled.") @NotNull String markdown,
            @Schema(description = "The text as HTML. Raw HTML in the Markdown is escaped and only http, https and "
                    + "mailto links are kept. Absent if the text could not be rendered.") @Nullable String html,
            @Schema(description = "The fenced code blocks of the text in a language the server colors, in the "
                    + "order of the text; empty if there is none or the text could not be rendered.")
            @NotNull List<CodeBlockView> code) {
    }

    /**
     * A fenced code block the server colored and, for a language it checks, checked.
     *
     * @param info    the info string after the opening fence, trimmed
     * @param text    the code, without the line break before the closing fence
     * @param spans   the colored pieces of the code; the text between them is plain
     * @param checked whether the code was checked against its language
     * @param problem the first problem of the check, or {@code null} if the code is valid or was not checked
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CodeBlock", description = "A fenced code block in a language the server colors. Clients show "
            + "the spans as they are; text between spans is plain.")
    public record CodeBlockView(
            @Schema(description = "The info string after the opening fence, trimmed.", example = "xini") @NotNull
            String info,
            @Schema(description = "The code, without the line break before the closing fence.") @NotNull String text,
            @Schema(description = "The colored pieces of the code, in order and without overlaps.") @NotNull
            List<CodeSpanView> spans,
            @Schema(description = "Whether the code was checked against its language. False for a language the "
                    + "server only colors, a block marked invalid, no-check, ignore or fails=..., code too long or a "
                    + "check that did not finish in time.") boolean checked,
            @Schema(description = "The first problem of the check; absent if the code is valid or was not checked.")
            @Nullable CodeProblemView problem) {

        /**
         * Builds the view of a colored block.
         *
         * @param code the colored block
         * @return the view
         */
        @NotNull
        static CodeBlockView of(@NotNull final HighlightedCode code) {
            final List<CodeSpanView> spans = code.segments().stream().filter(span -> span.role() != TokenRole.PLAIN)
                    .map(span -> new CodeSpanView(span.start(), span.end(), span.role().key())).toList();
            final CodeDiagnostic problem = code.problem();
            return new CodeBlockView(code.fence().info(), code.code(), spans, code.checked(), problem == null ? null
                    : new CodeProblemView(problem.line(), problem.column(), problem.code(), problem.message()));
        }
    }

    /**
     * A colored piece of a code block.
     *
     * @param start where the piece begins, in UTF-16 code units from 0
     * @param end   where it ends, exclusive
     * @param role  what the piece is
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CodeSpan", description = "A colored piece of a code block; offsets count UTF-16 code units, as "
            + "JavaScript strings do.")
    public record CodeSpanView(
            @Schema(description = "Where the piece begins, from 0.", example = "0") int start,
            @Schema(description = "Where the piece ends, exclusive.", example = "5") int end,
            @Schema(description = "What the piece is; clients color it with the class tok-ROLE.", allowableValues = {
                "keyword", "string", "number", "comment", "type", "name", "punctuation", "operator", "annotation",
                "error"}) @NotNull String role) {
    }

    /**
     * The first problem the check of a code block found.
     *
     * @param line    the line, from 1
     * @param column  the column, from 1, in characters
     * @param code    the language's code for the problem, or {@code null}
     * @param message what is wrong, as the language's own checker words it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CodeProblem", description = "The first problem the check of a code block found.")
    public record CodeProblemView(
            @Schema(description = "The line, from 1.", example = "3") int line,
            @Schema(description = "The column, from 1, in characters.", example = "1") int column,
            @Schema(description = "The language's code for the problem.", example = "XINI0221") @Nullable String code,
            @Schema(description = "What is wrong, in English, as the language's own checker words it.") @NotNull
            String message) {
    }

    /**
     * A published version.
     *
     * @param number          the version number
     * @param templateVersion the template version it was written for
     * @param title           the title
     * @param group           the group key, or {@code null}
     * @param fields          the header fields in template order
     * @param sections        the sections in template order
     * @param retired         text the template retired
     * @param message         what it changes
     * @param author          who published it
     * @param createdAt       when it was published
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Revision", description = "A published version: an immutable, full snapshot of the text, shown "
            + "with the template version it was written for.")
    public record RevisionView(
            @Schema(description = "The version number, from 1.", example = "2") int number,
            @Schema(description = "The template version it was written for.", example = "1") int templateVersion,
            @Schema(description = "The title.") @NotNull String title,
            @Schema(description = "The group key.", example = "bonsai") @Nullable String group,
            @Schema(description = "The header fields in template order.") @NotNull List<FieldValue> fields,
            @Schema(description = "The sections in template order.") @NotNull List<SectionText> sections,
            @Schema(description = "Text of parts the template had retired.") @NotNull RetiredContent retired,
            @Schema(description = "What it changes, in the publisher's words; may be empty. A version an import "
                    + "wrote ends with import:FILE, alone or in parentheses after the words, the same in every "
                    + "language.") @NotNull String message,
            @Schema(description = "Who published it, and whether an agent did it for them.") @NotNull Actor author,
            @Schema(description = "When it was published.") @NotNull Instant createdAt) {
    }

    /**
     * A state change.
     *
     * @param from   the state the asker saw
     * @param to     the target state
     * @param reason why
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "StateChange", description = "Moves a proposal to another state.")
    public record StateChangeBody(
            @Schema(description = "The key of the state the asker saw; the change is refused if the proposal "
                    + "moved since.", example = "review", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String from,
            @Schema(description = "The key of the target state.", example = "accepted",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String to,
            @Schema(description = "Why, at most 20,000 characters; some changes require it.") @Nullable String reason) {
    }

    /**
     * A position as it counts on a version.
     *
     * @param revision the version it was set on
     * @param carried  whether it was set on an older version than the one asked for
     * @param actor    who holds it, and whether an agent set it for them
     * @param stance   the stance
     * @param setAt    when it was set
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Position", description = "A position as it counts on a version: set on it, or carried over from "
            + "an older version until its holder withdraws it or sets a new one.")
    public record PositionView(
            @Schema(description = "The version the position was set on.", example = "1") int revision,
            @Schema(description = "Whether it was set on an older version and is carried over.") boolean carried,
            @Schema(description = "Who holds it, and whether an agent set it for them.") @NotNull Actor actor,
            @Schema(description = "The stance.") @NotNull Stance stance,
            @Schema(description = "When it was set.") @NotNull Instant setAt) {

        /**
         * Returns the view of a position read for a version.
         *
         * @param position the position
         * @param asOf     the version it was read for
         * @return the view
         */
        @NotNull
        public static PositionView of(@NotNull final Position position, final int asOf) {
            return new PositionView(position.revision(), position.revision() < asOf, position.actor(),
                    position.stance(), position.setAt());
        }
    }

    /**
     * A position.
     *
     * @param stance the stance
     * @param reason why, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PositionChoice", description = "A stance on a version.")
    public record PositionBody(
            @Schema(description = "The stance.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Stance stance,
            @Schema(description = "Why, in Markdown. It is written into the proposal's discussion as a post of the "
                    + "asker and quoted in the news the proposal's authors get. Blank or missing for none.",
                    example = "Too broad for one release.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
            @Nullable String reason) {
    }
}
