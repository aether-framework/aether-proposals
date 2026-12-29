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
 * The decision flow of the named decider: pick the outcome, give the reason, answer the open concerns, look at the
 * pinned post it makes, then confirm.
 *
 * @packageDocumentation
 */

import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { failureText, useReview } from "@/pages/proposal/review/review-context.ts";
import { Modal } from "@/pages/proposal/review/modal.tsx";
import { PinnedDecision } from "@/pages/proposal/review/pinned-decision.tsx";
import type { DecisionAnswerDraft, ReviewConcern, ReviewDecision, ReviewTransition } from "@/pages/proposal/review/review-model.ts";
import { meaningText, nextFirst, refusalText } from "@/pages/proposal/review/state-dialog.tsx";
import { useStateName } from "@/pages/proposal/states.tsx";
import { Button } from "@/ui/button.tsx";

/**
 * The outcomes the decider is offered: the template's moves into a decided state that their role may make.
 *
 * @param transitions - the transitions of the review
 * @returns the outcomes, refused ones included so the decider sees why
 */
export function outcomes(transitions: readonly ReviewTransition[]): readonly ReviewTransition[] {
  return transitions.filter(
    (move) => move.decided && !move.refusals.some((refusal) => refusal.reason === "role" || refusal.reason === "no-such-transition"),
  );
}

/** The class of the dialog's text fields. */
const FIELD = "resize-y rounded-[8px] border border-field-edge bg-card px-3 py-2 text-post text-foreground";

/**
 * The decide dialog.
 *
 * @remarks
 * It lists the next step along the path first and picks no outcome of its own, so a decision is never confirmed
 * without someone choosing it; only an outcome already picked in the state dialog comes in picked. Opened for one
 * outcome alone, such as recording a delivery, it drops the picker and is named for that outcome. It asks for a
 * reason only where the template asks for a note on the move; otherwise the note is optional.
 *
 * @param props - the outcome picked before, or `null` for none, whether only that outcome is offered, what closing
 *   does, and what a made decision tells, as a sentence for the page's status line
 * @returns the dialog, or nothing outside a page that offers reviewing
 */
