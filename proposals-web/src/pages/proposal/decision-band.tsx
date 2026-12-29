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
 * The decision band: where the proposal stands along its template, what is missing before the next state, the positions
 * on this version, and the action of the person looking.
 *
 * @packageDocumentation
 */

import {
  Ban,
  Check,
  CircleCheck,
  CircleDashed,
  History,
  TriangleAlert,
} from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { formatDay } from "@/lib/time.ts";
import { AvatarStack } from "@/pages/proposal/people.tsx";
import type {
  ChecklistItem,
  Positions,
  ProposalPageData,
} from "@/pages/proposal/proposal-source.ts";
import {
  BandCount,
  BandRequest,
  BandReviewAction,
  BandStateButton,
} from "@/pages/proposal/review/band-action.tsx";
import { BlockedMove } from "@/pages/proposal/review/blocked-move.tsx";
import { useReview } from "@/pages/proposal/review/review-context.ts";
import { AskLines, StateColumn, useEndedText } from "@/pages/proposal/state-column.tsx";
import { StateIcon, stateTone, useStateName } from "@/pages/proposal/states.tsx";
import { Button } from "@/ui/button.tsx";

/** The size and stroke of the band's icons. */
const ICON = "size-[15px] flex-none";

/**
 * One line of the checklist. Lines of the same status in a row share one spoken label, on the first of them, so the
 * list reads as groups and not as the same word again and again. A named objection set on an older version says which.
 *
 * @param props - the item, and whether the line carries its status's label
 * @returns the line
 */
function ChecklistLine({
  item,
  labeled,
  carried,
}: {
  readonly item: ChecklistItem;
  readonly labeled: boolean;
  readonly carried: Positions["carried"];
}): ReactElement {
  const { t, i18n } = useTranslation();
  const names = item.people
    .map((person) => {
      const version = item.key === "noObjections" ? carried[person.id] : undefined;
      return version === undefined ? person.name : t("band.carriedName", { name: person.name, version });
    })
    .join(", ");
  const text =
    item.key === "openConcern"
      ? t("band.openConcern", { count: item.count, names })
      : item.key === "answeredConcern"
        ? t("band.answeredConcern", {
            count: item.count,
            names,
            version: item.version ?? 0,
          })
        : item.key === "sectionsFilled" && item.status !== "met"
          ? item.count > 0
            ? t("band.sectionsEmpty", { count: item.count })
            : t("band.sectionsUnpublished")
          : item.key === "reviewPeriod"
            ? item.status === "met"
              ? t("band.reviewPeriodPassed", { count: item.count })
              : t("band.reviewPeriod", { count: item.count, date: formatDay(item.until ?? "", i18n.language) })
            : item.key === "noObjections" && item.status !== "met"
              ? t("band.objectionsHeld", { count: item.count, names })
              : t(`band.${item.key}`);
  const icon =
    item.status === "met" ? (
      <CircleCheck
        className={`${ICON} text-state-done`}
        strokeWidth={1.75}
        aria-hidden="true"
      />
    ) : item.status === "open" ? (
      <TriangleAlert
        className={`${ICON} text-state-concern`}
        strokeWidth={1.75}
        aria-hidden="true"
      />
    ) : (
      <CircleDashed
        className={`${ICON} text-muted-foreground`}
        strokeWidth={1.75}
        aria-hidden="true"
      />
    );
  return (
    <li className="flex min-h-6 items-start gap-2 py-[3px] text-text-secondary">
      <span className="mt-px">{icon}</span>
      {labeled ? <span className="sr-only">{t(`band.${item.status}`)}: </span> : null}
      <span>{text}</span>
    </li>
  );
}

/**
 * The positions counted on the version shown that were set on an older one, a line each by person, stance and
 * version, so nobody reads them as a fresh answer to the new text.
 *
 * @param props - the positions
 * @returns the lines, or nothing where every position was set on the version shown
 */
function CarriedLines({ positions }: { readonly positions: Positions }): ReactElement | null {
  const { t } = useTranslation();
  const lines = (["support", "concern", "objection"] as const).flatMap((stance) =>
    positions[stance].flatMap((person) => {
      const version = positions.carried[person.id];
      return version === undefined ? [] : [{ key: person.id, text: t(`band.carried_${stance}`, { name: person.name, version }) }];
    }),
  );
  if (lines.length === 0) return null;
  return (
    <ul aria-label={t("band.carriedLabel")} className="mt-1 text-caption text-muted-foreground">
      {lines.map((line) => (
        <li key={line.key} className="flex items-start gap-1.5">
          <History className="mt-[3px] size-3 flex-none" strokeWidth={1.75} aria-hidden="true" />
          <span>{line.text}</span>
        </li>
      ))}
    </ul>
  );
}

