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
 * The move a person would make next but cannot yet, shown by the state line with what stands in the way, so an
 * author sees why the proposal cannot go to review instead of finding no button at all.
 *
 * @packageDocumentation
 */

import { ArrowRightLeft } from "lucide-react";
import { Fragment, useId, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { Link, pathOf, proposalNumberOf } from "@/app/router.tsx";
import { bandMoves, bandStep, movesAtEnd } from "@/pages/proposal/review/band-action.tsx";
import { useReview } from "@/pages/proposal/review/review-context.ts";
import { blockedMoves, type ReviewMissing } from "@/pages/proposal/review/review-model.ts";

/** The look of a link in the small print under the button. */
const PART_LINK = "rounded-[4px] font-semibold text-accent-text underline underline-offset-[3px] hover:decoration-2";

/**
 * The move by the state line that is not open yet: a button that cannot be pressed, and under it what is missing,
 * each part linked to its place in the editor, or the other reasons in words. Where another button leads to the moves
 * already, only the reasons show, under the move's name.
 *
 * @returns the move and its reasons, or nothing where no move waits on the person
 */
export function BlockedMove(): ReactElement | null {
  const { t } = useTranslation();
  const reasons = useId();
  const context = useReview();
  const blocked = context === null ? undefined : blockedMoves(context.review)[0];
  if (context === null || blocked === undefined) return null;
  const number = proposalNumberOf(context.data.proposal.number);
  const editor = number === null ? null : pathOf({ page: "edit-proposal", project: context.data.project.key, number });
  const missing = blocked.refusals.flatMap((refusal) => refusal.missing ?? []);
  const others = blocked.refusals.filter((refusal) => refusal.reason !== "required-missing");
  const nameOf = (part: ReviewMissing) =>
    part.kind === "title" ? t("write.titleLabel") : part.kind === "group" ? t("write.groupLabel") : part.name;
  // Where another button already leads to the moves, a second one that does nothing reads as a second way; the
  // reasons then stand alone, named by the move they hold up.
  const { data, review } = context;
  const elsewhere = bandMoves(data, review).length > 0 || movesAtEnd(data, review) || bandStep(data, review)?.kind === "fill";
  const label = blocked.ask ? t("review.blockedAsk", { state: blocked.transition.name }) : t("review.blockedMove", { state: blocked.transition.name });
  return (
    <div className="mt-1.5 flex max-w-[22rem] flex-col items-start gap-1 first:mt-0">
      {elsewhere ? (
        <span className="text-caption font-semibold text-text-secondary">{t("review.blockedLead", { move: label })}</span>
      ) : (
      <button
        type="button"
        aria-disabled="true"
        aria-describedby={reasons}
        className="inline-flex h-7 cursor-not-allowed items-center gap-1.5 rounded-[8px] border border-dashed border-border px-2 text-caption font-semibold whitespace-nowrap text-muted-foreground"
      >
        <ArrowRightLeft className="size-3.5" strokeWidth={1.75} aria-hidden="true" />
        {label}
      </button>
      )}
      <p id={reasons} className="text-caption text-text-secondary">
        {missing.length > 0 ? (
          <>
            {t("review.blockedMissing")}{" "}
            {missing.map((part, index) => (
              <Fragment key={part.key}>
                {index > 0 ? ", " : null}
                {editor === null ? (
                  <span className="font-semibold text-foreground">{nameOf(part)}</span>
                ) : (
                  <Link to={`${editor}#part-${encodeURIComponent(part.key)}`} className={PART_LINK}>
                    {nameOf(part)}
                  </Link>
                )}
              </Fragment>
            ))}
            . {t("review.blockedPublish")}
          </>
        ) : null}
        {others.map((refusal) => (
          <span key={refusal.reason} className="block">
            {refusal.reason === "no-version" && editor !== null ? (
              <Link to={editor} className={PART_LINK}>
                {t("review.blockedNoVersion")}
              </Link>
            ) : (
              t(`review.refusal_${refusal.reason}`, { defaultValue: refusal.detail ?? refusal.reason })
            )}
          </span>
        ))}
      </p>
    </div>
  );
}
