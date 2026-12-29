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
 * Tests of the decision band's one next step for each person: the request row on top for the one asked, the outcome
 * that waits for its review time, the moves offered once, the line that a reply and a position count only for those
 * who take part, the step back out of a parked state, and the delivery step after a decision.
 *
 * @packageDocumentation
 */

import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type * as Api from "@/api/types.ts";
import { changeLanguage, i18n } from "@/i18n/i18n.ts";
import { opensAtOf } from "@/pages/proposal/api-source.ts";
import { DecisionBand } from "@/pages/proposal/decision-band.tsx";
import { demoProposalSource, ERIK, JONAS, MARA } from "@/pages/proposal/demo/demo-source.ts";
import type { ProposalPageData, State } from "@/pages/proposal/proposal-source.ts";
import { DecideDialog } from "@/pages/proposal/review/decide-dialog.tsx";
import { ReviewContext, type ReviewContextValue } from "@/pages/proposal/review/review-context.ts";
import { nextStep, type Review, type ReviewSource, type ReviewTransition } from "@/pages/proposal/review/review-model.ts";
import { refusalText, StateDialog } from "@/pages/proposal/review/state-dialog.tsx";

const DRAFT: State = { key: "draft", kind: "draft", name: null };
const REVIEW: State = { key: "review", kind: "review", name: null };
const RETURNED: State = { key: "returned", kind: "parked", name: "Returned for revision" };
const ACCEPTED: State = { key: "accepted", kind: "accepted", name: null };
const IMPLEMENTED: State = { key: "implemented", kind: "delivered", name: null };

/** A move into review the person may make. */
const TO_REVIEW: ReviewTransition = { to: "review", name: "In review", kind: "review", decided: false, allowed: true, refusals: [], askAllowed: false };
/** A move back to the draft. */
const BACK: ReviewTransition = { to: "draft", name: "Draft", kind: "draft", decided: false, allowed: true, refusals: [], askAllowed: false };
/** Returning for revision, a parked state. */
const RETURN: ReviewTransition = { to: "returned", name: "Returned for revision", kind: "parked", decided: false, allowed: true, refusals: [], askAllowed: false };
/** Accepting, a decision. */
const ACCEPT: ReviewTransition = { to: "accepted", name: "Accepted", kind: "accepted", decided: true, allowed: true, refusals: [], askAllowed: false };
/** Rejecting, a decision. */
const REJECT: ReviewTransition = { to: "rejected", name: "Rejected", kind: "closed", decided: true, allowed: true, refusals: [], askAllowed: false };
/** The author withdrawing, no decision. */
const WITHDRAW: ReviewTransition = { to: "withdrawn", name: "Withdrawn", kind: "closed", decided: false, allowed: true, refusals: [], askAllowed: false };
/** Shipping an accepted proposal, recorded like a decision. */
const DELIVER: ReviewTransition = { to: "implemented", name: "Implemented", kind: "delivered", decided: true, allowed: true, refusals: [], askAllowed: false };

/** When the review time of a proposal entered into review on 27 Dec with 14 days runs out. */
const OPENS = "2027-01-10T09:00:00.000Z";

let base: ProposalPageData;

beforeEach(async () => {
  await changeLanguage("en");
  base = await demoProposalSource.load("xini", "XIP-0004", ERIK.id);
});

afterEach(() => {
  cleanup();
});

/**
 * Builds a review with the given moves.
 *
 * @param state - the current state's key
 * @param transitions - the moves the person looking sees
 * @param extra - what else differs
 * @returns the review
 */
