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
 * Where a proposal stands, told for a first-time reader: the main path with the current step, since when, how it can
 * still end early while undecided, or in plain words how it ended.
 *
 * @packageDocumentation
 */

import { Fragment, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { actingName } from "@/lib/acting.ts";
import { formatDay } from "@/lib/time.ts";
import type { ProposalPageData, StateKind } from "@/pages/proposal/proposal-source.ts";
import { bandStep, BandStateButton } from "@/pages/proposal/review/band-action.tsx";
import { BlockedMove } from "@/pages/proposal/review/blocked-move.tsx";
import { useReview } from "@/pages/proposal/review/review-context.ts";
import { StateIcon, useStateName } from "@/pages/proposal/states.tsx";

/** The size and stroke of the column's icons. */
const ICON = "size-[15px] flex-none";

/** The kinds of state in which a proposal is still undecided, so it can still end off the main path. */
const UNDECIDED: ReadonlySet<StateKind> = new Set<StateKind>(["draft", "review", "parked"]);

/**
 * Gives the sentence that says how a proposal ended: off the main path, or on the last step of it, when, and by whom
 * where a decision names it.
 *
 * @param data - the page's data
 * @returns the sentence, or `null` while a step still follows on the main path
 */
export function useEndedText(data: ProposalPageData): string | null {
  const { t, i18n } = useTranslation();
  const stateName = useStateName();
  const { workflow, proposal } = data;
  const closed = workflow.current.kind === "closed";
  // A decided proposal on the last step of its path has ended there too: nothing is left to check before a next step.
  const last = !closed && workflow.next === null && !UNDECIDED.has(workflow.current.kind);
  if (!closed && !last) return null;
  const decision = data.review?.decision ?? null;
  const state = stateName(workflow.current);
  // A decision made without a note after the pinned one is the one that put the proposal here.
  const after = decision?.followedBy ?? null;
  if (decision !== null && after !== null && after.to === workflow.current.key) {
    return t(closed ? "band.endedBy" : "band.lastStepBy", {
      state,
      date: formatDay(after.at, i18n.language),
      name: actingName(t, after.by.name, after.agent),
      version: after.revision,
    });
  }
  if (decision !== null && decision.to === workflow.current.key) {
    return t(closed ? "band.endedBy" : "band.lastStepBy", {
      state,
      date: formatDay(decision.at, i18n.language),
      name: actingName(t, decision.by.name, decision.agent),
      version: decision.revision,
    });
  }
  return t(closed ? "band.ended" : "band.lastStep", { state, date: formatDay(workflow.since, i18n.language), version: proposal.version });
}

/**
 * The open asks for a move and the declined ones, in a line each, for everyone who reads the proposal; the band's end
 * already tells the asker and the people asked, so they do not read the open ask twice.
 *
 * @returns the lines, or nothing
 */
export function AskLines(): ReactElement | null {
  const { t, i18n } = useTranslation();
  const context = useReview();
  const stateName = useStateName();
  if (context === null) return null;
  const { review, data } = context;
  const step = bandStep(data, review);
  const known = [...data.workflow.path, ...data.workflow.closed];
  const nameOf = (to: string) => {
    const state = known.find((candidate) => candidate.key === to);
    return review.transitions.find((move) => move.to === to)?.name ?? (state === undefined ? to : stateName(state));
  };
  const list = (names: readonly string[]) => new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(names);
  const asks = step?.kind === "answer" || step?.kind === "waiting" ? [] : review.asks;
  const lines = [
    ...asks.map((ask) => ({
      key: `ask-${ask.to}`,
      text:
        ask.waitingFor.length === 0
          ? t("band.askOpenAnyone", { name: ask.by.name, state: nameOf(ask.to), date: formatDay(ask.at, i18n.language) })
          : t("band.askOpen", {
              name: ask.by.name,
              state: nameOf(ask.to),
              date: formatDay(ask.at, i18n.language),
              names: list(ask.waitingFor.map((person) => person.name)),
            }),
    })),
    ...review.declined.map((declined) => ({
      key: `declined-${declined.to}`,
      text: t("band.askDeclined", {
        name: declined.by.name,
        state: nameOf(declined.to),
        date: formatDay(declined.at, i18n.language),
        reason: declined.reason,
      }),
    })),
  ];
  if (lines.length === 0) return null;
  return (
    <>
      {lines.map((line) => (
        <p key={line.key} className="mt-0.5 max-w-[40ch] text-text-secondary">
          {line.text}
        </p>
      ))}
    </>
  );
}

/**
 * The band's first column on a wide screen: the main path with the current step marked and since when, then either
 * how the proposal can still end early or, once it ended so, how and where the reason is; then the move the person
 * may make.
 *
 * @param props - the page's data
 * @returns the column
 */
export function StateColumn({ data }: { readonly data: ProposalPageData }): ReactElement {
  const { t, i18n } = useTranslation();
  const stateName = useStateName();
  const { workflow, proposal } = data;
  const ended = useEndedText(data);
  // A state a proposal can wait in is a side step, not a stop on the way, so it is told apart from the path.
  const path = workflow.path.filter((state) => state.kind !== "parked");
  const parked = workflow.path.filter((state) => state.kind === "parked");
  const waiting = workflow.current.kind === "parked";
  const currentIndex = waiting
    ? path.findIndex((state) => state.kind === "review")
    : path.findIndex((state) => state.key === workflow.current.key);
  const branches =
    ended === null && currentIndex >= 0 && UNDECIDED.has(workflow.current.kind) && workflow.closed.length > 0
      ? new Intl.ListFormat(i18n.language, { type: "disjunction" }).format(workflow.closed.map(stateName))
      : null;
  const decision = data.review?.decision ?? null;
  // A decision recorded without a note, such as a delivery, pins no reason; a hidden one still stands pinned.
  const reasonPinned =
    ended !== null &&
    decision !== null &&
    (decision.to === workflow.current.key || decision.followedBy?.to === workflow.current.key) &&
    (decision.reason === null || decision.reason.trim() !== "");
  // Only a proposal still under way can wait in a parked state; no move leads there from a decided one.
  const mayWait = workflow.current.kind === "draft" || workflow.current.kind === "review";

  return (
    <div className="hidden min-w-0 shrink flex-col pr-[18px] lg:flex">
      <h2 className="mb-2 text-caption font-semibold text-muted-foreground">{t("band.where")}</h2>
      {ended === null ? (
        <>
          <ol className="flex flex-wrap items-center gap-x-1 gap-y-1">
            {path.map((state, index) => {
              const isCurrent = state.key === workflow.current.key;
              return (
                <Fragment key={state.key}>
                  {index > 0 ? (
                    <li aria-hidden="true" className="text-muted-foreground/60">
                      →
                    </li>
                  ) : null}
                  <li
                    aria-current={isCurrent ? "step" : undefined}
                    className={`flex h-7 items-center gap-[5px] whitespace-nowrap ${
                      isCurrent
                        ? "rounded-[8px] bg-state-review-wash px-2.5 font-[650] text-state-review-text shadow-[inset_0_0_0_1px_var(--state-review-edge)]"
                        : index < currentIndex
                          ? "text-text-secondary"
                          : "text-muted-foreground"
                    }`}
                  >
                    <StateIcon state={state} className={ICON} strokeWidth={1.75} aria-hidden="true" />
                    {stateName(state)}
                    {isCurrent ? <span className="sr-only"> ({t("band.current")})</span> : null}
                  </li>
                </Fragment>
              );
            })}
          </ol>
          <p className="mt-2 text-text-secondary">
            {t(waiting ? "band.waitingIn" : proposal.version > 0 ? "band.since" : "band.sinceUnpublished", {
              state: stateName(workflow.current),
              date: formatDay(workflow.since, i18n.language),
              version: proposal.version,
            })}
          </p>
          <AskLines />
          {parked.length === 0 || !mayWait ? null : (
            <p className="mt-0.5 text-muted-foreground">
              {t("band.canWait", { states: new Intl.ListFormat(i18n.language, { type: "disjunction" }).format(parked.map(stateName)) })}
            </p>
          )}
          {branches === null ? null : <p className="mt-0.5 text-muted-foreground">{t("band.canEnd", { states: branches })}</p>}
        </>
      ) : (
        <>
          <p
            aria-current="step"
            className="flex h-7 items-center gap-[5px] self-start rounded-[8px] px-2.5 font-[650] whitespace-nowrap text-foreground shadow-[inset_0_0_0_1px_var(--border)]"
          >
            <StateIcon state={workflow.current} className={ICON} strokeWidth={1.75} aria-hidden="true" />
            {stateName(workflow.current)}
          </p>
          <p className="mt-2 max-w-[34ch] text-text-secondary">
            {ended}
            {reasonPinned ? ` ${t("band.reasonPinned")}` : workflow.current.kind === "closed" ? ` ${t("band.nothingFollows")}` : null}
          </p>
        </>
      )}
      <div className="mt-1.5 empty:hidden">
        <BandStateButton />
        <BlockedMove />
      </div>
    </div>
  );
}
