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
 * Tests of the decision band's first column, where a proposal stands: for a reader without an account, the author of
 * a draft, the decider of a proposal in review, and a proposal that ended rejected or withdrawn.
 *
 * @packageDocumentation
 */

import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { changeLanguage } from "@/i18n/i18n.ts";
import { DecisionBand } from "@/pages/proposal/decision-band.tsx";
import { demoProposalSource, ERIK, JONAS, MARA } from "@/pages/proposal/demo/demo-source.ts";
import type { Post, ProposalPageData, State } from "@/pages/proposal/proposal-source.ts";
import { ReviewContext, type ReviewContextValue } from "@/pages/proposal/review/review-context.ts";
import type { Review, ReviewDecision, ReviewSource, ReviewTransition } from "@/pages/proposal/review/review-model.ts";
import { DecideDialog } from "@/pages/proposal/review/decide-dialog.tsx";
import { PostReviewActions } from "@/pages/proposal/review/post-actions.tsx";
import { DeclineDialog, StateDialog } from "@/pages/proposal/review/state-dialog.tsx";
import { stateTone } from "@/pages/proposal/states.tsx";
import { OutlinePane } from "@/pages/proposal/outline.tsx";

const DRAFT: State = { key: "draft", kind: "draft", name: null };
const REVIEW: State = { key: "review", kind: "review", name: null };
const ACCEPTED: State = { key: "accepted", kind: "accepted", name: null };
const REJECTED: State = { key: "rejected", kind: "closed", name: null };
const WITHDRAWN: State = { key: "withdrawn", kind: "closed", name: null };

/** A move into review the author may make. */
const TO_REVIEW: ReviewTransition = { to: "review", name: "In review", kind: "review", decided: false, allowed: true, refusals: [], askAllowed: false };
/** A move back to the draft. */
const BACK: ReviewTransition = { to: "draft", name: "Draft", kind: "draft", decided: false, allowed: true, refusals: [], askAllowed: false };
/** Accepting, a decision. */
const ACCEPT: ReviewTransition = { to: "accepted", name: "Accepted", kind: "accepted", decided: true, allowed: true, refusals: [], askAllowed: false };
/** Rejecting, a decision. */
const REJECT: ReviewTransition = { to: "rejected", name: "Rejected", kind: "closed", decided: true, allowed: true, refusals: [], askAllowed: false };
/** Withdrawing, a decision. */
const WITHDRAW: ReviewTransition = { to: "withdrawn", name: "Withdrawn", kind: "closed", decided: true, allowed: true, refusals: [], askAllowed: false };

let base: ProposalPageData;

beforeEach(async () => {
  await changeLanguage("en");
  base = await demoProposalSource.load("xini", "XIP-0004", ERIK.id);
});

afterEach(() => {
  cleanup();
});

/**
 * Builds a review with the given moves and decision.
 *
 * @param state - the current state's key
 * @param transitions - the moves the person looking sees
 * @param decision - the latest decision, or `null`
 * @returns the review
 */
function reviewOf(state: string, transitions: readonly ReviewTransition[], decision: ReviewDecision | null = null): Review {
  return {
    revision: 3,
    state,
    mine: null,
    mayTakePosition: false,
    positions: [],
    transitions,
    openConcerns: [],
    held: [],
    decision,
    moderates: false,
    answers: false,
    authored: false,
    asks: [],
    declined: [],
  };
}

/**
 * Builds the page's data at a state.
 *
 * @param current - the current state
 * @param next - the next state along the path, or `null`
 * @param extra - what else differs
 * @returns the data
 */
function at(current: State, next: State | null, extra: Partial<ProposalPageData> = {}): ProposalPageData {
  return { ...base, demo: false, workflow: { ...base.workflow, current, next, since: "2026-12-27" }, ...extra };
}

/**
 * Renders the band, inside a review context when one is given.
 *
 * @param data - the page's data
 * @param review - the review the person sees, or `undefined` for no reviewing
 * @param region - the band's name in the language shown
 * @returns the band's region
 */
function renderBand(data: ProposalPageData, review?: Review, region = "Decision"): HTMLElement {
  if (review === undefined) {
    render(<DecisionBand data={data} decides={false} onAccept={() => undefined} />);
  } else {
    const withReview: ProposalPageData = { ...data, review };
    const value: ReviewContextValue = { data: withReview, review, run: () => Promise.resolve(), open: vi.fn(), passage: null, pick: () => undefined };
    const band: ReactElement = <DecisionBand data={withReview} decides={false} onAccept={() => undefined} />;
    render(<ReviewContext.Provider value={value}>{band}</ReviewContext.Provider>);
  }
  return screen.getByRole("region", { name: region });
}

