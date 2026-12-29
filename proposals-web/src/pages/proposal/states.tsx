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
 * The icon of each state of a template, so a state is always icon, word and color together.
 *
 * @packageDocumentation
 */

import { Ban, Check, Eye, Package, Pause, Pencil, Undo2, type LucideIcon, type LucideProps } from "lucide-react";
import { createElement, useCallback, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { State, StateKind } from "@/pages/proposal/proposal-source.ts";

/**
 * The icon of each kind of state.
 */
const KIND_ICONS: Readonly<Record<StateKind, LucideIcon>> = {
  draft: Pencil,
  review: Eye,
  parked: Pause,
  accepted: Check,
  delivered: Package,
  closed: Ban,
};

/**
 * Gives the icon of a state: by what the state means, with a returning arrow for a state the author withdraws to.
 *
 * @param state - the state
 * @returns its icon
 */
export function stateIcon(state: State): LucideIcon {
  return state.key === "withdrawn" ? Undo2 : KIND_ICONS[state.kind];
}

/**
 * Gives the text color of a state line: the color of a living proposal along the path, plain once it ended off the
 * path, so an ended proposal does not look as if it were still under way.
 *
 * @param state - the state
 * @returns the text color class
 */
export function stateTone(state: State): string {
  return state.kind === "closed" ? "text-foreground" : "text-state-review-text";
}

/**
 * Draws the icon of a state.
 *
 * @example
 * ```tsx
 * <StateIcon state={workflow.current} className="size-4" aria-hidden="true" />
 * ```
 *
 * @param props - the state and what the icon is drawn with
 * @returns the icon
 */
export function StateIcon({ state, ...props }: LucideProps & { readonly state: State }): ReactElement {
  return createElement(stateIcon(state), props);
}

/**
 * Gives the function that names a state: the project's own name, or for the demo the translated one.
 *
 * @returns the function that names a state
 */
export function useStateName(): (state: State) => string {
  const { t } = useTranslation();
  return useCallback((state: State) => state.name ?? t(`states.${state.key}`, { defaultValue: state.key }), [t]);
}
