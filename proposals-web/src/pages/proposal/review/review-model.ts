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
 * What the proposal page knows about reviewing and deciding a proposal, and the actions it offers: positions, concerns,
 * changes of state and the decision.
 *
 * @packageDocumentation
 */

import type { Person, PostWording, StateKind } from "@/pages/proposal/proposal-source.ts";

/** A stance a person takes on a version. */
export type Stance = "support" | "concern" | "objection";

/** What stands in the way of a change of state. */
export interface ReviewRefusal {
  /** The rule, such as `role`, `required-missing` or `open-objections`. */
  readonly reason: string;
  /** The server's words for it, or `null`. */
  readonly detail: string | null;
  /** The parts of the newest version still empty, for `required-missing`; absent or empty otherwise. */
  readonly missing?: readonly ReviewMissing[];
}

/** A part of the proposal a state requires that the newest version leaves empty. */
export interface ReviewMissing {
  /** The part's key: `title`, `group`, or the key of a field or section. */
  readonly key: string;
  /** What kind of part it is. */
  readonly kind: "title" | "group" | "field" | "section";
  /** The template's name for a field or section; the key for the title and the group, which the page names. */
  readonly name: string;
}

/** A state the proposal can move to from where it stands. */
export interface ReviewTransition {
  /** The target state's key. */
  readonly to: string;
  /** The target state's name. */
  readonly name: string;
  /** What the target state means. */
  readonly kind: StateKind;
  /** Whether it is a decided state, which only a decision reaches. */
  readonly decided: boolean;
  /** Whether the person looking may make the change now. */
  readonly allowed: boolean;
  /** Whether the template asks for a written reason with the change; absent counts as asking for one. */
  readonly needsNote?: boolean;
  /** What stands in the way. */
  readonly refusals: readonly ReviewRefusal[];
  /** Whether the person looking may ask for the change instead. */
  readonly askAllowed: boolean;
  /** What stands in the way of asking for it; absent or empty where asking is open or nobody may ask. */
  readonly askRefusals?: readonly ReviewRefusal[];
  /**
   * When a minimum time in the current state that still holds the move up runs out, as an ISO timestamp; absent or
   * `null` where no such time stands in the way.
   */
  readonly opensAt?: string | null;
}

/** A position someone holds on the newest version. */
export interface ReviewPosition {
  /** Who holds it. */
  readonly person: Person;
  /** The stance. */
  readonly stance: Stance;
  /** The version it was set on. */
  readonly revision: number;
  /** Whether it was set on an older version and is carried over. */
  readonly carried: boolean;
}

/** An open concern a decision has to answer. */
export interface ReviewConcern {
  /** The page's id of the post. */
  readonly post: string;
  /** The post's number in the discussion. */
  readonly seq: number;
  /** Who raised it. */
  readonly author: Person;
  /** The words, or `null` when the post is hidden from the person looking. */
  readonly body: string | null;
  /** The quoted passage, or `null`. */
  readonly quote: string | null;
  /** Whether a moderator hid the post; a decision still answers it. */
  readonly hidden: boolean;
  /** That an author marked it answered in a version, with the author's note, or `null`. */
  readonly answered: ReviewAnswered | null;
}

/** That an author answered a concern in a version. */
export interface ReviewAnswered {
  /** The version that answers it. */
  readonly version: number;
  /** Who marked it answered. */
  readonly by: Person;
  /** What the author said about it; may be empty. */
  readonly note: string;
}

/** A concern or objection a person holds, which a decision may answer. */
export interface ReviewHeld {
  /** Who holds it. */
  readonly person: Person;
  /** The stance. */
  readonly stance: "concern" | "objection";
  /** The version it was set on, when that is an older one and it is carried over; otherwise `null`. */
  readonly carriedFrom: number | null;
}

/** One answer of a recorded decision. */
export interface ReviewDecisionAnswer {
  /** The page's id of the concern post it answers, or `null`. */
  readonly post: string | null;
  /** The person whose position it answers, or `null`. */
  readonly person: Person | null;
  /** The stance it answers, or `null`. */
  readonly stance: Stance | null;
  /** The answer; empty when the decider left it unanswered. */
  readonly answer: string;
}

