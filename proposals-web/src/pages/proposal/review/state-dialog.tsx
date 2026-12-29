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
 * The dialog that moves a proposal to another state of its template, or asks those who may for the move.
 *
 * @packageDocumentation
 */

import type { TFunction } from "i18next";
import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ApiError } from "@/api/client.ts";
import { formatDay } from "@/lib/time.ts";
import { failureText, useReview } from "@/pages/proposal/review/review-context.ts";
import { Modal } from "@/pages/proposal/review/modal.tsx";
import type { StateKind } from "@/pages/proposal/proposal-source.ts";
import type { ReviewRefusal, ReviewTransition } from "@/pages/proposal/review/review-model.ts";
import { StateIcon, useStateName } from "@/pages/proposal/states.tsx";
import { Button } from "@/ui/button.tsx";

/**
 * Says why a move is refused, in the catalog's words or the server's.
 *
 * @param refusals - the refusals of the move
 * @param t - the translation
 * @param until - when a minimum time in the state that holds the move up runs out, and the language to write the day
 *   in; without it, or without a moment, the waiting time is named without its end
 * @returns the reasons, joined
 */
export function refusalText(
  refusals: readonly ReviewRefusal[],
  t: TFunction,
  until?: { readonly opensAt?: string | null | undefined; readonly language: string },
): string {
  const opensAt = until?.opensAt ?? null;
  return refusals
    .map((refusal) =>
      refusal.reason === "review-period" && opensAt !== null && until !== undefined
        ? t("review.refusalUntil", { date: formatDay(opensAt, until.language) })
        : t(`review.refusal_${refusal.reason}`, { defaultValue: refusal.detail ?? refusal.reason }),
    )
    .join(" · ");
}

/**
 * Says in one line what moving to a state means: by the state's own key where the catalog knows it, else by its kind.
 *
 * @param move - the move
 * @param t - the translation
 * @returns the line
 */
export function meaningText(move: ReviewTransition, t: TFunction): string {
  return t(`review.meaning_${move.to}`, { defaultValue: t(`review.meaningKind_${move.kind}`) });
}

/**
 * Names the button that makes the only move a dialog offers, by what it does: the review by starting it, or by sending
 * the proposal back where it was returned for revision, other states by name.
 *
 * @param move - the move, one the person may make
 * @param from - the kind of the current state
 * @param t - the translation
 * @returns the label
 */
function loneConfirm(move: ReviewTransition, from: StateKind, t: TFunction): string {
  if (move.kind !== "review") return t("review.moveToConfirm", { state: move.name });
  return from === "parked" ? t("review.sendBackConfirm") : t("review.startReviewConfirm");
}

/**
 * The transitions the dialog lists: every move the template has from here, refused ones included so the person sees
 * why, but no outcome the person cannot decide; those belong to the decider.
 *
 * @param transitions - the transitions of the review
 * @returns the ones to list
 */
export function listedMoves(transitions: readonly ReviewTransition[]): readonly ReviewTransition[] {
  return transitions.filter(
    (move) =>
      !move.refusals.some((refusal) => refusal.reason === "no-such-transition") &&
      !(move.decided && move.refusals.some((refusal) => refusal.reason === "role")),
  );
}

/**
 * Puts the next step along the path first and keeps the order of the others.
 *
 * @param moves - the moves
 * @param next - the key of the next state along the path, or `null` at its end
 * @returns the moves, the next step first
 */
export function nextFirst(moves: readonly ReviewTransition[], next: string | null): readonly ReviewTransition[] {
  return [...moves.filter((move) => move.to === next), ...moves.filter((move) => move.to !== next)];
}

/**
 * Whether a move can be picked: made directly, asked for, or reached through a decision.
 *
 * @param move - the move
 * @returns whether the dialog lets the person pick it
 */
function pickable(move: ReviewTransition): boolean {
  return move.allowed || move.askAllowed || (move.decided && !move.refusals.some((refusal) => refusal.reason === "role"));
}

/**
 * The state dialog.
 *
 * @remarks
 * It lists the next step along the path first. It picks a move only where the person chose it already, by the button
 * that opened the dialog, or where it is the only one open; one who may only ask for a single move reads the dialog as
 * that ask.
 *
 * Opened by a button that names one move, it offers only that move; opened from "Other moves…", it leaves out the
 * moves the page offers elsewhere, so no move is offered twice.
 *
 * @param props - the move picked already, whether it is the only one offered, the moves to leave out, what closing
 *   does, and what a made move tells, as a sentence for the page's status line
 * @returns the dialog, or nothing outside a page that offers reviewing
 */
