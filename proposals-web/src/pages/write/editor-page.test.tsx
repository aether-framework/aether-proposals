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

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError, type ApiClient } from "@/api/client.ts";
import type { Draft, DraftEdit, Proposal, Revision, TemplateDefinition, TransitionOption } from "@/api/types.ts";
import { matchRoute, navigate, pathOf } from "@/app/router.tsx";
import "@/i18n/i18n.ts";
import { EditorPage, savedTime } from "@/pages/write/editor-page.tsx";
import { draftKey, readLocalDraft, writeLocalDraft, type DraftStorage, type DraftText } from "@/pages/write/local-draft.ts";
import { WithdrawButton, withdrawalOf } from "@/pages/write/proposal-writing.tsx";

/** The template of the stand-in project: two sections, a review state and a withdrawal. */
const TEMPLATE: TemplateDefinition = {
  name: "simple",
  states: [
    { key: "draft", name: "Draft", kind: "draft" },
    { key: "review", name: "In review", kind: "review" },
    { key: "withdrawn", name: "Withdrawn", kind: "closed" },
  ],
  sections: [
    { key: "summary", title: "Summary", help: "One paragraph." },
    { key: "motivation", title: "Motivation" },
  ],
  groups: [],
  fields: [],
  transitions: [
    { from: "draft", to: "review", who: ["author"] },
    { from: "draft", to: "withdrawn", who: ["author"] },
  ],
};

/** When the stand-in server says a draft save happened. */
const SAVED_AT = new Date().toISOString();

/** A storage in memory that can be told to be full. */
class MemoryStorage implements DraftStorage {
  /** The stored values. */
  readonly values = new Map<string, string>();
  /** Whether every write fails as a full storage does. */
  full = false;

  getItem(key: string): string | null {
    return this.values.get(key) ?? null;
  }

  setItem(key: string, value: string): void {
    if (this.full) throw new DOMException("full", "QuotaExceededError");
    this.values.set(key, value);
  }

  removeItem(key: string): void {
    this.values.delete(key);
  }
}

/** One way the stand-in fails its next call of a kind. */
type Fault = "network" | "conflict" | null;

/** A stand-in server that keeps one project's proposals and counts draft saves as the real one does. */
class FakeServer {
  /** The drafts by number. */
  readonly drafts = new Map<number, Draft>();
  /** The published versions by number. */
  readonly versions = new Map<number, Revision[]>();
  /** The states by number. */
  readonly states = new Map<number, string>();
  /** The calls seen, by method. */
  readonly calls: string[] = [];
  /** Every section text a draft save accepted. */
  readonly accepted = new Set<string>();
  /** The bodies of the publish calls. */
  readonly published: { number: number; message: string; draftVersion: number }[] = [];
  /** How the next draft save fails. */
  saveFault: Fault = null;
  /** How the next publish fails. */
  publishFault: Fault = null;
  /** How the next creation fails. */
  createFault: Fault = null;
  /** The next number. */
  next = 1;
  /** The project's template. */
  template: TemplateDefinition = TEMPLATE;
  /** How the next state change fails, or `null` when it works. */
  stateFault: ApiError | null = null;
  /** The project's deciders. */
  deciders: readonly string[] = [];
  /** Whether the project lets the reader write a new proposal. */
  mayCreate = true;
  /** Whether the person writing may only ask for the move into review on an existing proposal, not make it. */
  askOnly = false;

  /**
   * Adds a proposal with a saved draft.
   *
   * @param text - its text
   * @param head - how many versions it has
   * @returns its number
   */
  seed(text: DraftText, head = 0): number {
    const number = this.next++;
    this.drafts.set(number, { draftVersion: 3, templateVersion: 1, ...text, updatedAt: "2026-12-27T10:00:00Z", updatedBy: "a" });
    this.versions.set(
      number,
      Array.from({ length: head }, (_, index) => this.revisionOf(index + 1, text)),
    );
    this.states.set(number, "draft");
    return number;
  }

  /**
   * Makes a version from a text.
   *
   * @param number - the version number
   * @param text - the text
   * @returns the version
   */
  revisionOf(number: number, text: DraftText): Revision {
    return {
      number,
      title: text.title,
      group: text.group ?? "",
      fields: [],
      sections: TEMPLATE.sections.map((section) => ({ key: section.key, title: section.title, markdown: text.sections[section.key] ?? "" })),
      author: { person: "a", kind: "person" },
      createdAt: "2026-12-26T10:00:00Z",
    };
  }

