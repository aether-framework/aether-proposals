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

/**
 * The shapes of the server's API that the browser application reads and sends, written after the server's OpenAPI
 * description at `/api/openapi`. Fields the server may leave out or send as `null` are typed so.
 *
 * @packageDocumentation
 */

/** An account id. */
export type AccountId = string;

/** What a state of a template means, whatever the project calls it. */
export type StateKind = "draft" | "review" | "parked" | "accepted" | "delivered" | "closed";

/** A role a person holds for a proposal. */
export type ProposalRole = "owner" | "author" | "decider" | "participant";

/** A position a person takes on a version. */
export type Stance = "support" | "concern" | "objection";

/**
 * A page of a list: its items and, while more follow, where the next page starts. Every paged list of the API has
 * this shape and takes the cursor back as the query parameter `cursor`.
 */
export interface Page<Item> {
  /** The items on the page. */
  readonly items: readonly Item[];
  /** The cursor of the next page; `null` on the last page. */
  readonly nextCursor: string | null;
  /** The address of the next page, path and query; `null` on the last page. */
  readonly next: string | null;
}

/** Who did something, and whether an agent did it for them. */
export interface Actor {
  /** The person's account id. */
  readonly person: AccountId;
  /** Whether the person or an agent on their behalf acted. */
  readonly kind: "person" | "agent";
  /** The agent's name, or `null`. */
  readonly agent?: string | null;
  /** The id of the agent token the agent presented, or `null` for a person or when it is not known. */
  readonly token?: string | null;
}

/** The signed-in account. */
export interface Account {
  /** The account's id. */
  readonly id: AccountId;
  /** The username, lower case. */
  readonly username: string;
  /** The name shown to others. */
  readonly displayName: string;
  /** The role on the instance. */
  readonly role: "ADMINISTRATOR" | "MEMBER";
  /** What the account must set up before it may do anything else. */
  readonly required?: readonly string[];
}

/** The second step a sign-in waits for. */
export interface SignInStep {
  /** The second factors the account can use. */
  readonly methods: readonly ("totp" | "recovery-code" | "passkey")[];
  /** The account's username. */
  readonly username: string;
  /** The account's display name. */
  readonly displayName: string;
  /** Until when the second factor is accepted, as an ISO date and time. */
  readonly expiresAt: string;
}

/** The state of the browser's session: signed in, halfway through a sign-in, or signed out. */
export type Session =
  | { readonly status: "signed-in"; readonly account: Account }
  | { readonly status: "second-step"; readonly step: SignInStep }
  | { readonly status: "signed-out" };

/** A project. */
export interface Project {
  /** The key in addresses. */
  readonly key: string;
  /** The name readers see. */
  readonly name: string;
  /** Who can read the project. */
  readonly visibility: "public" | "private";
  /** What proposal numbers start with. */
  readonly numberPrefix: string;
  /** How many digits a proposal number shows at least; left out by older servers. */
  readonly numberWidth?: number;
  /** Who owns the project. */
  readonly owner: AccountId;
  /** Who decides on proposals. */
  readonly deciders: readonly AccountId[];
  /** The current template version. */
  readonly templateVersion: number;
  /** Whether the asker may start a proposal in the project; absent in answers of older servers. */
  readonly mayCreateProposal?: boolean;
}

/** A project as the list of projects shows it. */
export interface ListedProject {
  /** The key in addresses. */
  readonly key: string;
  /** The name readers see. */
  readonly name: string;
  /** What the project is about, or `null` if it has no description. */
  readonly description: string | null;
  /** Who can read the project. */
  readonly visibility: "public" | "private";
  /** How many proposals are still undecided: not accepted, delivered or closed, drafts included. */
  readonly openProposals: number;
  /** How many proposals are in review. */
  readonly inReview: number;
}

/** A page of the list of projects, ordered by key. */
export interface ProjectPage extends Page<ListedProject> {
  /** Whether the asker may start a project; absent in answers of older servers, which counts as no. */
  readonly mayCreateProject?: boolean;
}

/** The name of a person who acted in a project, as every reader of the project may see it. */
export interface PersonName {
  /** The person's id, as entries name it. */
  readonly id: AccountId;
  /** The username, unique on the server. */
  readonly username: string;
  /** The name the person chose to be shown by. */
  readonly displayName: string;
}

/** A state of a template. */
export interface StateDefinition {
  /** The state's key. */
  readonly key: string;
  /** Its name, in the project's words. */
  readonly name: string;
  /** What it means. */
  readonly kind: StateKind;
}

