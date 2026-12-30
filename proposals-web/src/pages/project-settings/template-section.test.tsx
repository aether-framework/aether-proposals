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

import { fireEvent, render, screen, within } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { describe, expect, it, vi } from "vitest";

import type { FullTemplateVersion, SettingsClient, TemplateImpact } from "@/api/settings-client.ts";
import { TEMPLATE, fakeClient, refused } from "@/pages/project-settings/settings-fakes.ts";
import type { TemplateWork } from "@/pages/project-settings/settings-page.tsx";
import { draftOf } from "@/pages/project-settings/template-model.ts";
import { TemplateSection, type TemplateSectionProps } from "@/pages/project-settings/template-section.tsx";
import "@/i18n/i18n.ts";

const VERSION: FullTemplateVersion = { version: 3, definition: TEMPLATE };

/** What the server answers for a harmless change. */
const IMPACT: TemplateImpact = {
  currentVersion: 3,
  nextVersion: 4,
  stale: false,
  problems: [],
  rules: [],
  proposals: 5,
  stateMoves: [{ from: "review", to: "discussion", proposals: 2 }],
  blockedStates: [],
  invalidatedFields: [],
  invalidatedProposals: [],
  retirements: [],
  publishable: true,
};

/**
 * Holds the template being edited the way the settings page does.
 *
 * @param props - the client, the part and what to call after publishing
 * @returns the section
 */
function Harness({ client, part, onPublished }: { readonly client: SettingsClient; readonly part: TemplateSectionProps["part"]; readonly onPublished: (version: FullTemplateVersion) => void }): ReactElement {
  const [work, setWork] = useState<TemplateWork>({ published: VERSION, draft: draftOf(TEMPLATE) });
  return (
    <TemplateSection
      client={client}
      project="xini"
      part={part}
      work={work}
      numbering="XIP-0004"
      error={null}
      onDraft={(draft) => setWork({ ...work, draft })}
      onPublished={(version) => {
        setWork({ published: version, draft: draftOf(version.definition) });
        onPublished(version);
      }}
      onReload={vi.fn()}
    />
  );
}

