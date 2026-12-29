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
 * Names who did something with the agent that did it for them, in one wording everywhere: `Erik via Claude`, or
 * `Erik über Claude` in German. A post, a decision, the proposal's band, a review round and the history all name an
 * agent the same way.
 *
 * @packageDocumentation
 */

import type { TFunction } from "i18next";

/**
 * Names who acted, and the agent that acted for them.
 *
 * @example
 * ```ts
 * actingName(t, "Erik", "Claude"); // "Erik via Claude"
 * actingName(t, "Erik", null); // "Erik"
 * ```
 *
 * @param t - the translation function
 * @param name - the person's name
 * @param agent - the agent's name, an empty string for an agent without a name, or `null`/absent when the person
 *   acted themselves
 * @returns the words
 */
export function actingName(t: TFunction, name: string, agent: string | null | undefined): string {
  if (agent === null || agent === undefined) return name;
  return agent === "" ? t("people.viaAnAgent", { name }) : t("people.viaAgent", { name, agent });
}