/** A section of a template. */
export interface SectionDefinition {
  /** The section's key. */
  readonly key: string;
  /** Its title. */
  readonly title: string;
  /** What belongs in it, for those who write it; absent or `null` when the template says nothing. */
  readonly help?: string | null;
  /** The first state the section must be filled in, or `null` when it may stay empty. */
  readonly requiredFrom?: string | null;
}

/** A header field of a template, such as the target version. */
export interface FieldDefinition {
  /** The field's key, as proposals' fields name it. */
  readonly key: string;
  /** The field's name in the project's words. */
  readonly name: string;
  /** What the field holds, such as `text` or `date`. */
  readonly type: string;
  /** The values a `choice` field offers; empty for other types. */
  readonly choices?: readonly string[];
  /** The first state the field must be filled in, or `null` when it may stay empty. */
  readonly requiredFrom?: string | null;
  /** What belongs in it, for those who fill it; absent or `null` when the template says nothing. */
  readonly help?: string | null;
}

/** A group of a template, such as a topic proposals belong to. */
export interface GroupDefinition {
  /** The group's key. */
  readonly key: string;
  /** Its name. */
  readonly name: string;
}

/** The parts of a project's template the pages read. */
export interface TemplateDefinition {
  /** The template's name. */
  readonly name: string;
  /** The states, in order. */
  readonly states: readonly StateDefinition[];
  /** The sections, in order. */
  readonly sections: readonly SectionDefinition[];
  /** The groups. */
  readonly groups: readonly GroupDefinition[];
  /** The header fields, in order; absent in answers of servers that do not send them. */
  readonly fields?: readonly FieldDefinition[];
  /** The state changes the template allows; absent in older recordings. */
  readonly transitions?: readonly TransitionDefinition[];
}

/** A state change a template allows. */
export interface TransitionDefinition {
  /** The state it starts from. */
  readonly from: string;
  /** The state it leads to. */
  readonly to: string;
  /** The roles that may make it. */
  readonly who: readonly ("author" | "decider" | "owner" | "participant")[];
  /** What the move checks; absent or `null` where the server did not send it. */
  readonly guards?: {
    /** Whether the newest version must have every part the target state requires. */
    readonly requiredFilled?: boolean;
  } | null;
  /** The roles that may ask for it without making it; absent where nobody may ask. */
  readonly ask?: readonly ("author" | "decider" | "owner" | "participant")[];
}

/** A version of a project's template. */
export interface TemplateVersion {
  /** The version number. */
  readonly version: number;
  /** The definition. */
  readonly definition: TemplateDefinition;
}

/** A proposal as lists show it. */
export interface ProposalSummary {
  /** The number in the project, from 1. */
  readonly number: number;
  /** The number as readers see it, for example `XIP-0004`. */
  readonly displayNumber: string;
  /** The title of the newest version. */
  readonly title: string;
  /** The key of the current state. */
  readonly state: string;
  /** The name of the current state. */
  readonly stateName: string;
  /** What the current state means. */
  readonly stateKind: StateKind;
  /** The newest version number, 0 before the first. */
  readonly headRevision: number;
  /** When the proposal entered its current state. */
  readonly stateEnteredAt: string;
  /** When the proposal was created. */
  readonly createdAt: string;
}

/** What stands in the way of a state change. */
export interface Refusal {
  /** Why. */
  readonly reason: "no-such-transition" | "role" | "no-version" | "required-missing" | "decision-note" | "open-objections" | "review-period";
  /** The words of the reason. */
  readonly detail?: string | null;
  /** The parts still missing, for `required-missing`. */
  readonly missing?: readonly string[] | null;
}

/** A state change open from the current state. */
export interface TransitionOption {
  /** The target state's key. */
  readonly to: string;
  /** The target state's name. */
  readonly name: string;
  /** What the target state means. */
  readonly kind: StateKind;
  /** The roles that may make the change; absent in older recordings. */
  readonly who?: readonly ("author" | "decider" | "owner" | "participant")[];
  /** The rules of the change. */
  readonly guards: {
    /** Whether the newest version must have every part the target state requires. */
    readonly requiredFilled: boolean;
    /** Whether the person must write a reason. */
    readonly decisionNote: boolean;
    /** Whether nobody may hold an objection on the newest version. */
    readonly noOpenObjections: boolean;
    /** How many whole days the proposal must have been in its current state; absent or 0 for no minimum. */
    readonly minimumReviewDays?: number;
  };
  /** Whether the asker may make the change now. */
  readonly allowed: boolean;
  /** What stands in the way. */
  readonly refusals: readonly Refusal[];
  /** The roles that may ask for the change without making it; empty if nobody may ask. */
  readonly ask?: readonly string[];
  /** Whether the asker may ask for the change now. */
  readonly askAllowed?: boolean;
  /** What stands in the way of asking. */
  readonly askRefusals?: readonly Refusal[];
}

