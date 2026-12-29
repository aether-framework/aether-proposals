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
 * The decision pinned on top of the discussion: its outcome, who decided, the reason and the answers to concerns and
 * objections.
 *
 * @packageDocumentation
 */

import { Gavel } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { actingName } from "@/lib/acting.ts";
import { formatDay } from "@/lib/time.ts";
import type { Person } from "@/pages/proposal/proposal-source.ts";
import { Avatar } from "@/pages/proposal/people.tsx";
import type { ReviewDecision } from "@/pages/proposal/review/review-model.ts";

/**
 * What the pinned decision needs.
 */
export interface PinnedDecisionProps {
  /** The decision. */
  readonly decision: ReviewDecision;
  /**
   * Finds who wrote a post an answer names.
   *
   * @param post - the post's id
   * @returns its author, or `null` when the page does not have it
   */
  readonly authorOf: (post: string) => Person | null;
  /** Whether it is a preview, not yet stored. */
  readonly preview?: boolean;
}

/**
 * The pinned decision.
 *
 * @param props - the decision, and how to name the authors of the posts it answers
 * @returns the decision's card
 */
export function PinnedDecision({ decision, authorOf, preview = false }: PinnedDecisionProps): ReactElement {
  const { t, i18n } = useTranslation();
  // The server keeps a line for every position held at the decision; only those the decider answered are shown.
  const answers = decision.answers.filter((answer) => answer.answer.trim() !== "");
  return (
    <section
      aria-label={t("review.decision")}
      data-preview={preview || undefined}
      className="rounded-[14px] border border-state-done/45 bg-card px-4 py-3.5"
    >
      <header className="flex items-center gap-2">
        <Gavel className="size-4 flex-none text-state-done-text" strokeWidth={1.75} aria-hidden="true" />
        <h3 className="text-ui font-[620] text-state-done-text">{t("review.decision")}</h3>
        <span className="ml-auto flex min-w-0 items-center gap-1.5 text-caption text-muted-foreground">
          <Avatar person={decision.by} size="sm" />
          <span className="truncate">
            {t("review.decisionMeta", {
              outcome: decision.outcome,
              name: actingName(t, decision.by.name, decision.agent),
              date: formatDay(decision.at, i18n.language),
              version: decision.revision,
            })}
          </span>
        </span>
      </header>
      {decision.reason === null ? (
        <p className="mt-2 text-ui text-muted-foreground italic">{t("review.reasonHidden")}</p>
      ) : decision.reason.trim() === "" ? null : (
        <p className="mt-2 text-post whitespace-pre-wrap">{decision.reason}</p>
      )}
      {decision.followedBy === null || decision.followedBy === undefined ? null : (
        <p className="mt-2 text-ui text-text-secondary">
          {t("review.followedBy", {
            outcome: decision.followedBy.outcome,
            date: formatDay(decision.followedBy.at, i18n.language),
            name: actingName(t, decision.followedBy.by.name, decision.followedBy.agent),
          })}
        </p>
      )}
      {answers.length === 0 ? null : (
        <ul className="mt-3 flex flex-col gap-2 border-t border-border pt-3">
          {answers.map((answer, index) => {
            // An answer to a post names the post's author, even where the server also names the person.
            const to =
              answer.post !== null
                ? t("review.answerToConcern", { name: authorOf(answer.post)?.name ?? t("review.hiddenPost") })
                : t(`review.answerToPerson_${answer.stance === "objection" ? "objection" : "concern"}`, {
                    name: answer.person?.name ?? t("review.hiddenPost"),
                  });
            return (
              <li key={answer.post ?? answer.person?.id ?? index} className="flex flex-col gap-0.5">
                <span className="text-caption font-semibold text-text-secondary">{to}</span>
                <span className="text-ui whitespace-pre-wrap">{answer.answer}</span>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
