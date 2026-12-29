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
 * The proposal page's source backed by the server: it reads a proposal, its newest version, the discussion and the
 * person's read marker, and turns them into what the page shows.
 *
 * @packageDocumentation
 */

import { ApiError, type ApiClient } from "@/api/client.ts";
import type * as Api from "@/api/types.ts";
import { proposalNumberOf } from "@/app/router.tsx";
import { nestHeadings, parseInline, plainText, slugify } from "@/markdown/markdown.ts";
import { announceWatchChanged } from "@/notifications/watch-events.ts";
import type {
  ChecklistItem,
  Person,
  PersonTint,
  Post,
  ProposalPageData,
  ProposalSource,
  QuotedPassage,
  QuotedPostRef,
  ReplyDraft,
  ReviewRound,
  State,
} from "@/pages/proposal/proposal-source.ts";
import { DECIDED_KINDS, type Review, type ReviewDecisionFollowUp, type ReviewMissing, type ReviewRefusal, type ReviewSource } from "@/pages/proposal/review/review-model.ts";

/** The tints people are spread over. */
const TINTS: readonly PersonTint[] = ["violet", "teal", "rose", "sand", "olive"];

/** What the source needs besides the client. */
export interface ApiSourceOptions {
  /**
   * Names a person the server gave no name for, from their account id: when naming people failed.
   *
   * @param id - the account id
   * @returns the words the page shows for them
   */
  readonly unknownName: (id: string) => string;
}

/**
 * Gives a person a tint that stays the same on every page.
 *
 * @param id - the person's account id
 * @returns the tint
 */
export function tintOf(id: string): PersonTint {
  let hash = 0;
  for (const char of id) {
    hash = (hash * 31 + char.charCodeAt(0)) | 0;
  }
  return TINTS[Math.abs(hash) % TINTS.length] ?? "violet";
}

/**
 * Takes the initials of a name: the first letters of its first and last word.
 *
 * @param name - the name
 * @returns one or two letters, upper case
 */
export function initialsOf(name: string): string {
  const words = name.split(/\s+/u).filter((word) => /\p{L}|\p{N}/u.test(word));
  const first = words[0];
  if (first === undefined) return "?";
  const last = words.length > 1 ? words[words.length - 1] : undefined;
  const letter = (word: string) => [...word.replace(/^[^\p{L}\p{N}]+/u, "")][0] ?? "";
  return (letter(first) + (last === undefined ? "" : letter(last))).toUpperCase();
}

/**
 * The id a section's heading gets on the page, the same the Markdown view gives it.
 *
 * @param title - the section's title
 * @returns the id
 */
function sectionId(title: string): string {
  return slugify(plainText(parseInline(title)));
}

/**
 * Tells what the viewer may do at the foot of a discussion, as the server answered it.
 *
 * @param signedIn - whether the viewer is signed in
 * @param discussion - the discussion as the server returned it
 * @returns `sign-in`, `closed`, `reader` when the server refuses the viewer's posts, or `open`
 */
export function replyingOf(signedIn: boolean, discussion: Api.Discussion): ProposalPageData["replying"] {
  if (!signedIn) return "sign-in";
  if (discussion.phase === "closed" || (discussion.promotedTo ?? null) !== null) return "closed";
  return discussion.mayPost === false ? "reader" : "open";
}

/**
 * The page's id of a post.
 *
 * @param seq - the post's number in the discussion
 * @returns the id
 */
export function postId(seq: number): string {
  return `post-${seq}`;
}

/**
 * Reads a post's number back from the page's id.
 *
 * @param id - the page's id
 * @returns the number, or `null` for an id of another kind
 */
export function seqOf(id: string): number | null {
  const match = /^post-(\d+)$/u.exec(id);
  return match?.[1] === undefined ? null : Number(match[1]);
}

/** Everything the source reads from the server for one page. */
export interface ProposalResponses {
  /** The session. */
  readonly session: Api.Session;
  /** The project. */
  readonly project: Api.Project;
  /** The project's current template. */
  readonly template: Api.TemplateVersion;
  /** The proposal. */
  readonly proposal: Api.Proposal;
  /** The newest version, or `null` before the first. */
  readonly revision: Api.Revision | null;
  /** What the newest version changed against the one before, or `null` for the first. */
  readonly diff: Api.ProposalDiff | null;
  /** The positions on the newest version. */
  readonly positions: readonly Api.Position[];
  /** The proposal's discussion. */
  readonly discussion: Api.Discussion;
  /** Every post of the discussion, oldest first. */
  readonly posts: readonly Api.Post[];
  /** The names of the people the other answers name, as every reader of the project may see them. */
  readonly people: readonly Api.PersonName[];
  /** The proposal's decisions, oldest first; left out when it has none. */
  readonly decisions?: readonly Api.DecisionView[];
  /** The topic the proposal grew out of, or `null`; left out where the source did not read it. */
  readonly origin?: Api.Discussion | null;
}