/** One proposal with what the asker may do with it. */
export interface Proposal {
  /** The proposal. */
  readonly proposal: ProposalSummary;
  /** Its authors. */
  readonly authors: readonly AccountId[];
  /** The roles the asker holds. */
  readonly roles: readonly ProposalRole[];
  /** The state changes from the current state. */
  readonly transitions: readonly TransitionOption[];
  /** Whether the text can change in the current state; absent in older recordings. */
  readonly text?: TextPolicy;
  /** The template version the proposal follows; absent in older recordings. */
  readonly templateVersion?: number;
  /** The asks for a state change still open, oldest first; absent in older recordings. */
  readonly asks?: readonly Ask[];
  /** The declines of asks since the proposal last moved, each a trail entry of kind `ask-declined`; absent in older recordings. */
  readonly declined?: readonly TrailEntry[];
}

/** An open ask for a state change: who asked for which state, and who may make the move. */
export interface Ask {
  /** Its number in the trail. */
  readonly seq: number;
  /** When it was made. */
  readonly at: string;
  /** Who asked. */
  readonly actor: Actor;
  /** The state the proposal was in. */
  readonly from: string;
  /** The state asked for. */
  readonly to: string;
  /** The asker's words; empty if none. */
  readonly reason: string;
  /** The newest version when it was made, or `null`. */
  readonly revision?: number | null;
  /** The people who may make the move: the owner, then the deciders, then the authors. */
  readonly waitingFor: readonly AccountId[];
  /** Whether the person looking may decline it. */
  readonly mayDecline: boolean;
}

/** The decline of an open ask. */
export interface AskDecline {
  /** The state that was asked for. */
  readonly to: string;
  /** Why the move is not made now. */
  readonly reason: string;
}

/**
 * Whether a proposal's text can change in its current state.
 *
 * - `editable`: the authors edit the draft and publish new versions freely.
 * - `amendment`: every new version must say in its message what it changes.
 * - `frozen`: the text is final.
 */
export type TextPolicy = "editable" | "amendment" | "frozen";

/** A header field's value in a version. */
export interface FieldValue {
  /** The field key. */
  readonly key: string;
  /** The field name. */
  readonly name: string;
  /** The value; empty if not filled. */
  readonly value: string;
}

/** A section's text in a version. */
export interface SectionText {
  /** The section key. */
  readonly key: string;
  /** The section title. */
  readonly title: string;
  /** The text in Markdown; empty if not filled. */
  readonly markdown: string;
  /** The fenced code blocks of the text in order, colored by the server; absent from older recordings. */
  readonly code?: readonly CodeBlock[];
}

/** The role of a colored piece of code; the client draws it with the class `tok-ROLE`. */
export type CodeRole =
  | "keyword"
  | "string"
  | "number"
  | "comment"
  | "type"
  | "name"
  | "punctuation"
  | "operator"
  | "annotation"
  | "error";

/** A colored piece of a code block; offsets count UTF-16 code units, as JavaScript strings do. */
export interface CodeSpan {
  /** Where the piece begins, from 0. */
  readonly start: number;
  /** Where the piece ends, exclusive. */
  readonly end: number;
  /** What the piece is. */
  readonly role: CodeRole;
}

/** The first problem the server found when it checked a code block against its language. */
export interface CodeProblem {
  /** The line in the block, from 1. */
  readonly line: number;
  /** The column in the line, from 1, in characters. */
  readonly column: number;
  /** The language's code for the problem, such as `XINI0221`, or `null`. */
  readonly code: string | null;
  /** The problem in plain words, from the language's own checker. */
  readonly message: string;
}

/** A fenced code block of a text as the server colored and checked it. */
export interface CodeBlock {
  /** The info string after the opening fence, trimmed, such as `xini` or `xini no-check`. */
  readonly info: string;
  /** The code, without the line break before the closing fence. */
  readonly text: string;
  /** The colored pieces, in order and without overlaps; text between them is plain. */
  readonly spans: readonly CodeSpan[];
  /** Whether the code was checked against its language. */
  readonly checked: boolean;
  /** The first problem of the check; absent or `null` if the code is valid or was not checked. */
  readonly problem?: CodeProblem | null;
}