/**
 * Finds the filled main buttons of the band.
 *
 * @param band - the band
 * @returns the buttons and links that read as the band's main action
 */
function primaries(band: HTMLElement): HTMLElement[] {
  return [...band.querySelectorAll<HTMLElement>("[data-variant=primary]")];
}

/**
 * Finds the band's first column by its heading.
 *
 * @param band - the band
 * @returns the column
 */
function column(band: HTMLElement): HTMLElement {
  return within(band).getByRole("heading", { name: "Where it stands" }).parentElement as HTMLElement;
}

describe("where the proposal stands", () => {
  it("shows a reader without an account the path, the current step and since when, and no bare list of end states", () => {
    const band = renderBand(at(ACCEPTED, base.workflow.path[3] ?? null, { viewer: null }));
    const where = column(band);
    expect(within(where).getByRole("list").querySelector("[aria-current=step]")?.textContent).toContain("Accepted");
    expect(where.textContent).toContain("Accepted since 27 Dec, at version 3");
    expect(where.textContent).not.toContain("or closed");
    // Once accepted, ending as rejected or withdrawn is no longer what comes next.
    expect(where.textContent).not.toContain("Can also end");
    expect(within(where).queryByRole("button")).toBeNull();
  });

  it("tells the author of a draft that it can also end early, in words, and offers to start the review as the one main action", () => {
    const data = at(DRAFT, REVIEW, { viewer: MARA });
    const band = renderBand(data, reviewOf("draft", [TO_REVIEW, WITHDRAW]));
    const where = column(band);
    expect(where.textContent).toContain("Can also end as Rejected or Withdrawn.");
    expect(primaries(band).map((button) => button.textContent)).toEqual(["Start review…"]);
    expect(within(where).queryByRole("button")).toBeNull();
  });

  it("counts the required parts a draft still misses instead of claiming them filled, and shows the blocked move in the column", () => {
    const empty: ReviewTransition = {
      ...TO_REVIEW,
      allowed: false,
      refusals: [{ reason: "required-missing", detail: null, missing: [{ key: "motivation", kind: "section", name: "Motivation" }] }],
    };
    const band = renderBand(at(DRAFT, REVIEW, { viewer: MARA, checklist: [{ key: "sectionsFilled", status: "pending", people: [], count: 11 }] }), reviewOf("draft", [empty]));
    expect(band.textContent).toContain("11 required parts still empty");
    expect(band.textContent).not.toContain("All required sections filled");
    expect(within(column(band)).getByRole("button", { name: "Move to In review" }).getAttribute("aria-disabled")).toBe("true");
  });

  it("says required parts count from the first version on while nothing is published", () => {
    const band = renderBand(at(DRAFT, REVIEW, { viewer: MARA, checklist: [{ key: "sectionsFilled", status: "pending", people: [], count: 0 }] }));
    expect(band.textContent).toContain("Required parts count once a version is published");
    expect(band.textContent).not.toContain("All required sections filled");
  });

  it("says that a draft has no version yet instead of naming version 0", () => {
    const band = renderBand(at(DRAFT, REVIEW, { viewer: MARA, proposal: { ...base.proposal, version: 0 } }));
    const where = column(band);
    expect(where.textContent).toContain("Draft since 27 Dec, no version published yet");
    expect(where.textContent).not.toContain("version 0");
  });

  it("asks for the review where the author may only ask for it", () => {
    const asking: ReviewTransition = { ...TO_REVIEW, allowed: false, askAllowed: true, refusals: [{ reason: "role", detail: null }] };
    const band = renderBand(at(DRAFT, REVIEW, { viewer: MARA }), reviewOf("draft", [asking]));
    expect(primaries(band).map((button) => button.textContent)).toEqual(["Ask for review…"]);
    expect(within(column(band)).queryByRole("button")).toBeNull();
  });

  it("gives the decider of a proposal in review the decision at the band's end with the other moves under it, not by the state", () => {
    const data = at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK });
    const band = renderBand(data, reviewOf("review", [BACK, ACCEPT, REJECT, WITHDRAW]));
    const where = column(band);
    expect(primaries(band).map((button) => button.textContent)).toEqual(["Decide…"]);
    expect(within(band).getByRole("button", { name: "Other moves…" })).toBeTruthy();
    expect(within(where).queryByRole("button")).toBeNull();
    expect(where.textContent).toContain("Can also end as Rejected or Withdrawn.");
    expect(within(band).getByRole("button", { name: "Decide…" })).toBeTruthy();
  });

  it("says plainly when and by whom a proposal was rejected, and where the reason is", () => {
    const decision: ReviewDecision = { post: "p9", outcome: "Rejected", to: "rejected", by: ERIK, at: "2026-12-27T10:00:00Z", revision: 3, reason: "No.", answers: [] };
    const band = renderBand(at(REJECTED, null, { viewer: null }), reviewOf("rejected", [], decision));
    const where = column(band);
    expect(where.textContent).toContain("Rejected on 27 Dec by Erik Pförtner, at version 3.");
    expect(where.textContent).toContain("The reason is pinned on top of the discussion.");
    expect(where.textContent).not.toContain("Can also end");
    expect(where.querySelector("[aria-current=step]")?.textContent).toContain("Rejected");
    // The phone's short line says the same instead of a bare "no further step".
    expect(band.textContent).not.toContain("No further step along the path");
  });

  it("says plainly that a proposal was withdrawn, also without a recorded decision", () => {
    const band = renderBand(at(WITHDRAWN, null, { viewer: null }));
    const where = column(band);
    expect(where.textContent).toContain("Withdrawn on 27 Dec, at version 3. Nothing follows.");
    expect(where.textContent).not.toContain("pinned");
  });

  it("speaks German with the same meaning", async () => {
    await changeLanguage("de");
    const band = renderBand(at(DRAFT, REVIEW, { viewer: MARA }), reviewOf("draft", [TO_REVIEW]), "Entscheidung");
    const heading = within(band).getByRole("heading", { name: "Wo der Vorschlag steht" });
    const where = heading.parentElement as HTMLElement;
    expect(where.textContent).toContain("Kann auch als Abgelehnt oder Zurückgezogen enden.");
    expect(primaries(band).map((button) => button.textContent)).toEqual(["Prüfung starten…"]);
  });
});