function reviewOf(state: string, transitions: readonly ReviewTransition[], extra: Partial<Review> = {}): Review {
  return {
    revision: 3,
    state,
    mine: null,
    mayTakePosition: false,
    positions: [],
    transitions,
    openConcerns: [],
    held: [],
    decision: null,
    moderates: false,
    answers: false,
    authored: false,
    asks: [],
    declined: [],
    ...extra,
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
  return { ...base, demo: false, workflow: { ...base.workflow, current, next, since: "2026-12-27T09:00:00.000Z" }, ...extra };
}

/**
 * Renders an element inside a review context.
 *
 * @param data - the page's data
 * @param review - the review the person sees
 * @param element - what to render, the band where left out
 * @returns what opening a dialog was called with
 */
function renderWith(data: ProposalPageData, review: Review, element?: ReactElement): ReturnType<typeof vi.fn> {
  const open = vi.fn();
  const withReview: ProposalPageData = { ...data, review };
  const value: ReviewContextValue = { data: withReview, review, run: () => Promise.resolve(), open, passage: null, pick: () => undefined };
  render(
    <ReviewContext.Provider value={value}>
      {element ?? <DecisionBand data={withReview} decides={false} onAccept={() => undefined} />}
    </ReviewContext.Provider>,
  );
  return open;
}

/**
 * Finds the band.
 *
 * @param name - the band's name in the language shown
 * @returns the band's region
 */
function band(name = "Decision"): HTMLElement {
  return screen.getByRole("region", { name });
}

/**
 * Finds the filled main buttons of an element.
 *
 * @param element - the element
 * @returns the buttons that read as the main action
 */
function primaries(element: HTMLElement): HTMLElement[] {
  return [...element.querySelectorAll<HTMLElement>("[data-variant=primary]")];
}

/**
 * Lists the names of the open dialog's choices, in order.
 *
 * @returns the choices' state names
 */
function choices(): string[] {
  return within(screen.getByRole("dialog"))
    .getAllByRole("radio")
    .map((radio) => (radio as HTMLInputElement).closest("label")?.querySelector(".text-ui")?.textContent ?? "");
}

describe("a request waiting on the person asked", () => {
  const ask = {
    by: MARA,
    mine: false,
    at: "2026-12-27",
    to: "review",
    reason: "Ready for eyes. ".repeat(30).trim(),
    waitingFor: [ERIK],
    mayDecline: true,
  };

  it("stands in its own row on top of the band, before where the proposal stands, with one main button", () => {
    const review = reviewOf("draft", [TO_REVIEW, WITHDRAW], { asks: [ask] });
    renderWith(at(DRAFT, REVIEW, { viewer: ERIK, decider: ERIK }), review);
    const region = band();
    const request = within(region).getByText(`${MARA.name} asks to move this to In review`).closest("div.mb-3") as HTMLElement;
    expect(request).not.toBeNull();
    // The row comes first, and the rest of the band follows it.
    expect(region.firstElementChild).toBe(request);
    expect(within(request).getByRole("button", { name: "Decline…" })).toBeTruthy();
    expect(primaries(region)).toHaveLength(1);
    expect(request.contains(primaries(region)[0] as HTMLElement)).toBe(true);
    // The asker's words are clamped, never cut off without a way to read them.
    expect(request.textContent).toContain("Ready for eyes.");
  });

  it("keeps the other moves one link away, without the move the row makes", () => {
    const review = reviewOf("draft", [TO_REVIEW, WITHDRAW], { asks: [ask] });
    const open = renderWith(at(DRAFT, REVIEW, { viewer: ERIK, decider: ERIK }), review);
    fireEvent.click(within(band()).getByRole("button", { name: "Other moves…" }));
    expect(open).toHaveBeenLastCalledWith({ kind: "state", except: ["review"] });
  });
});

describe("an outcome that waits for its review time", () => {
  const waiting: ReviewTransition = { ...ACCEPT, allowed: false, refusals: [{ reason: "review-period", detail: null }], opensAt: OPENS };

  it("says from when the outcome is possible, and keeps the decision a quiet way to the outcomes open now", () => {
    const review = reviewOf("review", [waiting, REJECT, BACK]);
    const open = renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }), review);
    const region = band();
    expect(region.textContent).toContain("Accepted possible from 10 Jan");
    expect(region.textContent).toContain("other outcomes are open now");
    expect(primaries(region)).toEqual([]);
    fireEvent.click(within(region).getByRole("button", { name: "Decide…" }));
    expect(open).toHaveBeenLastCalledWith({ kind: "decide", to: null });
  });

  it("offers the decision as the main button once the time ran out", () => {
    renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }), reviewOf("review", [ACCEPT, REJECT]));
    expect(primaries(band()).map((element) => element.textContent)).toEqual(["Decide…"]);
    expect(band().textContent).not.toContain("possible from");
  });

  it("names the day in German too", async () => {
    await changeLanguage("de");
    renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }), reviewOf("review", [waiting]));
    expect(band("Entscheidung").textContent).toContain("„Accepted“ möglich ab 10. Jan.");
    expect(band("Entscheidung").textContent).toContain("Bis dahin läuft die Prüfzeit");
  });

  it("names the end of the review time where the decision dialog refuses the outcome", () => {
    expect(refusalText(waiting.refusals, i18n.t, { opensAt: OPENS, language: "en" })).toBe("the review time runs until 10 Jan");
    expect(refusalText(waiting.refusals, i18n.t)).toBe("the review period is still running");
    renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }), reviewOf("review", [waiting, REJECT]), <DecideDialog to={null} onClose={() => undefined} />);
    expect(screen.getByRole("dialog").textContent).toContain("the review time runs until 10 Jan");
  });

  it("is computed from when the state was entered and the template's days, only while the server holds it up", () => {
    const option = {
      to: "accepted",
      guards: { requiredFilled: false, decisionNote: true, noOpenObjections: false, minimumReviewDays: 14 },
      refusals: [{ reason: "review-period", detail: null }],
    } as unknown as Api.TransitionOption;
    expect(opensAtOf(option, "2026-12-27T09:00:00.000Z")).toBe(OPENS);
    expect(opensAtOf({ ...option, refusals: [] }, "2026-12-27T09:00:00.000Z")).toBeNull();
    expect(opensAtOf({ ...option, guards: { ...option.guards, minimumReviewDays: 0 } }, "2026-12-27T09:00:00.000Z")).toBeNull();
  });

  it("shows the review time and the objections in the checklist", () => {
    const checklist = [
      { key: "reviewPeriod" as const, status: "pending" as const, people: [], count: 14, until: OPENS },
      { key: "noObjections" as const, status: "open" as const, people: [JONAS], count: 1 },
    ];
    renderWith(at(REVIEW, ACCEPTED, { viewer: JONAS, checklist }), reviewOf("review", []));
    expect(band().textContent).toContain("14 days in review · until 10 Jan");
    expect(band().textContent).toContain(`1 objection held by ${JONAS.name}`);
  });
});

