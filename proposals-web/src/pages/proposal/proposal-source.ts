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
 * What the proposal page shows, and the interface it reads it through, so the server can take the place of the demo
 * data without the page changing.
 *
 * @packageDocumentation
 */

import type { CodeBlock } from "@/api/types.ts";
import type { Review, ReviewSource } from "@/pages/proposal/review/review-model.ts";

/**
 * What a state of a template means, whatever the project calls it: it chooses the state's icon.
 */
export type StateKind = "draft" | "review" | "parked" | "accepted" | "delivered" | "closed";

/**
 * A state of a project's template.
 */
export interface State {
  /** The state's key in the template, for example `review`. */
  readonly key: string;
  /** What the state means. */
  readonly kind: StateKind;
  /**
   * The state's name in the project's words, for example `In review`; `null` for the demo, whose names come from the
   * translation files by the state's key.
   */
  readonly name: string | null;
}

/**
 * The tint of a person's initials, so the same person is recognized across the page.
 */
export type PersonTint = "violet" | "teal" | "rose" | "sand" | "olive";

/**
 * A person on the page.
 */
export interface Person {
  /** The person's account id. */
  readonly id: string;
  /** The display name, for example `Mara Lind`. */
  readonly name: string;
  /** The initials shown in the avatar, for example `ML`. */
  readonly initials: string;
  /** The tint of the avatar. */
  readonly tint: PersonTint;
}

/**
 * The words of a proposal and its header facts.
 */
export interface ProposalText {
  /** The proposal's number in its project, for example `XIP-0004`. */
  readonly number: string;
  /** The title, for example `Attributes`. */
  readonly title: string;
  /** The group of the project the proposal belongs to, for example `Samurai`. */
  readonly group: string;
  /** The author's name. */
  readonly author: string;
  /** The release the proposal targets, for example `0.2.0`. */
  readonly target: string;
  /** The language level the proposal's examples are written in, for example `#xini 1.1`, or `null`. */
  readonly languageLevel: string | null;
  /** The version of the text shown. */
  readonly version: number;
  /** The body: the sections, as Markdown, each opened by a second-level heading. */
  readonly markdown: string;
  /** The ids of the sections that changed in this version. */
  readonly changedSections: readonly string[];
  /** The fenced code blocks of the body as the server colored and checked them; absent for plain code. */
  readonly code?: readonly CodeBlock[];
}

/**
 * Where the proposal stands in its project's template.
 */
export interface Workflow {
  /** The states a proposal passes on its way, in order. */
  readonly path: readonly State[];
  /** The states that close a proposal off the path. */
  readonly closed: readonly State[];
  /** The current state. */
  readonly current: State;
  /** The state the proposal moves to next along its path, or `null` when it is at the end or off the path. */
  readonly next: State | null;
  /** When the current state began, as an ISO date. */
  readonly since: string;
}

/**
 * One condition before the next state.
 */
export interface ChecklistItem {
  /**
   * What the condition is: the required sections filled, concerns still open, concerns the author answered that wait
   * for their raisers to resolve them, the decider's note, a minimum time in the current state, or no objection held.
   */
  readonly key: "sectionsFilled" | "openConcern" | "answeredConcern" | "decisionNote" | "reviewPeriod" | "noObjections";
  /** Whether it is met, open (someone must act) or still to do. */
  readonly status: "met" | "open" | "pending";
  /** The people it names, for example who raised the open concerns. */
  readonly people: readonly Person[];
  /** How many things it counts, for example open concerns, or the required parts still empty. */
  readonly count: number;
  /** For answered concerns, the newest version they were answered in; absent for the other conditions. */
  readonly version?: number;
  /** For the minimum time in the current state, when it runs out, as an ISO timestamp; absent for the others. */
  readonly until?: string;
}

/**
 * The positions people took on the version shown.
 */
export interface Positions {
  /** Who supports the proposal. */
  readonly support: readonly Person[];
  /** Who has a concern. */
  readonly concern: readonly Person[];
  /** Who objects. */
  readonly objection: readonly Person[];
  /**
   * The version each position was set on, by the holder's id, for the positions set on an older version that still
   * count on the one shown; a position set on the version shown has no entry.
   */
  readonly carried: Readonly<Record<string, number>>;
}