describe("the state dialog", () => {
  it("says in one line what each way out means", () => {
    const data = at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK });
    const review = reviewOf("review", [BACK, REJECT, WITHDRAW]);
    const value: ReviewContextValue = { data: { ...data, review }, review, run: () => Promise.resolve(), open: vi.fn(), passage: null, pick: () => undefined };
    render(
      <ReviewContext.Provider value={value}>
        <StateDialog onClose={() => undefined} />
      </ReviewContext.Provider>,
    );
    const dialog = screen.getByRole("dialog");
    expect(dialog.textContent).toContain("The project does not take it up; it ends here.");
    expect(dialog.textContent).toContain("No longer pursued; it ends here and stays readable.");
    expect(dialog.textContent).toContain("Back to the author for more writing.");
  });
});

/**
 * Renders an element inside a review context.
 *
 * @param data - the page's data
 * @param review - the review the person sees
 * @param element - what to render
 * @returns the context's `open`, to check which dialog a button asks for
 */
function renderWith(data: ProposalPageData, review: Review, element: ReactElement): ReturnType<typeof vi.fn> {
  const open = vi.fn();
  const value: ReviewContextValue = { data: { ...data, review }, review, run: () => Promise.resolve(), open, passage: null, pick: () => undefined };
  render(<ReviewContext.Provider value={value}>{element}</ReviewContext.Provider>);
  return open;
}

/**
 * Lists the names of a dialog's choices, in order.
 *
 * @returns the names, as the radios are labeled
 */
function choices(): string[] {
  return within(screen.getByRole("dialog"))
    .getAllByRole("radio")
    .map((radio) => (radio as HTMLInputElement).value);
}