describe("every move offered once", () => {
  it("leaves the outcomes of the decision out of the other moves", () => {
    const open = renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }), reviewOf("review", [ACCEPT, REJECT, BACK, RETURN]));
    fireEvent.click(within(band()).getByRole("button", { name: "Other moves…" }));
    expect(open).toHaveBeenLastCalledWith({ kind: "state", except: ["accepted", "rejected"] });
  });

  it("lists in the dialog only the moves it was not told to leave out, and says what returning is for", () => {
    renderWith(
      at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }),
      reviewOf("review", [ACCEPT, REJECT, BACK, RETURN]),
      <StateDialog except={["accepted", "rejected"]} onClose={() => undefined} />,
    );
    expect(choices()).toEqual(["Draft", "Returned for revision"]);
    expect(screen.getByRole("dialog").textContent).toContain("Back to the author to revise; they send it back to review.");
  });

  it("gives the author in review no second way to withdraw beside the header's", () => {
    renderWith(at(REVIEW, ACCEPTED, { viewer: MARA }), reviewOf("review", [WITHDRAW], { authored: true }));
    expect(within(band()).queryByRole("button", { name: "Change state" })).toBeNull();
  });
});

describe("a button that names one move", () => {
  it("opens a dialog for that move alone, named after it", () => {
    const open = renderWith(at(DRAFT, REVIEW, { viewer: MARA }), reviewOf("draft", [TO_REVIEW, WITHDRAW], { authored: true }));
    fireEvent.click(within(band()).getByRole("button", { name: /review/i }));
    expect(open).toHaveBeenLastCalledWith({ kind: "state", to: "review", only: true });
    cleanup();
    renderWith(
      at(DRAFT, REVIEW, { viewer: MARA }),
      reviewOf("draft", [TO_REVIEW, WITHDRAW], { authored: true }),
      <StateDialog to="review" only onClose={() => undefined} />,
    );
    const dialog = within(screen.getByRole("dialog"));
    expect(dialog.queryAllByRole("radio")).toEqual([]);
    expect(dialog.queryByText("Where to")).toBeNull();
    expect(dialog.getByRole("heading", { name: `Move ${base.proposal.number} to In review` })).toBeTruthy();
    expect(screen.getByRole("dialog").textContent).toContain("Opens it for positions and concerns.");
    expect(screen.getByRole("dialog").textContent).not.toContain("Pick where it goes next");
    expect(dialog.getByRole("button", { name: "Start review" })).toBeTruthy();
  });
});

