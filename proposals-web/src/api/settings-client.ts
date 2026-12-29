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
 * The calls and shapes of project management: creating a project, its settings, members and deciders, its template
 * with the preview of what a new version does, and the exchange of proposal files. Kept apart from the reading client,
 * so the pages that manage a project carry their own small surface.
 *
 * @packageDocumentation
 */

import { createRequester, problemOf, type ApiClientOptions, type ApiError } from "@/api/client.ts";
import type { RuleEntry } from "@/api/problem-text.ts";
import type { Invitation, SentInvitation } from "@/api/settings.ts";
import type { AccountId, StateKind } from "@/api/types.ts";

/** Who sees a project: everyone, or its people only. */
export type Visibility = "public" | "private";

/** What a member may do: read, or also write proposals and posts. */
export type MemberRole = "reader" | "member";

/** The roles a transition can name. */
export type TransitionRole = "owner" | "author" | "decider" | "participant";

/** What happens to a proposal's text in a state. */
export type TextPolicy = "editable" | "amendment" | "frozen";

/** The types of a header field. */
export type FieldType = "text" | "choice" | "person" | "date" | "version" | "proposal";

/** The built-in starting templates. */
export type PresetName = "simple" | "reviewed" | "staged";

/** A state of the template, as the server stores it. */
export interface TemplateState {
  /** The key in files and addresses. */
  readonly key: string;
  /** The name readers see. */
  readonly name: string;
  /** What the state means: drafting, under review, parked, decided or finished. */
  readonly kind: StateKind;
  /** What happens to the text in this state. */
  readonly text: TextPolicy;
  /** What the state means, for readers, or null. */
  readonly description: string | null;
}

/** The conditions a transition checks before it moves a proposal. */
export interface Guards {
  /** Every field and section required by then is filled. */
  readonly requiredFilled: boolean;
  /** The move needs a decision note. */
  readonly decisionNote: boolean;
  /** No objection is open. */
  readonly noOpenObjections: boolean;
  /** The review must have run at least this many days; 0 for none. */
  readonly minimumReviewDays: number;
}

/** A move from one state to another. */
export interface TemplateTransition {
  /** The state it leaves. */
  readonly from: string;
  /** The state it enters. */
  readonly to: string;
  /** The roles that may make the move. */
  readonly who: readonly TransitionRole[];
  /** What the move checks, or null for nothing. */
  readonly guards: Guards | null;
  /** The roles that may ask for the move, or an empty list. */
  readonly ask: readonly TransitionRole[];
}

/** A header field of the template. */
export interface TemplateField {
  /** The key in files and addresses. */
  readonly key: string;
  /** The name readers see. */
  readonly name: string;
  /** What the field holds. */
  readonly type: FieldType;
  /** The choices of a choice field, else an empty list. */
  readonly choices: readonly string[];
  /** The state from which the field must be filled, or null if never. */
  readonly requiredFrom: string | null;
  /** A hint for writers, or null. */
  readonly help: string | null;
}

/** A text section of the template. */
export interface TemplateSection {
  /** The key in files and addresses. */
  readonly key: string;
  /** The heading readers see. */
  readonly title: string;
  /** A hint for writers, or null. */
  readonly help: string | null;
  /** The state from which the section must be filled, or null if never. */
  readonly requiredFrom: string | null;
}

/** A group proposals can belong to. */
export interface TemplateGroup {
  /** The key in files and addresses. */
  readonly key: string;
  /** The name readers see. */
  readonly name: string;
  /** What belongs in the group, or null. */
  readonly description: string | null;
}

/** The complete template of a project, as the server stores and publishes it. */
export interface FullTemplate {
  /** The template's name. */
  readonly name: string;
  /** The states, in order. */
  readonly states: readonly TemplateState[];
  /** The moves between states. */
  readonly transitions: readonly TemplateTransition[];
  /** The header fields, in order. */
  readonly fields: readonly TemplateField[];
  /** The text sections, in order. */
  readonly sections: readonly TemplateSection[];
  /** The groups. */
  readonly groups: readonly TemplateGroup[];
  /** Whether a decision closes the discussion. */
  readonly discussion: { readonly afterDecision: "open" | "closed" };
}

/** One published template version. */
export interface FullTemplateVersion {
  /** The version number, from 1. */
  readonly version: number;
  /** The definition. */
  readonly definition: FullTemplate;
}

/** The kinds of template change that keep proposals intact across a version. */
export type ChangeKind =
  | "rename-section"
  | "retire-section"
  | "rename-field"
  | "retire-field"
  | "retire-invalid-values"
  | "rename-group"
  | "retire-group"
  | "rename-state";

