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
 * A template's steps read as a flow: the main path from draft to delivery with arrows, and apart from it the steps a
 * proposal can wait in and the other ways it can end, so that nobody reads "rejected" as the step after "delivered".
 *
 * @packageDocumentation
 */

import { ArrowRight } from "lucide-react";
import { type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { StateDefinition, StateKind } from "@/api/types.ts";
import { cn } from "@/lib/cn.ts";

/** The steps of a template, sorted into where they stand in the flow. */
export interface FlowShape<State extends Pick<StateDefinition, "kind">> {
  /** The steps of the main path, in the template's order: writing, review, the yes and the delivery. */
  readonly path: readonly State[];
  /** The steps a proposal can wait in before it goes on. */
  readonly paused: readonly State[];
  /** The other ways a proposal can end, such as rejected or withdrawn. */
  readonly endings: readonly State[];
}

/** The kinds of the steps a proposal waits in. */
const PAUSED: ReadonlySet<StateKind> = new Set(["parked"]);
/** The kinds of the steps a proposal ends in without going ahead. */
const ENDINGS: ReadonlySet<StateKind> = new Set(["closed"]);

/**
 * Sorts a template's steps into the main path, the waiting steps and the other endings; every step lands in exactly
 * one of them and each keeps the template's order.
 *
 * @param states - the steps in the template's order
 * @returns the steps by where they stand
 */
export function flowShape<State extends Pick<StateDefinition, "kind">>(states: readonly State[]): FlowShape<State> {
  return {
    path: states.filter((state) => !PAUSED.has(state.kind) && !ENDINGS.has(state.kind)),
    paused: states.filter((state) => PAUSED.has(state.kind)),
    endings: states.filter((state) => ENDINGS.has(state.kind)),
  };
}

/** What a {@link FlowSummary} shows. */
export interface FlowSummaryProps {
  /** The steps, in the template's order; only their name and kind are read. */
  readonly states: readonly Pick<StateDefinition, "name" | "kind">[];
  /** Extra classes for the outer element. */
  readonly className?: string;
}

/**
 * Shows the main path with arrows and, below it, where a proposal can wait and how else it can end.
 *
 * @param props - the steps
 * @returns the summary
 */
export function FlowSummary({ states, className }: FlowSummaryProps): ReactElement {
  const { t } = useTranslation();
  const shape = flowShape(states);
  return (
    <div className={cn("flex flex-col gap-0.5 text-caption text-text-secondary", className)}>
      <ul aria-label={t("flowSummary.path")} className="flex flex-wrap items-center gap-x-1.5 gap-y-0.5">
        {shape.path.map((state, index) => (
          <li key={`${state.name}-${String(index)}`} className="flex items-center gap-x-1.5 font-semibold text-foreground">
            {index === 0 ? null : <ArrowRight className="size-3.5 flex-none text-text-secondary" aria-hidden="true" />}
            {state.name}
          </li>
        ))}
      </ul>
      {shape.paused.length === 0 ? null : <p>{t("flowSummary.paused", { states: shape.paused.map((state) => state.name).join(", ") })}</p>}
      {shape.endings.length === 0 ? null : <p>{t("flowSummary.endings", { states: shape.endings.map((state) => state.name).join(", ") })}</p>}
    </div>
  );
}
