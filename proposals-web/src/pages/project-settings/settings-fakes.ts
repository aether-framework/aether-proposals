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
 * Stand-ins for the tests of the settings pages: a template in three steps, a project's settings, and a project
 * management client whose every call fails until a test gives it an answer.
 *
 * @packageDocumentation
 */

import { ApiError } from "@/api/client.ts";
import type { FullTemplate, ProjectSettings, SettingsClient } from "@/api/settings-client.ts";

/** A template with a draft, a review and an accepted step, two sections, a field and a group. */
export const TEMPLATE: FullTemplate = {
  name: "XIP",
  states: [
    { key: "draft", name: "Draft", kind: "draft", text: "editable", description: null },
    { key: "review", name: "Review", kind: "review", text: "amendment", description: null },
    { key: "accepted", name: "Accepted", kind: "accepted", text: "frozen", description: null },
  ],
  transitions: [
    { from: "draft", to: "review", who: ["author"], guards: null, ask: [] },
    { from: "review", to: "accepted", who: ["decider"], guards: { requiredFilled: true, decisionNote: true, noOpenObjections: false, minimumReviewDays: 0 }, ask: [] },
  ],
  fields: [{ key: "target", name: "Target version", type: "version", choices: [], requiredFrom: null, help: null }],
  sections: [
    { key: "motivation", title: "Motivation", help: "Why this matters.", requiredFrom: "review" },
    { key: "design", title: "Design", help: null, requiredFrom: null },
  ],
  groups: [{ key: "core", name: "Core team", description: null }],
  discussion: { afterDecision: "open" },
};

/** The settings of the project xini, owned by the account ending in 1. */
export const SETTINGS: ProjectSettings = {
  key: "xini",
  name: "XINI",
  description: "The language.",
  visibility: "public",
  numberPrefix: "XIP",
  numberWidth: 4,
  archived: false,
  owner: "00000000-0000-0000-0000-000000000001",
  deciders: ["00000000-0000-0000-0000-000000000001"],
  templateVersion: 3,
  nextNumber: 44,
};

/**
 * A failure as the server sends it for a refused request.
 *
 * @param problems - the problems the server names
 * @returns the error
 */
export function refused(...problems: string[]): ApiError {
  return new ApiError({ kind: "invalid", status: 422, problem: "validation", properties: { problems } });
}

/**
 * A client whose calls fail with a server error unless the test replaces them. A project starts with no open
 * invitations, so pages that list them along the way stay quiet.
 *
 * @param answers - the calls the test answers
 * @returns the client
 */
export function fakeClient(answers: Partial<SettingsClient> = {}): SettingsClient {
  const fail = () => Promise.reject(new ApiError({ kind: "server", status: 500 }));
  return {
    presets: fail,
    createProject: fail,
    settings: fail,
    change: fail,
    archive: fail,
    remove: fail,
    members: fail,
    lookup: fail,
    addMember: fail,
    changeRole: fail,
    removeMember: fail,
    invitations: () => Promise.resolve([]),
    invite: fail,
    withdrawInvitation: fail,
    setDeciders: fail,
    template: fail,
    impact: fail,
    publish: fail,
    exportArchive: fail,
    importArchive: fail,
    ...answers,
  };
}