describe("a move dialog with one way on", () => {
  const dialog = () => within(screen.getByRole("dialog"));

  it("names the move in the title and the button instead of offering a pick", () => {
    renderWith(at(DRAFT, REVIEW, { viewer: MARA }), reviewOf("draft", [TO_REVIEW], { authored: true }), <StateDialog onClose={() => undefined} />);
    expect(dialog().queryAllByRole("radio")).toEqual([]);
    expect(dialog().getByRole("heading", { name: `Move ${base.proposal.number} to In review` })).toBeTruthy();
    expect(dialog().getByRole("button", { name: "Start review" })).toBeTruthy();
    expect(dialog().getByRole("textbox")).toBeTruthy();
  });

  it("calls it sending back where the proposal was returned for revision", () => {
    renderWith(at(RETURNED, REVIEW, { viewer: MARA }), reviewOf("returned", [TO_REVIEW], { authored: true }), <StateDialog onClose={() => undefined} />);
    expect(dialog().getByRole("button", { name: "Send back to review" })).toBeTruthy();
    expect(dialog().queryByRole("button", { name: "Change state" })).toBeNull();
  });

  it("names any other state it moves to", () => {
    renderWith(at(DRAFT, REVIEW, { viewer: MARA }), reviewOf("draft", [WITHDRAW], { authored: true }), <StateDialog onClose={() => undefined} />);
    expect(dialog().queryAllByRole("radio")).toEqual([]);
    expect(dialog().getByRole("button", { name: "Move to Withdrawn" })).toBeTruthy();
  });

  it("keeps asking for it as asking, without a pick", () => {
    const ask: ReviewTransition = { ...TO_REVIEW, allowed: false, askAllowed: true, refusals: [{ reason: "role", detail: null }] };
    renderWith(at(DRAFT, REVIEW, { viewer: JONAS }), reviewOf("draft", [ask]), <StateDialog onClose={() => undefined} />);
    expect(dialog().queryAllByRole("radio")).toEqual([]);
    expect(dialog().getByRole("heading", { name: "Ask for In review" })).toBeTruthy();
    expect(dialog().getByRole("button", { name: "Ask for it" })).toBeTruthy();
  });

  it("keeps the pick where a refused move needs its reason shown", () => {
    const refused: ReviewTransition = { ...WITHDRAW, allowed: false, refusals: [{ reason: "role", detail: null }] };
    renderWith(at(DRAFT, REVIEW, { viewer: MARA }), reviewOf("draft", [TO_REVIEW, refused], { authored: true }), <StateDialog onClose={() => undefined} />);
    expect(choices()).toEqual(["In review", "Withdrawn"]);
    expect(dialog().getByRole("button", { name: "Change state" })).toBeTruthy();
  });

  it("names the buttons in German", async () => {
    await changeLanguage("de");
    expect([i18n.t("review.startReviewConfirm"), i18n.t("review.sendBackConfirm"), i18n.t("review.moveToConfirm", { state: "Zurückgezogen" })]).toEqual([
      "Prüfung starten",
      "Zurück in die Prüfung geben",
      "Nach „Zurückgezogen“ wechseln",
    ]);
  });
});

describe("who is told that their reply and position count", () => {
  it("leads one who takes part to their position instead of a line about it", () => {
    renderWith(at(REVIEW, ACCEPTED, { viewer: JONAS }), reviewOf("review", [], { mayTakePosition: true, mine: { stance: "support", carried: false, revision: 3 } }));
    expect(band().textContent).not.toContain("Your reply and position count");
    cleanup();
    // One whose position is taken sees it instead; one who may take one and has none is offered it.
    renderWith(at(REVIEW, ACCEPTED, { viewer: JONAS }), reviewOf("review", [], { mayTakePosition: true }));
    expect(within(band()).getByRole("button", { name: "Take a position" })).toBeTruthy();
  });

  it("does not tell one who may take part while the proposal is still a draft", () => {
    renderWith(at(DRAFT, REVIEW, { viewer: JONAS }), reviewOf("draft", [], { mayTakePosition: true }));
    expect(band().textContent).toContain(`${base.decider.name} decides`);
    expect(band().textContent).not.toContain("Your reply and position count");
  });

  it("does not tell the author, a reader or one signed out", () => {
    for (const [viewer, review] of [
      [MARA, reviewOf("review", [], { mayTakePosition: true, authored: true })],
      [JONAS, reviewOf("review", [])],
      [null, reviewOf("review", [])],
    ] as const) {
      renderWith(at(REVIEW, ACCEPTED, { viewer }), review);
      expect(band().textContent).toContain(`${base.decider.name} decides`);
      expect(band().textContent).not.toContain("Your reply and position count");
      cleanup();
    }
    render(<DecisionBand data={at(REVIEW, ACCEPTED, { viewer: null })} decides={false} onAccept={() => undefined} />);
    expect(band().textContent).not.toContain("Your reply and position count");
  });
});

