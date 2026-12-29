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
 * The layer that gives the proposal page its review actions: it holds the review context and shows the dialog that is
 * open.
 *
 * @packageDocumentation
 */

import { useCallback, useMemo, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { ProposalPageData } from "@/pages/proposal/proposal-source.ts";
import { DecideDialog } from "@/pages/proposal/review/decide-dialog.tsx";
import { PositionDialog } from "@/pages/proposal/review/position-dialog.tsx";
import { ReviewContext, type PickedPassage, type ReviewContextValue, type ReviewDialog } from "@/pages/proposal/review/review-context.ts";
import type { ReviewSource } from "@/pages/proposal/review/review-model.ts";
import { DeclineDialog, StateDialog } from "@/pages/proposal/review/state-dialog.tsx";
import { WhoDialog } from "@/pages/proposal/review/who-dialog.tsx";
import { Toast } from "@/ui/toast.tsx";

/** Runs a review action and reloads the page; see {@link ReviewContextValue.run}. */
export type ReviewRunner = ReviewContextValue["run"];

/**
 * What the layer needs.
 */
export interface ReviewLayerProps {
  /** The page's data. */
  readonly data: ProposalPageData;
  /** Runs an action and reloads the page; `null` where the page offers no reviewing. */
  readonly run: ReviewRunner | null;
  /**
   * Called when words of the text are picked for a post, so the page can show the discussion.
   *
   * @param passage - the words
   */
  readonly onPick: (passage: PickedPassage) => void;
  /** The page. */
  readonly children: ReactNode;
}

/**
 * The review layer.
 *
 * @remarks
 * Without a review in the data or a runner, as in the demo, it gives the page no context and the page shows what it
 * showed before.
 *
 * @param props - the data, the runner and the page
 * @returns the page with the review context, the open dialog, and the status line of the last move or decision
 */
export function ReviewLayer({ data, run, onPick, children }: ReviewLayerProps): ReactElement {
  const { t } = useTranslation();
  const [dialog, setDialog] = useState<ReviewDialog | null>(null);
  const [passage, setPassage] = useState<PickedPassage | null>(null);
  const review = data.review;

  const value = useMemo<ReviewContextValue | null>(
    () =>
      review === undefined || run === null
        ? null
        : {
            data,
            review,
            run,
            open: setDialog,
            passage,
            pick: (next) => {
              setPassage(next);
              if (next !== null) onPick(next);
            },
          },
    [data, review, run, passage, onPick],
  );

  // What the last move or decision did, said once the page shows it, since the band changes without a word otherwise.
  const [notice, setNotice] = useState<string | null>(null);
  const dismiss = useCallback(() => setNotice(null), []);
  const close = () => setDialog(null);
  return (
    <ReviewContext.Provider value={value}>
      {children}
      {value === null || dialog === null ? null : dialog.kind === "position" ? (
        <PositionDialog onClose={close} />
      ) : dialog.kind === "who" ? (
        <WhoDialog stance={dialog.stance} onClose={close} />
      ) : dialog.kind === "state" ? (
        <StateDialog key={dialog.to ?? ""} to={dialog.to} only={dialog.only} except={dialog.except} onClose={close} onDone={setNotice} />
      ) : dialog.kind === "decline" ? (
        <DeclineDialog to={dialog.to} onClose={close} onDone={setNotice} />
      ) : (
        <DecideDialog key={dialog.to ?? ""} to={dialog.to} only={dialog.only === true} onClose={close} onDone={setNotice} />
      )}
      {notice === null ? null : <Toast message={notice} dismissLabel={t("settings.dismiss")} onDismiss={dismiss} />}
    </ReviewContext.Provider>
  );
}

/**
 * Makes the runner of the page: it runs the action against the source, then loads the page again, also after a
 * failure, since a refusal often means the page is behind; an action that only reads asks for no reload.
 *
 * @param source - the review source, or `undefined` where the page's source has none
 * @param project - the project's key
 * @param number - the proposal's number
 * @param reload - loads the page again
 * @returns the runner, or `null` without a source
 */
export function reviewRunner(
  source: ReviewSource | undefined,
  project: string,
  number: string,
  reload: () => Promise<void>,
): ReviewRunner | null {
  if (source === undefined) return null;
  return async (action, options) => {
    const again = options?.reload ?? true;
    try {
      await action(source, project, number);
    } catch (error) {
      if (again) await reload().catch(() => undefined);
      throw error;
    }
    if (again) await reload().catch(() => undefined);
  };
}