/**
 * Collects the ids of the people the page names: the project's owner and deciders, the proposal's authors, who opened
 * a review round, who wrote a post or took a position, who asked for a change of state, waits on it or declined it.
 *
 * @param responses - the server's answers, without the names
 * @returns the ids, each once
 */
export function peopleOf(responses: Omit<ProposalResponses, "people">): readonly string[] {
  const ids = new Set<string>([responses.project.owner, ...responses.project.deciders, ...responses.proposal.authors]);
  for (const round of responses.discussion.reviews) ids.add(round.openedBy.person);
  for (const post of responses.posts) ids.add(post.author.person);
  for (const position of responses.positions) ids.add(position.actor.person);
  for (const decision of responses.decisions ?? []) ids.add(decision.decidedBy.person);
  for (const ask of responses.proposal.asks ?? []) {
    ids.add(ask.actor.person);
    for (const person of ask.waitingFor) ids.add(person);
  }
  for (const declined of responses.proposal.declined ?? []) ids.add(declined.actor.person);
  return [...ids];
}

/** A day of 24 hours, in milliseconds, the unit of a minimum time in a state. */
const DAY = 24 * 60 * 60 * 1000;

/**
 * Names the agent that acted for a person, the way the page shows it.
 *
 * @param actor - who acted
 * @returns the agent's name, an empty string for an agent without one, or `null` when the person acted themselves
 */
export function agentOf(actor: Api.Actor): string | null {
  return actor.kind === "agent" ? (actor.agent ?? "") : null;
}

/**
 * Tells how far the extensions of the open review round moved the end of the minimum time in the state, the way the
 * server counts it: every extension adds the days between the last day it replaced and its new one.
 *
 * @param rounds - the proposal's review rounds
 * @returns the shift in milliseconds, 0 without an open round or an extension
 */
export function extensionOf(rounds: readonly Api.ReviewRound[]): number {
  const open = rounds.find((round) => !round.closed);
  if (open === undefined) return 0;
  return (open.extensions ?? []).reduce((sum, extension) => sum + (Date.parse(extension.newEndsOn) - Date.parse(extension.oldEndsOn)), 0);
}

/**
 * Tells when the minimum time in the current state that holds a move up runs out: the time the state was entered plus
 * the template's days of 24 hours and the extensions of the open review round, the way the server counts them.
 *
 * @param option - the move as the server judged it
 * @param since - when the proposal entered its current state, as an ISO timestamp
 * @param extension - how far the open review round's extensions moved the end, in milliseconds
 * @returns the moment as an ISO timestamp, or `null` where no minimum time holds the move up
 */
export function opensAtOf(option: Api.TransitionOption, since: string, extension = 0): string | null {
  const days = option.guards.minimumReviewDays ?? 0;
  const entered = Date.parse(since);
  if (days <= 0 || Number.isNaN(entered) || !option.refusals.some((refusal) => refusal.reason === "review-period")) return null;
  return new Date(entered + extension + days * DAY).toISOString();
}

/**
 * Turns what the server answered into what the page shows.
 *
 * @remarks
 * The rules that make the page honest live here: a quoted passage the newest version no longer holds is marked
 * outdated and not looked for in the text; one whose words changed is marked with the words it has now; the separator
 * of new posts comes from the person's read marker and counts only others' posts; a hidden post the person may not read
 * is left out; and the review round pinned on top is not repeated as a post.
 *
 * @param responses - the server's answers
 * @param options - how to name people whose name is not readable
 * @returns the page's data
 */