/** A published version of a proposal. */
export interface Revision {
  /** The version number, from 1. */
  readonly number: number;
  /** The title. */
  readonly title: string;
  /** The group key. */
  readonly group: string;
  /** The header fields in template order. */
  readonly fields: readonly FieldValue[];
  /** The sections in template order. */
  readonly sections: readonly SectionText[];
  /** Who published it. */
  readonly author: Actor;
  /** When it was published. */
  readonly createdAt: string;
}

/** A version in the list of versions. */
export interface RevisionSummary {
  /** The version number. */
  readonly number: number;
  /** Its title. */
  readonly title: string;
  /** What it changes; may be empty. */
  readonly message: string;
  /** Who published it; absent in older recordings. */
  readonly author?: Actor;
  /** When it was published. */
  readonly createdAt: string;
}

/** How one section differs between two versions. */
export interface SectionDiff {
  /** The section key. */
  readonly key: string;
  /** The section title. */
  readonly title: string;
  /** What happened to it. */
  readonly status: ChangeStatus;
  /** The changed paragraphs, in order; absent in older recordings. */
  readonly blocks?: readonly BlockChange[];
}

/** What happened to a part between two versions. */
export type ChangeStatus = "unchanged" | "added" | "removed" | "changed";

/** A piece of text that stayed, came in or went away. */
export interface DiffSegment {
  /** Whether the piece stayed (`equal`), came in (`insert`) or went away (`delete`). */
  readonly kind: "equal" | "insert" | "delete";
  /** The text of the piece. */
  readonly text: string;
}

/** One paragraph of a section that differs between two versions. */
export interface BlockChange {
  /** What happened to the paragraph. */
  readonly status: ChangeStatus;
  /** The paragraph in the older version; empty if it came in. */
  readonly before: string;
  /** The paragraph in the newer version; empty if it went away. */
  readonly after: string;
  /** The pieces of the paragraph, word by word. */
  readonly segments: readonly DiffSegment[];
}

/** A header field whose value differs between two versions. */
export interface FieldDiff {
  /** The field key. */
  readonly key: string;
  /** The field name. */
  readonly name: string;
  /** The value in the older version. */
  readonly before: string;
  /** The value in the newer version. */
  readonly after: string;
}

/** What changed between two versions. */
export interface ProposalDiff {
  /** The older version. */
  readonly from: number;
  /** The newer version. */
  readonly to: number;
  /** Per section, what changed. */
  readonly sections: readonly SectionDiff[];
  /** The header fields that changed; absent in older recordings. */
  readonly header?: readonly FieldDiff[];
}

/** The shared draft of a proposal: the text its authors work on before they publish it as a version. */
export interface Draft {
  /** How often the draft was saved; a save must name it, so no save overwrites another unseen. */
  readonly draftVersion: number;
  /** The template version the draft follows. */
  readonly templateVersion: number;
  /** The title. */
  readonly title: string;
  /** The group key, or `null`. */
  readonly group: string | null;
  /** The header field values by field key. */
  readonly fields: Readonly<Record<string, string>>;
  /** The section texts in Markdown by section key. */
  readonly sections: Readonly<Record<string, string>>;
  /** The fenced code blocks of each section, colored and checked by the server. */
  readonly code?: Readonly<Record<string, readonly CodeBlock[]>>;
  /** When the draft was last saved. */
  readonly updatedAt: string;
  /** Who saved it last. */
  readonly updatedBy: AccountId;
}

/** A complete save of a draft: the server replaces the whole text, so nothing missing here survives. */
export interface DraftEdit {
  /** The save count the editor started from. */
  readonly draftVersion: number;
  /** The template version the editor started from. */
  readonly templateVersion: number;
  /** The title. */
  readonly title: string;
  /** The group key, or `null`. */
  readonly group: string | null;
  /** Every header field value by field key. */
  readonly fields: Readonly<Record<string, string>>;
  /** Every section text by section key. */
  readonly sections: Readonly<Record<string, string>>;
}

/** A Markdown text as the server renders it, with its code blocks colored and checked. */
export interface Preview {
  /** The rendered, sanitized HTML. */
  readonly html: string;
  /** The fenced code blocks in order. */
  readonly code: readonly CodeBlock[];
}

/** A position held on a version. */
export interface Position {
  /** The version it was set on. */
  readonly revision: number;
  /** Whether it was set on an older version and is carried over. */
  readonly carried: boolean;
  /** Who holds it. */
  readonly actor: Actor;
  /** The stance. */
  readonly stance: Stance;
}