/** One step that tells the server what an edit means for existing proposals. */
export interface TemplateChange {
  /** What happened. */
  readonly kind: ChangeKind;
  /** The old key. */
  readonly from: string;
  /** The new key of a rename, else null. */
  readonly to: string | null;
}

/** A renamed or dropped state and how many proposals it holds. */
export interface StateMove {
  /** The old key. */
  readonly from: string;
  /** The new key, or null for a dropped state. */
  readonly to: string | null;
  /** How many proposals are in it. */
  readonly proposals: number;
}

/** A move whose minimum time under discussion changes, and the proposals it lets through sooner. */
export interface ReviewChange {
  /** The state the move starts from, by its new key. */
  readonly from: string;
  /** The state the move leads to, by its new key. */
  readonly to: string;
  /** The days under discussion at least, now. */
  readonly before: number;
  /** The days under discussion at least, after publishing. */
  readonly after: number;
  /** The proposals, by display number, that wait for the move now and would no longer wait for the review time. */
  readonly readyNow: readonly string[];
  /** The proposals of {@link ReviewChange.readyNow} that another check of the move still holds; missing means none. */
  readonly held?: readonly HeldProposal[];
}

/** A proposal the review time no longer holds, and what still does. */
export interface HeldProposal {
  /** The proposal's display number. */
  readonly proposal: string;
  /** The objections held on its newest published version, when the move asks for none. */
  readonly openObjections: number;
  /** The required parts its newest published version leaves empty, by name. */
  readonly missing: readonly string[];
}

/** What publishing a definition would do, measured without writing. */
export interface TemplateImpact {
  /** The current version. */
  readonly currentVersion: number;
  /** The version the definition would get. */
  readonly nextVersion: number;
  /** True if someone published in between; reload first. */
  readonly stale: boolean;
  /** What is wrong; publishing is refused while there are any. */
  readonly problems: readonly string[];
  /** The codes behind `problems`, in the same order; empty when the problems carry none. */
  readonly rules: readonly RuleEntry[];
  /** How many proposals the project holds. */
  readonly proposals: number;
  /** Renamed states and the proposals moving with them. */
  readonly stateMoves: readonly StateMove[];
  /** Dropped states that still hold proposals. */
  readonly blockedStates: readonly StateMove[];
  /** Fields whose new type or choices refuse stored values. */
  readonly invalidatedFields: readonly string[];
  /** The proposals holding such values, by display number. */
  readonly invalidatedProposals: readonly string[];
  /** The retirements: their text moves to each proposal's retired part. */
  readonly retirements: readonly TemplateChange[];
  /** The moves whose minimum time under discussion changes; missing from a server older than this field. */
  readonly reviewChanges?: readonly ReviewChange[];
  /** True if publishing would be accepted now. */
  readonly publishable: boolean;
}

/** A built-in starting template. */
export interface PresetOffer {
  /** Its name. */
  readonly preset: PresetName;
  /** Its definition. */
  readonly definition: FullTemplate;
}

/** What a new project needs. */
export interface NewProject {
  /** The key in addresses. */
  readonly key: string;
  /** The name readers see. */
  readonly name: string;
  /** What the project is about, or null. */
  readonly description: string | null;
  /** Who sees it. */
  readonly visibility: Visibility;
  /** The letters before a proposal's number. */
  readonly numberPrefix: string;
  /** How many digits the number has. */
  readonly numberWidth: number;
  /** The starting template. */
  readonly preset: PresetName;
}

/** A project's settings, for its owner. */
export interface ProjectSettings {
  /** The key; it never changes. */
  readonly key: string;
  /** The name readers see. */
  readonly name: string;
  /** What the project is about, or null. */
  readonly description: string | null;
  /** Who sees it. */
  readonly visibility: Visibility;
  /** The letters before a proposal's number. */
  readonly numberPrefix: string;
  /** How many digits the number has. */
  readonly numberWidth: number;
  /** True if the project is read only. */
  readonly archived: boolean;
  /** The owner. */
  readonly owner: AccountId;
  /** The deciders. */
  readonly deciders: readonly AccountId[];
  /** The current template version. */
  readonly templateVersion: number;
  /** The number the next proposal gets, from 1. */
  readonly nextNumber: number;
}

/** What a settings change sets; left-out values stay. */
export interface SettingsChange {
  /** A new name. */
  readonly name?: string;
  /** A new description; empty clears it. */
  readonly description?: string;
  /** A new visibility. */
  readonly visibility?: Visibility;
  /** New letters before the number. */
  readonly numberPrefix?: string;
  /** A new number width. */
  readonly numberWidth?: number;
}

/** A member of a project. */
export interface Member {
  /** The person. */
  readonly person: AccountId;
  /** The username, or null if the account is gone. */
  readonly username: string | null;
  /** The display name, or null if the account is gone. */
  readonly displayName: string | null;
  /** The role. */
  readonly role: MemberRole;
}