export function pageDataOf(responses: ProposalResponses, options: ApiSourceOptions): ProposalPageData {
  const { session, project, template, proposal, revision, diff, positions, discussion } = responses;
  const me = session.status === "signed-in" ? session.account : null;
  const names = new Map(responses.people.map((named) => [named.id, named.displayName]));
  if (me !== null) names.set(me.id, me.displayName);
  const people = new Map<string, Person>();
  const person = (id: string): Person => {
    let found = people.get(id);
    if (found === undefined) {
      const name = names.get(id) ?? options.unknownName(id);
      found = { id, name, initials: names.has(id) ? initialsOf(name) : id.slice(0, 2).toUpperCase(), tint: tintOf(id) };
      people.set(id, found);
    }
    return found;
  };

  const summary = proposal.proposal;
  const head = revision?.number ?? 0;
  const sections = revision?.sections ?? [];
  const titles = new Map(sections.map((section) => [section.key, section.title]));
  for (const section of template.definition.sections) {
    if (!titles.has(section.key)) titles.set(section.key, section.title);
  }
  const idOfSection = (key: string) => sectionId(titles.get(key) ?? key);
  const field = (key: string) => revision?.fields.find((entry) => entry.key === key)?.value.trim() ?? "";

  const states = template.definition.states.map((state): State => ({ key: state.key, kind: state.kind, name: state.name }));
  const current = states.find((state) => state.key === summary.state) ?? { key: summary.state, kind: summary.stateKind, name: summary.stateName };
  const path = states.filter((state) => state.kind !== "closed");
  const closed = states.filter((state) => state.kind === "closed");
  const at = path.findIndex((state) => state.key === current.key);
  // A proposal waiting in a parked state goes on by the way back into review, which stands before it in the template.
  const kindOf = (key: string) => states.find((state) => state.key === key)?.kind;
  const forward =
    at < 0
      ? undefined
      : current.kind === "parked"
        ? (proposal.transitions.find((option) => kindOf(option.to) === "review") ??
          proposal.transitions.find((option) => path.some((state) => state.key === option.to && state.kind !== "parked")))
        : proposal.transitions.find((option) => path.findIndex((state) => state.key === option.to) > at);
  const next = forward === undefined ? null : (states.find((state) => state.key === forward.to) ?? null);

  const deciderId = me !== null && project.deciders.includes(me.id) ? me.id : (project.deciders[0] ?? project.owner);

  const pinned = [...discussion.reviews].reverse().find((round) => !round.closed);
  const byseq = new Map(responses.posts.map((post) => [post.seq, post]));
  const reviewRound: ReviewRound | null =
    pinned === undefined
      ? null
      : {
          round: pinned.round,
          opener: person(pinned.openedBy.person),
          agent: agentOf(pinned.openedBy),
          ends: pinned.endsOn,
          endsAt: pinned.endsAt ?? null,
          revision: pinned.revision ?? null,
          // Rounds opened by hand in earlier versions carry an announcement post; a round that opened with the state
          // has none, and the card writes its line in the reader's language.
          body: pinned.post === null || pinned.post === undefined ? "" : (byseq.get(pinned.post)?.body ?? ""),
        };

  // The latest decision is pinned on top while it stands; once the proposal moved on, it stays in the stream as history.
  const decisionPosts = responses.posts.filter((post) => post.kind === "decision");
  const decisionPost = decisionPosts.at(-1);
  const decisionStands = decisionPost !== undefined && (discussion.phase !== "open" || DECIDED_KINDS.has(current.kind));
  // A decision without a note right after another one, such as a delivery after an acceptance, keeps the earlier reason
  // pinned and is named on its card: an empty card must not push the reason down into the stream.
  const earlier = decisionStands ? followedDecision(decisionPosts, responses.decisions ?? []) : undefined;
  const pinnedDecision = decisionStands ? (earlier ?? decisionPost) : undefined;
  const followUp = earlier === undefined ? undefined : decisionPost;

  // A post a moderator hid from this reader stays in the stream as a stub, so everyone sees that it was there.
  const posts: Post[] = responses.posts
    .filter((post) => post.seq !== pinned?.post && post.seq !== pinnedDecision?.seq && post.seq !== followUp?.seq)
    .map((post) => postOf(post, person, idOfSection, head, revision?.createdAt));

  const openConcerns = responses.posts.filter((post) => post.body !== null && post.concern?.state === "open");
  const checklist: ChecklistItem[] = [];
  if (forward !== undefined) {
    if (forward.guards.requiredFilled) {
      // Without a published version nothing is filled in yet, as far as moving on goes; the count says how much is empty.
      const empty = forward.refusals.find((refusal) => refusal.reason === "required-missing")?.missing?.length ?? 0;
      const missing = empty > 0 || forward.refusals.some((refusal) => refusal.reason === "required-missing" || refusal.reason === "no-version");
      checklist.push({ key: "sectionsFilled", status: missing ? "pending" : "met", people: [], count: empty });
    }
    // A concern the author answered still counts as open on the server; it waits for its raiser, not for the author.
    const unanswered = openConcerns.filter((post) => (post.addressed ?? null) === null);
    const answered = openConcerns.filter((post) => (post.addressed ?? null) !== null);
    const raisersOf = (posts: readonly Api.Post[]) => [...new Set(posts.map((post) => post.author.person))].map(person);
    if (unanswered.length > 0) {
      checklist.push({ key: "openConcern", status: "open", people: raisersOf(unanswered), count: unanswered.length });
    }
    if (answered.length > 0) {
      const version = Math.max(...answered.map((post) => post.addressed?.revision ?? 0));
      checklist.push({ key: "answeredConcern", status: "pending", people: raisersOf(answered), count: answered.length, version });
    }
    const days = forward.guards.minimumReviewDays ?? 0;
    if (days > 0) {
      const shift = extensionOf(discussion.reviews);
      const until =
        opensAtOf(forward, summary.stateEnteredAt, shift) ?? new Date(Date.parse(summary.stateEnteredAt) + shift + days * DAY).toISOString();
      const running = forward.refusals.some((refusal) => refusal.reason === "review-period");
      checklist.push({ key: "reviewPeriod", status: running ? "pending" : "met", people: [], count: days, until });
    }
    if (forward.guards.noOpenObjections) {
      const objecting = positions.filter((position) => position.stance === "objection").map((position) => person(position.actor.person));
      const held = forward.refusals.some((refusal) => refusal.reason === "open-objections") || objecting.length > 0;
      checklist.push({ key: "noObjections", status: held ? "open" : "met", people: objecting, count: objecting.length });
    }
    if (forward.guards.decisionNote) {
      checklist.push({ key: "decisionNote", status: "pending", people: [person(deciderId)], count: 0 });
    }
  }

  const stance = (wanted: Api.Stance) => positions.filter((position) => position.stance === wanted).map((position) => person(position.actor.person));
  const review = reviewOf(responses, { me: me?.id ?? null, head, current, person, pinnedDecision, followUp, states });

  const read = discussion.read ?? null;
  // "New since your last visit" needs an earlier visit: someone who has read nothing yet sees the whole discussion
  // as it is, without a divider claiming that all of it is new.
  const firstFresh =
    me === null || read === null || read.lastReadSeq === 0 || read.firstUnreadSeq === null || read.firstUnreadSeq === undefined || read.unreadCount === 0
      ? undefined
      : posts.find((post) => (seqOf(post.id) ?? 0) >= (read.firstUnreadSeq ?? 0) && post.author.id !== me.id);

  return {
    project: { key: project.key, name: project.name },
    proposal: {
      number: summary.displayNumber,
      title: revision?.title ?? summary.title,
      group: template.definition.groups.find((group) => group.key === revision?.group)?.name ?? revision?.group ?? "",
      author: field("author") || proposal.authors.map((id) => person(id).name).join(", "),
      target: field("target"),
      languageLevel: field("language-level").replace(/^`+|`+$/gu, "") || null,
      version: head,
      markdown: sections
        .filter((section) => section.markdown.trim() !== "")
        .map((section) => `## ${section.title}\n\n${nestHeadings(section.markdown.trim())}\n`)
        .join("\n"),
      changedSections: (diff?.sections ?? [])
        .filter((section) => section.status === "changed" || section.status === "added")
        .map((section) => sectionId(section.title)),
      code: sections.flatMap((section) => section.code ?? []),
    },
    workflow: { path, closed, current, next, since: summary.stateEnteredAt },
    decider: person(deciderId),
    checklist,
    positions: {
      support: stance("support"),
      concern: stance("concern"),
      objection: stance("objection"),
      carried: Object.fromEntries(positions.filter((position) => position.carried).map((position) => [position.actor.person, position.revision])),
    },
    reviewRound,
    posts,
    fresh: firstFresh === undefined ? { first: null, count: 0 } : { first: firstFresh.id, count: read?.unreadCount ?? 0 },
    // Sent on every visit, also with nothing unread: the visit settles news without a post, such as a move or a decline.
    readUpTo: me !== null ? postId(discussion.lastSeq) : null,
    viewer: me === null ? null : person(me.id),
    replying: replyingOf(me !== null, discussion),
    viewers: [],
    demo: false,
    origin:
      responses.origin === null || responses.origin === undefined ? null : { number: responses.origin.number, title: responses.origin.title ?? "" },
    review,
  };
}