/**
 * How people stand, in one short line of counts: on a phone, and on a band too narrow for its own positions column.
 * Positions set on an older version follow, named.
 *
 * @param props - the page's data
 * @returns the line
 */
function CountsLine({ data }: { readonly data: ProposalPageData }): ReactElement {
  const { t } = useTranslation();
  const { positions } = data;
  return (
    <div>
      <p className="flex flex-wrap items-center gap-x-2.5 text-caption">
        <span className="figures text-state-done-text">{t("band.support", { count: positions.support.length })}</span>
        <span className="figures text-state-concern-text">{t("band.concern", { count: positions.concern.length })}</span>
        <span className={`figures ${positions.objection.length > 0 ? "text-state-objection-text" : "text-muted-foreground"}`}>
          {t("band.objection", { count: positions.objection.length })}
        </span>
      </p>
      <CarriedLines positions={positions} />
    </div>
  );
}

/**
 * What the decision band needs.
 */
export interface DecisionBandProps {
  /** The page's data. */
  readonly data: ProposalPageData;
  /** Whether the person looking decides the next state. */
  readonly decides: boolean;
  /** Opens the dialog that accepts the proposal with a reason. */
  readonly onAccept: () => void;
}

/**
 * The decision band.
 *
 * @remarks
 * An ask that waits on the person looking stands in its own row on top, the main thing for them. Below it, the band
 * folds by its own width: the positions get a column with faces where it is wide, a column of counts where it is
 * middling, and a line of counts under the checklist where it is narrow. On a phone it keeps the state, the next step
 * and the person's action, one under the other.
 *
 * @param props - the data, the role of the person looking and what accepting does
 * @returns the band
 */