/** Where quoted words stand in the newest version. */
export interface AnchorPosition {
  /** Whether the words are unchanged, moved, changed, or no longer there. */
  readonly status: "unchanged" | "moved" | "changed" | "outdated";
  /** The newest version. */
  readonly revision: number;
  /** The section they stand in now, or `null`. */
  readonly section?: string | null;
  /** The words as the newest version holds them, or `null` when they are gone. */
  readonly text?: string | null;
  /** The version in which they were last found, or `null`. */
  readonly foundIn?: number | null;
  /** The version in which they went missing, or `null`. */
  readonly outdatedIn?: number | null;
}

/** A passage a post quotes. */
export interface Quote {
  /** The key of the section quoted. */
  readonly section: string;
  /** The version quoted. */
  readonly revision: number;
  /** The quoted words as that version held them. */
  readonly text: string;
  /** Where they stand in the newest version, or `null`. */
  readonly position?: AnchorPosition | null;
}

/** An earlier post a post quotes, and how that post stands now. */
export interface QuotedPost {
  /** The number of the quoted post. */
  readonly seq: number;
  /** Who wrote the quoted post. */
  readonly author: AccountId;
  /** The wording of the quoted post the words were taken from. */
  readonly version: number;
  /** The quoted words as they were taken; `null` when the quoted post is hidden and the asker may not read it. */
  readonly excerpt?: string | null;
  /** Whether the quoted post was edited since. */
  readonly changed: boolean;
  /** Whether a moderator hid the quoted post. */
  readonly hidden: boolean;
}

/** The words a reply answers, as they stood when the reply was written; an edit of the answered post leaves them. */
export interface RepliedWording {
  /** The wording of the answered post the reply answers. */
  readonly version: number;
  /** The start of that wording; `null` when the answered post is hidden and the asker may not read it. */
  readonly excerpt?: string | null;
  /** Whether the answered post was edited since. */
  readonly changed: boolean;
  /** Whether a moderator hid the answered post. */
  readonly hidden: boolean;
}

/** A concern a post raises. */
export interface Concern {
  /** Whether it is open, resolved, or overruled by a decision. */
  readonly state: "open" | "resolved" | "overruled";
  /** The note it was settled with. */
  readonly note?: string | null;
  /** The version that settled it, or `null`. */
  readonly revision?: number | null;
  /** When it was settled, or `null` while it is open. */
  readonly at?: string | null;
  /** Who settled it, or `null` while it is open. */
  readonly by?: Actor | null;
  /** The post of the decision that overruled it, or `null`. */
  readonly decision?: number | null;
}

/** That an author marked a post as answered in a version. */
export interface Addressed {
  /** The version that answers it. */
  readonly revision: number;
  /** What the author said about it. */
  readonly note: string;
  /** Who marked it. */
  readonly by: Actor;
  /** When. */
  readonly at: string;
}

/** That a moderator hid a post. */
export interface Hidden {
  /** When. */
  readonly at: string;
  /** Who hid it. */
  readonly by: Actor;
  /** Why. */
  readonly reason: string;
}

/** One wording of a post. */
export interface PostVersion {
  /** The wording's number, 1 for the first. */
  readonly version: number;
  /** The words as Markdown. */
  readonly body: string;
  /** When it was written. */
  readonly at: string;
  /** Who wrote it. */
  readonly actor: Actor;
}

/** Every wording of a post, oldest first, none ever lost. */
export interface PostHistory {
  /** The post. */
  readonly post: Post;
  /** Every wording, oldest first. */
  readonly versions: readonly PostVersion[];
}

/** A post of a discussion. */
export interface Post {
  /** Its number within the discussion. */
  readonly seq: number;
  /** A comment, the announcement of a review round, or a decision. */
  readonly kind: "comment" | "review" | "decision";
  /** The top-level post it answers, or `null`. */
  readonly replyTo?: number | null;
  /** Who wrote it. */
  readonly author: Actor;
  /** The newest wording as Markdown; `null` for a hidden post the asker may not read. */
  readonly body: string | null;
  /** When it was written. */
  readonly createdAt: string;
  /** The number of the newest wording; 1 until the author edits it. */
  readonly version?: number;
  /** When the author last edited it, or `null`. */
  readonly editedAt?: string | null;
  /** The passage it quotes, or `null`. */
  readonly quote?: Quote | null;
  /** The concern it raises, or `null`. */
  readonly concern?: Concern | null;
  /** That a moderator hid it, or `null`. */
  readonly hidden?: Hidden | null;
  /** That an author marked it as answered in a version, or `null`. */
  readonly addressed?: Addressed | null;
  /** Whether it was written after the discussion was decided. */
  readonly afterDecision?: boolean;
  /** How many replies it has. */
  readonly replies: number;
  /** The earlier post it quotes, or `null`. */
  readonly quotedPost?: QuotedPost | null;
  /** The words it answers as they stood when it was written, for a reply; `null` for a top-level post. */
  readonly replied?: RepliedWording | null;
}