export function StateDialog({
  to: preset,
  only = false,
  except = [],
  onClose,
  onDone,
}: {
  readonly to?: string | undefined;
  readonly only?: boolean | undefined;
  readonly except?: readonly string[] | undefined;
  readonly onClose: () => void;
  readonly onDone?: (message: string) => void;
}): ReactElement | null {
  const { t, i18n } = useTranslation();
  const context = useReview();
  const stateName = useStateName();
  const transitions = context?.review.transitions ?? [];
  const every = nextFirst(listedMoves(transitions), context?.data.workflow.next?.key ?? null).filter((move) => !except.includes(move.to));
  const single = only && preset !== undefined && every.some((move) => move.to === preset);
  const moves = single ? every.filter((move) => move.to === preset) : every;
  const open = moves.filter(pickable);
  // One who may only ask holds no outcome either; naming who decides them reads as a refusal nobody asked about.
  const onlyAsks = open.length > 0 && open.every((move) => !move.allowed && !move.decided);
  // Outcomes only the decider may pick are not listed; the dialog names who decides them instead.
  const theirs =
    onlyAsks || single ? [] : transitions.filter((move) => move.decided && move.refusals.some((refusal) => refusal.reason === "role"));
  // A move picked where the dialog was opened, or the only one open, is picked already; otherwise nothing is.
  const [to, setTo] = useState<string | null>(
    preset !== undefined && open.some((move) => move.to === preset) ? preset : open.length === 1 ? (open[0]?.to ?? null) : null,
  );
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  if (context === null) return null;
  const { review, data } = context;
  const move = moves.find((candidate) => candidate.to === to) ?? null;
  const asking = move !== null && !move.allowed && move.askAllowed && !move.decided;
  // With one way on and nothing refused to explain, there is nothing to pick: the dialog names the move instead.
  const lone = moves.length === 1 && open.length === 1 && move !== null && !move.decided ? move : null;
  const from = data.workflow.current;

  const send = () => {
    if (move === null || busy) return;
    if (move.decided) {
      context.open({ kind: "decide", to: move.to });
      return;
    }
    setBusy(true);
    setFailure(null);
    context
      .run((source, project, number) =>
        source.changeState(project, number, { from: review.state, to: move.to, reason, ask: asking }),
      )
      .then(() => {
        onDone?.(
          asking
            ? t("review.askedNotice", { state: move.name })
            : t("review.movedNotice", { number: data.proposal.number, state: move.name }),
        );
        onClose();
      }, (error: unknown) => {
        setBusy(false);
        if (error instanceof ApiError && error.problem === "decision-required") {
          context.open({ kind: "decide", to: move.to });
          return;
        }
        setFailure(failureText(error, t));
      });
  };

  return (
    <Modal
      title={
        onlyAsks && open.length === 1 && open[0] !== undefined
          ? t("review.askTitle", { state: open[0].name })
          : (single || lone !== null) && moves[0] !== undefined
            ? t("review.moveOneTitle", { number: data.proposal.number, state: moves[0].name })
            : t("review.moveTitle", { number: data.proposal.number })
      }
      description={
        lone === null
          ? t("review.moveBody", { state: stateName(from) })
          : t("review.moveOneBody", { state: stateName(from), meaning: meaningText(lone, t) })
      }
      onClose={onClose}
      onSubmit={send}
      busy={busy}
      actions={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("review.cancel")}
          </Button>
          <Button variant="primary" type="submit" disabled={busy || move === null || !pickable(move)}>
            {move?.decided
              ? t("review.decide")
              : asking
                ? t("review.askConfirm")
                : lone === null
                  ? t("review.moveConfirm")
                  : loneConfirm(lone, from.kind, t)}
          </Button>
        </>
      }
    >
      {lone !== null ? null : (
        <fieldset className="flex flex-col gap-1.5">
          <legend className="mb-1 text-ui font-semibold">{t("review.moveTo")}</legend>
          {moves.map((option) => {
            const selectable = pickable(option);
            const note = option.decided
              ? t("review.moveDecides")
              : option.allowed
                ? null
                : option.askAllowed
                  ? t("review.moveAskOnly")
                  : `${t("review.moveRefused")}: ${refusalText(option.refusals, t, { opensAt: option.opensAt, language: i18n.language })}`;
            return (
              <label
                key={option.to}
                aria-disabled={!selectable}
                className="flex items-center gap-3 rounded-[12px] border border-border px-3 py-2.5 transition-colors duration-150 has-[:checked]:border-accent-text/60 has-[:checked]:bg-wash-quiet has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-ring aria-disabled:cursor-not-allowed aria-disabled:opacity-60 [&:not([aria-disabled=true])]:cursor-pointer [&:not([aria-disabled=true])]:hover:bg-glass-hover"
              >
                <input
                  type="radio"
                  name="move"
                  value={option.to}
                  disabled={!selectable}
                  checked={to === option.to}
                  onChange={() => setTo(option.to)}
                  className="sr-only"
                />
                <StateIcon
                  state={{ key: option.to, kind: option.kind, name: option.name }}
                  className="size-[18px] flex-none text-text-secondary"
                  strokeWidth={1.75}
                  aria-hidden="true"
                />
                <span className="flex flex-col">
                  <span className="text-ui font-semibold">{option.name}</span>
                  <span className="text-caption text-text-secondary">{meaningText(option, t)}</span>
                  {note === null ? null : <span className="text-caption text-muted-foreground">{note}</span>}
                </span>
              </label>
            );
          })}
        </fieldset>
      )}
      {theirs.length === 0 ? null : (
        <p className="text-caption text-muted-foreground">
          {t("review.outcomesBy", {
            name: data.decider.name,
            states: new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(theirs.map((option) => option.name)),
          })}
        </p>
      )}
      {move !== null && !move.decided ? (
        <label className="flex flex-col gap-1.5">
          <span className="text-ui font-semibold">{t("review.moveReason")}</span>
          <textarea
            rows={2}
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            aria-describedby="move-reason-hint"
            className="resize-y rounded-[8px] border border-field-edge bg-card px-3 py-2 text-post text-foreground"
          />
          <span id="move-reason-hint" className="text-caption text-muted-foreground">
            {asking ? t("review.askNote") : t("review.moveReasonHint")}
          </span>
        </label>
      ) : null}
      <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {failure ?? ""}
      </p>
    </Modal>
  );
}