/**
 * Names the parts a refusal says are missing by the template: fields and sections by their names, the title and the
 * group by their kind, which the page words itself.
 *
 * @param definition - the template the proposal follows
 * @returns the reader of one refusal
 */
function refusalsBy(definition: Api.TemplateVersion["definition"]): (refusal: Api.Refusal) => ReviewRefusal {
  const partOf = (key: string): ReviewMissing => {
    if (key === "title" || key === "group") return { key, kind: key, name: key };
    const field = (definition.fields ?? []).find((entry) => entry.key === key);
    if (field !== undefined) return { key, kind: "field", name: field.name };
    const section = definition.sections.find((entry) => entry.key === key);
    return { key, kind: "section", name: section?.title ?? key };
  };
  return (refusal) => ({ reason: refusal.reason, detail: refusal.detail ?? null, missing: (refusal.missing ?? []).map(partOf) });
}

/**
 * Finds the decision to keep pinned when the newest one came without a note: the decision just before it, when the
 * newest one moved on from the state that one decided and the earlier one has a reason or a hidden one.
 *
 * @param posts - the decision posts, oldest first
 * @param decisions - the records of the decisions
 * @returns the earlier decision's post, or `undefined` when the newest decision stays pinned itself
 */
function followedDecision(posts: readonly Api.Post[], decisions: readonly Api.DecisionView[]): Api.Post | undefined {
  const newest = posts.at(-1);
  const before = posts.at(-2);
  if (newest === undefined || before === undefined || newest.body === null || newest.body.trim() !== "") return undefined;
  const newestView = decisions.find((decision) => decision.post === newest.seq);
  const beforeView = decisions.find((decision) => decision.post === before.seq);
  if (newestView === undefined || beforeView === undefined || newestView.from !== beforeView.to) return undefined;
  return before.body === null || before.body.trim() !== "" ? before : undefined;
}