describe("deciding and moving on", () => {
  it("gives the decider of a draft one way on, with the next step first and nothing picked", () => {
    const data = at(DRAFT, REVIEW, { viewer: ERIK, decider: ERIK });
    const review = reviewOf("draft", [WITHDRAW, TO_REVIEW]);
    const band = renderBand(data, review);
    // A draft's next step is no decision: no "Decide…" that would offer only an early end, and one way on.
    expect(within(band).queryByRole("button", { name: "Decide…" })).toBeNull();
    expect(primaries(band).map((button) => button.textContent)).toEqual(["Start review…"]);
    expect(within(band).getByRole("button", { name: "Other moves…" })).toBeTruthy();
    expect(within(column(band)).queryByRole("button")).toBeNull();
    cleanup();
    renderWith(data, review, <StateDialog onClose={() => undefined} />);
    expect(choices()).toEqual(["review", "withdrawn"]);
    expect(within(screen.getByRole("dialog")).getAllByRole("radio").some((radio) => (radio as HTMLInputElement).checked)).toBe(false);
    expect((within(screen.getByRole("dialog")).getByRole("button", { name: "Change state" }) as HTMLButtonElement).disabled).toBe(true);
  });

  it("opens the decision with no outcome picked, the next step first, and no preview before one is picked", () => {
    const data = at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK });
    renderWith(data, reviewOf("review", [REJECT, WITHDRAW, ACCEPT, BACK]), <DecideDialog to={null} onClose={() => undefined} />);
    const dialog = screen.getByRole("dialog");
    expect(choices()).toEqual(["accepted", "rejected", "withdrawn"]);
    expect(within(dialog).getAllByRole("radio").some((radio) => (radio as HTMLInputElement).checked)).toBe(false);
    fireEvent.change(within(dialog).getByRole("textbox"), { target: { value: "Ready." } });
    expect((within(dialog).getByRole("button", { name: "Preview" }) as HTMLButtonElement).disabled).toBe(true);
    expect(dialog.textContent).toContain("Pick an outcome first.");
    fireEvent.click(within(dialog).getByRole("radio", { name: /Rejected/ }));
    expect((within(dialog).getByRole("button", { name: "Preview" }) as HTMLButtonElement).disabled).toBe(false);
  });

  it("keeps the outcome picked in the state dialog when it hands over to the decision", () => {
    const data = at(DRAFT, REVIEW, { viewer: ERIK, decider: ERIK });
    renderWith(data, reviewOf("draft", [TO_REVIEW, WITHDRAW]), <DecideDialog to="withdrawn" onClose={() => undefined} />);
    expect((within(screen.getByRole("dialog")).getByRole("radio", { name: /Withdrawn/ }) as HTMLInputElement).checked).toBe(true);
  });

  it("names the state a proposal is in as a place, in English and German", async () => {
    const data = at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK });
    renderWith(data, reviewOf("review", [ACCEPT, BACK]), <DecideDialog to={null} onClose={() => undefined} />);
    expect(screen.getByRole("dialog").textContent).toContain("Version 3 is at the “In review” step.");
    cleanup();
    renderWith(data, reviewOf("review", [ACCEPT, BACK]), <StateDialog onClose={() => undefined} />);
    expect(screen.getByRole("dialog").textContent).toContain("It is at the “In review” step now.");
    cleanup();
    await changeLanguage("de");
    renderWith(data, reviewOf("review", [ACCEPT, BACK]), <DecideDialog to={null} onClose={() => undefined} />);
    expect(screen.getByRole("dialog").textContent).toContain("Version 3 steht auf „In Prüfung“.");
  });

  it("does not list outcomes to one who cannot decide, and says who decides them", () => {
    const data = at(DRAFT, REVIEW, { viewer: MARA, decider: ERIK });
    const notMine: ReviewTransition = { ...WITHDRAW, allowed: false, refusals: [{ reason: "role", detail: null }] };
    renderWith(data, reviewOf("draft", [TO_REVIEW, notMine]), <StateDialog onClose={() => undefined} />);
    // The one move left is named instead of picked, and the outcome is not offered.
    expect(within(screen.getByRole("dialog")).queryAllByRole("radio")).toEqual([]);
    expect(within(screen.getByRole("dialog")).getByRole("button", { name: "Start review" })).toBeTruthy();
    expect(within(screen.getByRole("dialog")).queryByText("Withdrawn", { selector: ".text-ui" })).toBeNull();
    expect(screen.getByRole("dialog").textContent).toContain(`${ERIK.name} decides the outcomes: Withdrawn.`);
  });
});

describe("a draft before its first version", () => {
  it("says it is not published yet instead of showing version 0, positions or who decides", () => {
    const data = at(DRAFT, REVIEW, { viewer: MARA, proposal: { ...base.proposal, version: 0 } });
    const band = renderBand(data, { ...reviewOf("draft", [WITHDRAW]), revision: 0 });
    expect(band.textContent).not.toMatch(/version 0/i);
    expect(within(band).queryByRole("heading", { name: /Positions on/ })).toBeNull();
    expect(band.textContent).toContain("Draft · not published yet");
    expect(band.textContent).toContain("Not published yet");
    expect(band.textContent).toContain("Positions open with version 1.");
    expect(band.textContent).not.toContain("position count");
  });
});

