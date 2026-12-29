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
 * Tests of the review actions on the proposal page: positions, concerns, changes of state and the decision, against a
 * source that keeps what the actions change, so every reload shows the new state.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client.ts";
import { changeLanguage } from "@/i18n/i18n.ts";
import { demoProposalSource, ERIK, JONAS, MARA, PRIYA, TOMAS } from "@/pages/proposal/demo/demo-source.ts";
import { ProposalPage } from "@/pages/proposal/proposal-page.tsx";
import type { Person, Post, ProposalPageData, ProposalSource, ReplyDraft } from "@/pages/proposal/proposal-source.ts";
import type { Review, ReviewSource, ReviewTransition, Stance } from "@/pages/proposal/review/review-model.ts";
import { sectionOfRange } from "@/pages/proposal/review/selection-menu.tsx";

/** A move into a decided state the decider may make. */
const ACCEPT: ReviewTransition = { to: "accepted", name: "Accepted", kind: "accepted", decided: true, allowed: true, refusals: [], askAllowed: false };
/** A move into a decided state refused for open objections. */
const REJECT: ReviewTransition = {
  to: "rejected",
  name: "Rejected",
  kind: "closed",
  decided: true,
  allowed: false,
  refusals: [{ reason: "decision-note", detail: null }],
  askAllowed: false,
};
/** A move back to the draft, not a decision. */
const BACK: ReviewTransition = { to: "draft", name: "Draft", kind: "draft", decided: false, allowed: true, refusals: [], askAllowed: false };

/** What the fake server holds. */
interface World {
  positions: Map<string, Stance>;
  resolved: Set<string>;
  reopened: Set<string>;
  edited: Map<string, string>;
  hidden: Map<string, string>;
  openConcerns: boolean;
  transitions: (viewer: string) => readonly ReviewTransition[];
}

let world: World;
let calls: { readonly name: string; readonly args: readonly unknown[] }[];
let fail: Map<keyof ReviewSource, unknown>;
let replies: ReplyDraft[];

/** Everyone the demo knows, by id. */
const PEOPLE = new Map<string, Person>([ERIK, MARA, JONAS, PRIYA, TOMAS].map((person) => [person.id, person]));

/**
 * Builds the review the fake server shows a person.
 *
 * @param viewer - the person's id
 * @returns the review
 */
function reviewFor(viewer: string): Review {
  const positions = [...world.positions].map(([id, stance]) => ({ person: PEOPLE.get(id) as Person, stance, revision: 3, carried: false }));
  const mine = world.positions.get(viewer);
  return {
    revision: 3,
    state: "review",
    mine: mine === undefined ? null : { stance: mine, carried: false, revision: 3 },
    mayTakePosition: true,
    positions,
    transitions: world.transitions(viewer),
    openConcerns: world.openConcerns
      ? [{ post: "post-jonas-error", seq: 4, author: JONAS, body: "Unknown attributes should warn.", quote: null, hidden: false, answered: null }]
      : [],
    held: positions.flatMap((position) => (position.stance === "support" ? [] : [{ person: position.person, stance: position.stance, carriedFrom: null }])),
    decision: null,
    moderates: viewer === ERIK.id,
    answers: viewer === ERIK.id,
    authored: false,
    asks: [],
    declined: [],
  };
}

/**
 * Changes the demo's posts to what the fake server holds.
 *
 * @param posts - the demo's posts
 * @returns the posts as the server holds them
 */
function postsOf(posts: readonly Post[]): readonly Post[] {
  return posts.map((post) => {
    // The demo's settled question counts as a concern its raiser resolved.
    if (post.id === "post-mara-order" && !world.reopened.has(post.id)) return { ...post, concern: true };
    if (world.resolved.has(post.id)) return { ...post, resolved: { version: 3, note: "settled", how: "resolved" as const } };
    if (world.reopened.has(post.id)) return { ...post, resolved: null, concern: true };
    const edited = world.edited.get(post.id);
    if (edited !== undefined) return { ...post, body: edited, version: 2, edited: "2026-12-21T08:00:00Z" };
    const hidden = world.hidden.get(post.id);
    if (hidden !== undefined) return { ...post, hidden: true, hiddenReason: hidden };
    return post;
  });
}