/**
 * Names the decision that followed the pinned one without a note.
 *
 * @param post - the following decision's post, or `undefined`
 * @param decisions - the records of the decisions
 * @param states - the template's states, for the outcome's name
 * @param person - how to name people
 * @returns the follow-up, or `null`
 */
function followUpOf(
  post: Api.Post | undefined,
  decisions: readonly Api.DecisionView[],
  states: readonly State[],
  person: (id: string) => Person,
): ReviewDecisionFollowUp | null {
  const view = post === undefined ? undefined : decisions.find((decision) => decision.post === post.seq);
  if (view === undefined) return null;
  return {
    outcome: view.outcome ?? states.find((state) => state.key === view.to)?.name ?? view.to,
    to: view.to,
    by: person(view.decidedBy.person),
    agent: agentOf(view.decidedBy),
    at: view.decidedAt,
    revision: view.revision,
  };
}

/**
 * Collects what the page needs for reviewing and deciding.
 *
 * @param responses - the server's answers
 * @param context - the person looking, the newest version, the current state, how to name people, the pinned decision
 *   post, the decision that followed it without a note, and the template's states
 * @returns the review
 */
function reviewOf(
  responses: ProposalResponses,
  context: {
    readonly me: string | null;
    readonly head: number;
    readonly current: State;
    readonly person: (id: string) => Person;
    readonly pinnedDecision: Api.Post | undefined;
    readonly followUp?: Api.Post | undefined;
    readonly states: readonly State[];
  },
): Review {
  const { project, proposal, positions, discussion } = responses;
  const { me, head, current, person, pinnedDecision, followUp } = context;
  const own = me === null ? undefined : positions.find((position) => position.actor.person === me);
  const view = pinnedDecision === undefined ? undefined : responses.decisions?.find((decision) => decision.post === pinnedDecision.seq);
  const quoteText = (post: Api.Post) => post.quote?.text ?? null;
  const refusalOf = refusalsBy(responses.template.definition);
  return {
    revision: head,
    state: current.key,
    mine: own === undefined ? null : { stance: own.stance, carried: own.carried, revision: own.revision },
    // Once decided, a position changes nothing, so none is offered.
    // A reader of the project neither posts nor takes a position.
    mayTakePosition: me !== null && head > 0 && discussion.phase !== "closed" && discussion.mayPost !== false
      && !DECIDED_KINDS.has(current.kind),
    positions: positions.map((position) => ({
      person: person(position.actor.person),
      stance: position.stance,
      revision: position.revision,
      carried: position.carried,
    })),
    transitions: proposal.transitions.map((option) => ({
      to: option.to,
      name: option.name,
      kind: option.kind,
      decided: DECIDED_KINDS.has(option.kind),
      allowed: option.allowed,
      needsNote: option.guards.decisionNote,
      refusals: option.refusals.map(refusalOf),
      askAllowed: option.askAllowed ?? false,
      askRefusals: (option.askRefusals ?? []).map(refusalOf),
      opensAt: opensAtOf(option, proposal.proposal.stateEnteredAt, extensionOf(responses.discussion.reviews)),
    })),
    // A decision has to answer every open concern, hidden ones too, so they are all listed here.
    openConcerns: responses.posts
      .filter((post) => post.concern?.state === "open")
      .map((post) => ({
        post: postId(post.seq),
        seq: post.seq,
        author: person(post.author.person),
        body: post.body,
        quote: quoteText(post),
        hidden: post.hidden !== null && post.hidden !== undefined,
        answered:
          post.addressed === null || post.addressed === undefined
            ? null
            : { version: post.addressed.revision, by: person(post.addressed.by.person), note: post.addressed.note },
      })),
    held: positions.flatMap((position) =>
      position.stance === "support"
        ? []
        : [{ person: person(position.actor.person), stance: position.stance, carriedFrom: position.carried ? position.revision : null }],
    ),
    decision:
      pinnedDecision === undefined
        ? null
        : {
            post: postId(pinnedDecision.seq),
            outcome: view?.outcome ?? context.states.find((state) => state.key === (view?.to ?? current.key))?.name ?? current.key,
            to: view?.to ?? current.key,
            by: person(view?.decidedBy.person ?? pinnedDecision.author.person),
            agent: agentOf(view?.decidedBy ?? pinnedDecision.author),
            at: view?.decidedAt ?? pinnedDecision.createdAt,
            revision: view?.revision ?? head,
            reason: view === undefined ? pinnedDecision.body : (view.reason ?? null),
            answers: (view?.answers ?? []).map((answer) => ({
              post: answer.post === null || answer.post === undefined ? null : postId(answer.post),
              person: answer.person === null || answer.person === undefined ? null : person(answer.person),
              stance: answer.stance ?? null,
              answer: answer.answer,
            })),
            followedBy: followUpOf(followUp, responses.decisions ?? [], context.states, person),
          },
    moderates: me !== null && (project.owner === me || project.deciders.includes(me)),
    answers: me !== null && (project.owner === me || proposal.authors.includes(me)),
    authored: me !== null && proposal.authors.includes(me),
    revisedInState: responses.revision !== null && Date.parse(responses.revision.createdAt) >= Date.parse(proposal.proposal.stateEnteredAt),
    asks: (proposal.asks ?? []).map((ask) => ({
      by: person(ask.actor.person),
      mine: ask.actor.person === me,
      at: ask.at,
      to: ask.to,
      reason: ask.reason,
      waitingFor: ask.waitingFor.filter((id) => id !== ask.actor.person).map(person),
      mayDecline: ask.mayDecline,
    })),
    declined: (proposal.declined ?? []).map((entry) => ({
      by: person(entry.actor.person),
      at: entry.at,
      to: entry.to,
      reason: entry.reason,
    })),
  };
}