describe("a decided proposal", () => {
  it("offers no position and says that positions are closed, to its decider as well", () => {
    const data = at(ACCEPTED, base.workflow.path[3] ?? null, { viewer: MARA });
    const review = { ...reviewOf("accepted", []), mayTakePosition: true };
    const band = renderBand(data, review);
    expect(within(band).queryByRole("button", { name: "Take a position" })).toBeNull();
    expect(band.textContent).toContain("Positions are closed");
    cleanup();
    const decided = renderBand(at(ACCEPTED, base.workflow.path[3] ?? null, { viewer: ERIK, decider: ERIK }), review);
    expect(within(decided).queryByRole("button", { name: "Take a position" })).toBeNull();
  });
});

describe("an answered concern", () => {
  it("tells the band who must resolve it now instead of counting it open", () => {
    const data = at(REVIEW, ACCEPTED, {
      viewer: ERIK,
      checklist: [{ key: "answeredConcern", status: "pending", people: [JONAS], count: 1, version: 2 }],
    });
    const band = renderBand(data);
    expect(band.textContent).toContain(`1 concern answered in version 2 · waiting for ${JONAS.name} to resolve it`);
    expect(band.textContent).not.toContain("open concern");
  });

  it("tells under the post that it waits for its raiser, and offers the author to say it was answered", () => {
    const data = at(REVIEW, ACCEPTED, { viewer: ERIK });
    const post = base.posts.find((candidate) => candidate.author.id === JONAS.id) as Post;
    const review = { ...reviewOf("review", []), answers: true };
    renderWith(data, review, <PostReviewActions post={{ ...post, concern: true, resolved: null, addressed: { version: 2, note: "" } }} />);
    expect(document.body.textContent).toContain(`Answered in version 2 · waiting for ${JONAS.name} to resolve it`);
    cleanup();
    // Raised on the newest version, the answer cannot name a newer one.
    renderWith(data, review, <PostReviewActions post={{ ...post, concern: true, resolved: null, addressed: null, predatesHead: false }} />);
    expect(screen.getByRole("button", { name: "I answered this" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: /in version/ })).toBeNull();
    cleanup();
    // Raised on an older version, the answer names the newest one.
    renderWith(data, review, <PostReviewActions post={{ ...post, concern: true, resolved: null, addressed: null, predatesHead: true }} />);
    expect(screen.getByRole("button", { name: "I answered this in version 3" })).toBeTruthy();
  });

  it("asks its raiser to resolve it", () => {
    const data = at(REVIEW, ACCEPTED, { viewer: JONAS });
    const post = base.posts.find((candidate) => candidate.author.id === JONAS.id) as Post;
    renderWith(data, reviewOf("review", []), <PostReviewActions post={{ ...post, concern: true, resolved: null, addressed: { version: 2, note: "" } }} />);
    expect(document.body.textContent).toContain("Answered in version 2 · resolve it if this settles your concern");
  });
});

describe("the color of a state line", () => {
  it("stays in the color of a living proposal along the path and turns plain once the proposal ended", () => {
    for (const state of [DRAFT, REVIEW, ACCEPTED]) expect(stateTone(state)).toBe("text-state-review-text");
    for (const state of [REJECTED, WITHDRAWN]) expect(stateTone(state)).toBe("text-foreground");
  });
});

describe("the outline of a draft before its first version", () => {
  it("names the proposal without a version 0", () => {
    render(<OutlinePane project="xini" number="XIP-0045" sections={[]} current={null} version={0} onSelect={() => undefined} />);
    expect(document.body.textContent).toContain("XIP-0045");
    expect(document.body.textContent).not.toContain("v0");
  });
});