/** A concern or objection a person held when the state changed. */
export interface HeldPosition {
  /** Who held it. */
  readonly person: AccountId;
  /** The stance. */
  readonly stance: Stance;
  /** The version it was taken on. */
  readonly revision: number;
}

/** One line of a proposal's trail: a change of state, or a request for one. */
export interface TrailEntry {
  /** Its number in the trail. */
  readonly seq: number;
  /** A change of state, or a request for one. */
  readonly kind: string;
  /** When. */
  readonly at: string;
  /** Who. */
  readonly actor: Actor;
  /** The state before, or `null`. */
  readonly from?: string | null;
  /** The state after. */
  readonly to: string;
  /** Why. */
  readonly reason: string;
  /** The version it happened on, or `null`. */
  readonly revision?: number | null;
  /** The template version its state keys belong to; absent in older recordings. */
  readonly templateVersion?: number;
  /** The concerns and objections held at that moment. */
  readonly openPositions?: readonly HeldPosition[];
  /** Whether the reason is withheld from the asker because a moderator hid the post of its decision; absent in older recordings. */
  readonly reasonHidden?: boolean;
}

/** A change of state, or a request for one. */
export interface StateChange {
  /** The state the asker saw. */
  readonly from: string;
  /** The target state. */
  readonly to: string;
  /** Why. */
  readonly reason: string;
}

/** One answer of a decision: to a concern post, or to a person's concern or objection. */
export interface DecisionAnswerInput {
  /** The concern post it answers. */
  readonly post?: number;
  /** The person whose position it answers. */
  readonly person?: AccountId;
  /** The answer. */
  readonly answer: string;
}

/** A decision to make. */
export interface DecisionInput {
  /** The state the decider saw. */
  readonly from: string;
  /** The decided state. */
  readonly to: string;
  /** The version decided on. */
  readonly revision: number;
  /** Why, for the record. */
  readonly reason: string;
  /** The answers to the open concerns and held positions. */
  readonly answers: readonly DecisionAnswerInput[];
}

/** One recorded answer of a decision. */
export interface DecisionAnswer {
  /** The concern post it answers, or `null`. */
  readonly post?: number | null;
  /** The person whose position it answers, or `null`. */
  readonly person?: AccountId | null;
  /** The stance it answers, or `null`. */
  readonly stance?: Stance | null;
  /** The answer. */
  readonly answer: string;
}

/** A decision as it was recorded. */
export interface DecisionView {
  /** The decision post. */
  readonly post: number;
  /** The number of the trail entry of its state change; absent in older recordings. */
  readonly trailSeq?: number;
  /** When it was made. */
  readonly decidedAt: string;
  /** Who made it. */
  readonly decidedBy: Actor;
  /** The state before. */
  readonly from: string;
  /** The decided state. */
  readonly to: string;
  /** The version decided on. */
  readonly revision: number;
  /** The outcome's name. */
  readonly outcome?: string;
  /** Why; `null` when it is hidden from the asker. */
  readonly reason?: string | null;
  /** The answers. */
  readonly answers: readonly DecisionAnswer[];
}

/** The newest version of a proposal the asker has seen. */
export interface SeenVersion {
  /** The version's number; 0 when the asker never saw one. */
  readonly version: number;
}

/** What the asker has read of a discussion. */
export interface ReadMarker {
  /** The number of the last post read. */
  readonly lastReadSeq: number;
  /** How many visible posts by others follow it. */
  readonly unreadCount: number;
  /** The first of them, or `null`. */
  readonly firstUnreadSeq?: number | null;
  /** The number of the newest post. */
  readonly lastSeq: number;
}