/**
 * A passage of the text that a post quotes.
 */
export interface QuotedPassage {
  /** The id of the passage, unique on the page. */
  readonly id: string;
  /** The id of the section the passage stands in. */
  readonly section: string;
  /** The version of the text the passage was quoted from. */
  readonly version: number;
  /** The passage's words as that version held them. */
  readonly text: string;
  /**
   * Where the words stand in the version shown: unchanged, moved to another place, changed in their wording, or no
   * longer in the text at all.
   */
  readonly anchor: "unchanged" | "moved" | "changed" | "outdated";
  /** The words as the version shown holds them, or `null` when they are no longer in it. */
  readonly current: string | null;
}

/**
 * A post of the discussion.
 */
export interface Post {
  /** The post's id, unique on the page. */
  readonly id: string;
  /** Who wrote it. */
  readonly author: Person;
  /**
   * The name of the agent that wrote the post for its author, an empty string when an agent wrote it without giving a
   * name, and `null` or left out when the author wrote it themself.
   */
  readonly agent?: string | null;
  /** The id of the post it answers, or `null` for a post that starts a thread. */
  readonly replyTo: string | null;
  /** When it was written, as an ISO date and time. */
  readonly at: string;
  /** The passage it quotes, or `null`. */
  readonly quote: QuotedPassage | null;
  /** The words, as Markdown running text. */
  readonly body: string;
  /** Whether the post raises a concern. */
  readonly concern: boolean;
  /**
   * How the post's concern was settled, or `null` while it is open: resolved by a version, or overruled by a decision.
   */
  readonly resolved: { readonly version: number; readonly note: string; readonly how: "resolved" | "overruled" } | null;
  /** How many replies it has. */
  readonly replies: number;
  /** That a moderator hid the post, which the person looking may still read. */
  readonly hidden?: boolean;
  /** That an author marked the post as answered in a version, or `null`. */
  readonly addressed?: { readonly version: number; readonly note: string } | null;
  /** The earlier post it quotes, or `null`. */
  readonly quoted?: QuotedPostRef | null;
  /**
   * The words the reply answers as they stood when it was written, and whether the answered post was edited since;
   * `null` or left out when the post is no reply or the words are not known. `text` is `null` when a moderator hid the
   * answered post and the person looking may not read it.
   */
  readonly answered?: { readonly text: string | null; readonly changed: boolean } | null;
  /**
   * Whether a version newer than the one the post was written on exists, so an answer to it can name that version;
   * absent where the source cannot tell.
   */
  readonly predatesHead?: boolean;
  /**
   * That a moderator hid the post and the person looking may not read it: only its author, its date and the fact are
   * shown, never its words.
   */
  readonly withheld?: boolean;
  /** The number of the newest wording, which an edit starts from; 1 when not given. */
  readonly version?: number;
  /** When the author last edited the post, or `null` when never. */
  readonly edited?: string | null;
  /** Why a moderator hid the post, where the person looking may read it, or `null`. */
  readonly hiddenReason?: string | null;
  /** The kind of post; only comments may be edited or hidden, never a review round or a decision. */
  readonly kind?: "comment" | "review" | "decision";
}

/** One wording of a post, as its history shows it. */
export interface PostWording {
  /** The wording's number, 1 for the first. */
  readonly version: number;
  /** The words as Markdown. */
  readonly body: string;
  /** When it was written. */
  readonly at: string;
}

/**
 * An earlier post a post quotes: who wrote it, the words taken from it, and how it stands now.
 */
export interface QuotedPostRef {
  /** The id of the quoted post. */
  readonly post: string;
  /** Who wrote the quoted post. */
  readonly author: Person;
  /** The words as they were taken; `null` when a moderator hid the quoted post and the person looking may not read it. */
  readonly text: string | null;
  /** Whether the quoted post was edited since the words were taken. */
  readonly changed: boolean;
  /** Whether a moderator hid the quoted post. */
  readonly hidden: boolean;
}

/**
 * The review round pinned on top of the discussion.
 */