/**
 * Records a call and answers it, or fails it as the test asks.
 *
 * @param name - the action
 * @param args - its arguments
 * @param change - what it changes when it succeeds
 * @returns the answer
 */
function act$(name: keyof ReviewSource, args: readonly unknown[], change: () => void = () => undefined): Promise<void> {
  calls.push({ name, args });
  const failure = fail.get(name);
  if (failure !== undefined) {
    fail.delete(name);
    return Promise.reject(failure instanceof Error ? failure : new Error("refused"));
  }
  change();
  return Promise.resolve();
}

const review: ReviewSource = {
  setPosition: (project, number, revision, stance, reason) =>
    act$("setPosition", [project, number, revision, stance, reason], () => {
      // The fake server knows only one person per test: the one looking.
      if (stance === null) world.positions.delete(viewing);
      else world.positions.set(viewing, stance);
    }),
  changeState: (project, number, change) => act$("changeState", [project, number, change]),
  declineAsk: (project, number, decline) => act$("declineAsk", [project, number, decline]),
  decide: (project, number, decision) => act$("decide", [project, number, decision]),
  resolveConcern: (project, number, post, note, revision) =>
    act$("resolveConcern", [project, number, post, note, revision], () => world.resolved.add(post)),
  reopenConcern: (project, number, post) => act$("reopenConcern", [project, number, post], () => world.reopened.add(post)),
  address: (project, number, post, revision, note) => act$("address", [project, number, post, revision, note]),
  editPost: (project, number, post, body, version) =>
    act$("editPost", [project, number, post, body, version], () => world.edited.set(post, body)),
  postHistory: (project, number, post) => {
    calls.push({ name: "postHistory", args: [project, number, post] });
    return Promise.resolve([
      { version: 1, body: "Rust lets them share a line.", at: "2026-12-20T15:40:00Z" },
      { version: 2, body: world.edited.get(post) ?? "Rust lets `#[a] #[b]` share a line.", at: "2026-12-21T08:00:00Z" },
    ]);
  },
  hidePost: (project, number, post, reason) => act$("hidePost", [project, number, post, reason], () => world.hidden.set(post, reason)),
  restorePost: (project, number, post) => act$("restorePost", [project, number, post], () => world.hidden.delete(post)),
};

let viewing = MARA.id;

const source: ProposalSource = {
  async load(project, number, viewer) {
    const page = await demoProposalSource.load(project, number, viewer);
    const data: ProposalPageData = {
      ...page,
      demo: false,
      replying: "open",
      posts: postsOf(page.posts),
      review: reviewFor(viewer),
    };
    return data;
  },
  reply(_project, _number, draft) {
    replies.push(draft);
    return Promise.resolve();
  },
  markRead: () => Promise.resolve(),
  review,
};

/**
 * Shows the page as a person.
 *
 * @param viewer - the person
 */
async function renderPage(viewer: Person): Promise<void> {
  viewing = viewer.id;
  render(<ProposalPage source={source} project="XINI" number="XIP-0004" viewerId={viewer.id} onViewerChange={() => undefined} />);
  await screen.findByRole("heading", { level: 1, name: "Attributes" });
}

/**
 * Finds the decision band.
 *
 * @returns the band
 */
function band(): HTMLElement {
  return screen.getByRole("region", { name: "Decision" });
}

/**
 * Finds the lime buttons outside a dialog.
 *
 * @returns the lime buttons of the page
 */
function limeButtons(): HTMLElement[] {
  return screen.getAllByRole("button").filter((button) => button.dataset["variant"] === "primary" && button.closest("dialog") === null);
}

/**
 * Finds the open dialog.
 *
 * @returns the open dialog
 */
function dialog(): HTMLElement {
  return screen.getByRole("dialog");
}