describe("a request to move on", () => {
  const asking: ReviewTransition = { ...TO_REVIEW, allowed: false, askAllowed: true, refusals: [{ reason: "role", detail: null }] };

  /**
   * Builds a review of a draft with one open request for the review.
   *
   * @param mine - whether the viewer made the request
   * @param transitions - the moves the viewer has
   * @returns the review
   */
  function asked(mine: boolean, transitions: readonly ReviewTransition[]): Review {
    return {
      ...reviewOf("draft", transitions),
      authored: mine,
      asks: [{ by: MARA, mine, at: "2026-12-27", to: "review", reason: "Ready for eyes", waitingFor: [ERIK], mayDecline: !mine }],
    };
  }

  it("shows the author that the request is out and whom it waits for, instead of the ask again", () => {
    const band = renderBand(at(DRAFT, REVIEW, { viewer: MARA }), asked(true, [asking]));
    expect(band.textContent).toContain("You asked for In review on 27 Dec");
    expect(band.textContent).toContain(`Waiting for ${ERIK.name}`);
    expect(within(band).queryByRole("button", { name: "Ask for review…" })).toBeNull();
    expect(primaries(band)).toEqual([]);
  });

  it("puts the request in front of the one who may move it, with the move and a way to decline right there", () => {
    const open = vi.fn();
    const data = at(DRAFT, REVIEW, { viewer: ERIK, decider: ERIK });
    const review = asked(false, [TO_REVIEW, WITHDRAW]);
    const withReview: ProposalPageData = { ...data, review };
    render(
      <ReviewContext.Provider value={{ data: withReview, review, run: () => Promise.resolve(), open, passage: null, pick: () => undefined }}>
        <DecisionBand data={withReview} decides={false} onAccept={() => undefined} />
      </ReviewContext.Provider>,
    );
    const band = screen.getByRole("region", { name: "Decision" });
    expect(band.textContent).toContain(`${MARA.name} asks to move this to In review`);
    expect(primaries(band)).toHaveLength(1);
    fireEvent.click(primaries(band)[0] as HTMLElement);
    // The button names one move, so its dialog offers only that move.
    expect(open).toHaveBeenLastCalledWith({ kind: "state", to: "review", only: true });
    fireEvent.click(within(band).getByRole("button", { name: "Decline…" }));
    expect(open).toHaveBeenLastCalledWith({ kind: "decline", to: "review" });
  });

  it("shows a declined request with its reason to everyone, and in German", async () => {
    const review: Review = { ...reviewOf("draft", [asking]), declined: [{ by: ERIK, at: "2026-12-27", to: "review", reason: "Needs a sketch" }] };
    let band = renderBand(at(DRAFT, REVIEW, { viewer: JONAS }), review);
    expect(band.textContent).toContain(`${ERIK.name} declined the request for “In review” on 27 Dec: Needs a sketch`);
    cleanup();
    await changeLanguage("de");
    band = renderBand(at(DRAFT, REVIEW, { viewer: JONAS }), review, "Entscheidung");
    expect(band.textContent).toContain("Needs a sketch");
    expect(band.textContent).toContain(ERIK.name);
  });

  it("does not offer a reader who may not move anything the decline", () => {
    const review: Review = { ...asked(false, []), asks: asked(false, []).asks.map((ask) => ({ ...ask, mayDecline: false })) };
    const band = renderBand(at(DRAFT, REVIEW, { viewer: JONAS }), review);
    expect(band.textContent).toContain(`${MARA.name} asked for In review on 27 Dec · waiting for ${ERIK.name}`);
    expect(within(band).queryByRole("button", { name: "Decline…" })).toBeNull();
  });
});

describe("one next step on a draft", () => {
  it("leads the author of a draft with missing parts to the editor, not to a position", () => {
    const empty: ReviewTransition = {
      ...TO_REVIEW,
      allowed: false,
      refusals: [{ reason: "required-missing", detail: null, missing: [{ key: "motivation", kind: "section", name: "Motivation" }, { key: "sketch", kind: "section", name: "Sketch" }] }],
    };
    const review: Review = { ...reviewOf("draft", [empty]), authored: true, mayTakePosition: true };
    const band = renderBand(at(DRAFT, REVIEW, { viewer: MARA }), review);
    const main = primaries(band);
    expect(main.map((element) => element.textContent)).toEqual(["Fill in 2 empty parts"]);
    expect(main[0]?.getAttribute("href")).toContain("/edit");
    expect(within(band).queryByRole("button", { name: "Take a position" })).toBeNull();
    // The blocked move is said once, in words, not as a second button.
    expect(within(band).queryByRole("button", { name: "Move to In review" })).toBeNull();
  });

  it("names a decision taken before the proposal reached its state instead of an empty count", () => {
    const band = renderBand(at(ACCEPTED, null, { viewer: JONAS }), reviewOf("accepted", []));
    expect(band.textContent).toContain("Decided before it came here.");
  });
});

