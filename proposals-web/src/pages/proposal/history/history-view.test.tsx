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

import type { ApiClient } from "@/api/client.ts";
import type { DecisionView, Proposal, RevisionSummary, TemplateVersion, TrailEntry } from "@/api/types.ts";
import { changeLanguage } from "@/i18n/i18n.ts";
import { demoProposalSource } from "@/pages/proposal/demo/demo-source.ts";
import { formatDay } from "@/lib/time.ts";
import { ProposalWithWriting } from "@/pages/write/proposal-writing.tsx";
import { VersionNews, visitOf } from "@/pages/write/version-news.tsx";

const DANA = "00000000-0000-0000-0000-00000000000d";
const MAX = "00000000-0000-0000-0000-00000000000a";
const REASON = "The design does not say what happens to tiles that are flipped or rotated.";

const TEMPLATE = {
  version: 1,
  definition: {
    states: [
      { key: "draft", name: "Draft", kind: "draft" },
      { key: "review", name: "Review", kind: "review" },
      { key: "returned", name: "Returned for revision", kind: "parked" },
      { key: "accepted", name: "Accepted", kind: "accepted" },
    ],
  },
} as unknown as TemplateVersion;

const VERSIONS: RevisionSummary[] = [
  { number: 1, title: "Tiles", message: "First draft", author: { person: MAX, kind: "person" }, createdAt: "2026-12-24T09:00:00Z" },
  { number: 2, title: "Tiles", message: "Flipped tiles", author: { person: MAX, kind: "person" }, createdAt: "2026-12-28T09:00:00Z" },
];

/**
 * Makes a trail entry.
 *
 * @param seq - its number
 * @param fields - what differs from a move by Dana
 * @returns the entry
 */
function entry(seq: number, fields: Partial<TrailEntry>): TrailEntry {
  return {
    seq,
    kind: "transition",
    at: "2026-12-25T10:00:00Z",
    actor: { person: DANA, kind: "person" },
    from: "review",
    to: "returned",
    reason: "",
    revision: 1,
    templateVersion: 1,
    ...fields,
  };
}

const RETURNED: TrailEntry[] = [
  entry(1, { kind: "created", from: null, to: "draft", actor: { person: MAX, kind: "person" }, at: "2026-12-23T09:00:00Z", revision: null }),
  entry(2, { from: "draft", to: "review", actor: { person: MAX, kind: "person" }, at: "2026-12-24T09:00:00Z" }),
  entry(3, { kind: "asked", from: "review", to: "accepted", actor: { person: MAX, kind: "person" }, reason: "Ready, I think", at: "2026-12-26T09:00:00Z" }),
  entry(4, { kind: "ask-declined", from: "review", to: "accepted", reason: "Not before the tiles are clear", at: "2026-12-27T08:00:00Z" }),
  entry(5, { from: "review", to: "returned", reason: REASON, at: "2026-12-27T09:00:00Z" }),
];

/**
 * Makes a client that answers what the proposal page with writing reads.
 *
 * @param trail - the trail the server answers, or a failure
 * @param decisions - the decisions
 * @param seen - the newest version the person saw before, 0 for none, or a failure as for a signed-out reader
 * @returns the client, its trail reader, the visits it noted and the comparisons it was asked for
 */