export interface ReviewRound {
  /** The round's number. */
  readonly round: number;
  /** Who opened it. */
  readonly opener: Person;
  /** The agent that opened it for them, an empty string for one without a name, or `null`/absent when they did. */
  readonly agent?: string | null;
  /** When it ends, as an ISO date. */
  readonly ends: string;
  /**
   * The moment the minimum review time runs out and a decision may be taken, or `null`/absent when the state asks for
   * no minimum time.
   */
  readonly endsAt?: string | null;
  /** The version under review, or `null`/absent when the proposal has none yet. */
  readonly revision?: number | null;
  /**
   * What it asks for, as Markdown running text, for a round opened with a post; empty for a round that opened with
   * the review state, whose line the page writes in the reader's language.
   */
  readonly body: string;
}

/**
 * Everything the proposal page shows.
 */
export interface ProposalPageData {
  /** The project, for example XINI. */
  readonly project: { readonly key: string; readonly name: string };
  /** The proposal's text. */
  readonly proposal: ProposalText;
  /** Where it stands. */
  readonly workflow: Workflow;
  /** Who decides the next state. */
  readonly decider: Person;
  /** The conditions before the next state. */
  readonly checklist: readonly ChecklistItem[];
  /** The positions on the version shown. */
  readonly positions: Positions;
  /** The pinned review round, or `null`. */
  readonly reviewRound: ReviewRound | null;
  /** The posts, oldest first. */
  readonly posts: readonly Post[];
  /** The first post the viewer has not read yet, and how many of them there are. */
  readonly fresh: { readonly first: string | null; readonly count: number };
  /** The id of the newest post, which the viewer has read once the page shows it; `null` when nobody is signed in. */
  readonly readUpTo: string | null;
  /** The person looking, or `null` when nobody is signed in. */
  readonly viewer: Person | null;
  /**
   * Whether the viewer can post: `demo` shows the demo's notice, `sign-in` asks for a sign-in first, `open` posts,
   * `closed` means the discussion takes no more posts, and `reader` means the viewer was added to the project as a
   * reader and only reads.
   */
  readonly replying: "demo" | "sign-in" | "open" | "closed" | "reader";
  /** The people who may view the demo, for the role switch; empty outside the demo. */
  readonly viewers: readonly Person[];
  /** Whether the discussion and the decision are demo data. */
  readonly demo: boolean;
  /** The general topic the proposal grew out of, with its title, or `null`; left out by sources without topics. */
  readonly origin?: { readonly number: number; readonly title: string } | null;
  /** Positions, concerns, changes of state and the decision; left out where the source offers no reviewing. */
  readonly review?: Review;
}

/**
 * A post the viewer is about to send.
 */
export interface ReplyDraft {
  /** The words, as Markdown. */
  readonly body: string;
  /** The id of the post it answers, or `null`. */
  readonly replyTo: string | null;
  /**
   * The earlier post the new post quotes: its id, and the words picked in it as they read on the page, or `null` for
   * the whole post. Leave it out for a post that quotes no post.
   */
  readonly quoting?: { readonly post: string; readonly text: string | null };
  /** Words selected in the text that the post quotes, by the page's id of their section. */
  readonly passage?: { readonly section: string; readonly text: string };
  /** Whether the post raises a concern. */
  readonly concern?: boolean;
}

/**
 * Where the proposal page reads its data from.
 *
 * @example
 * ```ts
 * const data = await source.load("XINI", "XIP-0004", viewerId);
 * ```
 */
export interface ProposalSource {
  /**
   * Loads a proposal page as one person sees it.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param viewer - the id of the person looking
   * @returns the page's data
   * @throws an error when the proposal cannot be loaded
   */
  load(project: string, number: string, viewer: string): Promise<ProposalPageData>;

  /**
   * Sends a post to the proposal's discussion.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param draft - the post
   * @returns when the post is stored
   * @throws an error when it is not stored; the draft is then still the viewer's
   */
  reply(project: string, number: string, draft: ReplyDraft): Promise<void>;

  /**
   * Notes that the viewer has read the discussion up to a post, so the next visit counts only what follows.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param upTo - the id of the last post read
   * @returns when the note is stored
   */
  markRead(project: string, number: string, upTo: string): Promise<void>;

  /** The actions of reviewing and deciding; left out where the source offers none, as in the demo. */
  readonly review?: ReviewSource;
}