/** A recorded decision, pinned in the discussion. */
export interface ReviewDecision {
  /** The page's id of the decision post. */
  readonly post: string;
  /** The outcome's name. */
  readonly outcome: string;
  /** The decided state's key. */
  readonly to: string;
  /** Who decided. */
  readonly by: Person;
  /** The agent that decided for them, an empty string for one without a name, or `null`/absent when they did it. */
  readonly agent?: string | null;
  /** When. */
  readonly at: string;
  /** The version decided on. */
  readonly revision: number;
  /** The reason, or `null` when it is hidden from the person looking. */
  readonly reason: string | null;
  /** The answers to concerns and positions. */
  readonly answers: readonly ReviewDecisionAnswer[];
  /**
   * The decision that followed this one without a note, such as a delivery after an acceptance, or `null`. The card
   * then keeps this decision's reason and says what came after it, so a later move without words never hides it.
   */
  readonly followedBy?: ReviewDecisionFollowUp | null;
}

/** A decision made after the pinned one without a note. */
export interface ReviewDecisionFollowUp {
  /** The outcome's name. */
  readonly outcome: string;
  /** The decided state's key. */
  readonly to: string;
  /** Who decided. */
  readonly by: Person;
  /** The agent that decided for them, an empty string for one without a name, or `null`/absent when they did it. */
  readonly agent?: string | null;
  /** When. */
  readonly at: string;
  /** The version decided on. */
  readonly revision: number;
}

/** Everything about reviewing and deciding the proposal, as the person looking sees it. */
export interface Review {
  /** The newest version, the one positions and decisions are taken on. */
  readonly revision: number;
  /** The key of the state the proposal is in. */
  readonly state: string;
  /**
   * The person's own position, or `null`: the stance, whether it was set on an older version and is carried over, and
   * the version it was set on.
   */
  readonly mine: { readonly stance: Stance; readonly carried: boolean; readonly revision: number } | null;
  /** Whether the person may take a position. */
  readonly mayTakePosition: boolean;
  /** Every position on the newest version. */
  readonly positions: readonly ReviewPosition[];
  /** The states the proposal can move to. */
  readonly transitions: readonly ReviewTransition[];
  /** The open concern posts, hidden ones included, which a decision has to answer. */
  readonly openConcerns: readonly ReviewConcern[];
  /** The concerns and objections people hold on the newest version. */
  readonly held: readonly ReviewHeld[];
  /** The latest decision, or `null`. */
  readonly decision: ReviewDecision | null;
  /** Whether the person moderates the discussion: owns the project or decides. */
  readonly moderates: boolean;
  /** Whether the person may mark a post as answered: an author of the proposal or the project's owner. */
  readonly answers: boolean;
  /** Whether the person looking is one of the proposal's authors. */
  readonly authored: boolean;
  /**
   * Whether the newest version was published since the proposal entered its current state; absent counts as yes. A
   * proposal returned for revision without one has not been revised yet.
   */
  readonly revisedInState?: boolean;
  /** The asks for a change of state still open, oldest first. */
  readonly asks: readonly ReviewAsk[];
  /** The asks declined since the proposal last moved and not asked again, oldest first. */
  readonly declined: readonly ReviewDeclined[];
}

/** An open ask for a change of state, as the band shows it. */
export interface ReviewAsk {
  /** Who asked. */
  readonly by: Person;
  /** Whether the person looking asked. */
  readonly mine: boolean;
  /** When, as an ISO timestamp. */
  readonly at: string;
  /** The key of the state asked for. */
  readonly to: string;
  /** The asker's words; empty if none. */
  readonly reason: string;
  /** The people who may make the move. */
  readonly waitingFor: readonly Person[];
  /** Whether the person looking may decline it. */
  readonly mayDecline: boolean;
}

/** An ask that was declined, with the reason the asker reads. */
export interface ReviewDeclined {
  /** Who declined. */
  readonly by: Person;
  /** When, as an ISO timestamp. */
  readonly at: string;
  /** The key of the state that was asked for. */
  readonly to: string;
  /** Why the move was not made. */
  readonly reason: string;
}

/** One answer of a decision about to be made. */
export interface DecisionAnswerDraft {
  /** The page's id of the concern post it answers, for a concern post. */
  readonly post?: string;
  /** The account id of the person whose position it answers, for a held position. */
  readonly person?: string;
  /** The answer. */
  readonly answer: string;
}

/**
 * The actions of reviewing and deciding, which the page's source carries out.
 *
 * @remarks
 * Every action throws the server's error when it fails, so the page can say why; the page reloads after each one.
 */