/** A review round. */
export interface ReviewRound {
  /** Its number. */
  readonly round: number;
  /**
   * The number of its announcement post, or `null` for a round that opened with the review state and carries none.
   */
  readonly post?: number | null;
  /** The version under review, or `null` when the proposal has no version yet. */
  readonly revision?: number | null;
  /** When it opened. */
  readonly openedAt?: string;
  /** Who opened it, and the agent that did it for them. */
  readonly openedBy: Actor;
  /** Its last day, as an ISO date. */
  readonly endsOn: string;
  /**
   * The moment the minimum review time runs out, extensions counted, or `null` when the state has no minimum time or
   * the round is over.
   */
  readonly endsAt?: string | null;
  /** Whether it is over. */
  readonly closed: boolean;
  /** The extensions of its end, oldest first. */
  readonly extensions?: readonly ReviewExtension[];
}

/** An extension of a review round's end. */
export interface ReviewExtension {
  /** Its number within the round. */
  readonly seq: number;
  /** The last day before, as an ISO date. */
  readonly oldEndsOn: string;
  /** The new last day, as an ISO date. */
  readonly newEndsOn: string;
  /** When. */
  readonly at: string;
  /** Who extended it. */
  readonly actor: Actor;
  /** Why. */
  readonly reason: string;
}

/** A decision on a proposal. */
export interface Decision {
  /** The number of the decision post. */
  readonly post: number;
  /** When. */
  readonly decidedAt: string;
  /** Who decided. */
  readonly decidedBy: Actor;
  /** The state after. */
  readonly to: string;
  /** The version decided on. */
  readonly revision: number;
  /** Why; `null` when a moderator hid the decision and the reader may not read hidden posts. */
  readonly reason: string | null;
  /** Whether a moderator hid the decision post. */
  readonly hidden: boolean;
}

/** A discussion: a topic or the discussion of a proposal. */
export interface Discussion {
  /** The number, shared by topics and proposal discussions. */
  readonly number: number;
  /** A general topic or the discussion of a proposal; left out by older servers. */
  readonly kind?: "topic" | "proposal";
  /** The topic's title; `null` for a proposal discussion. */
  readonly title?: string | null;
  /** The proposal's number; `null` for a topic. */
  readonly proposal?: number | null;
  /** The proposal a topic became; `null` if none. */
  readonly promotedTo?: number | null;
  /** The topic a proposal discussion grew out of; `null` if none. */
  readonly origin?: number | null;
  /** How a topic was resolved; `null` while it is open. */
  readonly resolution?: TopicResolution | null;
  /** When it was opened. */
  readonly createdAt?: string;
  /** Who opened it. */
  readonly createdBy?: Actor;
  /** Whether it takes posts. */
  readonly phase: "open" | "decided" | "closed";
  /** The number of the newest post. */
  readonly lastSeq: number;
  /**
   * Whether the asking person may post here now: signed in, not added to the project only as a reader, and the
   * discussion not closed; left out by older servers.
   */
  readonly mayPost?: boolean;
  /** Whether the asking person may resolve this topic or open it again; always `false` for a proposal discussion. */
  readonly mayResolve?: boolean;
  /**
   * Whether the asking person may turn this topic into a proposal now: allowed to resolve it, allowed to create
   * proposals, and not promoted yet.
   */
  readonly mayPromote?: boolean;
  /** Whether the asking person moderates the discussion: hides posts and shows hidden ones again. */
  readonly mayModerate?: boolean;
  /** The review rounds, oldest first. */
  readonly reviews: readonly ReviewRound[];
  /** The decisions, oldest first. */
  readonly decisions: readonly Decision[];
  /** What the asker has read, or `null` without a sign-in. */
  readonly read?: ReadMarker | null;
}

/** How a topic was resolved. */
export interface TopicResolution {
  /** When. */
  readonly at: string;
  /** Who resolved it, and whether an agent did it for them. */
  readonly by: Actor;
  /** The closing line; may be empty. */
  readonly note: string;
}

/** The proposal a topic became, and the topic now linked to it. */
export interface Promoted {
  /** The number of the new proposal. */
  readonly proposal: number;
  /** The topic, which takes no new posts now. */
  readonly topic: Discussion;
}

/** A page of a project's general topics. */
export interface TopicPage extends Page<Discussion> {
  /** Whether the asker may open a topic in the project; left out by older servers. */
  readonly mayOpen?: boolean;
}

/** Which topics a list shows. */
export interface TopicQuery {
  /** Words the title or a post that is not hidden contains; blank for every topic. */
  readonly q?: string;
  /** `true` for resolved topics only, `false` for open ones only; absent for both. */
  readonly resolved?: boolean;
}