describe("answering a request", () => {
  const ask = { by: MARA, mine: false, at: "2026-12-27", to: "review", reason: "Ready for eyes", waitingFor: [ERIK], mayDecline: true };

  it("declines only with a reason, quotes the request and sends both", async () => {
    const review: Review = { ...reviewOf("draft", [TO_REVIEW]), asks: [ask] };
    const declineAsk = vi.fn(() => Promise.resolve());
    const done = vi.fn();
    const value: ReviewContextValue = {
      data: { ...at(DRAFT, REVIEW, { viewer: ERIK }), review },
      review,
      run: (action) => action({ declineAsk } as unknown as ReviewSource, "xini", "XIP-0004"),
      open: vi.fn(),
      passage: null,
      pick: () => undefined,
    };
    render(
      <ReviewContext.Provider value={value}>
        <DeclineDialog to="review" onClose={() => undefined} onDone={done} />
      </ReviewContext.Provider>,
    );
    const dialog = screen.getByRole("dialog");
    expect(dialog.textContent).toContain("Ready for eyes");
    const confirm = within(dialog).getByRole("button", { name: "Decline request" }) as HTMLButtonElement;
    expect(confirm.disabled).toBe(true);
    fireEvent.change(within(dialog).getByRole("textbox"), { target: { value: "   " } });
    expect(confirm.disabled).toBe(true);
    fireEvent.change(within(dialog).getByRole("textbox"), { target: { value: "Needs a sketch" } });
    fireEvent.click(confirm);
    expect(declineAsk).toHaveBeenCalledWith("xini", "XIP-0004", { to: "review", reason: "Needs a sketch" });
    await vi.waitFor(() => expect(done).toHaveBeenCalledWith(`The request of ${MARA.name} for In review is declined.`));
  });

  it("opens the move asked for already picked", () => {
    const review: Review = { ...reviewOf("draft", [TO_REVIEW, WITHDRAW]), asks: [ask] };
    renderWith(at(DRAFT, REVIEW, { viewer: ERIK, decider: ERIK }), review, <StateDialog to="review" onClose={() => undefined} />);
    const picked = within(screen.getByRole("dialog")).getAllByRole("radio").filter((radio) => (radio as HTMLInputElement).checked);
    expect(picked.map((radio) => (radio as HTMLInputElement).value)).toEqual(["review"]);
  });

  it("picks the only move one may ask for and names the dialog after it", () => {
    const asking: ReviewTransition = { ...TO_REVIEW, allowed: false, askAllowed: true, refusals: [{ reason: "role", detail: null }] };
    renderWith(at(DRAFT, REVIEW, { viewer: MARA }), reviewOf("draft", [asking]), <StateDialog onClose={() => undefined} />);
    const dialog = screen.getByRole("dialog");
    expect(within(dialog).getByRole("heading", { name: "Ask for In review" })).toBeTruthy();
    expect(within(dialog).queryAllByRole("radio")).toEqual([]);
    expect(dialog.textContent).not.toContain("Pick where it goes next");
    expect((within(dialog).getByRole("button", { name: "Ask for it" }) as HTMLButtonElement).disabled).toBe(false);
  });
});

describe("the band on a phone and for a screen reader", () => {
  it("says a status once for lines of the same status in a row", () => {
    const checklist = [
      { key: "sectionsFilled" as const, status: "met" as const, people: [], count: 0 },
      { key: "openConcern" as const, status: "open" as const, people: [JONAS], count: 1 },
      { key: "decisionNote" as const, status: "open" as const, people: [], count: 0 },
    ];
    const band = renderBand(at(REVIEW, ACCEPTED, { viewer: JONAS, checklist }), reviewOf("review", []));
    const list = within(band).getByRole("heading", { name: /Before/ }).parentElement as HTMLElement;
    const spoken = [...list.querySelectorAll("li .sr-only")].map((label) => label.textContent);
    expect(spoken).toEqual(["done: ", "open: "]);
  });

  it("keeps what is still to do and how people stand in the column a phone shows first", () => {
    const checklist = [{ key: "sectionsFilled" as const, status: "pending" as const, people: [], count: 2 }];
    let band = renderBand(at(DRAFT, REVIEW, { viewer: JONAS, checklist }), reviewOf("draft", []));
    const phone = within(band).getByRole("list", { name: /In review/ });
    expect(phone.textContent).toContain("2 required parts still empty");
    // A draft takes no positions yet, so nothing counts them there.
    expect(band.textContent).not.toContain("object to it");
    cleanup();
    band = renderBand(at(REVIEW, ACCEPTED, { viewer: JONAS, checklist: [] }), reviewOf("review", []));
    expect(band.textContent).toContain("0 object to it");
  });
});

