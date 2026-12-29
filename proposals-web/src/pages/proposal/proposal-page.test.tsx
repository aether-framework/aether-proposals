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
 * Tests of the proposal page: the one lime action per role, the links between the text and the discussion, the outline,
 * the reply without a server, and the accept dialog.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { changeLanguage } from "@/i18n/i18n.ts";
import { demoProposalSource, ERIK, MARA } from "@/pages/proposal/demo/demo-source.ts";
import { ProposalPage } from "@/pages/proposal/proposal-page.tsx";
import type { ProposalSource } from "@/pages/proposal/proposal-source.ts";

/** Every element scrolled into view, in order. */
let scrolled: Element[] = [];

beforeEach(async () => {
  scrolled = [];
  Element.prototype.scrollIntoView = vi.fn(function (this: Element) {
    scrolled.push(this);
  });
  await changeLanguage("en");
});

afterEach(() => {
  cleanup();
});

/**
 * Renders the demo proposal for a person and waits for its text.
 *
 * @param viewerId - the person looking
 * @returns the person switch's spy
 */
async function renderPage(viewerId: string = ERIK.id): Promise<ReturnType<typeof vi.fn>> {
  const onViewerChange = vi.fn();
  render(<ProposalPage source={demoProposalSource} project="XINI" number="XIP-0004" viewerId={viewerId} onViewerChange={onViewerChange} />);
  await screen.findByRole("heading", { level: 1, name: "Attributes" });
  return onViewerChange;
}

/**
 * Finds the filled lime buttons on the page.
 *
 * @returns the primary buttons
 */
function limeButtons(): HTMLElement[] {
  return screen.getAllByRole("button").filter((button) => button.dataset["variant"] === "primary");
}

describe("the primary action", () => {
  it("is Accept… in the band for the decider, with Post as a secondary", async () => {
    await renderPage(ERIK.id);
    const lime = limeButtons();
    expect(lime).toHaveLength(1);
    expect(lime[0]?.textContent).toBe("Accept…");
    expect(within(screen.getByRole("region", { name: "Decision" })).getByRole("button", { name: "Accept…" })).toBe(lime[0]);
    expect(screen.getByRole("button", { name: "Post" }).dataset["variant"]).toBe("secondary");
  });

  it("is Post for everyone else, and the band names who decides", async () => {
    await renderPage(MARA.id);
    const lime = limeButtons();
    expect(lime).toHaveLength(1);
    expect(lime[0]?.textContent).toBe("Post");
    expect(screen.queryByRole("button", { name: "Accept…" })).toBeNull();
    expect(screen.getByText("Erik Pförtner decides")).toBeTruthy();
  });

  it("stays one per role in German", async () => {
    await changeLanguage("de");
    await renderPage(ERIK.id);
    expect(limeButtons().map((button) => button.textContent)).toEqual(["Annehmen…"]);
    cleanup();
    await renderPage(MARA.id);
    expect(limeButtons().map((button) => button.textContent)).toEqual(["Senden"]);
  });
});

describe("the way in by keyboard", () => {
  it("starts with a link that skips the outline and the bars and lands in the text", async () => {
    await renderPage(ERIK.id);
    const focusable = [...document.querySelectorAll<HTMLElement>("a[href], button, input, textarea, [tabindex='0']")];
    const skip = screen.getByRole("link", { name: "Skip to the text" });
    expect(focusable[0]).toBe(skip);
    fireEvent.click(skip);
    const text = document.getElementById("pane-text");
    expect(text?.contains(document.activeElement)).toBe(true);
    expect(document.activeElement?.getAttribute("tabindex")).toBe("-1");
  });

  it("shows the text first when the discussion tab was open", async () => {
    await renderPage(MARA.id);
    fireEvent.click(screen.getByRole("tab", { name: "Discussion" }));
    fireEvent.click(screen.getByRole("link", { name: "Skip to the text" }));
    expect(screen.getByRole("tab", { name: "Text" }).getAttribute("aria-selected")).toBe("true");
    expect(document.getElementById("pane-text")?.contains(document.activeElement)).toBe(true);
  });

  it("names the link in German", async () => {
    await changeLanguage("de");
    await renderPage(MARA.id);
    expect(screen.getByRole("link", { name: "Zum Text springen" })).toBeTruthy();
  });
});

describe("the links between the text and the discussion", () => {
  it("opens with the open concern's passage washed", async () => {
    await renderPage();
    expect(document.getElementById("passage-unknown-error")?.hasAttribute("data-active")).toBe(true);
  });

  it("shows a post's passage in the text when its quote is clicked, and moves the wash there", async () => {
    await renderPage();
    const post = document.getElementById("post-tomas-line");
    expect(post).not.toBeNull();
    const quote = within(post as HTMLElement).getByRole("link");
    fireEvent.click(quote);
    const passage = document.getElementById("passage-one-per-line");
    expect(passage?.hasAttribute("data-active")).toBe(true);
    expect(passage?.closest("article")?.getAttribute("aria-label")).toBe("Proposal text");
    expect(document.getElementById("passage-unknown-error")?.hasAttribute("data-active")).toBe(false);
    expect(scrolled.at(-1)).toBe(passage);
    expect(document.activeElement).toBe(passage);
    expect(quote.hasAttribute("data-active")).toBe(true);
    expect([...document.querySelectorAll("article[data-active]")].map((article) => article.id)).toEqual(["post-tomas-line"]);
  });

  it("shows the post that quotes a passage when the passage is clicked", async () => {
    await renderPage();
    const passage = document.getElementById("passage-modifier-slot");
    expect(passage?.tagName).toBe("A");
    fireEvent.click(passage as HTMLElement);
    const post = document.getElementById("post-priya-slot");
    expect(post?.hasAttribute("data-active")).toBe(true);
    expect(passage?.hasAttribute("data-active")).toBe(true);
    expect(scrolled.at(-1)).toBe(post);
    expect(document.activeElement).toBe(post);
    fireEvent.click(within(document.getElementById("post-mara-order") as HTMLElement).getByRole("link"));
    expect([...document.querySelectorAll("article[data-active]")].map((article) => article.id)).toEqual(["post-mara-order"]);
  });

  it("underlines every quoted passage in the text exactly once", async () => {
    await renderPage();
    for (const id of ["passage-inner", "passage-one-per-line", "passage-unknown-error", "passage-modifier-slot", "passage-comment-habit"]) {
      expect(document.querySelectorAll(`#${id}`)).toHaveLength(1);
    }
    expect(screen.queryByRole("note")).toBeNull();
  });
});