export interface ReviewSource {
  /**
   * Takes, changes or withdraws the person's position on the newest version.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param revision - the newest version
   * @param stance - the stance, or `null` to withdraw
   * @param reason - why, posted to the discussion when not blank
   * @returns when it is stored
   */
  setPosition(project: string, number: string, revision: number, stance: Stance | null, reason: string): Promise<void>;

  /**
   * Changes the proposal's state, or asks for the change.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param change - the state seen, the target, the reason and whether to ask only
   * @returns when it is stored
   * @throws ApiError with problem `decision-required` when only a decision reaches the target
   */
  changeState(
    project: string,
    number: string,
    change: { readonly from: string; readonly to: string; readonly reason: string; readonly ask: boolean },
  ): Promise<void>;

  /**
   * Declines the open ask for a change of state, so the asker reads why the move is not made now.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param decline - the state asked for and the reason
   * @returns when it is stored
   * @throws ApiError with problem `ask-not-open` when the ask ended meanwhile
   */
  declineAsk(project: string, number: string, decline: { readonly to: string; readonly reason: string }): Promise<void>;

  /**
   * Decides the proposal.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param decision - the state seen, the outcome, the version, the reason and the answers
   * @returns when it is stored
   */
  decide(
    project: string,
    number: string,
    decision: {
      readonly from: string;
      readonly to: string;
      readonly revision: number;
      readonly reason: string;
      readonly answers: readonly DecisionAnswerDraft[];
    },
  ): Promise<void>;

  /**
   * Resolves a concern the person raised.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param post - the page's id of the concern post
   * @param note - what settled it
   * @param revision - the version that settled it
   * @returns when it is stored
   */
  resolveConcern(project: string, number: string, post: string, note: string, revision: number): Promise<void>;

  /**
   * Opens a resolved concern again.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param post - the page's id of the concern post
   * @returns when it is stored
   */
  reopenConcern(project: string, number: string, post: string): Promise<void>;

  /**
   * Marks a post as answered in a version.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param post - the page's id of the post
   * @param revision - the version that answers it
   * @param note - what the author says about it
   * @returns when it is stored
   */
  address(project: string, number: string, post: string, revision: number, note: string): Promise<void>;

  /**
   * Replaces the words of the person's own post; the earlier wording stays in its history.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param post - the page's id of the post
   * @param body - the new words
   * @param version - the wording the edit starts from
   * @returns when it is stored
   */
  editPost(project: string, number: string, post: string, body: string, version: number): Promise<void>;

  /**
   * Reads every wording of a post, oldest first.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param post - the page's id of the post
   * @returns the wordings
   */
  postHistory(project: string, number: string, post: string): Promise<readonly PostWording[]>;

  /**
   * Hides a post as a moderator, with a reason.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param post - the page's id of the post
   * @param reason - why, shown to the author and the moderators
   * @returns when it is stored
   */
  hidePost(project: string, number: string, post: string, reason: string): Promise<void>;

  /**
   * Shows a hidden post again, as a moderator.
   *
   * @param project - the project's key
   * @param number - the proposal's number
   * @param post - the page's id of the post
   * @returns when it is stored
   */
  restorePost(project: string, number: string, post: string): Promise<void>;
}

/** The decided kinds of state, which only a decision reaches. */
export const DECIDED_KINDS: ReadonlySet<StateKind> = new Set<StateKind>(["accepted", "delivered", "closed"]);

/**
 * Tells whether the person looking may decide: a decided state is open to them by role, even if a rule such as an open
 * objection still stands in the way.
 *
 * @param review - the review, or `undefined`
 * @returns whether to offer the decision
 */
export function maySeeDecide(review: Review | undefined): boolean {
  return (
    review !== undefined &&
    review.transitions.some(
      (option) => option.decided && !option.refusals.some((refusal) => refusal.reason === "role" || refusal.reason === "no-such-transition"),
    )
  );
}

/**
 * The changes of state the person may make or ask for that are not decisions.
 *
 * @param review - the review, or `undefined`
 * @returns the changes
 */
export function stateMoves(review: Review | undefined): readonly ReviewTransition[] {
  return review === undefined ? [] : review.transitions.filter((option) => !option.decided && (option.allowed || option.askAllowed));
}

/** A move the person could make or ask for once something is done, with what is still in the way. */
export interface BlockedMove {
  /** The move. */
  readonly transition: ReviewTransition;
  /** Whether the person may only ask for it, not make it. */
  readonly ask: boolean;
  /** What is in the way, without the reason a dialog asks for anyway. */
  readonly refusals: readonly ReviewRefusal[];
}