/**
 * Finds the Markdown source of words selected in the rendered text, so the server finds them in the section: the
 * selection holds no Markdown marks, the source may hold emphasis, code marks and line breaks between the words.
 *
 * @param markdown - the section's Markdown
 * @param words - the selected words
 * @returns the words as the source holds them, or `null` if they are not found
 */
export function sourceOfSelection(markdown: string, words: string): string | null {
  const plain = words.replace(/\s+/gu, " ").trim();
  if (plain === "") return null;
  if (markdown.includes(plain)) return plain;
  const escape = (char: string) => char.replace(/[.*+?^${}()|[\]\\]/gu, "\\$&");
  const inner = [...plain].map((char) => (char === " " ? "[\\s*_`~]+" : escape(char))).join("[*_`~\\\\]*");
  // The markers right around the words come along, so the quote reads as the text writes it.
  return new RegExp(`[*_\`~]*${inner}[*_\`~]*`, "u").exec(markdown)?.[0] ?? null;
}

/**
 * Turns the earlier post a new post quotes into what the server takes: the post's number, and the picked words as its
 * Markdown holds them, found the way {@link sourceOfSelection} finds words picked in the text.
 *
 * @param quoting - the quoted post's id and the words picked in it as they read on the page, or `null` for all of it
 * @param bodyOf - gives the Markdown of a post by its id
 * @returns what the server takes, or `undefined` when the draft quotes no post
 *
 * @example
 * ```ts
 * quotedPostOf({ post: "post-2", text: "case sensitive" }, () => "Keep it **case sensitive**."); // { seq: 2, excerpt: "case sensitive" }
 * ```
 */
export function quotedPostOf(
  quoting: ReplyDraft["quoting"],
  bodyOf: (id: string) => string | undefined,
): { readonly seq: number; readonly excerpt?: string } | undefined {
  if (quoting === undefined) return undefined;
  const seq = seqOf(quoting.post);
  if (seq === null) return undefined;
  if (quoting.text === null) return { seq };
  const body = bodyOf(quoting.post);
  return { seq, excerpt: (body === undefined ? null : sourceOfSelection(body, quoting.text)) ?? quoting.text.trim() };
}

/**
 * Turns the earlier post a post quotes into the page's reference.
 *
 * @param post - the post
 * @param person - names a person by id
 * @returns the reference, or `null` when the post quotes no post
 */
function quotedOf(post: Api.Post, person: (id: string) => Person): QuotedPostRef | null {
  const quoted = post.quotedPost;
  if (quoted === null || quoted === undefined) return null;
  return { post: postId(quoted.seq), author: person(quoted.author), text: quoted.excerpt ?? null, changed: quoted.changed, hidden: quoted.hidden };
}

/**
 * Turns a post's quote into the page's passage, with where its words stand now.
 *
 * @param post - the post
 * @param idOfSection - gives the page's id of a section key
 * @returns the passage, or `null`
 */
function quoteOf(post: Api.Post, idOfSection: (key: string) => string): QuotedPassage | null {
  const quote = post.quote;
  if (quote === null || quote === undefined) return null;
  const position = quote.position ?? null;
  const anchor = position?.status ?? "unchanged";
  return {
    id: `passage-${post.seq}`,
    section: idOfSection(anchor !== "outdated" && position?.section ? position.section : quote.section),
    version: quote.revision,
    text: quote.text,
    anchor,
    current: anchor === "outdated" ? null : (position?.text ?? quote.text),
  };
}

/**
 * Turns one of the server's posts into the page's post.
 *
 * @param post - the server's post
 * @param person - names a person by id
 * @param idOfSection - the page's id of a section, by the section's key
 * @param head - the newest version, for a resolution that names none
 * @param headSince - when the newest version was published, as an ISO timestamp, to tell whether the post was written
 *   before it; absent where the page shows no version
 * @returns the page's post
 */