function apiWith(trail: readonly TrailEntry[] | Error, decisions: readonly DecisionView[] = [], seen: number | Error = 0) {
  const marked: number[] = [];
  const compared: [number, number][] = [];
  const readTrail = vi.fn(() => (trail instanceof Error ? Promise.reject(trail) : Promise.resolve(trail)));
  const proposal = {
    proposal: { headRevision: 2, displayNumber: "GLA-0001", state: "returned", stateName: "Returned for revision" },
    roles: [],
    transitions: [],
  } as unknown as Proposal;
  const api = {
    proposal: () => Promise.resolve(proposal),
    revisions: () => Promise.resolve(VERSIONS),
    trail: readTrail,
    decisions: () => Promise.resolve(decisions),
    template: () => Promise.resolve(TEMPLATE),
    templateVersion: () => Promise.resolve(TEMPLATE),
    people: () =>
      Promise.resolve([
        { id: DANA, username: "dana", displayName: "Dana Weber" },
        { id: MAX, username: "max", displayName: "Max Becker" },
      ]),
    revision: () => Promise.resolve({ number: 2, title: "Tiles", sections: [] }),
    seen: () => (seen instanceof Error ? Promise.reject(seen) : Promise.resolve({ version: seen })),
    markSeen: (_key: string, _number: number, version: number) => {
      if (seen instanceof Error) return Promise.reject(seen);
      marked.push(version);
      return Promise.resolve({ version });
    },
    diff: (_key: string, _number: number, from: number, to: number) => {
      compared.push([from, to]);
      return Promise.resolve({
        from: 1,
        to: 2,
        sections: [{ key: "design", title: "Design", status: "changed", blocks: [{ status: "changed", before: "Tiles.", after: "Tiles, flipped too." }] }],
      });
    },
  } as unknown as ApiClient;
  return { api, readTrail, marked, compared };
}

/**
 * Renders the demo proposal with the writing actions over the given client.
 *
 * @param api - the client
 */
async function renderPage(api: ApiClient): Promise<void> {
  render(
    <ProposalWithWriting
      api={api}
      proposalNumber={1}
      source={demoProposalSource}
      project="XINI"
      number="XIP-0004"
      viewerId=""
      onViewerChange={() => undefined}
    />,
  );
  await screen.findByRole("heading", { level: 1, name: "Attributes" });
}

beforeEach(async () => {
  Element.prototype.scrollIntoView = vi.fn();
  await changeLanguage("en");
});

afterEach(() => {
  cleanup();
  window.location.hash = "";
});

describe("why it stands where it stands", () => {
  it("tells the author on the page who sent it back, when, and why, without opening anything", async () => {
    await renderPage(apiWith(RETURNED).api);
    const line = await waitFor(() => document.querySelector<HTMLElement>("[data-state-note]") ?? Promise.reject(new Error("no note")));
    expect(line.getAttribute("role")).toBe("note");
    expect(line.textContent).toContain("Dana Weber moved it to “Returned for revision” on 27 Dec:");
    expect(line.textContent).toContain(`“${REASON}”`);
    expect(within(line).getByRole("button", { name: "History" })).toBeTruthy();
  });

  it("stays away when the newest move gave no reason, and the history is still one click away", async () => {
    await renderPage(
      apiWith([...RETURNED, entry(6, { from: "returned", to: "review", reason: "", actor: { person: MAX, kind: "person" }, at: "2026-12-28T10:00:00Z" })]).api,
    );
    const open = await screen.findByRole("button", { name: "History" });
    expect(document.querySelector("[data-state-note]")).toBeNull();
    expect(open.getAttribute("aria-pressed")).toBe("false");
  });

  it("names the decider and says the reason is withheld when a moderator hid the decision", async () => {
    await renderPage(
      apiWith(
        [...RETURNED.slice(0, 2), entry(3, { from: "review", to: "accepted", reason: "", reasonHidden: true })],
        [{ post: 9, trailSeq: 3, decidedAt: "", decidedBy: { person: DANA, kind: "person" }, from: "review", to: "accepted", revision: 1, answers: [] }],
      ).api,
    );
    const line = await waitFor(() => document.querySelector<HTMLElement>("[data-state-note]") ?? Promise.reject(new Error("no note")));
    expect(line.textContent).toContain("Dana Weber decided “Accepted” on 25 Dec:");
    expect(line.textContent).toContain("a moderator hid");
  });

  it("reads naturally in German", async () => {
    await changeLanguage("de");
    await renderPage(apiWith(RETURNED).api);
    const line = await waitFor(() => document.querySelector<HTMLElement>("[data-state-note]") ?? Promise.reject(new Error("no note")));
    expect(line.textContent).toContain("Dana Weber hat ihn am 27. Dez. auf „Returned for revision“ gesetzt:");
    expect(line.textContent).toContain(`„${REASON}“`);
    expect(within(line).getByRole("button", { name: "Verlauf" })).toBeTruthy();
  });
});