/**
 * Lists the moves that are closed to the person now but would open for them, such as the move to review while
 * required sections are empty. A move the person's role never opens is left out, and so is a decision, which has
 * its own place on the page.
 *
 * @param review - the review, or `undefined` where the page offers none
 * @returns the blocked moves in the template's order
 */
export function blockedMoves(review: Review | undefined): readonly BlockedMove[] {
  if (review === undefined) return [];
  const open = (refusals: readonly ReviewRefusal[]) => !refusals.some((refusal) => refusal.reason === "role" || refusal.reason === "no-such-transition");
  const blocking = (refusals: readonly ReviewRefusal[]) => refusals.filter((refusal) => refusal.reason !== "decision-note");
  const found: BlockedMove[] = [];
  for (const transition of review.transitions) {
    if (transition.decided || transition.allowed || transition.askAllowed) continue;
    const own = open(transition.refusals) ? blocking(transition.refusals) : null;
    const askRefusals = transition.askRefusals ?? [];
    const asked = own === null && askRefusals.length > 0 && open(askRefusals) ? blocking(askRefusals) : null;
    const refusals = own ?? asked;
    if (refusals !== null && refusals.length > 0) found.push({ transition, ask: own === null, refusals });
  }
  return found;
}

/**
 * The one next step the band offers the person looking, by the state line or at its end.
 *
 * - `answer`: someone asked for a move the person may make; the person makes it or declines the ask.
 * - `waiting`: the person asked for a move, and it waits for those who may make it.
 * - `move`: the person may make the next move along the path, or ask for it.
 * - `fill`: the person writes the proposal, and the next move waits on parts still empty.
 * - `revise`: the person writes a proposal returned for revision that has no new version yet; writing one comes before
 *   sending it back.
 */
export type NextStep =
  | { readonly kind: "answer"; readonly ask: ReviewAsk; readonly move: ReviewTransition }
  | { readonly kind: "waiting"; readonly ask: ReviewAsk }
  | { readonly kind: "move"; readonly move: ReviewTransition }
  | { readonly kind: "fill"; readonly move: BlockedMove; readonly missing: number }
  | { readonly kind: "revise"; readonly move: ReviewTransition };

/**
 * Finds the one next step the band offers: an ask waiting on the person first, then the person's own ask, then on a
 * draft, or for the authors of a proposal parked for revision, the move back into review or the parts still missing
 * for it. A proposal parked for revision without a new version since asks its authors for one first.
 *
 * @remarks
 * A decision has its own place at the band's end and is no next step here. Elsewhere the person's own moves stay with
 * the state button, since none of them is the obvious next one.
 *
 * @param review - the review, or `undefined`
 * @param context - the kind of the current state and the key of the next state along the path, or `null`
 * @returns the step, or `null` where none stands out
 */
export function nextStep(
  review: Review | undefined,
  context: { readonly current: StateKind; readonly next: string | null },
): NextStep | null {
  if (review === undefined) return null;
  for (const ask of review.asks) {
    const move = review.transitions.find((candidate) => candidate.to === ask.to);
    if (ask.mayDecline && !ask.mine && move !== undefined) return { kind: "answer", ask, move };
  }
  const mine = review.asks.find((ask) => ask.mine);
  if (mine !== undefined) return { kind: "waiting", ask: mine };
  // A draft waits for its move into review; so does a proposal parked for revision, but only on its authors' side.
  const waitsForMove = context.current === "draft" || (context.current === "parked" && review.authored);
  if (!waitsForMove || context.next === null) return null;
  const forward = review.transitions.find((move) => move.to === context.next && !move.decided);
  if (forward === undefined) return null;
  if (context.current === "parked" && review.revisedInState === false) return { kind: "revise", move: forward };
  if (forward.allowed || forward.askAllowed) return { kind: "move", move: forward };
  const blocked = blockedMoves(review).find((move) => move.transition.to === forward.to);
  if (blocked === undefined || !review.authored) return null;
  const missing = blocked.refusals.flatMap((refusal) => refusal.missing ?? []).length;
  return missing > 0 ? { kind: "fill", move: blocked, missing } : null;
}

/**
 * Whether the person asked for a move that is still open, so the band does not offer the same ask again.
 *
 * @param review - the review
 * @param to - the key of the state
 * @returns whether an ask for it is open
 */
export function askedFor(review: Review, to: string): boolean {
  return review.asks.some((ask) => ask.to === to);
}