describe("a draft", () => {
  it("offers the decider no position and counts none", () => {
    renderWith(at(DRAFT, REVIEW, { viewer: ERIK, decider: ERIK }), reviewOf("draft", [TO_REVIEW, REJECT], { mayTakePosition: true }));
    expect(within(band()).queryByRole("button", { name: "Take a position" })).toBeNull();
    expect(band().textContent).not.toContain("object to it");
  });
});

describe("a proposal returned for revision", () => {
  it("gives its author the way back into review as the next step", () => {
    const review = reviewOf("returned", [TO_REVIEW, WITHDRAW], { authored: true });
    expect(nextStep(review, { current: "parked", next: "review" })).toEqual({ kind: "move", move: TO_REVIEW });
    // Nobody else waits on it there.
    expect(nextStep({ ...review, authored: false }, { current: "parked", next: "review" })).toBeNull();
    renderWith(at(RETURNED, REVIEW, { viewer: MARA }), review);
    expect(band().textContent).not.toContain("No further step along the path");
    expect(primaries(band())).toHaveLength(1);
  });
});

describe("the step after a decision", () => {
  it("is named for the delivery it records, not as a decision", () => {
    const open = renderWith(at(ACCEPTED, IMPLEMENTED, { viewer: ERIK, decider: ERIK }), reviewOf("accepted", [DELIVER]));
    const main = primaries(band());
    expect(main.map((element) => element.textContent)).toEqual(["Mark as Implemented…"]);
    expect(band().textContent).not.toContain("Decide…");
    fireEvent.click(main[0] as HTMLElement);
    expect(open).toHaveBeenLastCalledWith({ kind: "decide", to: "implemented", only: true });
  });

  it("says it asks for a note only where the template asks for one", () => {
    renderWith(at(ACCEPTED, IMPLEMENTED, { viewer: ERIK, decider: ERIK }), reviewOf("accepted", [{ ...DELIVER, needsNote: false }]));
    expect(band().textContent).toContain("Records the delivery");
    expect(band().textContent).not.toContain("asks for a note");
    cleanup();
    renderWith(at(ACCEPTED, IMPLEMENTED, { viewer: ERIK, decider: ERIK }), reviewOf("accepted", [{ ...DELIVER, needsNote: true }]));
    expect(band().textContent).toContain("Records the delivery · asks for a note");
  });

  it("opens a small dialog for the delivery alone, with an optional note, and records it without one", async () => {
    const review = reviewOf("accepted", [{ ...DELIVER, needsNote: false }, { ...REJECT, to: "withdrawn", name: "Withdrawn" }]);
    const decide = vi.fn(() => Promise.resolve());
    const done = vi.fn();
    render(
      <ReviewContext.Provider value={{ data: { ...at(ACCEPTED, IMPLEMENTED, { viewer: ERIK, decider: ERIK }), review }, review, run: (action) => action({ decide } as unknown as ReviewSource, "xini", "XIP-0004"), open: vi.fn(), passage: null, pick: () => undefined }}>
        <DecideDialog to="implemented" only onClose={() => undefined} onDone={done} />
      </ReviewContext.Provider>,
    );
    const dialog = screen.getByRole("dialog");
    expect(within(dialog).getByRole("heading", { level: 2 }).textContent).toBe(`Mark ${base.proposal.number} as Implemented`);
    expect(within(dialog).queryAllByRole("radio")).toHaveLength(0);
    expect(dialog.textContent).not.toContain("Withdrawn");
    expect(dialog.textContent).not.toContain("Required");
    expect(dialog.textContent).toContain("Optional");
    const confirm = within(dialog).getByRole("button", { name: "Mark as Implemented" }) as HTMLButtonElement;
    expect(confirm.disabled).toBe(false);
    fireEvent.click(confirm);
    await vi.waitFor(() => expect(decide).toHaveBeenCalled());
    expect(decide.mock.calls[0]).toEqual(["xini", "XIP-0004", { from: "accepted", to: "implemented", revision: 3, reason: "", answers: [] }]);
    expect(done).toHaveBeenCalledWith(`${base.proposal.number} is marked as Implemented.`);
  });

  it("still asks for the note where the template's delivery move asks for one", () => {
    const review = reviewOf("accepted", [DELIVER]);
    renderWith(at(ACCEPTED, IMPLEMENTED, { viewer: ERIK, decider: ERIK }), review, <DecideDialog to="implemented" only onClose={() => undefined} />);
    const dialog = screen.getByRole("dialog");
    const confirm = within(dialog).getByRole("button", { name: "Mark as Implemented" }) as HTMLButtonElement;
    expect(confirm.disabled).toBe(true);
    expect(dialog.textContent).toContain("Required");
    fireEvent.change(within(dialog).getByRole("textbox"), { target: { value: "Shipped in 2.1." } });
    expect(confirm.disabled).toBe(false);
  });

  it("asks for no reason in the full decide dialog when the picked move asks for no note, and does where it does", () => {
    renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK }), reviewOf("review", [{ ...ACCEPT, needsNote: false }, REJECT]), <DecideDialog to="accepted" onClose={() => undefined} />);
    expect((within(screen.getByRole("dialog")).getByRole("button", { name: "Preview" }) as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(within(screen.getByRole("dialog")).getByRole("radio", { name: /Rejected/ }));
    expect((within(screen.getByRole("dialog")).getByRole("button", { name: "Preview" }) as HTMLButtonElement).disabled).toBe(true);
  });
});