describe("a state to wait in", () => {
  const PARKED: State = { key: "deferred", kind: "parked", name: "Deferred" };

  it("is told apart from the way on, not drawn as a stop between review and the outcome", () => {
    const data = at(REVIEW, ACCEPTED, { viewer: JONAS });
    const band = renderBand({ ...data, workflow: { ...data.workflow, path: [DRAFT, REVIEW, PARKED, ACCEPTED] } });
    const where = column(band);
    expect([...where.querySelectorAll("ol li[aria-current], ol li:not([aria-hidden])")].map((step) => step.textContent)).not.toContain("Deferred");
    expect(where.textContent).toContain("Can wait in Deferred.");
  });

  it("says a proposal waits there, and keeps the way on around it", () => {
    const data = at(PARKED, ACCEPTED, { viewer: JONAS });
    const band = renderBand({ ...data, workflow: { ...data.workflow, path: [DRAFT, REVIEW, PARKED, ACCEPTED] } });
    const where = column(band);
    expect(where.textContent).toContain("Waiting in Deferred since 27 Dec");
    expect(where.textContent).not.toContain("Can wait in");
  });
});

describe("deciding over a concern the author answered", () => {
  it("shows the author's answer and asks the decider for no second one", () => {
    const concern = {
      post: "post-4",
      seq: 4,
      author: JONAS,
      body: "Unknown attributes should warn.",
      quote: null,
      hidden: false,
      answered: { version: 2, by: MARA, note: "Warns since version 2" },
    };
    const review: Review = { ...reviewOf("review", [ACCEPT, BACK]), openConcerns: [concern] };
    renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }), review, <DecideDialog to="accepted" onClose={() => undefined} />);
    const dialog = screen.getByRole("dialog");
    expect(within(dialog).getByRole("heading", { name: "1 concern the author answered" })).toBeTruthy();
    expect(dialog.textContent).toContain(`Answered in version 2 by ${MARA.name}: Warns since version 2`);
    expect(dialog.textContent).not.toContain("needs an answer");
    const [reason] = within(dialog).getAllByRole("textbox");
    fireEvent.change(reason as HTMLElement, { target: { value: "Ready." } });
    expect((within(dialog).getByRole("button", { name: "Preview" }) as HTMLButtonElement).disabled).toBe(false);
  });

  it("sends no answer of its own for it, so the server takes the author's, and sends the decider's where written", async () => {
    const answered = { post: "post-4", seq: 4, author: JONAS, body: "Unknown attributes should warn.", quote: null, hidden: false, answered: { version: 2, by: MARA, note: "Warns since version 2" } };
    const other = { ...answered, post: "post-5", seq: 5, body: "And the docs?" };
    const review: Review = { ...reviewOf("review", [ACCEPT, BACK]), openConcerns: [answered, other] };
    const decide = vi.fn(() => Promise.resolve());
    const value: ReviewContextValue = {
      data: { ...at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }), review },
      review,
      run: (action) => action({ decide } as unknown as ReviewSource, "xini", "XIP-0004"),
      open: vi.fn(),
      passage: null,
      pick: () => undefined,
    };
    render(
      <ReviewContext.Provider value={value}>
        <DecideDialog to="accepted" onClose={() => undefined} />
      </ReviewContext.Provider>,
    );
    const dialog = screen.getByRole("dialog");
    const [reason, , second] = within(dialog).getAllByRole("textbox");
    fireEvent.change(reason as HTMLElement, { target: { value: "Ready." } });
    fireEvent.change(second as HTMLElement, { target: { value: "Docs follow." } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Preview" }));
    // The preview still shows the author's answer that will stand for the first concern.
    expect(screen.getByRole("dialog").textContent).toContain("Warns since version 2");
    fireEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: "Confirm decision" }));
    await vi.waitFor(() => expect(decide).toHaveBeenCalled());
    expect(decide.mock.calls[0]).toEqual(["xini", "XIP-0004", { from: "review", to: "accepted", revision: review.revision, reason: "Ready.", answers: [{ post: "post-5", answer: "Docs follow." }] }]);
  });
});