export function DecideDialog({
  to: initial,
  only = false,
  onClose,
  onDone,
}: {
  readonly to: string | null;
  readonly only?: boolean;
  readonly onClose: () => void;
  readonly onDone?: (message: string) => void;
}): ReactElement | null {
  const { t, i18n } = useTranslation();
  const context = useReview();
  const stateName = useStateName();
  const all = nextFirst(outcomes(context?.review.transitions ?? []), context?.data.workflow.next?.key ?? null);
  const picked = all.filter((move) => move.to === initial);
  // Offered alone, the outcome the button named stands without a picker, if the decider may still take it.
  const single = only && picked.length === 1;
  const offered = single ? picked : all;
  const [to, setTo] = useState<string | null>(offered.find((move) => move.to === initial && move.allowed)?.to ?? null);
  const [reason, setReason] = useState("");
  const [concernAnswers, setConcernAnswers] = useState<Readonly<Record<string, string>>>({});
  const [heldAnswers, setHeldAnswers] = useState<Readonly<Record<string, string>>>({});
  const [step, setStep] = useState<"form" | "preview">("form");
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  if (context === null) return null;
  const { review, data } = context;
  const move = offered.find((candidate) => candidate.to === to) ?? null;
  // The decider's own answer to a concern; empty where none is written.
  const ownAnswer = (concern: ReviewConcern): string => (concernAnswers[concern.post] ?? "").trim();
  // A concern an author already answered needs no second answer: the server takes the author's note for it when the
  // decider writes none, so only the decider's own answers are sent. The preview shows what will stand.
  const answerOf = (concern: ReviewConcern): string => {
    const own = ownAnswer(concern);
    if (own !== "" || concern.answered === null) return own;
    return concern.answered.note.trim() === "" ? t("review.answeredInBy", { version: concern.answered.version, name: concern.answered.by.name }) : concern.answered.note.trim();
  };
  const missing = review.openConcerns.filter((concern) => answerOf(concern) === "");
  const noteNeeded = move?.needsNote !== false;
  const ready = move !== null && move.allowed && (!noteNeeded || reason.trim() !== "") && missing.length === 0;

  const drafts: DecisionAnswerDraft[] = [
    ...review.openConcerns.flatMap((concern) => {
      const answer = ownAnswer(concern);
      return answer === "" ? [] : [{ post: concern.post, answer }];
    }),
    ...review.held.flatMap((held) => {
      const answer = (heldAnswers[held.person.id] ?? "").trim();
      return answer === "" ? [] : [{ person: held.person.id, answer }];
    }),
  ];

  const preview: ReviewDecision | null =
    move === null || data.viewer === null
      ? null
      : {
          post: "",
          outcome: move.name,
          to: move.to,
          by: data.viewer,
          at: new Date().toISOString(),
          revision: review.revision,
          reason: reason.trim(),
          answers: [
            ...review.openConcerns.map((concern) => ({
              post: concern.post,
              person: null,
              stance: "concern" as const,
              answer: answerOf(concern),
            })),
            ...review.held.flatMap((held) => {
              const answer = (heldAnswers[held.person.id] ?? "").trim();
              return answer === "" ? [] : [{ post: null, person: held.person, stance: held.stance, answer }];
            }),
          ],
        };

  const authorOf = (post: string) =>
    review.openConcerns.find((concern) => concern.post === post)?.author ??
    data.posts.find((candidate) => candidate.id === post)?.author ??
    null;

  const confirm = () => {
    if (move === null || busy) return;
    setBusy(true);
    setFailure(null);
    context
      .run((source, project, number) =>
        source.decide(project, number, {
          from: review.state,
          to: move.to,
          revision: review.revision,
          reason: reason.trim(),
          answers: drafts,
        }),
      )
      .then(() => {
        onDone?.(
          single
            ? t("review.markedNotice", { number: data.proposal.number, state: move.name })
            : t("review.decidedNotice", { number: data.proposal.number, state: move.name }),
        );
        onClose();
      }, (error: unknown) => {
        setBusy(false);
        setStep("form");
        setFailure(failureText(error, t));
      });
  };

  if (step === "preview" && preview !== null) {
    return (
      <Modal
        wide
        title={t("review.previewTitle")}
        description={null}
        onClose={onClose}
        onSubmit={confirm}
        busy={busy}
        actions={
          <>
            <Button variant="ghost" disabled={busy} onClick={() => setStep("form")}>
              {t("review.back")}
            </Button>
            <Button variant="primary" type="submit" disabled={busy}>
              {busy ? t("review.deciding") : t("review.confirmDecision")}
            </Button>
          </>
        }
      >
        <PinnedDecision decision={preview} authorOf={authorOf} preview />
        <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
          {failure ?? ""}
        </p>
      </Modal>
    );
  }

  return (
    <Modal
      wide
      title={
        single && move !== null
          ? t("review.markAsTitle", { number: data.proposal.number, state: move.name })
          : t("review.decideTitle", { number: data.proposal.number })
      }
      description={
        single
          ? t(noteNeeded ? "review.markAsBodyNote" : "review.markAsBody", { version: review.revision })
          : t("review.decideBody", { version: review.revision, state: stateName(data.workflow.current) })
      }
      onClose={onClose}
      onSubmit={() => {
        // A single outcome is small enough to record at once; a decision between outcomes is looked at first.
        if (ready) {
          if (single) confirm();
          else setStep("preview");
        }
      }}
      busy={busy}
      actions={
        <>
          <Button variant="ghost" disabled={busy} onClick={onClose}>
            {t("review.cancel")}
          </Button>
          <Button variant="primary" type="submit" disabled={!ready || busy}>
            {single && move !== null ? (busy ? t("review.marking") : t("review.markAsConfirm", { state: move.name })) : t("review.preview")}
          </Button>
        </>
      }
    >
      {single ? null : (
      <fieldset className="flex flex-col gap-1.5">
        <legend className="mb-1 text-ui font-semibold">{t("review.outcome")}</legend>
        {offered.map((option) => (
          <label
            key={option.to}
            aria-disabled={!option.allowed}
            className="flex items-center gap-3 rounded-[12px] border border-border px-3 py-2.5 transition-colors duration-150 has-[:checked]:border-accent-text/60 has-[:checked]:bg-wash-quiet has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-ring aria-disabled:cursor-not-allowed aria-disabled:opacity-60 [&:not([aria-disabled=true])]:cursor-pointer [&:not([aria-disabled=true])]:hover:bg-glass-hover"
          >
            <input
              type="radio"
              name="outcome"
              value={option.to}
              disabled={!option.allowed}
              checked={to === option.to}
              onChange={() => setTo(option.to)}
              className="sr-only"
            />
            <span className="flex flex-col">
              <span className="text-ui font-semibold">{option.name}</span>
              <span className="text-caption text-text-secondary">{meaningText(option, t)}</span>
              {option.allowed ? null : (
                <span className="text-caption text-muted-foreground">
                  {t("review.moveRefused")}: {refusalText(option.refusals, t, { opensAt: option.opensAt, language: i18n.language })}
                </span>
              )}
            </span>
          </label>
        ))}
        {move === null ? <p className="text-caption text-muted-foreground">{t("review.pickOutcome")}</p> : null}
      </fieldset>
      )}
      <label className="flex flex-col gap-1.5">
        <span className="text-ui font-semibold">{noteNeeded ? t("review.decideReason") : t("review.decideNote")}</span>
        <textarea
          rows={3}
          required={noteNeeded}
          value={reason}
          onChange={(event) => setReason(event.target.value)}
          aria-describedby="decide-reason-hint"
          className={FIELD}
        />
        <span id="decide-reason-hint" className="text-caption text-muted-foreground">
          {noteNeeded ? t("review.decideReasonHint") : t("review.decideNoteHint")}
        </span>
      </label>
      {review.openConcerns.length === 0 && review.held.length === 0 ? (
        <p className="text-ui text-muted-foreground">{t("review.nothingOpen")}</p>
      ) : null}
      {review.openConcerns.length === 0 ? null : (
        <section aria-labelledby="decide-must" className="flex flex-col gap-2.5">
          <h3 id="decide-must" className="text-ui font-semibold text-state-concern-text">
            {missing.length === 0 && review.openConcerns.every((concern) => concern.answered !== null)
              ? t("review.answeredConcerns", { count: review.openConcerns.length })
              : t("review.mustAnswer", { count: review.openConcerns.length })}
          </h3>
          {review.openConcerns.map((concern) => (
            <div key={concern.post} className="flex flex-col gap-1.5 rounded-[12px] border border-state-concern/45 px-3 py-2.5">
              <p className="text-caption text-text-secondary">
                <span className="font-semibold text-foreground">{concern.author.name}</span>
                {concern.hidden ? <span> · {t("review.hidden")}</span> : null}
              </p>
              {concern.quote === null ? null : (
                <blockquote className="rounded-[6px] bg-wash-quiet px-2 py-1 text-caption text-text-secondary">
                  {concern.quote}
                </blockquote>
              )}
              <p className="line-clamp-3 text-ui">{concern.body ?? t("review.hiddenBody")}</p>
              {concern.answered === null ? null : (
                <p className="text-caption text-state-done-text">
                  {t("review.answeredInBy", { version: concern.answered.version, name: concern.answered.by.name })}
                  {concern.answered.note.trim() === "" ? null : <span className="text-text-secondary">: {concern.answered.note}</span>}
                </p>
              )}
              <label className="flex flex-col gap-1">
                <span className="sr-only">
                  {t(concern.answered === null ? "review.answerFor" : "review.noteFor", { name: concern.author.name })}
                </span>
                <textarea
                  rows={2}
                  required={concern.answered === null}
                  placeholder={t(concern.answered === null ? "review.answerFor" : "review.noteFor", { name: concern.author.name })}
                  value={concernAnswers[concern.post] ?? ""}
                  onChange={(event) => setConcernAnswers({ ...concernAnswers, [concern.post]: event.target.value })}
                  className={FIELD}
                />
              </label>
            </div>
          ))}
        </section>
      )}
      {review.held.length === 0 ? null : (
        <section aria-labelledby="decide-may" className="flex flex-col gap-2">
          <h3 id="decide-may" className="text-ui font-semibold">
            {t("review.mayAnswer")}
          </h3>
          {review.held.map((held) => (
            <label key={held.person.id} className="flex flex-col gap-1">
              <span className={`text-caption font-semibold ${held.stance === "objection" ? "text-state-objection-text" : "text-state-concern-text"}`}>
                {t(`review.answerToPerson_${held.stance}`, { name: held.person.name })}
                {held.carriedFrom === null ? null : (
                  <span className="font-normal text-muted-foreground"> · {t("review.setOn", { version: held.carriedFrom })}</span>
                )}
              </span>
              <textarea
                rows={2}
                value={heldAnswers[held.person.id] ?? ""}
                onChange={(event) => setHeldAnswers({ ...heldAnswers, [held.person.id]: event.target.value })}
                className={FIELD}
              />
            </label>
          ))}
        </section>
      )}
      {missing.length > 0 && (!noteNeeded || reason.trim() !== "") ? (
        <p className="text-caption text-state-concern-text">{t("review.answerMissing")}</p>
      ) : null}
      <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {failure ?? ""}
      </p>
    </Modal>
  );
}