describe("the state column on a decided proposal", () => {
  /**
   * Builds the page's data on a path that has a parked state.
   *
   * @param current - the current state
   * @param next - the next state along the path, or `null`
   * @returns the data
   */
  function onPath(current: State, next: State | null): ProposalPageData {
    const data = at(current, next, { viewer: ERIK, decider: ERIK });
    return { ...data, workflow: { ...data.workflow, path: [DRAFT, REVIEW, RETURNED, ACCEPTED, IMPLEMENTED] } };
  }

  it("says a proposal can wait in a parked state only while it is under way", () => {
    renderWith(onPath(REVIEW, ACCEPTED), reviewOf("review", [ACCEPT, RETURN]));
    expect(band().textContent).toContain("Can wait in Returned for revision.");
    cleanup();
    renderWith(onPath(ACCEPTED, IMPLEMENTED), reviewOf("accepted", [DELIVER]));
    expect(band().textContent).not.toContain("Can wait in");
    cleanup();
    renderWith(onPath(IMPLEMENTED, null), reviewOf("implemented", []));
    expect(band().textContent).not.toContain("Can wait in");
  });

  it("says the last step is its last step, without an empty checklist for a next one", () => {
    const decision = { post: "post-9", outcome: "Implemented", to: "implemented", by: ERIK, at: "2026-12-28T10:00:00.000Z", revision: 3, reason: "", answers: [] };
    renderWith(onPath(IMPLEMENTED, null), reviewOf("implemented", [], { decision }));
    const text = band().textContent;
    expect(text).toContain(`Implemented on 28 Dec by ${ERIK.name}, at version 3. This is its last step.`);
    expect(text).not.toContain("No further step along the path");
    expect(text).not.toContain("Nothing to check before it");
    // A delivery recorded without a note pins no reason.
    expect(text).not.toContain("The reason is pinned");
    expect(text).not.toContain("Nothing follows.");
    cleanup();
    renderWith(onPath(IMPLEMENTED, null), reviewOf("implemented", [], { decision: { ...decision, reason: "Shipped in 2.1." } }));
    expect(band().textContent).toContain("This is its last step. The reason is pinned on top of the discussion.");
  });

  it("names the delivery and the pinned acceptance reason when the delivery came without a note", () => {
    const followedBy = { outcome: "Implemented", to: "implemented", by: ERIK, at: "2026-12-28T10:00:00.000Z", revision: 3 };
    const decision = { post: "post-8", outcome: "Accepted", to: "accepted", by: ERIK, at: "2026-12-27T10:00:00.000Z", revision: 3, reason: "Comes in 0.5.", answers: [], followedBy };
    renderWith(onPath(IMPLEMENTED, null), reviewOf("implemented", [], { decision }));
    expect(band().textContent).toContain(`Implemented on 28 Dec by ${ERIK.name}, at version 3. This is its last step. The reason is pinned on top of the discussion.`);
  });

  it("closes positions on a delivery without a note without claiming a reason is pinned", () => {
    const decision = { post: "post-9", outcome: "Implemented", to: "implemented", by: ERIK, at: "2026-12-28T10:00:00.000Z", revision: 3, reason: "", answers: [] };
    renderWith(onPath(IMPLEMENTED, null), reviewOf("implemented", [], { decision, mayTakePosition: true }));
    const text = band().textContent;
    expect(text).toContain("Positions are closed");
    expect(text).toContain("It is decided; the decision is pinned on top of the discussion.");
    expect(text).not.toMatch(/reason is pinned/i);
    expect(i18n.t("band.positionsClosedHint", { lng: "de" })).toBe("Es ist entschieden; die Entscheidung ist oben in der Diskussion angeheftet.");
  });

  it("says it in German too", async () => {
    await changeLanguage("de");
    expect(i18n.t("band.lastStep", { state: "Umgesetzt", date: "28. Dez.", version: 3 })).toBe("Umgesetzt am 28. Dez., in Version 3. Das ist sein letzter Schritt.");
  });
});