describe("the template's steps", () => {
  it("reads as a flow: each step with where it moves next and who moves it", () => {
    render(<Harness client={fakeClient()} part="flow" onPublished={vi.fn()} />);

    const fromReview = screen.getByRole("list", { name: "Moves from Review" });
    expect(fromReview.textContent).toContain("to Accepted");
    expect(screen.getAllByRole("button", { name: "Decider", pressed: true }).length).toBeGreaterThan(0);
    // A step without moves is an end, whether it decided, delivered or closed: never called a decision.
    expect(screen.getAllByText("An end: proposals stop here unless you add a move.").length).toBeGreaterThan(0);
    expect(screen.queryByText(/A decision:/u)).toBeNull();
  });

  it("speaks in words a first-time owner knows and keeps technical names folded away", () => {
    render(<Harness client={fakeClient()} part="flow" onPublished={vi.fn()} />);

    expect(screen.queryByText("Key")).toBeNull();
    expect(screen.queryByText("Kind")).toBeNull();
    expect(screen.queryByText(/\(decision\)/u)).toBeNull();
    const meanings = screen.getAllByLabelText("What this step means") as HTMLSelectElement[];
    expect(meanings.slice(0, 3).map((select) => select.selectedOptions[0]?.textContent)).toEqual(["Being written", "Under discussion", "Decided: yes"]);
    expect(screen.getByText("Technical name: review").closest("details")?.open).toBe(false);
    expect(screen.getByRole("list", { name: "Main path" }).textContent).toBe("DraftReviewAccepted");
  });

  it("offers the least time under discussion only on a move out of a discussion step", () => {
    render(<Harness client={fakeClient()} part="flow" onPublished={vi.fn()} />);

    const fromDraft = screen.getByRole("list", { name: "Moves from Draft" });
    const fromReview = screen.getByRole("list", { name: "Moves from Review" });
    expect(within(fromDraft).queryByLabelText("Days under discussion at least")).toBeNull();
    expect(within(fromReview).getByLabelText("Days under discussion at least")).toBeDefined();
  });

  it("opens the technical name by itself once a rename makes it matter", () => {
    render(<Harness client={fakeClient()} part="flow" onPublished={vi.fn()} />);

    fireEvent.change(screen.getAllByLabelText("Technical name")[1] as HTMLElement, { target: { value: "Discussion Now" } });
    const disclosure = screen.getByText("Technical name: discussion-now").closest("details");
    expect(disclosure?.open).toBe(true);
    expect(within(disclosure as HTMLElement).getByText("Renamed from review. Proposals in this step move along.")).toBeDefined();
  });

  it("adds a move, shows what a step rename does to proposals, then publishes", async () => {
    const impact = vi.fn(() => Promise.resolve(IMPACT));
    const publish = vi.fn(() => Promise.resolve({ version: 4, definition: TEMPLATE }));
    const onPublished = vi.fn();
    render(<Harness client={fakeClient({ impact, publish })} part="flow" onPublished={onPublished} />);

    fireEvent.change(screen.getByLabelText("Add a move from Draft to"), { target: { value: "accepted" } });
    fireEvent.click(screen.getAllByRole("button", { name: "Add the move" })[0] as HTMLElement);
    expect(screen.getByRole("list", { name: "Moves from Draft" }).textContent).toContain("to Accepted");
    fireEvent.change(screen.getAllByLabelText("Technical name")[1] as HTMLElement, { target: { value: "discussion" } });
    expect(screen.getByText("Changed since version 3. Nothing applies until you publish.")).toBeDefined();
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));

    await screen.findByText("2 proposals stay in Review; the step's technical name becomes discussion.");
    expect(screen.getByText("New move Draft → Accepted, made by: Decider.")).toBeDefined();
    const [, , definition, changes] = impact.mock.calls[0] as unknown as [string, number, typeof TEMPLATE, unknown];
    expect(changes).toEqual([{ kind: "rename-state", from: "review", to: "discussion" }]);
    expect(definition.transitions.some((move) => move.from === "draft" && move.to === "accepted")).toBe(true);
    fireEvent.click(screen.getByRole("button", { name: "Publish version 4" }));

    await screen.findByText("Version 4 is published.");
    expect(publish).toHaveBeenCalledWith("xini", 3, definition, changes);
    expect(onPublished).toHaveBeenCalled();
  });

  it("tells a shorter review in days and names the proposals that need not wait any longer", async () => {
    const impact = vi.fn(() =>
      Promise.resolve({ ...IMPACT, stateMoves: [], reviewChanges: [{ from: "review", to: "accepted", before: 0, after: 14, readyNow: [] }, { from: "review", to: "accepted", before: 14, after: 0, readyNow: ["GLA-0001"] }] }),
    );
    render(<Harness client={fakeClient({ impact })} part="flow" onPublished={vi.fn()} />);

    fireEvent.change(within(screen.getByRole("list", { name: "Moves from Review" })).getAllByLabelText("Days under discussion at least")[0] as HTMLElement, {
      target: { value: "14" },
    });
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));

    expect(await screen.findByText("Minimum review before Review → Accepted: 14 → 0 days. GLA-0001 no longer waits for the review time.")).toBeDefined();
    expect(screen.getByText("Minimum review before Review → Accepted: 0 → 14 days.")).toBeDefined();
    // Only the days changed, so no vague line about checks stands beside the exact one.
    expect(screen.queryByText(/The checks before/u)).toBeNull();
  });

  it("names what still holds a proposal the review time no longer holds, and never calls it ready", async () => {
    const impact = vi.fn(() =>
      Promise.resolve({
        ...IMPACT,
        stateMoves: [],
        reviewChanges: [
          {
            from: "review",
            to: "accepted",
            before: 14,
            after: 0,
            readyNow: ["GLA-0001", "GLA-0002"],
            held: [{ proposal: "GLA-0001", openObjections: 1, missing: ["Motivation"] }],
          },
        ],
      }),
    );
    render(<Harness client={fakeClient({ impact })} part="flow" onPublished={vi.fn()} />);

    fireEvent.change(within(screen.getByRole("list", { name: "Moves from Review" })).getAllByLabelText("Days under discussion at least")[0] as HTMLElement, {
      target: { value: "14" },
    });
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));

    expect(
      await screen.findByText(
        "Minimum review before Review → Accepted: 14 → 0 days. GLA-0001 and GLA-0002 no longer wait for the review time. GLA-0001 still waits for 1 open objection and the empty part Motivation.",
      ),
    ).toBeDefined();
    expect(screen.queryByText(/right away/u)).toBeNull();
  });

  it("does not publish what the server would refuse and says why", async () => {
    const impact = vi.fn(() => Promise.resolve({ ...IMPACT, stateMoves: [], publishable: false, problems: ["state review still holds 2 proposals"], blockedStates: [{ from: "review", to: null, proposals: 2 }] }));
    const publish = vi.fn();
    render(<Harness client={fakeClient({ impact, publish })} part="flow" onPublished={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "Remove Review" }));
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));

    await screen.findByText("state review still holds 2 proposals");
    expect(screen.getByText(/2 proposals are still in Review, which you removed/u)).toBeDefined();
    expect((screen.getByRole("button", { name: "Publish version 4" }) as HTMLButtonElement).disabled).toBe(true);
    expect(publish).not.toHaveBeenCalled();
  });

  it("brings a removed section back when one of the same title is added, so publishing retires nothing it keeps", async () => {
    const impact = vi.fn(() => Promise.resolve({ ...IMPACT, stateMoves: [] }));
    render(<Harness client={fakeClient({ impact })} part="sections" onPublished={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "Remove Design" }));
    expect(screen.getByRole("button", { name: "Restore" })).toBeDefined();
    fireEvent.change(screen.getByLabelText("Add a section"), { target: { value: " design " } });
    fireEvent.click(screen.getByRole("button", { name: "Add a section" }));

    expect(screen.queryByRole("button", { name: "Restore" })).toBeNull();
    expect(screen.getAllByDisplayValue("design")).toHaveLength(2);
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));
    await screen.findByRole("button", { name: "Publish version 4" });
    const [, , definition, changes] = impact.mock.calls[0] as unknown as [string, number, typeof TEMPLATE, unknown];
    expect(changes).toEqual([]);
    expect(definition.sections.map((section) => section.key)).toEqual(["motivation", "design"]);
  });

  it("never retires a section whose technical name a new section takes over", async () => {
    const impact = vi.fn(() => Promise.resolve({ ...IMPACT, stateMoves: [] }));
    render(<Harness client={fakeClient({ impact })} part="sections" onPublished={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "Remove Design" }));
    fireEvent.change(screen.getByLabelText("Add a section"), { target: { value: "Entwurf" } });
    fireEvent.click(screen.getByRole("button", { name: "Add a section" }));
    expect(screen.getByRole("button", { name: "Restore" })).toBeDefined();
    const keys = screen.getAllByLabelText("Technical name");
    fireEvent.change(keys[keys.length - 1] as HTMLElement, { target: { value: "design" } });

    expect(screen.queryByRole("button", { name: "Restore" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));
    await screen.findByRole("button", { name: "Publish version 4" });
    const [, , , changes] = impact.mock.calls[0] as unknown as [string, number, typeof TEMPLATE, unknown];
    expect(changes).toEqual([]);
  });

  it("adds a genuinely new section as new and still retires a removed one", async () => {
    const impact = vi.fn(() => Promise.resolve({ ...IMPACT, stateMoves: [] }));
    render(<Harness client={fakeClient({ impact })} part="sections" onPublished={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "Remove Design" }));
    fireEvent.change(screen.getByLabelText("Add a section"), { target: { value: "Risks" } });
    fireEvent.click(screen.getByRole("button", { name: "Add a section" }));
    expect(screen.getByRole("button", { name: "Restore" })).toBeDefined();
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));
    await screen.findByRole("button", { name: "Publish version 4" });
    const [, , definition, changes] = impact.mock.calls[0] as unknown as [string, number, typeof TEMPLATE, unknown];
    expect(changes).toEqual([{ kind: "retire-section", from: "design", to: null }]);
    expect(definition.sections.map((section) => section.key)).toEqual(["motivation", "risks"]);
  });

  it("brings a removed step back with its moves when a step of the same name is added", async () => {
    const impact = vi.fn(() => Promise.resolve({ ...IMPACT, stateMoves: [] }));
    render(<Harness client={fakeClient({ impact })} part="flow" onPublished={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "Remove Review" }));
    fireEvent.change(screen.getByLabelText("Name of a new step"), { target: { value: "Review" } });
    fireEvent.click(screen.getByRole("button", { name: "Add a step" }));

    expect(screen.queryByRole("button", { name: "Restore" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));
    await screen.findByRole("button", { name: "Publish version 4" });
    const [, , definition, changes] = impact.mock.calls[0] as unknown as [string, number, typeof TEMPLATE, unknown];
    expect(changes).toEqual([]);
    expect(definition.transitions.map((move) => `${move.from}>${move.to}`).sort()).toEqual(["draft>review", "review>accepted"]);
  });

  it("keeps the edits when publishing fails", async () => {
    const impact = vi.fn(() => Promise.resolve(IMPACT));
    const publish = vi.fn(() => Promise.reject(refused("the template changed meanwhile")));
    render(<Harness client={fakeClient({ impact, publish })} part="sections" onPublished={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "Remove Design" }));
    fireEvent.click(screen.getByRole("button", { name: "See what changes" }));
    fireEvent.click(await screen.findByRole("button", { name: "Publish version 4" }));

    expect((await screen.findByRole("alert")).textContent).toContain("the template changed meanwhile");
    expect(screen.queryByDisplayValue("Design")).toBeNull();
    expect(screen.getByRole("button", { name: "Restore" })).toBeDefined();
  });
});