describe("the day of a move", () => {
  it("is the day of the reader's own clock, the same the history shows beside the time", () => {
    const late = "2026-12-27T23:29:00Z";
    const local = new Date(late);
    const expected = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short" }).format(local);
    expect(formatDay(late, "en")).toBe(expected);
    expect(formatDay(late, "en")).toBe(`${String(local.getDate())} Dec`);
  });
});

describe("the history", () => {
  /**
   * Opens the history from the line under the head.
   *
   * @returns the list of the history
   */
  async function openHistory(): Promise<HTMLElement> {
    const line = await waitFor(() => document.querySelector<HTMLElement>("[data-state-note]") ?? Promise.reject(new Error("no note")));
    fireEvent.click(within(line).getByRole("button", { name: "History" }));
    return screen.findByRole("list", { name: "History of GLA-0001" });
  }

  it("lists every move, request, refusal and version, newest first, with who and why, in place of the text", async () => {
    await renderPage(apiWith(RETURNED).api);
    const list = await openHistory();
    const lines = within(list)
      .getAllByRole("listitem")
      .map((item) => item.querySelector("p")?.textContent);
    expect(lines).toEqual([
      "Max Becker published version 2",
      "Dana Weber moved it from “Review” to “Returned for revision”",
      "Dana Weber declined the request for “Accepted”",
      "Max Becker asked to move it to “Accepted”",
      "Max Becker moved it from “Draft” to “Review”",
      "Max Becker published version 1",
      "Max Becker started it in “Draft”",
    ]);
    expect(list.textContent).toContain(`“${REASON}”`);
    expect(list.textContent).toContain("“Not before the tiles are clear”");
    expect(screen.queryByRole("article", { name: /proposal/iu })).toBeNull();
    // While it is open, the line under the head gives way and the history's own button says it is open.
    expect(document.querySelector("[data-state-note]")).toBeNull();
    expect(screen.getByRole("button", { name: "History" }).getAttribute("aria-pressed")).toBe("true");
  });

  it("opens the changes of a version and comes back to the history", async () => {
    await renderPage(apiWith(RETURNED).api);
    const list = await openHistory();
    fireEvent.click(within(list).getByRole("button", { name: "See what version 2 changed" }));
    expect(await screen.findByText("What version 2 changed against version 1")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Back to the history" }));
    expect(await screen.findByRole("list", { name: "History of GLA-0001" })).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Back to the current text" }));
    await waitFor(() => expect(screen.queryByRole("list", { name: "History of GLA-0001" })).toBeNull());
  });

  it("links a decision to its post in the discussion", async () => {
    const decided = [...RETURNED.slice(0, 2), entry(3, { from: "review", to: "accepted", reason: "Clear now", at: "2026-12-28T12:00:00Z" })];
    await renderPage(
      apiWith(decided, [
        { post: 4, trailSeq: 3, decidedAt: "", decidedBy: { person: DANA, kind: "person" }, from: "review", to: "accepted", revision: 2, answers: [] },
      ]).api,
    );
    const list = await openHistory();
    expect(within(list).getAllByRole("listitem")[0]?.textContent).toContain("Dana Weber decided “Accepted”");
    const link = within(list).getByRole("link", { name: "Go to the decision" });
    expect(link.getAttribute("href")).toBe("#post-4");
    act(() => {
      fireEvent.click(link);
    });
    expect(window.location.hash).toBe("#post-4");
  });

  it("says when the history cannot be read, and reads it again on request", async () => {
    const { api, readTrail } = apiWith(new Error("down"));
    await renderPage(api);
    fireEvent.click(await screen.findByRole("button", { name: "History" }));
    expect((await screen.findByRole("alert")).textContent).toContain("The history could not be loaded.");
    const calls = readTrail.mock.calls.length;
    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(readTrail.mock.calls.length).toBe(calls + 1));
  });
});