describe("a proposal returned for revision", () => {
  it("offers nobody a position while it is back with its author", () => {
    for (const viewer of [ERIK, MARA]) {
      renderWith(at(RETURNED, REVIEW, { viewer, decider: ERIK }), reviewOf("returned", [], { mayTakePosition: true }));
      expect(band().textContent).not.toContain("Take a position");
      expect(band().textContent).toContain("Back with its author for revision");
      expect(band().textContent).toContain("Positions open again once it is back in review.");
      cleanup();
    }
  });

  it("still shows a position held from the review, so it can be changed", () => {
    renderWith(at(RETURNED, REVIEW, { viewer: MARA, decider: ERIK }), reviewOf("returned", [], { mayTakePosition: true, mine: { stance: "concern", carried: false, revision: 3 } }));
    expect(within(band()).getByRole("button", { name: /Change/ })).toBeTruthy();
  });

  it("asks its author for a new version first, and keeps sending it back one step away", () => {
    const review = reviewOf("returned", [TO_REVIEW], { authored: true, revisedInState: false });
    expect(nextStep(review, { current: "parked", next: "review" })).toEqual({ kind: "revise", move: TO_REVIEW });
    const open = renderWith(at(RETURNED, REVIEW, { viewer: MARA }), review);
    const main = primaries(band());
    expect(main.map((element) => element.textContent)).toEqual(["New version"]);
    expect(main[0]?.getAttribute("href")).toContain("/edit");
    expect(band().textContent).not.toContain("Start review");
    fireEvent.click(within(band()).getByRole("button", { name: "Send back to review…" }));
    expect(open).toHaveBeenLastCalledWith({ kind: "state", to: "review", only: true });
  });

  it("offers sending it back as the main step once a new version is out", () => {
    renderWith(at(RETURNED, REVIEW, { viewer: MARA }), reviewOf("returned", [TO_REVIEW], { authored: true, revisedInState: true }));
    expect(primaries(band()).map((element) => element.textContent)).toEqual(["Send back to review…"]);
  });

  it("names the step in German", async () => {
    await changeLanguage("de");
    expect(i18n.t("review.sendBack")).toBe("Zurück in die Prüfung geben…");
    expect(i18n.t("band.withAuthor")).toBe("Zur Überarbeitung beim Autor");
  });
});

describe("a position held, on a phone", () => {
  it("keeps the stance by name next to the button that changes it", () => {
    renderWith(at(REVIEW, ACCEPTED, { viewer: MARA, decider: ERIK }), reviewOf("review", [], { mayTakePosition: true, mine: { stance: "concern", carried: false, revision: 3 } }));
    const short = within(band()).getByTestId("mine-short");
    expect(short.textContent).toBe("Reservations");
    expect(short.className).toContain("sm:hidden");
    expect(short.className).not.toMatch(/(^|\s)hidden/);
    expect(short.nextElementSibling?.className).toContain("sm:flex");
    expect(short.parentElement?.textContent).toContain("Change");
  });

  it("names the stance in German as short as the button", () => {
    expect(i18n.t("review.stance_concern", { lng: "de" })).toBe("Vorbehalte");
    expect(i18n.t("review.change", { lng: "de" })).toBe("Ändern");
  });
});

