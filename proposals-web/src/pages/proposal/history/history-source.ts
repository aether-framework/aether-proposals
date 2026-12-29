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
 * Reads what the history of a proposal is made of from the server.
 *
 * @packageDocumentation
 */

import type { ApiClient } from "@/api/client.ts";
import type { DecisionView, PersonName, RevisionSummary, StateDefinition, TemplateVersion } from "@/api/types.ts";
import type { HistoryInput } from "@/pages/proposal/history/history-model.ts";

/**
 * Loads the trail with the versions, decisions, names and state names it needs. Only the trail itself must load:
 * without versions, decisions or names the history still shows every move, with fewer links and fallback names.
 *
 * @param api - the server's client
 * @param project - the project's key
 * @param number - the proposal's number
 * @param someone - the words for a person whose name is not known
 * @returns the input of the history
 * @throws ApiError when the trail cannot be read
 */
export async function loadHistory(api: ApiClient, project: string, number: number, someone: string): Promise<HistoryInput> {
  const [trail, versions, decisions, current] = await Promise.all([
    api.trail(project, number),
    api.revisions(project, number).catch((): readonly RevisionSummary[] => []),
    api.decisions(project, number).catch((): readonly DecisionView[] => []),
    api.template(project).catch((): TemplateVersion | null => null),
  ]);
  const states = new Map<number, readonly StateDefinition[]>();
  if (current !== null) states.set(current.version, current.definition.states);
  // A trail written under an older template names states in its words; read each of those versions once.
  const older = [...new Set(trail.map((entry) => entry.templateVersion).filter((version): version is number => version !== undefined && !states.has(version)))];
  const read = await Promise.all(older.map((version) => api.templateVersion(project, version).catch((): TemplateVersion | null => null)));
  for (const found of read) {
    if (found !== null) states.set(found.version, found.definition.states);
  }
  const ids = new Set<string>();
  for (const entry of trail) ids.add(entry.actor.person);
  for (const version of versions) if (version.author !== undefined) ids.add(version.author.person);
  const people = ids.size === 0 ? [] : await api.people(project, [...ids]).catch((): readonly PersonName[] => []);
  return {
    trail,
    versions,
    decisions,
    names: new Map(people.map((person) => [person.id, person.displayName === "" ? person.username : person.displayName])),
    states,
    someone,
  };
}