  /**
   * Fails as the fault says, once.
   *
   * @param fault - the fault
   * @param number - the proposal, for a conflict
   */
  fail(fault: Fault, number: number | null): void {
    if (fault === "network") throw new ApiError({ kind: "network", status: 0 });
    if (fault === "conflict")
      throw new ApiError({ kind: "conflict", status: 409, problem: "version-conflict", properties: { currentVersion: number === null ? 0 : (this.drafts.get(number)?.draftVersion ?? 0) } });
  }

  /**
   * Builds the proposal as its author sees it.
   *
   * @param number - the number
   * @returns the proposal
   */
  proposalOf(number: number): Proposal {
    const draft = this.drafts.get(number);
    if (draft === undefined) throw new ApiError({ kind: "not-found", status: 404 });
    return {
      proposal: {
        number,
        displayNumber: `WRT-${String(number).padStart(4, "0")}`,
        title: draft.title,
        state: this.states.get(number) ?? "draft",
        stateName: "Draft",
        stateKind: "draft",
        headRevision: this.versions.get(number)?.length ?? 0,
        stateEnteredAt: "2026-12-26T10:00:00Z",
        createdAt: "2026-12-26T10:00:00Z",
      },
      authors: ["a"],
      roles: ["author"],
      transitions:
        (this.states.get(number) ?? "draft") === "draft"
          ? [
              {
                to: "review",
                name: "In review",
                kind: "review",
                guards: { requiredFilled: true, decisionNote: false, noOpenObjections: false },
                allowed: false,
                refusals: this.askOnly
                  ? [{ reason: "role" }]
                  : (this.versions.get(number)?.length ?? 0) === 0
                    ? [{ reason: "no-version" }]
                    : [],
                askAllowed: this.askOnly,
                askRefusals: this.askOnly && (this.versions.get(number)?.length ?? 0) === 0 ? [{ reason: "no-version" }] : [],
              },
            ]
          : [],
      text: "editable",
      templateVersion: 1,
    } as unknown as Proposal;
  }

  /**
   * The client over this stand-in.
   *
   * @returns the client
   */
  client(): ApiClient {
    const pass = <T,>(value: () => T): Promise<T> =>
      new Promise((resolve, reject) => {
        queueMicrotask(() => {
          try {
            resolve(value());
          } catch (error) {
            reject(error as Error);
          }
        });
      });
    const client: Partial<ApiClient> = {
      project: () =>
        pass(() => ({ key: "WRT", name: "Writing", visibility: "public", numberPrefix: "WRT", owner: "o", deciders: this.deciders, templateVersion: 1, mayCreateProposal: this.mayCreate }) as never),
      template: () => pass(() => ({ version: 1, definition: this.template }) as never),
      templateVersion: () => pass(() => ({ version: 1, definition: this.template }) as never),
      proposal: (_key, number) => pass(() => this.proposalOf(number)),
      draft: (_key, number) =>
        pass(() => {
          const draft = this.drafts.get(number);
          if (draft === undefined) throw new ApiError({ kind: "not-found", status: 404 });
          return draft;
        }),
      revision: (_key, number, version) => pass(() => this.versions.get(number)?.[version - 1] as Revision),
      revisions: (_key, number) => pass(() => (this.versions.get(number) ?? []).map((revision) => ({ number: revision.number, title: revision.title, message: "", createdAt: revision.createdAt }))),
      preview: () => pass(() => ({ html: "", code: [] })),
      createProposal: (_key, start) =>
        pass(() => {
          this.calls.push("create");
          const fault = this.createFault;
          this.createFault = null;
          this.fail(fault, null);
          const number = this.seed({ title: start.title, group: start.group ?? null, fields: {}, sections: {} });
          this.drafts.set(number, { ...(this.drafts.get(number) as Draft), draftVersion: 1 });
          return this.proposalOf(number);
        }),
      saveDraft: (_key, number, edit: DraftEdit) =>
        pass(() => {
          this.calls.push(`save:${String(edit.draftVersion)}`);
          const fault = this.saveFault;
          this.saveFault = null;
          const current = this.drafts.get(number) as Draft;
          if (fault === "conflict" || edit.draftVersion !== current.draftVersion) this.fail("conflict", number);
          this.fail(fault, number);
          const saved: Draft = { ...current, draftVersion: current.draftVersion + 1, updatedAt: SAVED_AT, title: edit.title, group: edit.group, fields: { ...edit.fields }, sections: { ...edit.sections } };
          this.drafts.set(number, saved);
          for (const text of Object.values(saved.sections)) this.accepted.add(text);
          return saved;
        }),
      publish: (_key, number, body) =>
        pass(() => {
          this.calls.push("publish");
          const fault = this.publishFault;
          this.publishFault = null;
          this.fail(fault, number);
          const draft = this.drafts.get(number) as Draft;
          if (body.draftVersion !== draft.draftVersion) this.fail("conflict", number);
          this.published.push({ number, message: body.message, draftVersion: body.draftVersion });
          const list = this.versions.get(number) ?? [];
          const revision = this.revisionOf(list.length + 1, draft);
          this.versions.set(number, [...list, revision]);
          return revision;
        }),
      changeState: (_key, number, change) =>
        pass(() => {
          this.calls.push(`state:${change.to}`);
          const fault = this.stateFault;
          this.stateFault = null;
          if (fault !== null) throw fault;
          this.states.set(number, change.to);
          return { seq: 2, kind: "transition", actor: { person: "dev", kind: "person" as const }, from: change.from, to: change.to, reason: change.reason, at: "2026-12-27T10:00:00Z" };
        }),
      askState: (_key, _number, change) =>
        pass(() => {
          this.calls.push(`ask:${change.to}`);
          return { seq: 2, kind: "ask", actor: { person: "dev", kind: "person" as const }, from: change.from, to: change.to, reason: change.reason, at: "2026-12-27T10:00:00Z" } as never;
        }),
    };
    return client as ApiClient;
  }
}