/**
 * The dialog that declines an open ask for a move, with the reason the asker reads; the ask ends, and the asker may
 * ask again once the reason is dealt with.
 *
 * @param props - the key of the state asked for, what closing does, and what a decline tells, as a sentence for the
 *   page's status line
 * @returns the dialog, or nothing outside a page that offers reviewing or once the ask is gone
 */
export function DeclineDialog({
  to,
  onClose,
  onDone,
}: {
  readonly to: string;
  readonly onClose: () => void;
  readonly onDone?: (message: string) => void;
}): ReactElement | null {
  const { t } = useTranslation();
  const context = useReview();
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const ask = context?.review.asks.find((candidate) => candidate.to === to);
  if (context === null || ask === undefined) return null;
  const state = context.review.transitions.find((move) => move.to === to)?.name ?? to;

  const send = () => {
    if (busy || reason.trim() === "") return;
    setBusy(true);
    setFailure(null);
    context.run((source, project, number) => source.declineAsk(project, number, { to, reason })).then(
      () => {
        onDone?.(t("review.declinedNotice", { name: ask.by.name, state }));
        onClose();
      },
      (error: unknown) => {
        setBusy(false);
        setFailure(failureText(error, t));
      },
    );
  };

  return (
    <Modal
      title={t("review.declineTitle", { state })}
      description={t("review.declineBody", { name: ask.by.name, state })}
      onClose={onClose}
      onSubmit={send}
      busy={busy}
      actions={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("review.cancel")}
          </Button>
          <Button variant="primary" type="submit" disabled={busy || reason.trim() === ""}>
            {t("review.declineConfirm")}
          </Button>
        </>
      }
    >
      {ask.reason.trim() === "" ? null : (
        <blockquote className="rounded-[6px] bg-wash-quiet px-2 py-1 text-post text-text-secondary">{ask.reason}</blockquote>
      )}
      <label className="flex flex-col gap-1.5">
        <span className="text-ui font-semibold">{t("review.declineReason")}</span>
        <textarea
          rows={3}
          required
          value={reason}
          onChange={(event) => setReason(event.target.value)}
          aria-describedby="decline-reason-hint"
          className="resize-y rounded-[8px] border border-field-edge bg-card px-3 py-2 text-post text-foreground"
        />
        <span id="decline-reason-hint" className="text-caption text-muted-foreground">
          {t("review.declineHint", { name: ask.by.name })}
        </span>
      </label>
      <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {failure ?? ""}
      </p>
    </Modal>
  );
}