export function DecisionBand({
  data,
  decides,
  onAccept,
}: DecisionBandProps): ReactElement {
  const { t } = useTranslation();
  const { workflow, proposal, positions } = data;
  const stateName = useStateName();
  const current = stateName(workflow.current);
  const next = workflow.next === null ? null : stateName(workflow.next);
  const openConcerns = data.checklist.find(
    (item) => item.key === "openConcern" && item.status === "open",
  );
  const answeredConcerns = data.checklist.find(
    (item) => item.key === "answeredConcern",
  );
  // Before its first version a draft is no live proposal: no version to name and no positions to count.
  const published = proposal.version > 0;
  // A draft is not up for positions yet, so the band counts none there.
  const counted = published && workflow.current.kind !== "draft";
  const ended = useEndedText(data);
  const canAccept = decides && data.demo && workflow.next !== null;
  const reviewing = useReview() !== null;

  return (
    <section
      aria-label={t("band.label")}
      className="@container rounded-b-[16px] bg-glass-band px-4 py-3 text-ui lg:px-[22px] lg:py-3.5"
    >
      {reviewing ? <BandRequest /> : null}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-stretch sm:gap-0">
      <StateColumn data={data} />

      <div className="flex min-w-0 flex-1 flex-col justify-center gap-1 lg:hidden">
        <p
          className={`flex items-center gap-1.5 font-[650] ${stateTone(workflow.current)}`}
        >
          <StateIcon
            state={workflow.current}
            className={ICON}
            strokeWidth={1.75}
            aria-hidden="true"
          />
          {published
            ? t("text.stateLine", { state: current, version: proposal.version })
            : t("band.stateLineUnpublished", { state: current })}
        </p>
        <p className="text-text-secondary">
          {ended ??
            (next === null ? t("band.atEnd") : t("band.next", { state: next }))}
          {openConcerns !== undefined ? (
            <span className="whitespace-nowrap text-state-concern-text">
              {" "}
              · {t("discussion.openConcerns", { count: openConcerns.count })}
            </span>
          ) : null}
          {answeredConcerns !== undefined ? (
            <span className="whitespace-nowrap">
              {" "}
              · {t("band.answeredShort", { count: answeredConcerns.count })}
            </span>
          ) : null}
        </p>
        <AskLines />
        {/* The phone keeps what is still to do before the next step and how people stand, in short. */}
        {ended === null && next !== null && data.checklist.some((item) => item.status !== "met") ? (
          <ul aria-label={t("band.before", { state: next })} className="text-caption">
            {data.checklist
              .filter((item) => item.status !== "met" && item.key !== "openConcern" && item.key !== "answeredConcern")
              .map((item, index, shown) => (
                <ChecklistLine key={item.key} item={item} labeled={shown[index - 1]?.status !== item.status} carried={positions.carried} />
              ))}
          </ul>
        ) : null}
        {counted && ended === null ? <CountsLine data={data} /> : null}
        <BandStateButton />
        <BlockedMove />
      </div>

      {/* A proposal that ended off its path has no next step to check; the first column already says how it ended. */}
      {ended === null ? (
        <div className="hidden min-w-[13rem] flex-1 border-l border-border px-[18px] lg:block">
          <h2 className="mb-2 text-caption font-semibold text-muted-foreground">
            {next === null
              ? t("band.atEnd")
              : t("band.before", { state: next })}
          </h2>
          {data.checklist.length > 0 ? (
            <ul>
              {data.checklist.map((item, index) => (
                <ChecklistLine
                  key={item.key}
                  item={item}
                  labeled={data.checklist[index - 1]?.status !== item.status}
                  carried={positions.carried}
                />
              ))}
            </ul>
          ) : (
            <p className="text-text-secondary">{t("band.nothingToCheck")}</p>
          )}
          {/* Too narrow for a column of their own, the positions fold into a line under the checklist. */}
          {counted ? (
            <div className="mt-1.5 @[60rem]:hidden">
              <CountsLine data={data} />
            </div>
          ) : null}
        </div>
      ) : null}

      {counted ? (
        <div className={`hidden flex-none border-l border-border px-[18px] ${ended === null ? "lg:@[60rem]:block" : "lg:block"}`}>
          <h2 className="mb-2 text-caption font-semibold text-muted-foreground">
            {t("band.positions", { version: proposal.version })}
          </h2>
          <ul className="grid grid-cols-1 items-center gap-x-2.5 gap-y-1 @[72rem]:grid-cols-[auto_auto]">
            <li className="contents">
              <BandCount
                stance="support"
                className="flex h-6 items-center gap-[5px] text-state-done-text"
              >
                <Check className={ICON} strokeWidth={1.75} aria-hidden="true" />
                <span className="figures">
                  {t("band.support", { count: positions.support.length })}
                </span>
              </BandCount>
              <span className="hidden @[72rem]:block">
                <AvatarStack people={positions.support} />
              </span>
            </li>
            <li className="contents">
              <BandCount
                stance="concern"
                className="flex h-6 items-center gap-[5px] text-state-concern-text"
              >
                <TriangleAlert
                  className={`${ICON} text-state-concern`}
                  strokeWidth={1.75}
                  aria-hidden="true"
                />
                <span className="figures">
                  {t("band.concern", { count: positions.concern.length })}
                </span>
              </BandCount>
              <span className="hidden @[72rem]:block">
                <AvatarStack people={positions.concern} />
              </span>
            </li>
            <li className="contents">
              <BandCount
                stance="objection"
                className={`flex h-6 items-center gap-[5px] ${positions.objection.length > 0 ? "text-state-objection-text" : "text-muted-foreground"}`}
              >
                <Ban className={ICON} strokeWidth={1.75} aria-hidden="true" />
                <span className="figures">
                  {t("band.objection", { count: positions.objection.length })}
                </span>
              </BandCount>
              <span className="hidden @[72rem]:block">
                <AvatarStack people={positions.objection} />
              </span>
            </li>
          </ul>
          <div className="max-w-[16rem]">
            <CarriedLines positions={positions} />
          </div>
        </div>
      ) : null}

      <div className="flex flex-none flex-wrap items-center gap-2 sm:ml-3 sm:flex-col sm:flex-nowrap sm:items-end sm:justify-center lg:ml-auto lg:pl-4">
        {reviewing ? (
          <BandReviewAction />
        ) : canAccept ? (
          <>
            <Button
              variant="primary"
              onClick={onAccept}
              aria-describedby="band-accept-hint"
            >
              {t("band.accept")}
            </Button>
            <small
              id="band-accept-hint"
              className="hidden max-w-[9rem] text-right text-caption text-balance text-muted-foreground sm:block"
            >
              {t("band.youDecide")}
            </small>
          </>
        ) : decides ? (
          <div className="flex flex-col items-start text-left sm:items-end sm:text-right">
            <span className="font-semibold text-foreground">
              {t("band.youDecideHere")}
            </span>
            <small className="hidden max-w-[9rem] text-caption text-balance text-muted-foreground sm:block">
              {t("band.decideSoon")}
            </small>
          </div>
        ) : (
          <div className="flex flex-col items-start text-left sm:items-end sm:text-right">
            <span className="font-semibold text-foreground">
              {t("band.decidedBy", { name: data.decider.name })}
            </span>
            {/* Only one who takes part has a reply and a position that count; the demo shows a reviewer's page. */}
            {data.demo ? (
              <small className="hidden max-w-[9rem] text-caption text-balance text-muted-foreground sm:block">
                {t("band.decidedByHint")}
              </small>
            ) : null}
          </div>
        )}
      </div>
      </div>
    </section>
  );
}