/**
 * Another person's save of a draft, straight on the stand-in.
 *
 * @param server - the stand-in
 * @param number - the proposal
 * @param sections - the sections they saved
 */
function saveElsewhere(server: FakeServer, number: number, sections: Record<string, string>): void {
  const current = server.drafts.get(number) as Draft;
  server.drafts.set(number, { ...current, draftVersion: current.draftVersion + 1, sections: { ...current.sections, ...sections } });
}

/** A text to start from. */
const START: DraftText = { title: "Faster parser", group: null, fields: {}, sections: { summary: "Parse it once.", motivation: "" } };

let storage: MemoryStorage;
let server: FakeServer;

beforeEach(() => {
  storage = new MemoryStorage();
  server = new FakeServer();
  window.history.replaceState(null, "", "/p/WRT/new");
});

afterEach(() => {
  vi.restoreAllMocks();
  window.history.replaceState(null, "", "/");
});

/**
 * Opens the editor.
 *
 * @param number - the proposal, or `null` for a new one
 * @param account - the id of the person writing, or `null` when unknown
 */
async function open(number: number | null, account: string | null = null): Promise<void> {
  render(<EditorPage api={server.client()} project="WRT" number={number} storage={storage} account={account} />);
  await screen.findByLabelText("Title");
}

/**
 * Types into a field.
 *
 * @param label - the field's label
 * @param value - the new value
 */
function type(label: string, value: string): void {
  fireEvent.change(screen.getByRole("textbox", { name: label }), { target: { value } });
}

/**
 * Reads the copy of an editor.
 *
 * @param number - the proposal, or `null` for a new one
 * @returns the copied text, or `null`
 */
function copyOf(number: number | null): DraftText | null {
  return readLocalDraft(storage, draftKey("WRT", number))?.text ?? null;
}

describe("the editor's addresses", () => {
  it("open a new proposal and the draft of an existing one, and come back from their routes", () => {
    expect(matchRoute("/p/WRT/new")).toEqual({ page: "new-proposal", project: "WRT" });
    expect(matchRoute("/p/WRT/7/edit")).toEqual({ page: "edit-proposal", project: "WRT", number: 7 });
    expect(pathOf({ page: "new-proposal", project: "WRT" })).toBe("/p/WRT/new");
    expect(pathOf({ page: "edit-proposal", project: "WRT", number: 7 })).toBe("/p/WRT/7/edit");
  });
});