describe("the outline", () => {
  it("lists every section of the text in order", async () => {
    await renderPage();
    const outline = screen.getAllByRole("navigation", { name: "Sections" })[0] as HTMLElement;
    const headings = [...document.querySelectorAll("article h2")].map((heading) => heading.textContent);
    const titles = within(outline)
      .getAllByRole("link")
      .map((link) => link.children[1]?.textContent);
    expect(titles).toEqual(headings);
  });

  it("jumps to a section on click and marks it as the current place", async () => {
    await renderPage();
    const outline = screen.getAllByRole("navigation", { name: "Sections" })[0] as HTMLElement;
    const design = within(outline).getByRole("link", { name: /Design/ });
    fireEvent.click(design);
    const heading = document.getElementById("design");
    expect(heading?.tagName).toBe("H2");
    expect(scrolled.at(-1)).toBe(heading);
    expect(document.activeElement).toBe(heading);
    expect(design.getAttribute("aria-current")).toBe("location");
    expect(within(outline).getAllByRole("link").filter((link) => link.hasAttribute("aria-current"))).toEqual([design]);
  });
});

describe("the discussion", () => {
  it("marks where the posts since the last visit start", async () => {
    await renderPage(ERIK.id);
    const line = screen.getByRole("separator");
    expect(line.textContent).toBe("3 new since your last visit");
    expect(line.parentElement?.querySelector("article")?.id).toBe("post-jonas-error");
  });

  it("keeps a reply and says it is not sent while there is no server", async () => {
    await renderPage(MARA.id);
    const field = screen.getByRole("textbox", { name: "Your reply" });
    fireEvent.change(field, { target: { value: "Agreed." } });
    fireEvent.click(screen.getByRole("button", { name: "Post" }));
    expect((field as HTMLTextAreaElement).value).toBe("Agreed.");
    expect(document.querySelector("[aria-live]")?.textContent).toMatch(/nothing is sent/);
  });

  it("gives a reader of the project the reason instead of a reply field", async () => {
    const reader: ProposalSource = {
      ...demoProposalSource,
      load: async (project, number, viewer) => ({ ...(await demoProposalSource.load(project, number, viewer)), replying: "reader" }),
    };
    render(<ProposalPage source={reader} project="XINI" number="XIP-0004" viewerId={MARA.id} onViewerChange={vi.fn()} />);
    await screen.findByRole("heading", { level: 1, name: "Attributes" });
    expect(screen.queryByRole("textbox", { name: "Your reply" })).toBeNull();
    expect(screen.getByText(/added to this project as a reader/)).toBeTruthy();
  });
});

describe("the accept dialog", () => {
  it("asks for a reason and closes without claiming success", async () => {
    await renderPage(ERIK.id);
    fireEvent.click(screen.getByRole("button", { name: "Accept…" }));
    const dialog = screen.getByRole("dialog", { name: "Accept XIP-0004" });
    const confirm = within(dialog).getByRole("button", { name: "Accept" });
    expect((confirm as HTMLButtonElement).disabled).toBe(true);
    expect(limeButtons()).toContain(confirm);
    fireEvent.change(within(dialog).getByRole("textbox"), { target: { value: "The concern is settled in v3." } });
    expect((confirm as HTMLButtonElement).disabled).toBe(false);
    await act(async () => {
      fireEvent.click(confirm);
    });
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(screen.queryByRole("status")).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });
});

describe("the breadcrumb", () => {
  it("starts with the way back to all projects", async () => {
    await renderPage();
    const crumbs = screen.getByRole("navigation", { name: "Breadcrumb" });
    expect(within(crumbs).getByRole("link", { name: "All projects" }).getAttribute("href")).toBe("/projects");
  });
});

describe("loading", () => {
  it("offers a retry when the source fails, and shows the page once it answers", async () => {
    let fail = true;
    const source: ProposalSource = {
      ...demoProposalSource,
      load: (project, number, viewer) => (fail ? Promise.reject(new Error("down")) : demoProposalSource.load(project, number, viewer)),
    };
    render(<ProposalPage source={source} project="XINI" number="XIP-0004" viewerId={ERIK.id} onViewerChange={() => undefined} />);
    const retry = await screen.findByRole("button", { name: "Try again" });
    fail = false;
    fireEvent.click(retry);
    expect(await screen.findByRole("heading", { level: 1, name: "Attributes" })).toBeTruthy();
  });
});
