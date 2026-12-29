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
 * The context the review actions share on the proposal page: what the person may do, the dialogs it opens, and the
 * passage selected in the text for a post.
 *
 * @packageDocumentation
 */

import type { TFunction } from "i18next";
import { createContext, useContext } from "react";

import { ApiError } from "@/api/client.ts";
import { knownProblemText } from "@/api/problem-text.ts";
import type { ProposalPageData } from "@/pages/proposal/proposal-source.ts";
import type { Review, ReviewSource, Stance } from "@/pages/proposal/review/review-model.ts";

/** A dialog of the review actions. */
export type ReviewDialog =
  | { readonly kind: "position" }
  | { readonly kind: "who"; readonly stance: Stance }
  | {
      readonly kind: "state";
      /** The key of the state picked already where the dialog opens, if any. */
      readonly to?: string;
      /** Whether the dialog offers only the picked move, the one the button that opened it named. */
      readonly only?: boolean;
      /** The keys of the states the dialog leaves out because the page offers them elsewhere already. */
      readonly except?: readonly string[];
    }
  | { readonly kind: "decline"; readonly to: string }
  | {
      readonly kind: "decide";
      /** The key of the outcome picked before, or `null` for none. */
      readonly to: string | null;
      /** Whether the dialog offers only the picked outcome, the one the button that opened it named. */
      readonly only?: boolean;
    };

/** Words selected in the text for a post. */
export interface PickedPassage {
  /** The page's id of the section. */
  readonly section: string;
  /** The selected words. */
  readonly text: string;
  /** Whether the post raises a concern. */
  readonly concern: boolean;
}

/** What the review context offers. */
export interface ReviewContextValue {
  /** The page's data. */
  readonly data: ProposalPageData;
  /** The review. */
  readonly review: Review;
  /**
   * Runs an action against the source and reloads the page.
   *
   * @param action - the action
   * @param options - `reload: false` for an action that only reads, such as a post's history
   * @returns when it is stored and the page shows it
   * @throws the action's error, after the page reloaded what may have changed
   */
  readonly run: (
    action: (source: ReviewSource, project: string, number: string) => Promise<void>,
    options?: { readonly reload?: boolean },
  ) => Promise<void>;
  /**
   * Opens a dialog, or closes the open one.
   *
   * @param dialog - the dialog, or `null`
   */
  readonly open: (dialog: ReviewDialog | null) => void;
  /** The passage picked for the next post, or `null`. */
  readonly passage: PickedPassage | null;
  /**
   * Picks words of the text for the next post, or lets them go.
   *
   * @param passage - the words, or `null`
   */
  readonly pick: (passage: PickedPassage | null) => void;
}

/** The review context; `null` where the page offers no reviewing. */
export const ReviewContext = createContext<ReviewContextValue | null>(null);

/**
 * Reads the review context.
 *
 * @returns the context, or `null` where the page offers no reviewing
 */
export function useReview(): ReviewContextValue | null {
  return useContext(ReviewContext);
}

/**
 * Says in the person's words why an action failed.
 *
 * @param error - what the action threw
 * @param t - the translation
 * @returns the sentence
 */
export function failureText(error: unknown, t: TFunction): string {
  if (!(error instanceof ApiError)) return t("review.errorOther");
  switch (error.problem) {
    case "not-newest-version":
      return t("review.errorNewer");
    case "state-changed":
      return t("review.errorStateChanged");
    case "decision-required":
      return t("review.errorDecisionRequired");
    case "transition-refused":
      return t("review.errorRefused");
    case "ask-open":
      return t("review.errorAskOpen");
    case "ask-not-open":
      return t("review.errorAskNotOpen");
    case "concerns-unanswered":
      return t("review.errorUnanswered");
    case "quote-not-found":
      return t("review.errorQuote");
    default: {
      const known = knownProblemText(error, t);
      if (known !== null) return known;
      if (error.kind === "unauthorized") return t("review.errorSignedOut");
      if (error.kind === "forbidden") return t("review.errorForbidden");
      return t("review.errorOther");
    }
  }
}