export function postOf(
  post: Api.Post,
  person: (id: string) => Person,
  idOfSection: (key: string) => string,
  head: number,
  headSince?: string,
): Post {
  // A quote names the version it was written on; otherwise the time tells whether the newest version came after it.
  const predatesHead =
    post.quote !== null && post.quote !== undefined
      ? post.quote.revision < head
      : headSince !== undefined && Date.parse(post.createdAt) < Date.parse(headSince);
  return {
    id: postId(post.seq),
    author: person(post.author.person),
    agent: post.author.kind === "agent" ? (post.author.agent ?? "") : null,
    replyTo: post.replyTo === null || post.replyTo === undefined ? null : postId(post.replyTo),
    at: post.createdAt,
    quote: quoteOf(post, idOfSection),
    body: post.body ?? "",
    concern: post.concern !== null && post.concern !== undefined,
    resolved:
      post.concern === null || post.concern === undefined || post.concern.state === "open"
        ? null
        : { version: post.concern.revision ?? head, note: post.concern.note ?? "", how: post.concern.state },
    replies: post.replies,
    hidden: (post.hidden !== null && post.hidden !== undefined) || post.body === null,
    withheld: post.body === null,
    addressed: post.addressed === null || post.addressed === undefined ? null : { version: post.addressed.revision, note: post.addressed.note },
    quoted: quotedOf(post, person),
    answered: post.replied === null || post.replied === undefined ? null : { text: post.replied.excerpt ?? null, changed: post.replied.changed },
    version: post.version ?? 1,
    edited: post.editedAt ?? null,
    hiddenReason: post.hidden?.reason ?? null,
    kind: post.kind,
    predatesHead,
  };
}

/**
 * Creates the proposal page's source backed by the server.
 *
 * @example
 * ```ts
 * const source = createApiProposalSource(createApiClient(), { unknownName: (id) => `Member ${id.slice(0, 4)}` });
 * const data = await source.load("xini", "4", "");
 * ```
 *
 * @param api - the server's client
 * @param options - how to name people whose name is not readable
 * @returns the source
 */
export function createApiProposalSource(api: ApiClient, options: ApiSourceOptions): ProposalSource {
  // What the last load of a proposal found, so a post can quote a passage or an earlier post and a read can be noted
  // without reading the discussion again.
  const known = new Map<
    string,
    {
      readonly discussion: number;
      readonly bodies: ReadonlyMap<string, string>;
      readonly sections?: ReadonlyMap<string, { readonly key: string; readonly markdown: string }>;
      readonly head?: number;
    }
  >();
  const keyOf = (project: string, number: number) => `${project}/${number}`;
  const numberOf = (number: string): number => {
    const parsed = proposalNumberOf(number);
    if (parsed === null) throw new ApiError({ kind: "not-found", status: 404, detail: `There is no proposal ${number}` });
    return parsed;
  };
  const discussionOf = async (project: string, number: number) => {
    const found = known.get(keyOf(project, number));
    if (found !== undefined) return found;
    const discussion = await api.proposalDiscussion(project, number);
    const entry = { discussion: discussion.number, bodies: new Map<string, string>() };
    known.set(keyOf(project, number), entry);
    return entry;
  };

  return {
    load: async (projectKey, numberText) => {
      const number = numberOf(numberText);
      const [session, project, template, proposal, discussion] = await Promise.all([
        api.session(),
        api.project(projectKey),
        api.template(projectKey),
        api.proposal(projectKey, number),
        api.proposalDiscussion(projectKey, number),
      ]);
      const head = proposal.proposal.headRevision;
      const origin = discussion.origin ?? null;
      const [revision, diff, positions, posts, topic] = await Promise.all([
        head > 0 ? api.revision(projectKey, number, head) : Promise.resolve(null),
        head > 1 ? api.diff(projectKey, number, head - 1, head) : Promise.resolve(null),
        head > 0 ? api.positions(projectKey, number, head) : Promise.resolve([]),
        api.allPosts(projectKey, discussion.number),
        // The topic only adds its title to the link back; the page stands without it.
        origin === null ? Promise.resolve(null) : api.discussion(projectKey, origin).catch(() => null),
      ]);
      // The record of a decision tells its outcome and answers; without it the pinned post still shows its reason.
      const decisions = posts.some((post) => post.kind === "decision")
        ? await api.decisions(projectKey, number).catch((): readonly Api.DecisionView[] => [])
        : [];
      const ids = peopleOf({ session, project, template, proposal, revision, diff, positions, discussion, posts, decisions });
      // Names only make the page friendlier; without them it still shows everything, with the fallback names.
      const people = await api.people(projectKey, ids).catch((): readonly Api.PersonName[] => []);
      const bodies = new Map<string, string>();
      for (const post of posts) {
        if (post.body !== null) bodies.set(postId(post.seq), post.body);
      }
      const sections = new Map((revision?.sections ?? []).map((section) => [sectionId(section.title), { key: section.key, markdown: section.markdown }]));
      known.set(keyOf(projectKey, number), { discussion: discussion.number, bodies, sections, head });
      return pageDataOf({ session, project, template, proposal, revision, diff, positions, discussion, posts, people, decisions, origin: topic }, options);
    },
    reply: async (projectKey, numberText, draft: ReplyDraft) => {
      const number = numberOf(numberText);
      const { discussion, bodies } = await discussionOf(projectKey, number);
      const replyTo = draft.replyTo === null ? null : seqOf(draft.replyTo);
      const entry = known.get(keyOf(projectKey, number));
      const selected = draft.passage === undefined ? undefined : entry?.sections?.get(draft.passage.section);
      const quote =
        draft.passage !== undefined && selected !== undefined
          ? {
              section: selected.key,
              revision: entry?.head ?? 0,
              text: sourceOfSelection(selected.markdown, draft.passage.text) ?? draft.passage.text.trim(),
            }
          : undefined;
      const quotedPost = quotedPostOf(draft.quoting, (id) => bodies.get(id));
      await api.writePost(projectKey, discussion, {
        body: draft.body,
        ...(replyTo === null ? {} : { replyTo }),
        ...(quote === undefined ? {} : { quote }),
        ...(draft.concern === true ? { concern: true } : {}),
        ...(quotedPost === undefined ? {} : { quotedPost }),
      });
      announceWatchChanged(projectKey, number);
    },
    markRead: async (projectKey, numberText, upTo) => {
      const seq = seqOf(upTo);
      if (seq === null) return;
      const { discussion } = await discussionOf(projectKey, numberOf(numberText));
      await api.markRead(projectKey, discussion, seq);
    },
    review: reviewSourceOf(api, numberOf, async (project, number) => (await discussionOf(project, number)).discussion),
  };
}