/** A person found by username or e-mail. */
export interface FoundPerson {
  /** The person. */
  readonly person: AccountId;
  /** The username. */
  readonly username: string;
  /** The display name. */
  readonly displayName: string;
}

/** What an import did, or would do, with one file. */
export type FileOutcome = "created" | "revised" | "unchanged" | "kept" | "conflict" | "refused" | "stored" | "ignored";

/** The outcome of one file of an import. */
export interface FileReport {
  /** The file's path inside the archive. */
  readonly name: string;
  /** What the import did with it. */
  readonly outcome: FileOutcome;
  /** The proposal's number, or null for other files. */
  readonly number: number | null;
  /** The line a refusal points at, or null. */
  readonly line: number | null;
  /** Why, in the server's words; empty when nothing needs saying. */
  readonly reason: string;
  /** What the import adjusted without changing the text. */
  readonly notes: readonly string[];
  /** Where the file and the server's text part ways, one entry per part; empty when nothing differs or nothing is known. */
  readonly differences: readonly Difference[];
  /** Whether the person may take the file's text over the server's by naming the file in {@link ImportOptions.take}. */
  readonly takeable: boolean;
}

/** One part in which a conflicting file and the server's text say different things. */
export interface Difference {
  /** The part, in the template's words, for example `Summary`, `the title` or `the state`. */
  readonly part: string;
  /** What the file says there; empty when the file leaves the part out. */
  readonly file: string;
  /** What the server says there; empty when the server has nothing there. */
  readonly server: string;
}

/** The outcome of an import, file by file. */
export interface ImportReport {
  /** Whether it was written. */
  readonly applied: boolean;
  /** The files. */
  readonly files: readonly FileReport[];
}

/** What an import is told besides the archive. */
export interface ImportOptions {
  /** Report only, writing nothing. */
  readonly dryRun: boolean;
  /** Import the other files when proposals conflict. */
  readonly skipConflicts?: boolean;
  /** What the new versions change; needed where a state takes only amendments. */
  readonly message?: string;
  /** The conflicting files whose text the person takes over the server's; the server's text stays as the version before. */
  readonly take?: readonly string[];
}

/** An import's answer: the report, and whether the server refused it as a whole. */
export interface ImportResult {
  /** The report, written or not. */
  readonly report: ImportReport;
  /** Null if accepted, else the refusal: `import-conflict` or `import-refused`. */
  readonly refusal: ApiError | null;
}

/** A downloaded archive. */
export interface Archive {
  /** The file name the server gave. */
  readonly name: string;
  /** The bytes. */
  readonly blob: Blob;
}

/** The calls of project management. Every call rejects with an {@link ApiError} the server explains. */
export interface SettingsClient {
  /** Lists the built-in starting templates. */
  presets(): Promise<readonly PresetOffer[]>;
  /** Creates a project and returns its key. */
  createProject(project: NewProject): Promise<{ readonly key: string }>;
  /** Reads a project's settings; only its owner may. */
  settings(key: string): Promise<ProjectSettings>;
  /** Changes a project's settings. */
  change(key: string, change: SettingsChange): Promise<ProjectSettings>;
  /** Archives a project, or takes it out of the archive. */
  archive(key: string, archived: boolean): Promise<ProjectSettings>;
  /** Deletes a project; `confirm` must be its key. */
  remove(key: string, confirm: string): Promise<void>;
  /** Lists the members. */
  members(key: string): Promise<readonly Member[]>;
  /** Finds an active account by username or e-mail. */
  lookup(key: string, login: string): Promise<FoundPerson>;
  /** Adds a member by username or e-mail. */
  addMember(key: string, login: string, role: MemberRole): Promise<Member>;
  /** Changes a member's role. */
  changeRole(key: string, person: AccountId, role: MemberRole): Promise<Member>;
  /** Removes a member. */
  removeMember(key: string, person: AccountId): Promise<void>;
  /** Lists the open invitations into the project, newest first. */
  invitations(key: string): Promise<readonly Invitation[]>;
  /**
   * Invites someone without an account into the project: on accepting they join with the role. Sending to the
   * same address again replaces the open invitation into this project. Only administrators of the instance may.
   */
  invite(key: string, email: string, role: MemberRole): Promise<SentInvitation>;
  /** Withdraws an open invitation into the project. */
  withdrawInvitation(key: string, id: string): Promise<void>;
  /** Replaces the deciders. */
  setDeciders(key: string, deciders: readonly AccountId[]): Promise<void>;
  /** Reads the current template. */
  template(key: string): Promise<FullTemplateVersion>;
  /** Measures what publishing a definition would do, writing nothing. */
  impact(key: string, baseVersion: number, definition: FullTemplate, changes: readonly TemplateChange[]): Promise<TemplateImpact>;
  /** Publishes a new template version. */
  publish(key: string, baseVersion: number, definition: FullTemplate, changes: readonly TemplateChange[]): Promise<FullTemplateVersion>;
  /** Downloads the project's archive, or only the proposals with the given numbers. */
  exportArchive(key: string, numbers?: readonly number[]): Promise<Archive>;
  /** Imports a zip archive. A refusal that carries a report resolves with it; other failures reject. */
  importArchive(key: string, archive: Blob, options: ImportOptions): Promise<ImportResult>;
}