describe("the editor", () => {
  it("asks somebody signed out to sign in instead of to be added, and a signed-in reader to be added", async () => {
    server.mayCreate = false;
    const { unmount } = render(<EditorPage api={server.client()} project="WRT" number={null} storage={storage} signedOut />);
    expect((await screen.findByRole("alert")).textContent).toBe("Sign in to write a proposal.");
    expect(screen.getByRole("link", { name: "Sign in" }).getAttribute("href")).toContain("/sign-in");
    unmount();
    render(<EditorPage api={server.client()} project="WRT" number={null} storage={storage} account="r" />);
    expect((await screen.findByRole("alert")).textContent).toBe("You can't write in this project. Ask its owner to add you.");
    expect(screen.queryByRole("link", { name: "Sign in" })).toBeNull();
  });

  it("creates a proposal, saves its text and publishes version 1, moving it to review when asked", async () => {
    await open(null);
    type("Title", "Faster parser");
    type("Summary", "Parse it **once**.");
    expect(copyOf(null)?.sections.summary).toBe("Parse it **once**.");
    fireEvent.click(screen.getByRole("checkbox", { name: "Then move it to “In review”" }));
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/WRT/1"));
    expect(server.calls).toEqual(["create", "save:1", "publish", "state:review"]);
    expect(server.drafts.get(1)?.sections.summary).toBe("Parse it **once**.");
    expect(server.published[0]).toEqual({ number: 1, message: "", draftVersion: 2 });
    expect(copyOf(null)).toBeNull();
    expect(copyOf(1)).toBeNull();
  });

  it("opens at the part a link names, such as an empty section the move to review waits for", async () => {
    const number = server.seed(START);
    window.history.replaceState(null, "", `/p/WRT/${String(number)}/edit#part-summary`);
    await open(number);
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Summary" })));
    cleanup();
    window.history.replaceState(null, "", `/p/WRT/${String(number)}/edit#part-title`);
    await open(number);
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Title" })));
  });

  it("edits a draft and saves it from the version it read", async () => {
    const number = server.seed(START);
    await open(number);
    expect(screen.getByRole("heading", { name: "Edit the draft of WRT-0001" })).toBeTruthy();
    expect(screen.getByText(/Nothing is published yet, so only the authors and the project's members see this proposal\./)).toBeTruthy();
    const crumbs = screen.getByRole("navigation", { name: "Breadcrumb" });
    expect(within(crumbs).getByRole("link", { name: "All projects" }).getAttribute("href")).toBe("/projects");
    expect(within(crumbs).getByRole("link", { name: "Writing" }).getAttribute("href")).toBe("/p/WRT");
    expect(screen.getByText("One paragraph.")).toBeTruthy();
    type("Motivation", "It is slow.");
    expect(screen.getByRole("status", { name: "" }).textContent).toContain("Not saved yet");
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByText(/^Draft saved at /u);
    expect(server.calls).toEqual(["save:3"]);
    expect(server.drafts.get(number)?.sections.motivation).toBe("It is slow.");
    expect(copyOf(number)).toBeNull();
  });

  it("writes a new version with a note and shows what changed against the newest one", async () => {
    const number = server.seed(START, 1);
    await open(number);
    expect(screen.getByRole("heading", { name: "Edit WRT-0001" })).toBeTruthy();
    expect(screen.getByText(/Version 1 is the published text everyone reads; only the authors and the project's members see the draft\. “Save draft” keeps your changes without a new version/)).toBeTruthy();
    type("Summary", "Parse it once, in one pass.");
    fireEvent.click(screen.getByRole("button", { name: "Show the changes against version 1" }));
    const changes = screen.getByRole("heading", { name: "Changes against version 1" }).parentElement as HTMLElement;
    expect(within(changes).getByText("Summary")).toBeTruthy();
    expect(changes.querySelector("ins")?.textContent).toContain("in one pass");
    type("What changed", "Says how it parses.");
    fireEvent.click(screen.getByRole("button", { name: "Publish version 2" }));
    await waitFor(() => expect(window.location.pathname).toBe(`/p/WRT/${String(number)}`));
    expect(server.published).toEqual([{ number, message: "Says how it parses.", draftVersion: 4 }]);
  });

  it("shows both texts when someone else saved meanwhile and saves only what was chosen", async () => {
    const number = server.seed(START);
    await open(number);
    saveElsewhere(server, number, { summary: "Their summary.", motivation: "Their motivation." });
    type("Summary", "My summary.");
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByRole("heading", { name: "The draft was saved again while you wrote" });
    expect(screen.getByText("My summary.")).toBeTruthy();
    expect(screen.getByText("Their summary.")).toBeTruthy();
    expect(server.drafts.get(number)?.sections.summary).toBe("Their summary.");
    expect(copyOf(number)?.sections.summary).toBe("My summary.");
    const motivation = screen.getByRole("group", { name: "Motivation" });
    fireEvent.click(within(motivation).getByRole("radio", { name: /Take the saved one/ }));
    fireEvent.click(screen.getByRole("button", { name: "Save the chosen text" }));
    await screen.findByText(/^Draft saved at /u);
    expect(server.drafts.get(number)?.sections).toEqual({ summary: "My summary.", motivation: "Their motivation." });
    expect(copyOf(number)).toBeNull();
  });

  it("restores the copy after a reload with a note, and the copy still saves", async () => {
    const number = server.seed(START);
    writeLocalDraft(storage, draftKey("WRT", number), { text: { ...START, sections: { summary: "Typed before the crash." } }, baseVersion: 3, templateVersion: 1, savedAt: "2026-12-27T09:00:00Z" });
    await open(number);
    expect(screen.getByText(/Restored your unsaved text/)).toBeTruthy();
    expect((screen.getByRole("textbox", { name: "Summary" }) as HTMLTextAreaElement).value).toBe("Typed before the crash.");
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByText(/^Draft saved at /u);
    expect(server.drafts.get(number)?.sections.summary).toBe("Typed before the crash.");
    expect(screen.queryByText(/Restored your unsaved text/)).toBeNull();
  });

  it("restores a copy made on an older save into the conflict view, never over the newer save", async () => {
    const number = server.seed(START);
    writeLocalDraft(storage, draftKey("WRT", number), { text: { ...START, sections: { summary: "Old copy." } }, baseVersion: 2, templateVersion: 1, savedAt: "2026-12-27T09:00:00Z" });
    await open(number);
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByRole("heading", { name: "The draft was saved again while you wrote" });
    expect(server.drafts.get(number)?.sections.summary).toBe("Parse it once.");
  });

  it("asks before leaving with unsaved changes, inside the application and when the tab closes", async () => {
    const number = server.seed(START);
    await open(number);
    const confirm = vi.fn(() => false);
    window.confirm = confirm;
    act(() => navigate("/elsewhere"));
    expect(confirm).not.toHaveBeenCalled();
    type("Summary", "Changed.");
    act(() => navigate("/"));
    expect(confirm).toHaveBeenCalledOnce();
    expect(window.location.pathname).toBe("/elsewhere");
    const unload = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(unload);
    expect(unload.defaultPrevented).toBe(true);
    confirm.mockReturnValue(true);
    act(() => navigate("/"));
    expect(window.location.pathname).toBe("/");
  });
});

/** A template with header fields and required parts: Target before leaving Draft, Motivation before review. */
const STRICT: TemplateDefinition = {
  ...TEMPLATE,
  sections: [
    { key: "summary", title: "Summary", help: "One paragraph." },
    { key: "motivation", title: "Motivation", requiredFrom: "review" },
  ],
  fields: [
    { key: "target", name: "Target", type: "text", requiredFrom: "draft" },
    { key: "author", name: "Author", type: "text" },
    { key: "created", name: "Created", type: "date" },
  ],
  transitions: [
    { from: "draft", to: "review", who: ["author"], guards: { requiredFilled: true } },
    { from: "draft", to: "withdrawn", who: ["author"], guards: { requiredFilled: false } },
  ],
};

describe("the hints beside required parts", () => {
  it("say what the server checks: a part needed from the first state before leaving it, a later one before moving there", async () => {
    server.template = STRICT;
    await open(null);
    expect(screen.getByText("Needed before it can leave “Draft”.")).toBeTruthy();
    expect(screen.getByText("Needed before it can move to “In review”.")).toBeTruthy();
    expect(screen.queryByText(/Needed from/)).toBeNull();
  });
});

describe("Author and Created", () => {
  it("start with the writer in Author for a new proposal, without making the empty form unsaved", async () => {
    server.template = STRICT;
    render(<EditorPage api={server.client()} project="WRT" number={null} storage={storage} writer="Alex Autor" />);
    await screen.findByLabelText("Title");
    expect((screen.getByRole("textbox", { name: "Author" }) as HTMLInputElement).value).toBe("Alex Autor");
    expect(screen.getByText("Left empty, it gets your name.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Save draft" })).toHaveProperty("disabled", true);
    expect(copyOf(null)).toBeNull();
    type("Title", "Faster parser");
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await waitFor(() => expect(server.drafts.get(1)?.fields.author).toBe("Alex Autor"));
  });

  it("fill an empty Author and Created on publish, also on a later version, and never replace what was written", async () => {
    server.template = STRICT;
    const number = server.seed({ ...START, fields: { target: "1.0" } }, 1);
    render(<EditorPage api={server.client()} project="WRT" number={number} storage={storage} writer="Alex Autor" />);
    await screen.findByLabelText("Title");
    expect(screen.getByText("Left empty, it gets the day you publish.")).toBeTruthy();
    type("Summary", "Parse it twice.");
    fireEvent.click(screen.getByRole("button", { name: "Publish version 2" }));
    await waitFor(() => expect(server.published).toHaveLength(1));
    const today = new Date();
    const day = `${String(today.getFullYear())}-${String(today.getMonth() + 1).padStart(2, "0")}-${String(today.getDate()).padStart(2, "0")}`;
    expect(server.drafts.get(number)?.fields).toEqual({ target: "1.0", author: "Alex Autor", created: day });
    cleanup();
    const other = server.seed({ ...START, fields: { author: "Nora", created: "2026-01-02" } });
    render(<EditorPage api={server.client()} project="WRT" number={other} storage={storage} writer="Alex Autor" />);
    await screen.findByLabelText("Title");
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await waitFor(() => expect(server.published).toHaveLength(2));
    expect(server.drafts.get(other)?.fields).toEqual({ author: "Nora", created: "2026-01-02" });
  });
});

/** The server's refusal of a move to review while Motivation is empty. */
const MOTIVATION_MISSING = new ApiError({
  kind: "conflict",
  status: 409,
  problem: "transition-refused",
  detail: "Fill in motivation and publish a new version; review requires them",
  properties: { refusals: [{ reason: "required-missing", detail: "Fill in motivation", missing: ["motivation"] }] },
});

describe("publishing with the move to review", () => {
  it("cannot be ticked while required parts are empty, and names and links them", async () => {
    server.template = STRICT;
    await open(null);
    type("Title", "Faster parser");
    type("Summary", "Parse it once.");
    const box = screen.getByRole("checkbox", { name: "Then move it to “In review”" });
    expect(box).toHaveProperty("disabled", true);
    const needs = screen.getByText(/Before “In review”, fill in:/).closest("p") as HTMLElement;
    expect(within(needs).getAllByRole("button").map((button) => button.textContent)).toEqual(["Target", "Motivation"]);
    fireEvent.click(within(needs).getByRole("button", { name: "Motivation" }));
    expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Motivation" }));
    type("Target", "1.2");
    type("Motivation", "It is slow.");
    expect(screen.queryByText(/Before “In review”, fill in:/)).toBeNull();
    fireEvent.click(box);
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/WRT/1"));
    expect(server.calls).toEqual(["create", "save:1", "publish", "state:review"]);
  });

  it("drops the tick when a required part is emptied again, so publishing does not try the move", async () => {
    server.template = STRICT;
    const number = server.seed({ ...START, fields: { target: "1.2" }, sections: { summary: "Once.", motivation: "Slow." } });
    await open(number);
    const box = screen.getByRole("checkbox", { name: "Then move it to “In review”" });
    fireEvent.click(box);
    expect(box).toHaveProperty("checked", true);
    type("Motivation", "");
    expect(box).toHaveProperty("checked", false);
    type("Motivation", "Slow again.");
    expect(box).toHaveProperty("checked", false);
    type("Motivation", "");
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await waitFor(() => expect(window.location.pathname).toBe(`/p/WRT/${String(number)}`));
    expect(server.calls).not.toContain("state:review");
  });

  it("shows the published version and what review needs when the server refuses the move after publishing", async () => {
    const number = server.seed(START);
    server.stateFault = MOTIVATION_MISSING;
    await open(number);
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe(`Edit the draft of WRT-000${String(number)}`);
    fireEvent.click(screen.getByRole("checkbox", { name: "Then move it to “In review”" }));
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await waitFor(() => expect(screen.getByRole("heading", { level: 1 }).textContent).toBe(`Edit WRT-000${String(number)}`));
    expect(server.published).toHaveLength(1);
    expect(screen.getByRole("button", { name: "Publish version 2" })).toBeTruthy();
    expect(screen.queryByText(/Nothing is published yet/)).toBeNull();
    const notice = screen.getByText(/Version 1 is published\. It is not in “In review” yet/).closest("[role=status]") as HTMLElement;
    fireEvent.click(within(notice).getByRole("button", { name: "Motivation" }));
    expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Motivation" }));
    expect(within(notice).getByText(/publish version 2, then move it/)).toBeTruthy();
    expect(window.location.pathname).toBe("/p/WRT/new");
  });

  it("opens the new proposal's editor on its published version when the move fails after its first publish", async () => {
    server.stateFault = new ApiError({ kind: "forbidden", status: 403, problem: "forbidden", detail: "Only the owner may move it" });
    await open(null);
    type("Title", "Faster parser");
    fireEvent.click(screen.getByRole("checkbox", { name: "Then move it to “In review”" }));
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/WRT/1/edit"));
    cleanup();
    await open(1);
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe("Edit WRT-0001");
    expect(screen.getByText(/Version 1 is published, but the move to “In review” failed/)).toBeTruthy();
    cleanup();
    await open(1);
    expect(screen.queryByText(/Version 1 is published/)).toBeNull();
  });
});

describe("the editor never loses text", () => {
  it("keeps the text and its copy when the save fails", async () => {
    const number = server.seed(START);
    await open(number);
    type("Summary", "Only here.");
    server.saveFault = "network";
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByText(/the server did not answer/);
    expect((screen.getByRole("textbox", { name: "Summary" }) as HTMLTextAreaElement).value).toBe("Only here.");
    expect(copyOf(number)?.sections.summary).toBe("Only here.");
  });

  it("keeps the text when publishing fails after the save", async () => {
    const number = server.seed(START);
    await open(number);
    type("Summary", "Publish me.");
    server.publishFault = "network";
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await screen.findByText(/the server did not answer/);
    expect(server.drafts.get(number)?.sections.summary).toBe("Publish me.");
    expect(window.location.pathname).toBe("/p/WRT/new");
  });

  it("says when the draft was saved, and names a new proposal's number once after its first save", async () => {
    await open(null);
    type("Title", "Fresh");
    type("Summary", "First words.");
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/WRT/1/edit"));
    // The route moves to the new number, whose editor takes over the saved moment.
    cleanup();
    await open(1);
    const time = savedTime(SAVED_AT, "en");
    expect(screen.getByRole("status", { name: "" }).textContent).toBe(`Saved as draft WRT-0001 at ${time}`);
    type("Summary", "First words, more.");
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByText(`Draft saved at ${time}`);
    // A second visit names no number again, only when the last save was.
    cleanup();
    await open(1);
    expect(screen.getByText(`No changes since the save at ${time}`)).toBeTruthy();
  });

  it("writes an older save with its date", () => {
    const now = new Date(2026, 11, 27, 20, 0);
    expect(savedTime(new Date(2026, 11, 27, 18, 40).toISOString(), "de", now)).toBe("18:40");
    expect(savedTime(new Date(2026, 11, 3, 9, 5).toISOString(), "de", now)).toMatch(/^3\. Dez\.?,? 09:05$/u);

    // The hour has the short form of the rest of the application: no leading zero in English.
    expect(savedTime(new Date(2026, 11, 27, 14, 19).toISOString(), "en", now)).toMatch(/^2:19\s?PM$/u);
  });

  it("measures from the published version when it is newer than the last save", async () => {
    const number = server.seed(START, 1);
    const published = new Date(Date.parse("2026-12-27T10:00:00Z") + 60_000).toISOString();
    const [version] = server.versions.get(number) ?? [];
    server.versions.set(number, [{ ...(version as Revision), createdAt: published }]);
    await open(number);
    expect(screen.getByText(`No changes since version 1 (${savedTime(published, "en")})`)).toBeTruthy();
    expect(screen.queryByText(/since the save at/)).toBeNull();
  });

  it("keeps a new proposal's text under its number when the creation worked and the save did not", async () => {
    await open(null);
    type("Title", "Half made");
    type("Summary", "Not lost.");
    server.saveFault = "network";
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/WRT/1/edit"));
    expect(copyOf(1)?.sections.summary).toBe("Not lost.");
    expect(copyOf(null)).toBeNull();
  });

  it("keeps a new proposal's text when the creation fails", async () => {
    await open(null);
    type("Title", "Not yet");
    type("Summary", "Still here.");
    server.createFault = "network";
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByText(/the server did not answer/);
    expect(copyOf(null)?.sections.summary).toBe("Still here.");
  });

  it("says so when the browser cannot keep a copy", async () => {
    const number = server.seed(START);
    await open(number);
    storage.full = true;
    type("Summary", "Nowhere to copy.");
    expect(screen.getByText("Not saved yet · this browser can't keep a copy")).toBeTruthy();
  });

  it("holds every typed text on the server or in the copy through random saves, failures and foreign saves", async () => {
    for (let seed = 1; seed <= 24; seed++) {
      let state = seed * 7919;
      const random = (limit: number) => {
        state = (state * 1103515245 + 12345) % 2147483648;
        return state % limit;
      };
      storage = new MemoryStorage();
      server = new FakeServer();
      const number = server.seed(START);
      const view = render(<EditorPage api={server.client()} project="WRT" number={number} storage={storage} />);
      await screen.findByLabelText("Title");
      let typed: string | null = null;
      for (let step = 0; step < 12; step++) {
        const conflictShown = screen.queryByRole("heading", { name: "The draft was saved again while you wrote" }) !== null;
        if (conflictShown) {
          fireEvent.click(screen.getByRole("button", { name: "Save the chosen text" }));
          await waitFor(() => expect(screen.queryByRole("button", { name: "Save the chosen text" })).toBeNull());
        } else {
          const action = random(4);
          if (action <= 1) {
            typed = `seed ${String(seed)} step ${String(step)} ${String(random(1000))}`;
            type("Summary", typed);
          } else if (action === 2) {
            if (random(3) === 0) server.saveFault = "network";
            if (random(4) === 0) saveElsewhere(server, number, { summary: `foreign ${String(step)}` });
            const button = screen.getByRole("button", { name: "Save draft" }) as HTMLButtonElement;
            if (!button.disabled) {
              fireEvent.click(button);
              await waitFor(() => expect(screen.queryByText("Saving…")).toBeNull());
            }
          } else {
            saveElsewhere(server, number, { motivation: `foreign motivation ${String(step)}` });
          }
        }
        await act(async () => {
          await Promise.resolve();
        });
        // What was typed is either accepted by a save of this editor or still in the copy on this device.
        if (typed !== null) {
          const kept = server.accepted.has(typed) || copyOf(number)?.sections.summary === typed;
          expect(kept, `seed ${String(seed)} step ${String(step)}`).toBe(true);
        }
      }
      view.unmount();
    }
  });
});

describe("the withdrawal", () => {
  const option: TransitionOption = {
    to: "withdrawn",
    name: "Withdrawn",
    kind: "closed",
    who: ["author"],
    guards: { requiredFilled: false, decisionNote: true, noOpenObjections: false },
    allowed: false,
    refusals: [{ reason: "decision-note" }],
  };

  it("is offered to authors only when the note is all that is missing", () => {
    const base = { proposal: {}, authors: [], roles: ["author"], transitions: [option] } as unknown as Proposal;
    expect(withdrawalOf(base)?.to).toBe("withdrawn");
    expect(withdrawalOf({ ...base, roles: ["owner"] })).toBeNull();
    expect(withdrawalOf({ ...base, transitions: [{ ...option, refusals: [{ reason: "role" }] }] })).toBeNull();
  });

  it("asks for the reason, then withdraws with it", async () => {
    const withdraw = vi.fn(() => Promise.resolve({ seq: 2, kind: "transition", actor: { person: "dev", kind: "person" as const }, from: "draft", to: "withdrawn", reason: "Superseded", at: "" }));
    const done = vi.fn();
    HTMLDialogElement.prototype.showModal ??= function showModal(this: HTMLDialogElement) {
      this.setAttribute("open", "");
    };
    HTMLDialogElement.prototype.close ??= function close(this: HTMLDialogElement) {
      this.removeAttribute("open");
    };
    render(<WithdrawButton api={{ withdraw } as unknown as ApiClient} project="WRT" number={1} display="WRT-0001" from="draft" fromName="Draft" option={option} onDone={done} />);
    fireEvent.click(screen.getByRole("button", { name: "Withdraw" }));
    fireEvent.click(screen.getByRole("button", { name: "Withdraw WRT-0001", hidden: true }));
    expect(await screen.findByText("Required: readers see your reason in the proposal's history.")).toBeTruthy();
    expect(withdraw).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText("Why"), { target: { value: "Superseded" } });
    fireEvent.click(screen.getByRole("button", { name: "Withdraw WRT-0001", hidden: true }));
    await waitFor(() => expect(done).toHaveBeenCalledOnce());
    expect(withdraw).toHaveBeenCalledWith("WRT", 1, { from: "draft", to: "withdrawn", reason: "Superseded" });
  });
});

describe("the move offered after publishing, by the rights of the person writing", () => {
  const ownerMoves: TemplateDefinition = { ...TEMPLATE, transitions: [{ from: "draft", to: "review", who: ["owner"] }] };
  const authorAsks: TemplateDefinition = { ...TEMPLATE, transitions: [{ from: "draft", to: "review", who: ["decider"], ask: ["author"] }] };

  it("offers the owner of the project the move where only the owner may make it, and nobody else", async () => {
    server.template = ownerMoves;
    await open(null, "o");
    expect(screen.getByRole("checkbox", { name: "Then move it to “In review”" })).toBeTruthy();
    cleanup();
    await open(null, "someone");
    expect(screen.queryByRole("checkbox")).toBeNull();
  });

  it("offers a decider of the project the move where deciders make it", async () => {
    server.template = authorAsks;
    server.deciders = ["d"];
    await open(null, "d");
    expect(screen.getByRole("checkbox", { name: "Then move it to “In review”" })).toBeTruthy();
  });

  it("offers an author who may only ask the ask, and sends it after publishing", async () => {
    server.template = authorAsks;
    await open(null, "a");
    type("Title", "Faster parser");
    fireEvent.click(screen.getByRole("checkbox", { name: "Then ask for “In review”" }));
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/WRT/1"));
    expect(server.calls).toEqual(["create", "save:1", "publish", "ask:review"]);
  });

  it("offers the ask on an existing proposal where the server lets the person only ask", async () => {
    server.askOnly = true;
    const number = server.seed(START);
    await open(number, "a");
    fireEvent.click(screen.getByRole("checkbox", { name: "Then ask for “In review”" }));
    fireEvent.click(screen.getByRole("button", { name: "Publish version 1" }));
    await waitFor(() => expect(window.location.pathname).toBe(`/p/WRT/${String(number)}`));
    expect(server.calls).toContain("ask:review");
    expect(server.calls).not.toContain("state:review");
  });
});
