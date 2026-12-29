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
 * The review parts of the decision band: the action at its end, the counts that open who said what, and the button
 * by the state line.
 *
 * @packageDocumentation
 */

import type { TFunction } from "i18next";
import { ArrowRightLeft, Hourglass, Inbox } from "lucide-react";
import { useId, useLayoutEffect, useRef, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { Link, pathOf, proposalNumberOf } from "@/app/router.tsx";
import { formatDay } from "@/lib/time.ts";
import type { ProposalPageData, StateKind } from "@/pages/proposal/proposal-source.ts";
import { outcomes } from "@/pages/proposal/review/decide-dialog.tsx";
import { STANCES } from "@/pages/proposal/review/position-dialog.tsx";
import { useReview } from "@/pages/proposal/review/review-context.ts";
import {
  askedFor,
  DECIDED_KINDS,
  maySeeDecide,
  nextStep,
  stateMoves,
  type NextStep,
  type Review,
  type ReviewTransition,
  type Stance,
} from "@/pages/proposal/review/review-model.ts";
import { Button, buttonClass } from "@/ui/button.tsx";

/** The color of the person's own stance. */
const TONE: Readonly<Record<Stance, string>> = {
  support: "text-state-done-text",
  concern: "text-state-concern-text",
  objection: "text-state-objection-text",
};

/**
 * The icon of the person's own stance, in its color.
 *
 * @param props - the person's stance, as `stance`
 * @returns the icon
 */
function MineIcon({ stance }: { readonly stance: Stance }): ReactElement | null {
  const entry = STANCES.find((candidate) => candidate.stance === stance);
  if (entry === undefined) return null;
  const Icon = entry.icon;
  return <Icon className={`size-3.5 ${entry.tone}`} strokeWidth={1.75} aria-hidden="true" />;
}

/**
 * Whether the band offers "Decide…" at its end: to the decider, where the next step along the path is a decision.
 *
 * @remarks
 * Where the next step is no decision, as from a draft into review, a "Decide…" would offer only the early ends and
 * hide the real next step; the decider then finds the outcomes with the other moves, by the state.
 *
 * @param data - the page's data
 * @param review - the review the person sees
 * @returns whether the band shows "Decide…"
 */
export function decidesInBand(data: ProposalPageData, review: Review): boolean {
  const next = data.workflow.next;
  return (
    data.viewer !== null &&
    data.viewer.id === data.decider.id &&
    maySeeDecide(review) &&
    next !== null &&
    review.transitions.some((move) => move.to === next.key && move.decided)
  );
}

/**
 * The moves the button by the state line opens: the changes of state the person may make or ask for, and the
 * outcomes the person decides where the band does not offer them itself.
 *
 * @param data - the page's data
 * @param review - the review the person sees, or `undefined`
 * @returns the moves
 */
export function bandMoves(data: ProposalPageData, review: Review | undefined): readonly ReviewTransition[] {
  if (review === undefined) return [];
  const decider = data.viewer !== null && data.viewer.id === data.decider.id;
  const decided = decider && !decidesInBand(data, review) ? outcomes(review.transitions) : [];
  // A move already asked for is not offered to ask again; the band says that it waits instead.
  const open = stateMoves(review).filter((move) => move.allowed || !askedFor(review, move.to));
  return [...open, ...decided];
}

/**
 * The band's one next step for the person looking.
 *
 * @param data - the page's data
 * @param review - the review the person sees
 * @returns the step, or `null` where none stands out
 */
export function bandStep(data: ProposalPageData, review: Review): NextStep | null {
  return nextStep(review, { current: data.workflow.current.kind, next: data.workflow.next?.key ?? null });
}

/**
 * Whether the band's end holds the move the person makes next, so the state line offers no second button for it:
 * answering an ask, deciding, or the move a draft waits for.
 *
 * @param data - the page's data
 * @param review - the review the person sees
 * @returns whether the band's end leads to the moves
 */
export function movesAtEnd(data: ProposalPageData, review: Review): boolean {
  const step = bandStep(data, review);
  return decidesInBand(data, review) || step?.kind === "answer" || step?.kind === "move" || step?.kind === "revise";
}

/**
 * The moves the dialog behind "Other moves…" leaves out: the one the band's main action makes, and every outcome where
 * the band offers the decision itself, so no move is offered twice.
 *
 * @param data - the page's data
 * @param review - the review the person sees
 * @param besides - the key of the state the main action leads to, or `null` where it is the decision
 * @returns the keys of the states to leave out
 */
export function otherMovesExcept(data: ProposalPageData, review: Review, besides: string | null): readonly string[] {
  const decided = besides === null || decidesInBand(data, review) ? outcomes(review.transitions).map((move) => move.to) : [];
  return besides === null ? decided : [besides, ...decided];
}

/**
 * When the decision the band offers waits for a minimum time in the current state: the outcome the path leads to and
 * when it opens.
 *
 * @param data - the page's data
 * @param review - the review the person sees
 * @returns the outcome and the moment, or `null` where the outcome is open or the band offers no decision
 */
export function decisionWaits(data: ProposalPageData, review: Review): { readonly move: ReviewTransition; readonly opensAt: string } | null {
  if (!decidesInBand(data, review)) return null;
  const move = review.transitions.find((candidate) => candidate.to === data.workflow.next?.key && candidate.decided);
  const opensAt = move?.opensAt ?? null;
  return move === undefined || opensAt === null ? null : { move, opensAt };
}

/**
 * The quiet link under the band's main action to the other moves, where there are any besides the one offered.
 *
 * @param props - the key of the state the main action leads to, or `null` for a decision
 * @returns the link, or nothing
 */
function OtherMoves({ besides }: { readonly besides: string | null }): ReactElement | null {
  const { t } = useTranslation();
  const context = useReview();
  if (context === null) return null;
  const others = bandMoves(context.data, context.review).filter((move) => move.to !== besides && !(besides === null && move.decided));
  if (others.length === 0) return null;
  return (
    <button
      type="button"
      aria-haspopup="dialog"
      className="text-caption font-semibold text-accent-text hover:underline"
      onClick={() => context.open({ kind: "state", except: otherMovesExcept(context.data, context.review, besides) })}
    >
      {t("review.otherMoves")}
    </button>
  );
}

/**
 * Names a move as the button that opens its dialog: the review by what it starts, or by sending it back where the
 * proposal was returned for revision, other states by name.
 *
 * @param move - the move
 * @param from - the kind of the current state
 * @param t - the translation
 * @returns the label
 */
function moveLabel(move: ReviewTransition, from: StateKind, t: TFunction): string {
  if (move.allowed || move.decided) {
    if (move.kind !== "review") return t("review.moveToState", { state: move.name });
    return from === "parked" ? t("review.sendBack") : t("review.startReview");
  }
  return move.kind === "review" ? t("review.askReview") : t("review.askForState", { state: move.name });
}

/**
 * The band's end for the next step: an own ask that waits, the move a draft waits for, or the parts the author still
 * has to fill in. An ask to answer has its own row on top of the band.
 *
 * @param props - the step, and the quiet offer of a position under it, if any
 * @returns the band's end
 */
function StepAction({ step, take }: { readonly step: Exclude<NextStep, { readonly kind: "answer" }>; readonly take: ReactNode }): ReactElement {
  const { t, i18n } = useTranslation();
  const context = useReview();
  const from = context?.data.workflow.current.kind ?? "draft";
  if (step.kind === "waiting") {
    const names = new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(step.ask.waitingFor.map((person) => person.name));
    return (
      <div className="flex max-w-[16rem] flex-col items-end text-right">
        <span className="flex items-center gap-1.5 font-semibold text-foreground">
          <Hourglass className="size-3.5 flex-none text-text-secondary" strokeWidth={1.75} aria-hidden="true" />
          {t("review.askedByYou", { state: context?.review.transitions.find((move) => move.to === step.ask.to)?.name ?? step.ask.to, date: formatDay(step.ask.at, i18n.language) })}
        </span>
        <small className="text-caption text-balance text-muted-foreground">
          {names === "" ? t("review.askWaitingAnyone") : t("review.askWaiting", { names })}
        </small>
        {take}
      </div>
    );
  }
  if (step.kind === "move") {
    return (
      <>
        <Button variant="primary" aria-haspopup="dialog" onClick={() => context?.open({ kind: "state", to: step.move.to, only: true })} aria-describedby="band-step-hint">
          {moveLabel(step.move, from, t)}
        </Button>
        <small id="band-step-hint" className="hidden max-w-[11rem] text-right text-caption text-balance text-muted-foreground sm:block">
          {step.move.allowed ? t("review.moveHint") : t("review.askHint")}
        </small>
        <OtherMoves besides={step.move.to} />
        {take}
      </>
    );
  }
  const number = context === null ? null : proposalNumberOf(context.data.proposal.number);
  const editor = context === null || number === null ? null : pathOf({ page: "edit-proposal", project: context.data.project.key, number });
  if (step.kind === "revise") {
    // Returned for revision and not revised yet: the new version comes first, and sending it back stays one step away.
    return (
      <>
        {editor === null ? (
          <span className="font-semibold text-foreground">{t("versions.newVersion")}</span>
        ) : (
          <Link to={editor} data-variant="primary" className={buttonClass("primary")} aria-describedby="band-step-hint">
            {t("versions.newVersion")}
          </Link>
        )}
        <small id="band-step-hint" className="hidden max-w-[11rem] text-right text-caption text-balance text-muted-foreground sm:block">
          {t("review.reviseHint")}
        </small>
        <Button variant="secondary" className="h-8 px-3" aria-haspopup="dialog" onClick={() => context?.open({ kind: "state", to: step.move.to, only: true })}>
          {moveLabel(step.move, from, t)}
        </Button>
        <OtherMoves besides={step.move.to} />
        {take}
      </>
    );
  }
  return (
    <>
      {editor === null ? (
        <span className="font-semibold text-foreground">{t("review.fillParts", { count: step.missing })}</span>
      ) : (
        <Link to={editor} data-variant="primary" className={buttonClass("primary")} aria-describedby="band-step-hint">
          {t("review.fillParts", { count: step.missing })}
        </Link>
      )}
      <small id="band-step-hint" className="hidden max-w-[11rem] text-right text-caption text-balance text-muted-foreground sm:block">
        {t("review.fillHint", { state: step.move.transition.name })}
      </small>
      {take}
    </>
  );
}

/**
 * The words of an ask, clamped to two lines with a way to read all of them where they run longer.
 *
 * @param props - the asker's words
 * @returns the quote
 */
function AskReason({ reason }: { readonly reason: string }): ReactElement {
  const { t } = useTranslation();
  const ref = useRef<HTMLSpanElement>(null);
  const [open, setOpen] = useState(false);
  const [long, setLong] = useState(false);
  // Whether the words run past two lines is known only once they are laid out, and again after the width changed.
  useLayoutEffect(() => {
    const element = ref.current;
    if (element === null || open) return undefined;
    const measure = () => setLong(element.scrollHeight > element.clientHeight + 1);
    measure();
    window.addEventListener("resize", measure);
    return () => window.removeEventListener("resize", measure);
  }, [reason, open]);
  return (
    <p className="mt-0.5 text-text-secondary">
      <span ref={ref} className={open ? "block" : "line-clamp-2"}>
        {t("review.askQuote", { reason })}
      </span>
      {long || open ? (
        <button type="button" aria-expanded={open} className="text-caption font-semibold text-accent-text hover:underline" onClick={() => setOpen(!open)}>
          {open ? t("review.askLess") : t("review.askMore")}
        </button>
      ) : null}
    </p>
  );
}

/**
 * The row on top of the band for one who was asked to move the proposal: who asks for which state, their words, and
 * the move or a decline right there. For the person asked, it is the main thing on the page.
 *
 * @returns the row, or nothing where no ask waits on the person looking
 */
export function BandRequest(): ReactElement | null {
  const { t, i18n } = useTranslation();
  const context = useReview();
  if (context === null) return null;
  const step = bandStep(context.data, context.review);
  if (step?.kind !== "answer") return null;
  const reason = step.ask.reason.trim();
  return (
    <div className="mb-3 flex flex-col gap-2.5 rounded-[12px] bg-wash-quiet px-3 py-2.5 sm:flex-row sm:items-center sm:gap-5">
      <div className="min-w-0 flex-1">
        <p className="flex items-start gap-1.5 font-semibold text-foreground">
          <Inbox className="mt-0.5 size-3.5 flex-none text-accent-text" strokeWidth={1.75} aria-hidden="true" />
          <span>
            {t("review.asksYou", { name: step.ask.by.name, state: step.move.name })}
            <span className="font-normal text-muted-foreground"> · {formatDay(step.ask.at, i18n.language)}</span>
          </span>
        </p>
        {reason === "" ? null : <AskReason reason={reason} />}
      </div>
      <div className="flex flex-none flex-col items-start gap-1 sm:items-end">
        <span className="flex flex-wrap gap-2">
          <Button variant="secondary" className="h-8 px-3" aria-haspopup="dialog" onClick={() => context.open({ kind: "decline", to: step.ask.to })}>
            {t("review.declineAsk")}
          </Button>
          <Button variant="primary" className="h-8 px-3" aria-haspopup="dialog" onClick={() => context.open({ kind: "state", to: step.ask.to, only: true })}>
            {moveLabel(step.move, context.data.workflow.current.kind, t)}
          </Button>
        </span>
        <OtherMoves besides={step.move.to} />
      </div>
    </div>
  );
}

/**
 * The action at the end of the band, one next step: one's own ask that waits, the decision for the decider (or, while
 * a minimum time in the state holds the outcome up, when it opens), on a draft the move it waits for or the parts its
 * author still has to fill in, else taking or changing a position. A draft without a version says that it is not
 * published yet, and a decided proposal that positions are closed. An ask to answer stands in its own row on top, so
 * here only a position follows it.
 *
 * @returns the action, or `null` where the page offers no reviewing or nothing is left for the end
 */
export function BandReviewAction(): ReactElement | null {
  const { t, i18n } = useTranslation();
  const context = useReview();
  const mineId = useId();
  if (context === null) return null;
  const { review, data, open } = context;
  const decider = data.viewer !== null && data.viewer.id === data.decider.id;
  const decide = decidesInBand(data, review);
  const mine = review.mine;
  // Once decided, a position changes nothing; the page offers none even where an older server still would.
  const decidedNow = DECIDED_KINDS.has(data.workflow.current.kind);
  // A draft is not up for positions yet, and one returned for revision is back with its authors: nobody is offered
  // one there, and only one already held still shows.
  const draft = data.workflow.current.kind === "draft";
  const parked = data.workflow.current.kind === "parked";
  // An author takes no position on their own proposal; one held already still shows, so it can be changed.
  const mayTake = review.mayTakePosition && !decidedNow && !review.authored && !draft && !parked;
  const step = bandStep(data, review);
  const quietTake =
    mayTake && mine === null ? (
      <button type="button" className="text-caption font-semibold text-accent-text hover:underline" onClick={() => open({ kind: "position" })}>
        {t("review.take")}
      </button>
    ) : null;

  const position =
    review.mayTakePosition && !decidedNow && mine !== null ? (
      <span className="flex items-center gap-2 text-right">
        {/* On a phone the stance's short name stands for the line; the full line is still read out with the button. */}
        <span className={`text-caption font-semibold sm:hidden ${TONE[mine.stance]}`} aria-hidden="true" data-testid="mine-short">
          {t(`review.stance_${mine.stance}`)}
        </span>
        <span id={mineId} className="hidden flex-col items-end sm:flex">
          <span className={`font-semibold ${TONE[mine.stance]}`}>{t(`review.mine_${mine.stance}`)}</span>
          {mine.carried ? <small className="text-caption text-muted-foreground">{t("review.setOn", { version: mine.revision })}</small> : null}
        </span>
        <Button variant="secondary" className="h-8 gap-1.5 px-3" onClick={() => open({ kind: "position" })} aria-describedby={mineId}>
          <MineIcon stance={mine.stance} />
          {t("review.change")}
        </Button>
      </span>
    ) : null;

  if (step?.kind === "answer") return position ?? quietTake;
  if (step !== null && step.kind !== "fill") return <StepAction step={step} take={position ?? quietTake} />;
  if (decide) {
    const next = data.workflow.next;
    // Moving an accepted proposal on to what ships is a delivery step, named for what it records, not a decision.
    const delivery = next?.kind === "delivered";
    const nextMove = review.transitions.find((move) => move.to === next?.key);
    const label = delivery ? t("review.markAs", { state: nextMove?.name ?? next?.key ?? "" }) : t("review.decide");
    const waits = decisionWaits(data, review);
    if (waits !== null) {
      // The outcome waits for its time: say from when, and keep the decision a quiet way to the outcomes open now.
      const othersOpen = outcomes(review.transitions).some((move) => move.to !== waits.move.to && move.allowed);
      return (
        <>
          <span className="flex items-center gap-1.5 font-semibold text-foreground">
            <Hourglass className="size-3.5 flex-none text-text-secondary" strokeWidth={1.75} aria-hidden="true" />
            {t("review.possibleFrom", { state: waits.move.name, date: formatDay(waits.opensAt, i18n.language) })}
          </span>
          <small id="band-decide-hint" className="hidden max-w-[14rem] text-right text-caption text-balance text-muted-foreground sm:block">
            {othersOpen ? t("review.possibleFromOthers") : t("review.possibleFromWait")}
          </small>
          <Button variant="secondary" className="h-8 px-3" aria-haspopup="dialog" onClick={() => open({ kind: "decide", to: null })} aria-describedby="band-decide-hint">
            {label}
          </Button>
          <OtherMoves besides={null} />
          {position ?? quietTake}
        </>
      );
    }
    return (
      <>
        <Button variant="primary" aria-haspopup="dialog" onClick={() => open(delivery ? { kind: "decide", to: next?.key ?? null, only: true } : { kind: "decide", to: null })} aria-describedby="band-decide-hint">
          {label}
        </Button>
        <small id="band-decide-hint" className="hidden max-w-[10rem] text-right text-caption text-balance text-muted-foreground sm:block">
          {delivery ? (nextMove?.needsNote === false ? t("review.markAsHint") : t("review.markAsHintNote")) : t("review.decideHint")}
        </small>
        <OtherMoves besides={null} />
        {position ?? quietTake}
      </>
    );
  }
  if (step !== null) return <StepAction step={step} take={position ?? quietTake} />;
  if (position !== null) return position;
  if (mayTake) {
    return (
      <>
        <Button variant="primary" onClick={() => open({ kind: "position" })} aria-describedby="band-take-hint">
          {t("review.take")}
        </Button>
        <small id="band-take-hint" className="hidden max-w-[10rem] text-right text-caption text-balance text-muted-foreground sm:block">
          {t("review.takeHint")}
        </small>
      </>
    );
  }
  const [title, hint] =
    data.proposal.version === 0
      ? [t("band.unpublished"), t("band.unpublishedHint")]
      : decidedNow
        ? [t("band.positionsClosed"), review.decision === null ? t("band.positionsClosedBefore") : t("band.positionsClosedHint")]
        : parked
          ? [t("band.withAuthor"), t("band.withAuthorHint")]
          : // The line that one's reply and position count speaks only to those who may take a position now, and they are
          // offered one above: the author, a reader, one signed out and anyone on a draft get no such line.
          [decider ? t("band.youDecideHere") : t("band.decidedBy", { name: data.decider.name }), null];
  return (
    <div className="flex flex-col items-start text-left lg:items-end lg:text-right">
      <span className="font-semibold text-foreground">{title}</span>
      {hint === null ? null : <small className="hidden max-w-[9rem] text-caption text-balance text-muted-foreground sm:block">{hint}</small>}
      {quietTake}
    </div>
  );
}

/**
 * A count of the band that opens the list of who holds the stance, where the page offers reviewing.
 *
 * @param props - the stance, the classes and the count's content
 * @returns a button, or the plain count
 */
export function BandCount({
  stance,
  className,
  children,
}: {
  readonly stance: Stance;
  readonly className: string;
  readonly children: ReactNode;
}): ReactElement {
  const context = useReview();
  if (context === null) return <span className={className}>{children}</span>;
  return (
    <button
      type="button"
      aria-haspopup="dialog"
      onClick={() => context.open({ kind: "who", stance })}
      className={`${className} -mx-1 rounded-[6px] px-1 transition-colors duration-150 hover:bg-glass-hover`}
    >
      {children}
    </button>
  );
}

/**
 * Whether a move is the author's own withdrawal, the one the page header offers as "Withdraw": a move its author may
 * make to a state that ends the proposal, with no decision behind it.
 *
 * @param review - the review the person sees
 * @param move - the move
 * @returns whether the header offers the move already
 */
export function isWithdrawal(review: Review, move: ReviewTransition): boolean {
  return review.authored && move.kind === "closed" && move.allowed && !move.decided;
}

/**
 * The button by the state line that moves the proposal on, for those who may: named "Start review…" where starting the
 * review is the one move open, "Move or decide…" where it also leads to outcomes, "Change state" otherwise.
 *
 * @returns the button, or nothing where no move is open to the person or the band's end already leads to the moves
 */
export function BandStateButton(): ReactElement | null {
  const { t } = useTranslation();
  const context = useReview();
  const every = context === null ? [] : bandMoves(context.data, context.review);
  // The header's "Withdraw" makes the author's own withdrawal already; offering it here too would be a second way.
  const withdrawals = context === null ? [] : every.filter((move) => isWithdrawal(context.review, move)).map((move) => move.to);
  const moves = every.filter((move) => !withdrawals.includes(move.to));
  // Where the band's end leads to the moves, a second button here would read as a second way.
  if (context === null || moves.length === 0 || movesAtEnd(context.data, context.review)) return null;
  // A single move into review is named for what it starts; anything else opens the full choice.
  const only = moves.length === 1 ? moves[0] : undefined;
  const label =
    only?.kind === "review" && !only.decided
      ? only.allowed
        ? t("review.startReview")
        : t("review.askReview")
      : moves.some((move) => move.decided)
        ? t("review.moveOrDecide")
        : t("review.move");
  return (
    <button
      type="button"
      aria-haspopup="dialog"
      onClick={() => context.open({ kind: "state", except: withdrawals })}
      className="inline-flex h-7 items-center gap-1.5 self-start rounded-[8px] whitespace-nowrap border border-border px-2 text-caption font-semibold text-text-secondary transition-colors duration-150 hover:bg-glass-hover hover:text-foreground"
    >
      <ArrowRightLeft className="size-3.5" strokeWidth={1.75} aria-hidden="true" />
      {label}
    </button>
  );
}