describe("the German words for a concern that waits", () => {
  it("say what the raiser is waited on for", async () => {
    await changeLanguage("de");
    expect(i18n.t("review.waitingFor", { name: JONAS.name })).toBe(`wartet darauf, dass ${JONAS.name} das Bedenken auflöst`);
  });

  it("use one verb for resolving a concern, from the waiting line to the mark it leaves", async () => {
    await changeLanguage("de");
    const words = {
      answered: i18n.t("band.answeredShort", { count: 2 }),
      resolvedIn: i18n.t("discussion.resolvedIn", { version: 3 }),
      waitingForYou: i18n.t("review.waitingForYou"),
      resolve: i18n.t("review.resolve"),
      resolveTitle: i18n.t("review.resolveTitle"),
      resolveBody: i18n.t("review.resolveBody", { version: 3 }),
    };
    expect(words).toEqual({
      answered: "2 beantwortet, noch nicht aufgelöst",
      resolvedIn: "Aufgelöst in v3",
      waitingForYou: "lös es auf, wenn das dein Bedenken klärt",
      resolve: "Auflösen",
      resolveTitle: "Dein Bedenken auflösen",
      resolveBody: "Sag, was es aufgelöst hat. Version 3 wird dazu vermerkt.",
    });
    for (const text of Object.values(words)) expect(text).not.toMatch(/erledig|geklärt/i);
  });
});

describe("a position set on an older version", () => {
  const carried = (stance: "support" | "concern" | "objection"): Partial<ProposalPageData> => ({
    proposal: { ...base.proposal, version: 3 },
    checklist: stance === "objection" ? [{ key: "noObjections", status: "open", people: [JONAS], count: 1 }] : [],
    positions: { support: [], concern: [], objection: [], [stance]: [JONAS], carried: { [JONAS.id]: 1 } },
  });

  it("names the version it was set on in its holder's band, not the version shown", () => {
    renderWith(
      at(REVIEW, ACCEPTED, { viewer: JONAS, ...carried("objection") }),
      reviewOf("review", [], { mayTakePosition: true, mine: { stance: "objection", carried: true, revision: 1 } }),
    );
    expect(band().textContent).toContain("set on version 1");
    expect(band().textContent).not.toContain("set on version 3");
  });

  it("is marked with its version for everyone who reads the checklist and the counts, the decider too", () => {
    for (const viewer of [ERIK, MARA, null]) {
      renderWith(at(REVIEW, ACCEPTED, { viewer, decider: ERIK, ...carried("objection") }), reviewOf("review", []));
      expect(band().textContent).toContain(`1 objection held by ${JONAS.name} (set on version 1)`);
      expect(within(band()).getAllByText(`${JONAS.name} objected to version 1`).length).toBeGreaterThan(0);
      cleanup();
    }
  });

  it("says so for support and reservations too, and not at all for a position set on the version shown", () => {
    renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, ...carried("concern") }), reviewOf("review", []));
    expect(within(band()).getAllByText(`${JONAS.name} had reservations about version 1`).length).toBeGreaterThan(0);
    cleanup();
    renderWith(at(REVIEW, ACCEPTED, { viewer: ERIK, ...carried("support") }), reviewOf("review", []));
    expect(within(band()).getAllByText(`${JONAS.name} supported version 1`).length).toBeGreaterThan(0);
    cleanup();
    const fresh = carried("objection");
    renderWith(
      at(REVIEW, ACCEPTED, { viewer: ERIK, ...fresh, positions: { support: [], concern: [], objection: [JONAS], carried: {} } }),
      reviewOf("review", []),
    );
    expect(band().textContent).toContain(`1 objection held by ${JONAS.name}`);
    expect(band().textContent).not.toContain("version 1");
  });

  it("is marked in the decide dialog beside the answer to it", () => {
    renderWith(
      at(REVIEW, ACCEPTED, { viewer: ERIK, decider: ERIK, ...carried("objection") }),
      reviewOf("review", [ACCEPT, REJECT], { answers: true, held: [{ person: JONAS, stance: "objection", carriedFrom: 1 }] }),
      <DecideDialog to={null} onClose={() => undefined} />,
    );
    expect(screen.getByRole("dialog").textContent).toContain(`To ${JONAS.name}'s objection · set on version 1`);
  });

  it("is what the position dialog promises: it stays on later versions until changed, in both languages", async () => {
    expect(i18n.t("review.positionBody", { version: 2, number: "GLA-0003" })).toContain("also on later versions");
    expect(i18n.t("review.positionBody", { version: 2, number: "GLA-0003" })).not.toContain("asks again");
    await changeLanguage("de");
    expect(i18n.t("review.positionBody", { version: 2, number: "GLA-0003" })).toContain("auch bei späteren Versionen");
    expect(i18n.t("review.setOn", { version: 1 })).toBe("auf Version 1 bezogen");
  });
});