/** Where the settings client sends its requests: the same options as every other client of the API. */
export type SettingsClientOptions = ApiClientOptions;

/**
 * Creates the client of project management.
 *
 * @param options - where requests go; the defaults use the page's origin and cookies
 * @returns the client
 */
export function createSettingsClient(options: SettingsClientOptions = {}): SettingsClient {
  const { exchange, request } = createRequester(options);

  const project = (key: string) => `/api/v1/projects/${encodeURIComponent(key)}`;

  return {
    presets: () => request<readonly PresetOffer[]>("GET", "/api/v1/presets"),
    createProject: (created) => request<{ readonly key: string }>("POST", "/api/v1/projects", created),
    settings: (key) => request<ProjectSettings>("GET", `${project(key)}/settings`),
    change: (key, change) => request<ProjectSettings>("PATCH", `${project(key)}/settings`, change),
    archive: (key, archived) => request<ProjectSettings>("PUT", `${project(key)}/archive`, { archived }),
    remove: async (key, confirm) => {
      await request<unknown>("DELETE", `${project(key)}?confirm=${encodeURIComponent(confirm)}`);
    },
    members: async (key) => (await request<{ readonly members: readonly Member[] }>("GET", `${project(key)}/members`)).members,
    lookup: (key, login) => request<FoundPerson>("GET", `${project(key)}/people/lookup?login=${encodeURIComponent(login)}`),
    addMember: (key, login, role) => request<Member>("POST", `${project(key)}/members`, { login, role }),
    changeRole: (key, person, role) => request<Member>("PUT", `${project(key)}/members/${encodeURIComponent(person)}`, { role }),
    removeMember: async (key, person) => {
      await request<unknown>("DELETE", `${project(key)}/members/${encodeURIComponent(person)}`);
    },
    invitations: (key) => request<readonly Invitation[]>("GET", `${project(key)}/invitations`),
    invite: (key, email, role) => request<SentInvitation>("POST", `${project(key)}/invitations`, { email, role }),
    withdrawInvitation: async (key, id) => {
      await request<unknown>("DELETE", `${project(key)}/invitations/${encodeURIComponent(id)}`);
    },
    setDeciders: async (key, deciders) => {
      await request<unknown>("PUT", `${project(key)}/deciders`, { deciders });
    },
    template: (key) => request<FullTemplateVersion>("GET", `${project(key)}/template`),
    impact: (key, baseVersion, definition, changes) =>
      request<TemplateImpact>("POST", `${project(key)}/template/impact`, { baseVersion, definition, changes }),
    publish: (key, baseVersion, definition, changes) =>
      request<FullTemplateVersion>("PUT", `${project(key)}/template`, { baseVersion, definition, changes }),
    exportArchive: async (key, numbers = []) => {
      const parameters = new URLSearchParams();
      for (const number of numbers) parameters.append("number", String(number));
      const query = parameters.toString();
      const response = await exchange("GET", `${project(key)}/exchange/export${query === "" ? "" : `?${query}`}`);
      if (!response.ok) throw await problemOf(response);
      const disposition = response.headers.get("Content-Disposition") ?? "";
      const named = /filename="?([^";]+)"?/u.exec(disposition)?.[1];
      return { name: named ?? `${key}.zip`, blob: await response.blob() };
    },
    importArchive: async (key, archive, importOptions) => {
      const parameters = new URLSearchParams({ dryRun: String(importOptions.dryRun) });
      if (importOptions.skipConflicts === true) parameters.set("skipConflicts", "true");
      if (importOptions.message !== undefined && importOptions.message.trim() !== "") parameters.set("message", importOptions.message.trim());
      for (const name of importOptions.take ?? []) parameters.append("take", name);
      const zip = archive.type === "application/zip" ? archive : new Blob([archive], { type: "application/zip" });
      const response = await exchange("POST", `${project(key)}/exchange/import?${parameters.toString()}`, zip);
      if (response.ok) return { report: (await response.json()) as ImportReport, refusal: null };
      const refusal = await problemOf(response);
      const report = refusal.properties.report;
      if (typeof report === "object" && report !== null && Array.isArray((report as ImportReport).files)) {
        return { report: report as ImportReport, refusal };
      }
      throw refusal;
    },
  };
}