/**
 * Waits for the line that tells a person coming back about a new version.
 *
 * @returns the line
 */
async function versionNews(): Promise<HTMLElement> {
  return waitFor(() => document.querySelector<HTMLElement>("[data-version-news]") ?? Promise.reject(new Error("no version news")));
}

describe("a new version since the last visit", () => {
  it("tells a person who saw version 1 that version 2 is new, with its note, and notes that they saw it now", async () => {
    const { api, marked } = apiWith(RETURNED, [], 1);
    await renderPage(api);
    const line = await versionNews();
    expect(line.getAttribute("role")).toBe("note");
    expect(line.textContent).toContain("Version 2 is new since your last visit. You last saw version 1.");
    expect(line.textContent).toContain("“Flipped tiles”");
    await waitFor(() => expect(marked).toEqual([2]));
  });

  it("opens the changes since the version the person saw last, and the line steps aside while they read", async () => {
    const { api, compared } = apiWith(RETURNED, [], 1);
    await renderPage(api);
    await versionNews();
    fireEvent.click(screen.getByRole("button", { name: "See what changed since version 1" }));
    expect(await screen.findByRole("heading", { name: "What version 2 changed against version 1" })).toBeTruthy();
    expect(compared).toContainEqual([1, 2]);
    expect(document.querySelector("[data-version-news]")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Back to the current text" }));
    expect(await versionNews()).toBeTruthy();
  });

  it("tells nothing on a first visit or when the newest version was seen, yet notes the visit", async () => {
    for (const seen of [0, 2]) {
      const { api, marked } = apiWith(RETURNED, [], seen);
      await renderPage(api);
      await waitFor(() => expect(marked).toEqual([2]));
      expect(document.querySelector("[data-version-news]"), `seen ${String(seen)}`).toBeNull();
      cleanup();
    }
  });

  it("tells a signed-out reader nothing and still shows the page", async () => {
    const { api, marked } = apiWith(RETURNED, [], new Error("unauthorized"));
    await renderPage(api);
    await screen.findByRole("button", { name: "History" });
    expect(document.querySelector("[data-version-news]")).toBeNull();
    expect(marked).toEqual([]);
  });

  it("says it in German", async () => {
    await changeLanguage("de");
    await renderPage(apiWith(RETURNED, [], 1).api);
    const line = await versionNews();
    expect(line.textContent).toContain("Version 2 ist neu seit deinem letzten Besuch. Zuletzt hast du Version 1 gesehen.");
    expect(within(line).getByRole("button", { name: "Ansehen, was sich seit Version 1 geändert hat" })).toBeTruthy();
  });

  it("counts several new versions and leaves out a note the newest version does not have", () => {
    expect(visitOf(0, 3)).toBeNull();
    expect(visitOf(3, 3)).toBeNull();
    expect(visitOf(4, 3)).toBeNull();
    const visit = visitOf(1, 3);
    expect(visit).toEqual({ since: 1, head: 3 });
    if (visit === null) throw new Error("news expected");
    const onChanges = vi.fn();
    render(<VersionNews visit={visit} versions={[...VERSIONS, { ...VERSIONS[1], number: 3, message: " " } as RevisionSummary]} onChanges={onChanges} />);
    const line = document.querySelector<HTMLElement>("[data-version-news]");
    expect(line?.textContent).toContain("Versions 2 to 3 are new since your last visit. You last saw version 1.");
    expect(line?.textContent).not.toContain("“");
    fireEvent.click(screen.getByRole("button", { name: "See what changed since version 1" }));
    expect(onChanges).toHaveBeenCalledOnce();
  });
});