/** A new post. */
export interface NewPost {
  /** The words, as Markdown. */
  readonly body: string;
  /** The post it answers. */
  readonly replyTo?: number;
  /** The passage it quotes. */
  readonly quote?: { readonly section: string; readonly revision: number; readonly text: string };
  /** Whether it raises a concern. */
  readonly concern?: boolean;
  /** The earlier post it quotes: the whole post, or the picked words of its newest wording. */
  readonly quotedPost?: { readonly seq: number; readonly excerpt?: string };
}

/** An account as the administration lists it. */
export interface AccountSummary {
  /** The account's id. */
  readonly id: AccountId;
  /** The username. */
  readonly username: string;
  /** The name shown to others. */
  readonly displayName: string;
}

/** Where a stretch of found text starts and ends, in UTF-16 code units of the text it belongs to. */
export interface Mark {
  /** The first unit of the stretch. */
  readonly start: number;
  /** The unit after its last. */
  readonly end: number;
}

/** A stretch of a proposal's text around the first place a search found. */
export interface Snippet {
  /** The stretch as plain text, with an ellipsis where it was cut. */
  readonly text: string;
  /** Where the searched words stand in {@link Snippet.text}. */
  readonly marks: readonly Mark[];
  /** The stretch as escaped HTML with `<mark>` around the found words. */
  readonly html: string;
}

/** Why a proposal is in a search's results. */
export type SearchMatch = "number" | "number-prefix" | "text" | "filters";

/** One proposal a search found. */
export interface SearchHit {
  /** The number in the project. */
  readonly number: number;
  /** The number as readers see it, for example `XIP-0004`. */
  readonly displayNumber: string;
  /** The published title. */
  readonly title: string;
  /** Where the searched words stand in the title. */
  readonly titleMarks: readonly Mark[];
  /** The key of the current state. */
  readonly state: string;
  /** The state's name. */
  readonly stateName: string;
  /** What the state means. */
  readonly stateKind: StateKind;
  /** The key of the group, or `null`. */
  readonly group?: string | null;
  /** The group's name, or `null`. */
  readonly groupName?: string | null;
  /** The header fields by key, such as `target`. */
  readonly fields: Readonly<Record<string, string>>;
  /** The authors in the order they joined. */
  readonly authors: readonly AccountId[];
  /** When anything last happened to the proposal. */
  readonly activityAt: string;
  /** When it was decided, or `null` while it is open. */
  readonly decidedAt?: string | null;
  /** When it entered its current state. */
  readonly stateEnteredAt: string;
  /** The start of its first section as plain text, empty if it has none. */
  readonly lead: string;
  /** Where the searched words occur in its text, or `null` when they matched only the title or a field. */
  readonly snippet?: Snippet | null;
  /** Why it was found. */
  readonly match: SearchMatch;
  /** How its discussion stands; older servers leave it out. */
  readonly talk?: SearchTalk;
}

/** How the discussion of a found proposal stands; hidden posts are not counted. */
export interface SearchTalk {
  /** How many visible posts it holds. */
  readonly posts: number;
  /** How many posts raise a concern that is still open. */
  readonly openConcerns: number;
  /** How many posts by others came after the reader last read it; `null` for a reader who is not signed in. */
  readonly unread: number | null;
}

/** One part of a search as the server understood it. */
export interface Understood {
  /** What kind of part it is. */
  readonly kind: "word" | "phrase" | "number" | "range" | "filter" | "sort";
  /** The filter key, such as `is`; for the other kinds the kind itself. */
  readonly key: string;
  /** What it means, resolved for people: a state's name, a group's name, a number as readers see it, a word. */
  readonly value: string;
  /** Whether the part excludes what it names. */
  readonly negated: boolean;
}

/** A page of a search's results, best first. */
export interface SearchPage extends Page<SearchHit> {
  /** How many proposals match in all. */
  readonly total: number;
  /** How the search was understood, part by part. */
  readonly understood: readonly Understood[];
}

/** How many proposals one search finds, or why it cannot run. */
export interface SearchCount {
  /** The search as asked. */
  readonly query: string;
  /** How many match, or `null` when the search is refused. */
  readonly count?: number | null;
  /** Why the search is refused, or `null`. */
  readonly error?: string | null;
}

/** A search a person keeps under a name in one project. */
export interface SavedView {
  /** The view's number among the person's views in the project; never given twice. */
  readonly number: number;
  /** The name shown on its tab. */
  readonly name: string;
  /** The search it runs. */
  readonly query: string;
  /** Its place among the person's views, from 0. */
  readonly position: number;
  /** The version a change or a deletion must name. */
  readonly version: number;
  /** When it was saved. */
  readonly createdAt: string;
  /** When it last changed. */
  readonly updatedAt: string;
}
