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
 * The dialog where the person takes, changes or withdraws their position on the newest version.
 *
 * @packageDocumentation
 */

import { Ban, Check, TriangleAlert, type LucideIcon } from "lucide-react";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { failureText, useReview } from "@/pages/proposal/review/review-context.ts";
import { Modal } from "@/pages/proposal/review/modal.tsx";
import type { Stance } from "@/pages/proposal/review/review-model.ts";
import { Button } from "@/ui/button.tsx";

/** The stances in the order the dialog offers them, with their icon and color. */
export const STANCES: readonly { readonly stance: Stance; readonly icon: LucideIcon; readonly tone: string }[] = [
  { stance: "support", icon: Check, tone: "text-state-done" },
  { stance: "concern", icon: TriangleAlert, tone: "text-state-concern" },
  { stance: "objection", icon: Ban, tone: "text-state-objection" },
];

/**
 * The position dialog.
 *
 * @param props - what closing does
 * @returns the dialog, or nothing outside a page that offers reviewing
 */
export function PositionDialog({ onClose }: { readonly onClose: () => void }): ReactElement | null {
  const { t } = useTranslation();
  const context = useReview();
  const [stance, setStance] = useState<Stance | null>(context?.review.mine?.stance ?? null);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const reasonId = useId();
  if (context === null) return null;
  const { review, data } = context;

  const send = (next: Stance | null) => {
    if (busy) return;
    setBusy(true);
    setFailure(null);
    context
      .run((source, project, number) => source.setPosition(project, number, review.revision, next, reason))
      .then(onClose, (error: unknown) => {
        setBusy(false);
        setFailure(failureText(error, t));
      });
  };

  return (
    <Modal
      title={t("review.positionTitle", { version: review.revision })}
      description={t("review.positionBody", { version: review.revision, number: data.proposal.number })}
      onClose={onClose}
      onSubmit={() => {
        if (stance !== null) send(stance);
      }}
      busy={busy}
      actions={
        <>
          {review.mine !== null ? (
            <Button variant="ghost" className="mr-auto" disabled={busy} onClick={() => send(null)}>
              {t("review.withdraw")}
            </Button>
          ) : null}
          <Button variant="ghost" onClick={onClose}>
            {t("review.cancel")}
          </Button>
          {stance === null ? (
            <span id={reasonId} className="text-caption text-text-secondary">
              {t("review.stanceFirst")}
            </span>
          ) : null}
          <Button
            variant="primary"
            type="submit"
            aria-disabled={busy || stance === null}
            aria-describedby={stance === null ? reasonId : undefined}
          >
            {busy ? t("review.saving") : t("review.savePosition")}
          </Button>
        </>
      }
    >
      <fieldset className="flex flex-col gap-1.5">
        <legend className="sr-only">{t("review.positionTitle", { version: review.revision })}</legend>
        {STANCES.map(({ stance: option, icon: Icon, tone }) => (
          <label
            key={option}
            className="flex cursor-pointer items-start gap-3 rounded-[12px] border border-border px-3 py-2.5 transition-colors duration-150 hover:bg-glass-hover has-[:checked]:border-accent-text/60 has-[:checked]:bg-wash-quiet has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-ring"
          >
            <input
              type="radio"
              name="stance"
              value={option}
              checked={stance === option}
              onChange={() => setStance(option)}
              className="sr-only"
            />
            <Icon className={`mt-0.5 size-[18px] flex-none ${tone}`} strokeWidth={1.75} aria-hidden="true" />
            <span className="flex flex-col">
              <span className="text-ui font-semibold">{t(`review.stance_${option}`)}</span>
              <span className="text-caption text-muted-foreground">{t(`review.stanceHint_${option}`)}</span>
            </span>
          </label>
        ))}
      </fieldset>
      <label className="flex flex-col gap-1.5">
        <span className="text-ui font-semibold">{t("review.positionReason")}</span>
        <textarea
          rows={3}
          value={reason}
          onChange={(event) => setReason(event.target.value)}
          aria-describedby="position-reason-hint"
          className="resize-y rounded-[8px] border border-field-edge bg-card px-3 py-2 text-post text-foreground"
        />
        <span id="position-reason-hint" className="text-caption text-muted-foreground">
          {t("review.positionReasonHint")}
        </span>
      </label>
      <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {failure ?? ""}
      </p>
    </Modal>
  );
}