beforeEach(async () => {
  Element.prototype.scrollIntoView = vi.fn();
  world = {
    positions: new Map([
      [ERIK.id, "support"],
      [PRIYA.id, "support"],
    ]),
    resolved: new Set(),
    reopened: new Set(),
    edited: new Map(),
    hidden: new Map(),
    openConcerns: true,
    transitions: (viewer) =>
      viewer === ERIK.id
        ? [ACCEPT, REJECT, BACK]
        : [
            { ...ACCEPT, allowed: false, refusals: [{ reason: "role", detail: null }] },
            { ...BACK, allowed: false, askAllowed: true, refusals: [{ reason: "role", detail: null }] },
          ],
  };
  calls = [];
  fail = new Map();
  replies = [];
  await changeLanguage("en");
});

afterEach(() => {
  cleanup();
});

describe("a position", () => {
  it("is taken, changed and withdrawn, and the band shows each one after the page reloads", async () => {
    await renderPage(MARA);
    fireEvent.click(within(band()).getByRole("button", { name: "Take a position" }));
    fireEvent.click(within(dialog()).getByRole("radio", { name: /Objection/ }));
    fireEvent.change(within(dialog()).getByRole("textbox"), { target: { value: "Too broad" } });
    fireEvent.click(within(dialog()).getByRole("button", { name: "Save position" }));
    await within(band()).findByText("You object");
    expect(calls.at(-1)).toEqual({ name: "setPosition", args: ["XINI", "XIP-0004", 3, "objection", "Too broad"] });

    fireEvent.click(within(band()).getByRole("button", { name: "Change" }));
    expect((within(dialog()).getByRole("radio", { name: /Objection/ }) as HTMLInputElement).checked).toBe(true);
    fireEvent.click(within(dialog()).getByRole("radio", { name: /Reservations/ }));
    fireEvent.click(within(dialog()).getByRole("button", { name: "Save position" }));
    await within(band()).findByText("You have reservations");
    expect(calls.at(-1)?.args[3]).toBe("concern");

    fireEvent.click(within(band()).getByRole("button", { name: "Change" }));
    fireEvent.click(within(dialog()).getByRole("button", { name: "Withdraw my position" }));
    await within(band()).findByRole("button", { name: "Take a position" });
    expect(calls.at(-1)?.args[3]).toBeNull();
    expect(world.positions.has(MARA.id)).toBe(false);
  });

  it("keeps Save focusable before a stance is picked, says why, and sends nothing", async () => {
    await renderPage(MARA);
    fireEvent.click(within(band()).getByRole("button", { name: "Take a position" }));
    const save = within(dialog()).getByRole("button", { name: "Save position" });
    expect(save.hasAttribute("disabled")).toBe(false);
    expect(save.getAttribute("aria-disabled")).toBe("true");
    expect(document.getElementById(save.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Pick a stance first");
    const before = calls.length;
    fireEvent.click(save);
    expect(calls.length).toBe(before);
    expect(dialog()).toBeTruthy();
    fireEvent.click(within(dialog()).getByRole("radio", { name: /Support/ }));
    expect(save.getAttribute("aria-disabled")).toBe("false");
    expect(within(dialog()).queryByText("Pick a stance first")).toBeNull();
  });

  it("keeps the dialog and its choice when the server refuses, and says why", async () => {
    await renderPage(MARA);
    fail.set("setPosition", new ApiError({ kind: "conflict", status: 409, problem: "not-newest-version" }));
    fireEvent.click(within(band()).getByRole("button", { name: "Take a position" }));
    fireEvent.click(within(dialog()).getByRole("radio", { name: /Support/ }));
    fireEvent.click(within(dialog()).getByRole("button", { name: "Save position" }));
    await within(dialog()).findByText("A newer version came in meanwhile; the page now shows it.");
    expect((within(dialog()).getByRole("radio", { name: /Support/ }) as HTMLInputElement).checked).toBe(true);
    expect(world.positions.has(MARA.id)).toBe(false);
  });

  it("says in the person's language that an archived project cannot be changed", async () => {
    await changeLanguage("de");
    await renderPage(MARA);
    fail.set("setPosition", new ApiError({ kind: "conflict", status: 409, problem: "project-archived", detail: "The project WRT is archived" }));
    fireEvent.click(screen.getByRole("button", { name: "Position beziehen" }));
    fireEvent.click(within(dialog()).getByRole("radio", { name: /Dafür/ }));
    fireEvent.click(within(dialog()).getByRole("button", { name: "Position speichern" }));
    await within(dialog()).findByText("Dieses Projekt ist archiviert; man kann es lesen, aber nicht ändern.");
    expect(within(dialog()).queryByText(/is archived/)).toBeNull();
  });

  it("lists who holds a stance from the band's count", async () => {
    await renderPage(MARA);
    fireEvent.click(within(band()).getByRole("button", { name: /^\d+ support$/ }));
    const list = dialog();
    expect(within(list).getByText(ERIK.name)).toBeTruthy();
    expect(within(list).getByText(PRIYA.name)).toBeTruthy();
  });
});

describe("the band's counts", () => {
  it("counts people holding a concern in other words than the open concern posts, in English and German", async () => {
    await renderPage(MARA);
    expect(within(band()).getByRole("button", { name: "1 has reservations" })).toBeTruthy();
    expect(within(band()).getAllByText(/open concerns? by/).length).toBeGreaterThan(0);
    expect(within(band()).queryByText(/^\d+ concerns?$/)).toBeNull();
    cleanup();

    await changeLanguage("de");
    await renderPage(MARA);
    expect(screen.getByRole("button", { name: "1 hat Vorbehalte" })).toBeTruthy();
    expect(screen.getAllByText(/offenes? Bedenken von/).length).toBeGreaterThan(0);
    expect(screen.queryByText(/^\d+ Bedenken$/)).toBeNull();
  });
});

describe("a concern", () => {
  it("is resolved by its raiser with a note and the newest version", async () => {
    await renderPage(JONAS);
    const post = document.getElementById("post-jonas-error") as HTMLElement;
    fireEvent.click(within(post).getByRole("button", { name: "Resolve" }));
    fireEvent.change(within(dialog()).getByRole("textbox"), { target: { value: "Warns now" } });
    fireEvent.click(within(dialog()).getByRole("button", { name: "Resolve" }));
    await waitFor(() => expect(calls.at(-1)).toEqual({ name: "resolveConcern", args: ["XINI", "XIP-0004", "post-jonas-error", "Warns now", 3] }));
    await waitFor(() => expect(within(document.getElementById("post-jonas-error") as HTMLElement).queryByRole("button", { name: "Resolve" })).toBeNull());
  });

  it("is reopened by its raiser, and nobody else without moderating sees Reopen", async () => {
    await renderPage(TOMAS);
    expect(within(document.getElementById("post-mara-order") as HTMLElement).queryByRole("button", { name: "Reopen" })).toBeNull();
    expect(within(document.getElementById("post-jonas-error") as HTMLElement).queryByRole("button", { name: "Resolve" })).toBeNull();
    cleanup();

    await renderPage(MARA);
    fireEvent.click(within(document.getElementById("post-mara-order") as HTMLElement).getByRole("button", { name: "Reopen" }));
    await waitFor(() => expect(calls.at(-1)).toEqual({ name: "reopenConcern", args: ["XINI", "XIP-0004", "post-mara-order"] }));
    await waitFor(() => expect(within(document.getElementById("post-mara-order") as HTMLElement).queryByRole("button", { name: "Reopen" })).toBeNull());
  });

  it("is raised on words selected in the text, through the composer", async () => {
    await renderPage(MARA);
    const article = screen.getByRole("article", { name: /text/i });
    const heading = article.querySelector("h2[id]") as HTMLElement;
    const paragraph = heading.nextElementSibling as HTMLElement;
    const words = paragraph.firstChild as Text;
    const range = document.createRange();
    range.setStart(words, 0);
    range.setEnd(words, Math.min(12, words.length));
    Range.prototype.getBoundingClientRect = () => new DOMRect(100, 200, 80, 18);
    act(() => {
      window.getSelection()?.removeAllRanges();
      window.getSelection()?.addRange(range);
      document.dispatchEvent(new Event("selectionchange"));
    });
    fireEvent.click(within(await screen.findByRole("toolbar", { name: "Selected text" })).getByRole("button", { name: "Concern" }));
    expect(screen.getByText(/Raising a concern on/)).toBeTruthy();
    fireEvent.change(screen.getByRole("textbox", { name: /reply|post/i }), { target: { value: "This is too strict." } });
    fireEvent.click(screen.getByRole("button", { name: "Post" }));
    await waitFor(() => expect(replies).toHaveLength(1));
    expect(replies[0]).toMatchObject({ body: "This is too strict.", concern: true, passage: { section: heading.id, text: range.toString().trim() } });
    // A concern on a passage is named as such, never as a reply, and never as a position.
    await waitFor(() => expect(screen.getByText("Your concern is posted. It stays open until you resolve it.")).toBeTruthy());
  });
});

describe("a change of state", () => {
  it("moves the proposal with a reason for one who may", async () => {
    await renderPage(ERIK);
    // The decider's band leads to the decision; the other moves are one quiet link under it, not a second button.
    fireEvent.click(within(band()).getAllByRole("button", { name: "Other moves…" })[0] as HTMLElement);
    // The one other move is named in the dialog, not picked from a list of one.
    expect(within(dialog()).queryAllByRole("radio")).toEqual([]);
    expect(within(dialog()).getByRole("heading", { name: "Move XIP-0004 to Draft" })).toBeTruthy();
    fireEvent.change(within(dialog()).getByRole("textbox"), { target: { value: "Needs another pass" } });
    fireEvent.click(within(dialog()).getByRole("button", { name: "Move to Draft" }));
    await waitFor(() =>
      expect(calls.at(-1)).toEqual({ name: "changeState", args: ["XINI", "XIP-0004", { from: "review", to: "draft", reason: "Needs another pass", ask: false }] }),
    );
    await waitFor(() => expect(screen.getByRole("status").textContent).toContain("XIP-0004 moved to Draft."));
  });

  it("is asked for by one who may only ask", async () => {
    await renderPage(MARA);
    fireEvent.click(within(band()).getAllByRole("button", { name: "Change state" })[0] as HTMLElement);
    // Outcomes are the decider's: they are not listed to one who may only ask, nor named as a refusal nobody asked
    // about; the one move open is picked already and names the dialog.
    expect(within(dialog()).queryByRole("radio", { name: /Accepted/ })).toBeNull();
    expect(dialog().textContent).not.toContain("decides the outcomes");
    expect(within(dialog()).getByRole("heading", { name: "Ask for Draft" })).toBeTruthy();
    expect(within(dialog()).queryAllByRole("radio")).toEqual([]);
    expect(dialog().textContent).toContain("Back to the author for more writing.");
    fireEvent.click(within(dialog()).getByRole("button", { name: "Ask for it" }));
    await waitFor(() => expect(calls.at(-1)?.args[2]).toMatchObject({ to: "draft", ask: true }));
  });

  it("opens the decision flow when the server answers that only a decision reaches the state", async () => {
    await renderPage(ERIK);
    fail.set("changeState", new ApiError({ kind: "conflict", status: 409, problem: "decision-required" }));
    fireEvent.click(within(band()).getAllByRole("button", { name: "Other moves…" })[0] as HTMLElement);
    expect(within(dialog()).queryAllByRole("radio")).toEqual([]);
    fireEvent.click(within(dialog()).getByRole("button", { name: "Move to Draft" }));
    await screen.findByRole("heading", { name: "Decide XIP-0004" });
  });
});

describe("a move that is not open yet", () => {
  /** A move to review the author may make once the newest version fills what review needs. */
  const TO_REVIEW: ReviewTransition = {
    to: "review",
    name: "Review",
    kind: "review",
    decided: false,
    allowed: false,
    askAllowed: false,
    refusals: [
      {
        reason: "required-missing",
        detail: null,
        missing: [
          { key: "title", kind: "title", name: "title" },
          { key: "motivation", kind: "section", name: "Motivation" },
        ],
      },
    ],
  };

  it("shows what is missing, each part linked to its place in the editor, on a button that does nothing", async () => {
    world.transitions = () => [TO_REVIEW];
    await renderPage(ERIK);
    const move = within(band()).getAllByRole("button", { name: "Move to Review" })[0] as HTMLElement;
    expect(move.getAttribute("aria-disabled")).toBe("true");
    const reasons = document.getElementById(move.getAttribute("aria-describedby") ?? "") as HTMLElement;
    expect(reasons.textContent).toContain("Still empty in the newest version:");
    expect(within(reasons).getByRole("link", { name: "Title" }).getAttribute("href")).toBe("/p/XINI/4/edit#part-title");
    expect(within(reasons).getByRole("link", { name: "Motivation" }).getAttribute("href")).toBe("/p/XINI/4/edit#part-motivation");
    fireEvent.click(move);
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(calls.some((call) => call.name === "changeState")).toBe(false);
  });

  it("says that asking waits for a first version, and stays away where the role never reaches the state", async () => {
    world.transitions = (viewer) => [
      viewer === MARA.id
        ? { ...TO_REVIEW, refusals: [{ reason: "role", detail: null }] }
        : { ...TO_REVIEW, refusals: [{ reason: "role", detail: null }], askRefusals: [{ reason: "no-version", detail: null }] },
    ];
    await renderPage(PRIYA);
    within(band()).getAllByRole("button", { name: "Ask to move to Review" });
    expect(within(band()).getAllByRole("link", { name: "Publish a first version to move on." })[0]?.getAttribute("href")).toBe("/p/XINI/4/edit");
    cleanup();
    await renderPage(MARA);
    expect(within(band()).queryByRole("button", { name: /move to Review/i })).toBeNull();
  });
});

describe("the decision", () => {
  it("needs every open concern answered before the preview, and sends the answers", async () => {
    await renderPage(ERIK);
    expect(limeButtons().map((button) => button.textContent)).toEqual(["Decide…"]);
    fireEvent.click(within(band()).getByRole("button", { name: "Decide…" }));
    // Nothing is picked for the decider: a decision is never confirmed without someone choosing it.
    expect(within(dialog()).getAllByRole("radio").some((radio) => (radio as HTMLInputElement).checked)).toBe(false);
    expect((within(dialog()).getByRole("radio", { name: /Rejected/ }) as HTMLInputElement | HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(within(dialog()).getByRole("radio", { name: /Accepted/ }));
    expect(within(dialog()).getByText("1 open concern needs an answer")).toBeTruthy();
    const fields = within(dialog()).getAllByRole("textbox");
    fireEvent.change(fields[0] as HTMLElement, { target: { value: "Clear and narrow." } });
    expect((within(dialog()).getByRole("button", { name: "Preview" }) as HTMLInputElement | HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(within(dialog()).getByPlaceholderText(`Answer to ${JONAS.name}`), { target: { value: "It warns in v3." } });
    fireEvent.click(within(dialog()).getByRole("button", { name: "Preview" }));
    expect(within(dialog()).getByText("Clear and narrow.")).toBeTruthy();
    expect(within(dialog()).getByText("It warns in v3.")).toBeTruthy();
    fireEvent.click(within(dialog()).getByRole("button", { name: "Confirm decision" }));
    await waitFor(() =>
      expect(calls.at(-1)).toEqual({
        name: "decide",
        args: [
          "XINI",
          "XIP-0004",
          { from: "review", to: "accepted", revision: 3, reason: "Clear and narrow.", answers: [{ post: "post-jonas-error", answer: "It warns in v3." }] },
        ],
      }),
    );
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(screen.getByRole("status").textContent).toContain("XIP-0004 moved to Accepted. The decision is pinned on top of the discussion.");
  });

  it("goes straight to the preview with nothing open, and returns to the form when the server refuses", async () => {
    world.openConcerns = false;
    await renderPage(ERIK);
    fireEvent.click(within(band()).getByRole("button", { name: "Decide…" }));
    expect(within(dialog()).getByText("No open concerns or objections.")).toBeTruthy();
    fireEvent.click(within(dialog()).getByRole("radio", { name: /Accepted/ }));
    fireEvent.change(within(dialog()).getByRole("textbox"), { target: { value: "Ready." } });
    fireEvent.click(within(dialog()).getByRole("button", { name: "Preview" }));
    fail.set("decide", new ApiError({ kind: "invalid", status: 422, problem: "concerns-unanswered" }));
    fireEvent.click(within(dialog()).getByRole("button", { name: "Confirm decision" }));
    await within(dialog()).findByText("Some open concerns have no answer yet.");
    expect((within(dialog()).getByRole("textbox") as HTMLTextAreaElement).value).toBe("Ready.");
    expect(calls.at(-1)?.args[2]).toMatchObject({ answers: [] });
  });

  it("is never offered to one who does not decide", async () => {
    for (const person of [MARA, JONAS, TOMAS]) {
      await renderPage(person);
      expect(screen.queryByRole("button", { name: "Decide…" })).toBeNull();
      expect(limeButtons()).toHaveLength(1);
      cleanup();
    }
  });
});

describe("the section of a selection", () => {
  it("is the last heading before it, and none when it runs into the next section", () => {
    const article = document.createElement("article");
    article.innerHTML = '<h2 id="one">One</h2><p>first words</p><h2 id="two">Two</h2><p>second words</p>';
    document.body.append(article);
    const [first, second] = [...article.querySelectorAll("p")].map((p) => p.firstChild as Text);
    const inside = document.createRange();
    inside.setStart(second as Text, 0);
    inside.setEnd(second as Text, 6);
    expect(sectionOfRange(article, inside)).toBe("two");
    const across = document.createRange();
    across.setStart(first as Text, 0);
    across.setEnd(second as Text, 3);
    expect(sectionOfRange(article, across)).toBeNull();
    article.remove();
  });
});

describe("looking after a post", () => {
  /**
   * Finds a post's element.
   *
   * @param id - the post's id
   * @returns the element
   */
  function postElement(id: string): HTMLElement {
    return document.getElementById(id) as HTMLElement;
  }

  it("lets the author edit their own post, and marks it edited with every wording kept", async () => {
    await renderPage(TOMAS);
    expect(within(postElement("post-mara-order")).queryByRole("button", { name: "Edit" })).toBeNull();
    fireEvent.click(within(postElement("post-tomas-line")).getByRole("button", { name: "Edit" }));
    const field = within(postElement("post-tomas-line")).getByRole("textbox", { name: "The words of your post" });
    expect(document.activeElement).toBe(field);
    fireEvent.change(field, { target: { value: "Rust lets `#[a] #[b]` share a line. Diff noise?" } });
    fireEvent.keyDown(field, { key: "Enter", ctrlKey: true });
    await waitFor(() => expect(postElement("post-tomas-line").textContent).toContain("Diff noise?"));
    expect(calls.at(-1)).toEqual({ name: "editPost", args: ["XINI", "XIP-0004", "post-tomas-line", "Rust lets `#[a] #[b]` share a line. Diff noise?", 1] });
    fireEvent.click(within(postElement("post-tomas-line")).getByRole("button", { name: "edited" }));
    const history = await within(dialog()).findAllByRole("listitem");
    expect(history.map((item) => item.textContent)).toEqual([
      expect.stringContaining("Wording 2"),
      expect.stringContaining("Rust lets them share a line."),
    ]);
    expect(history[0]?.textContent).toContain("current");
  });

  it("cancels an edit with Escape and keeps the words as they were", async () => {
    await renderPage(TOMAS);
    fireEvent.click(within(postElement("post-tomas-line")).getByRole("button", { name: "Edit" }));
    const field = within(postElement("post-tomas-line")).getByRole("textbox", { name: "The words of your post" });
    fireEvent.change(field, { target: { value: "Gone." } });
    fireEvent.keyDown(field, { key: "Escape" });
    expect(within(postElement("post-tomas-line")).queryByRole("textbox")).toBeNull();
    expect(postElement("post-tomas-line").textContent).not.toContain("Gone.");
    expect(calls.some((call) => call.name === "editPost")).toBe(false);
  });

  it("says plainly when the post was edited elsewhere in the meantime", async () => {
    fail.set("editPost", new ApiError({ kind: "conflict", status: 409, problem: "version-conflict" }));
    await renderPage(TOMAS);
    fireEvent.click(within(postElement("post-tomas-line")).getByRole("button", { name: "Edit" }));
    fireEvent.change(within(postElement("post-tomas-line")).getByRole("textbox"), { target: { value: "Newer." } });
    fireEvent.click(within(postElement("post-tomas-line")).getByRole("button", { name: "Save" }));
    expect(await within(postElement("post-tomas-line")).findByText(/edited elsewhere in the meantime/u)).toBeTruthy();
    expect((within(postElement("post-tomas-line")).getByRole("textbox") as HTMLTextAreaElement).value).toBe("Newer.");
  });

  it("lets a moderator hide a post with a reason, which stays visible as hidden, and show it again", async () => {
    await renderPage(ERIK);
    fireEvent.click(within(postElement("post-tomas-line")).getByRole("button", { name: "Hide" }));
    expect(within(dialog()).getByText(/Nothing is deleted/u)).toBeTruthy();
    const save = within(dialog()).getByRole("button", { name: "Hide" });
    expect((save as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(within(dialog()).getByRole("textbox", { name: "Reason, shown to the author" }), { target: { value: "Off topic" } });
    fireEvent.click(save);
    await waitFor(() => expect(postElement("post-tomas-line").textContent).toContain("Off topic"));
    expect(calls.at(-1)).toEqual({ name: "hidePost", args: ["XINI", "XIP-0004", "post-tomas-line", "Off topic"] });
    fireEvent.click(within(postElement("post-tomas-line")).getByRole("button", { name: "Show again" }));
    await waitFor(() => expect(postElement("post-tomas-line").textContent).not.toContain("Off topic"));
    expect(calls.at(-1)?.name).toBe("restorePost");
  });

  it("offers no hiding to one who does not moderate", async () => {
    await renderPage(MARA);
    expect(screen.queryByRole("button", { name: "Hide" })).toBeNull();
  });
});

describe("posting on a passage", () => {
  it("names the passage in the field, and shows the new post once it is posted", async () => {
    const page = source.load;
    let posted = false;
    source.load = async (project, number, viewer) => {
      const data = await page(project, number, viewer);
      if (!posted) return data;
      const mine: Post = { id: "post-new", author: MARA, replyTo: null, at: "2026-12-23T10:00:00Z", quote: null, body: "Here.", concern: false, resolved: null, replies: 0 };
      return { ...data, posts: [...data.posts, mine] };
    };
    try {
      await renderPage(MARA);
      const scrolled: Element[] = [];
      Element.prototype.scrollIntoView = vi.fn(function (this: Element) {
        scrolled.push(this);
      });
      const field = screen.getByRole("textbox", { name: "Your reply" }) as HTMLTextAreaElement;
      expect(field.placeholder).toBe("Reply to the discussion…");
      fireEvent.click(within(document.getElementById("post-tomas-line") as HTMLElement).getByRole("button", { name: "Reply" }));
      expect(field.placeholder).toBe("Your reply to Tomás Ferreira…");
      const article = screen.getByRole("article", { name: /text/i });
      const words = (article.querySelector("h2[id]") as HTMLElement).nextElementSibling?.firstChild as Text;
      const range = document.createRange();
      range.setStart(words, 0);
      range.setEnd(words, Math.min(12, words.length));
      Range.prototype.getBoundingClientRect = () => new DOMRect(100, 200, 80, 18);
      act(() => {
        window.getSelection()?.removeAllRanges();
        window.getSelection()?.addRange(range);
        document.dispatchEvent(new Event("selectionchange"));
      });
      fireEvent.click(within(await screen.findByRole("toolbar", { name: "Selected text" })).getByRole("button", { name: "Comment" }));
      expect(field.placeholder).toBe("Your comment on this passage…");
      fireEvent.change(field, { target: { value: "Here." } });
      posted = true;
      await act(async () => {
        fireEvent.click(screen.getByRole("button", { name: "Post" }));
      });
      await waitFor(() => expect(scrolled.at(-1)).toBe(document.getElementById("post-new")));
      expect(document.getElementById("post-new")?.hasAttribute("data-flash")).toBe(true);
      expect(document.activeElement).not.toBe(document.getElementById("post-new"));
    } finally {
      source.load = page;
    }
  });
});