/**
 * Creates the actions of reviewing and deciding backed by the server.
 *
 * @param api - the server's client
 * @param numberOf - reads a proposal's number from the page's form
 * @param discussionOf - finds the number of a proposal's discussion
 * @returns the actions
 */
function reviewSourceOf(
  api: ApiClient,
  numberOf: (number: string) => number,
  discussionOf: (project: string, number: number) => Promise<number>,
): ReviewSource {
  const seq = (post: string) => {
    const found = seqOf(post);
    if (found === null) throw new ApiError({ kind: "not-found", status: 404, detail: `There is no post ${post}` });
    return found;
  };
  return {
    setPosition: async (project, numberText, revision, stance, reason) => {
      const number = numberOf(numberText);
      const why = reason.trim();
      if (stance !== null) {
        // The server writes the reason into the discussion with the position and tells the authors both at once.
        await api.setPosition(project, number, revision, stance, why);
        if (why !== "") announceWatchChanged(project, number);
        return;
      }
      await api.withdrawPosition(project, number, revision);
      // A withdrawal keeps no reason; the reason goes to the discussion, as the dialog says.
      if (why !== "") {
        await api.writePost(project, await discussionOf(project, number), { body: reason.trim() });
        announceWatchChanged(project, number);
      }
    },
    changeState: async (project, numberText, change) => {
      const number = numberOf(numberText);
      const body = { from: change.from, to: change.to, reason: change.reason.trim() };
      if (change.ask) await api.askState(project, number, body);
      else await api.changeState(project, number, body);
      announceWatchChanged(project, number);
    },
    declineAsk: async (project, numberText, decline) => {
      await api.declineAsk(project, numberOf(numberText), { to: decline.to, reason: decline.reason.trim() });
    },
    decide: async (project, numberText, decision) => {
      await api.decide(project, numberOf(numberText), {
        from: decision.from,
        to: decision.to,
        revision: decision.revision,
        reason: decision.reason.trim(),
        answers: decision.answers.map((answer) => ({
          ...(answer.post === undefined ? {} : { post: seq(answer.post) }),
          ...(answer.person === undefined ? {} : { person: answer.person }),
          answer: answer.answer.trim(),
        })),
      });
      announceWatchChanged(project, numberOf(numberText));
    },
    resolveConcern: async (project, numberText, post, note, revision) => {
      const discussion = await discussionOf(project, numberOf(numberText));
      await api.resolveConcern(project, discussion, seq(post), note.trim(), revision);
    },
    reopenConcern: async (project, numberText, post) => {
      await api.reopenConcern(project, await discussionOf(project, numberOf(numberText)), seq(post));
    },
    address: async (project, numberText, post, revision, note) => {
      await api.addressPost(project, await discussionOf(project, numberOf(numberText)), seq(post), revision, note.trim());
    },
    editPost: async (project, numberText, post, body, version) => {
      await api.editPost(project, await discussionOf(project, numberOf(numberText)), seq(post), body.trim(), version);
    },
    postHistory: async (project, numberText, post) => {
      const history = await api.postHistory(project, await discussionOf(project, numberOf(numberText)), seq(post));
      return history.versions.map((wording) => ({ version: wording.version, body: wording.body, at: wording.at }));
    },
    hidePost: async (project, numberText, post, reason) => {
      await api.hidePost(project, await discussionOf(project, numberOf(numberText)), seq(post), reason.trim());
    },
    restorePost: async (project, numberText, post) => {
      await api.restorePost(project, await discussionOf(project, numberOf(numberText)), seq(post));
    },
  };
}
