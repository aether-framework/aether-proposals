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
 * Tests of the split between text and discussion on the proposal page: the splitter's keys and drag, folding to the
 * rail, the stored arrangement, and every way of showing a post opening a folded discussion.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { changeLanguage } from "@/i18n/i18n.ts";
import { demoProposalSource, ERIK } from "@/pages/proposal/demo/demo-source.ts";
import { ProposalPage } from "@/pages/proposal/proposal-page.tsx";
import { SPLIT_STORAGE_KEY } from "@/pages/proposal/split/split-layout.ts";
import { SIDE_BY_SIDE_QUERY } from "@/pages/proposal/split/use-discussion-split.ts";

/** Every element scrolled into view, in order. */
let scrolled: Element[] = [];

/** The width the page's grid reports, in CSS pixels. */
let gridWidth = 1400;

/** Whether the window is wide enough for text and discussion side by side. */
let wide = true;

beforeEach(async () => {
  scrolled = [];
  gridWidth = 1400;
  wide = true;
  window.localStorage.clear();
  window.history.replaceState(null, "", "/");
  Element.prototype.scrollIntoView = vi.fn(function (this: Element) {
    scrolled.push(this);
  });
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockImplementation(function (this: HTMLElement) {
    return this.classList.contains("grid") ? gridWidth : 0;
  });
  vi.spyOn(window, "matchMedia").mockImplementation(
    (query: string) =>
      ({
        matches: query === SIDE_BY_SIDE_QUERY && wide,
        media: query,
        onchange: null,
        addEventListener: () => undefined,
        removeEventListener: () => undefined,
        addListener: () => undefined,
        removeListener: () => undefined,
        dispatchEvent: () => false,
      }) as MediaQueryList,
  );
  await changeLanguage("en");
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/**
 * Renders the demo proposal and waits until its text is there.
 *
 * @returns nothing; the page is in the document
 */
async function renderPage(): Promise<void> {
  render(<ProposalPage source={demoProposalSource} project="XINI" number="XIP-0004" viewerId={ERIK.id} onViewerChange={vi.fn()} />);
  await screen.findByRole("heading", { level: 1, name: "Attributes" });
}

/**
 * Finds the splitter.
 *
 * @returns the splitter
 */
function splitter(): HTMLElement {
  return screen.getByRole("separator", { name: "Width of the discussion" });
}

/**
 * Reads the splitter's value, the discussion's share of the space in percent.
 *
 * @returns the value
 */
function share(): number {
  return Number(splitter().getAttribute("aria-valuenow"));
}

/**
 * Reads the stored split.
 *
 * @returns the stored value, parsed
 */
function stored(): unknown {
  return JSON.parse(window.localStorage.getItem(SPLIT_STORAGE_KEY) ?? "null");
}

/**
 * Tells whether the discussion pane is folded away in the wide layout.
 *
 * @returns whether it is folded
 */
function folded(): boolean {
  return document.getElementById("pane-discussion")?.classList.contains("lg:hidden") ?? false;
}

/**
 * Finds the rail of the folded discussion, if it is there.
 *
 * @returns the rail's button, or `null`
 */
function rail(): HTMLElement | null {
  return screen.queryByRole("button", { name: /^Show the discussion/ });
}

/**
 * Changes the grid's width and lets the page see it, as a window resize does.
 *
 * @param width - the new width in CSS pixels
 */
function resizeTo(width: number): void {
  gridWidth = width;
  act(() => {
    window.dispatchEvent(new Event("resize"));
  });
}

/**
 * Lets pending animation frames run.
 *
 * @returns when they have run
 */
async function nextFrame(): Promise<void> {
  await act(async () => {
    await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
  });
}

describe("the splitter", () => {
  it("is a focusable separator for the discussion with its limits", async () => {
    await renderPage();
    const element = splitter();
    expect(element.tabIndex).toBe(0);
    expect(element.getAttribute("aria-controls")).toBe("pane-discussion");
    expect(element.getAttribute("aria-orientation")).toBe("vertical");
    // 1400 px of space: the discussion may take 320 to 824 px and starts at 1 part to the text's 1.12, 660 px.
    expect(element.getAttribute("aria-valuemin")).toBe("0");
    expect(element.getAttribute("aria-valuemax")).toBe("59");
    expect(share()).toBe(47);
    expect(element.getAttribute("aria-valuetext")).toBe("Discussion takes 47 percent");
  });

  it("moves 2rem per arrow key, stops at the limits, and goes to them with Home and End", async () => {
    await renderPage();
    const element = splitter();
    fireEvent.keyDown(element, { key: "ArrowLeft" });
    expect(share()).toBe(49);
    expect(stored()).toEqual({ width: 692, collapsed: false });
    fireEvent.keyDown(element, { key: "ArrowRight" });
    fireEvent.keyDown(element, { key: "ArrowRight" });
    expect(stored()).toEqual({ width: 628, collapsed: false });
    fireEvent.keyDown(element, { key: "End" });
    expect(stored()).toEqual({ width: 824, collapsed: false });
    fireEvent.keyDown(element, { key: "ArrowLeft" });
    expect(stored()).toEqual({ width: 824, collapsed: false });
    expect(share()).toBe(59);
    fireEvent.keyDown(element, { key: "Home" });
    fireEvent.keyDown(element, { key: "ArrowRight" });
    expect(stored()).toEqual({ width: 320, collapsed: false });
    expect(share()).toBe(23);
  });

  it("folds the discussion with Enter and opens it again at the same width, keeping the focus", async () => {
    await renderPage();
    const element = splitter();
    fireEvent.keyDown(element, { key: "ArrowLeft" });
    element.focus();
    fireEvent.keyDown(element, { key: "Enter" });
    expect(folded()).toBe(true);
    expect(share()).toBe(0);
    expect(splitter().getAttribute("aria-valuetext")).toBe("Discussion collapsed");
    expect(stored()).toEqual({ width: 692, collapsed: true });
    expect(document.activeElement).toBe(splitter());
    fireEvent.keyDown(splitter(), { key: "Enter" });
    expect(folded()).toBe(false);
    expect(share()).toBe(49);
    expect(stored()).toEqual({ width: 692, collapsed: false });
  });

  it("follows a dragging pointer once per frame and keeps the width when it lets go", async () => {
    await renderPage();
    const element = splitter();
    fireEvent.pointerDown(element, { pointerId: 1, pointerType: "pen", button: 0, clientX: 800 });
    fireEvent.pointerMove(element, { pointerId: 1, pointerType: "pen", clientX: 760 });
    fireEvent.pointerMove(element, { pointerId: 1, pointerType: "pen", clientX: 700 });
    expect(share()).toBe(47);
    await nextFrame();
    // 100 px to the left: the discussion grows from 660 to 760 px, shown but not yet kept.
    expect(share()).toBe(54);
    expect(element.hasAttribute("data-dragging")).toBe(true);
    expect(stored()).toBeNull();
    fireEvent.pointerUp(element, { pointerId: 1, pointerType: "pen", clientX: 700 });
    expect(stored()).toEqual({ width: 760, collapsed: false });
    expect(element.hasAttribute("data-dragging")).toBe(false);
  });

  it("keeps a drag within the limits", async () => {
    await renderPage();
    const element = splitter();
    fireEvent.pointerDown(element, { pointerId: 2, pointerType: "touch", button: 0, clientX: 800 });
    fireEvent.pointerMove(element, { pointerId: 2, pointerType: "touch", clientX: 1390 });
    await nextFrame();
    fireEvent.pointerUp(element, { pointerId: 2, pointerType: "touch", clientX: 1390 });
    expect(stored()).toEqual({ width: 320, collapsed: false });
  });

  it("ignores a press that does not move and a canceled drag", async () => {
    await renderPage();
    const element = splitter();
    fireEvent.pointerDown(element, { pointerId: 3, pointerType: "mouse", button: 0, clientX: 800 });
    fireEvent.pointerUp(element, { pointerId: 3, pointerType: "mouse", button: 0, clientX: 801 });
    fireEvent.pointerDown(element, { pointerId: 4, pointerType: "mouse", button: 0, clientX: 800 });
    fireEvent.pointerMove(element, { pointerId: 4, pointerType: "mouse", clientX: 600 });
    await nextFrame();
    fireEvent.pointerCancel(element, { pointerId: 4, pointerType: "mouse", clientX: 600 });
    expect(share()).toBe(47);
    expect(stored()).toBeNull();
  });

  it("gives back the default width on a double click", async () => {
    await renderPage();
    fireEvent.keyDown(splitter(), { key: "End" });
    fireEvent.doubleClick(splitter());
    expect(share()).toBe(47);
    expect(stored()).toEqual({ width: null, collapsed: false });
  });

  it("narrows the discussion when the window shrinks and gives the chosen width back when it grows", async () => {
    await renderPage();
    fireEvent.keyDown(splitter(), { key: "End" });
    resizeTo(1000);
    // 1000 px of space leaves the text its 576 px only with 424 px of discussion.
    expect(share()).toBe(42);
    expect(splitter().getAttribute("aria-valuemax")).toBe("42");
    resizeTo(1400);
    expect(share()).toBe(59);
    expect(stored()).toEqual({ width: 824, collapsed: false });
  });

  it("is not there where the panes are tabs", async () => {
    wide = false;
    await renderPage();
    expect(screen.queryByRole("separator", { name: "Width of the discussion" })).toBeNull();
    expect(screen.getByRole("tablist")).toBeTruthy();
  });
});

describe("folding the discussion", () => {
  it("leaves a rail with the open concerns and the new posts", async () => {
    await renderPage();
    fireEvent.click(screen.getByRole("button", { name: "Collapse the discussion" }));
    expect(folded()).toBe(true);
    const button = rail();
    expect(button?.getAttribute("aria-label")).toBe("Show the discussion · 1 open concern · 3 new since your last visit");
    expect(button?.getAttribute("aria-expanded")).toBe("false");
    expect(button?.querySelector('[data-count="concerns"]')?.textContent).toBe("1");
    expect(button?.querySelector('[data-count="unread"]')?.textContent).toBe("3");
    expect(document.activeElement).toBe(button);
  });

  it("opens again from the rail and gives the focus to the fold button", async () => {
    await renderPage();
    fireEvent.click(screen.getByRole("button", { name: "Collapse the discussion" }));
    fireEvent.click(rail() as HTMLElement);
    expect(folded()).toBe(false);
    expect(rail()).toBeNull();
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Collapse the discussion" }));
  });

  it("keeps a reply being written while folded", async () => {
    await renderPage();
    const field = screen.getByRole("textbox", { name: "Your reply" }) as HTMLTextAreaElement;
    fireEvent.change(field, { target: { value: "Half a thought" } });
    fireEvent.click(screen.getByRole("button", { name: "Collapse the discussion" }));
    fireEvent.click(rail() as HTMLElement);
    expect((screen.getByRole("textbox", { name: "Your reply" }) as HTMLTextAreaElement).value).toBe("Half a thought");
  });

  it("stays folded at the chosen width after a reload", async () => {
    await renderPage();
    fireEvent.keyDown(splitter(), { key: "Home" });
    fireEvent.click(screen.getByRole("button", { name: "Collapse the discussion" }));
    cleanup();
    await renderPage();
    expect(folded()).toBe(true);
    expect(rail()).not.toBeNull();
    fireEvent.click(rail() as HTMLElement);
    expect(share()).toBe(23);
  });

  it("does not write anything just for opening the page", async () => {
    window.localStorage.setItem(SPLIT_STORAGE_KEY, '{"width":500,"collapsed":true}');
    await renderPage();
    expect(folded()).toBe(true);
    expect(window.localStorage.getItem(SPLIT_STORAGE_KEY)).toBe('{"width":500,"collapsed":true}');
  });
});

describe("showing a post", () => {
  it("opens the folded discussion before it scrolls to the post that quotes a passage", async () => {
    await renderPage();
    fireEvent.click(screen.getByRole("button", { name: "Collapse the discussion" }));
    const passage = document.getElementById("passage-modifier-slot") as HTMLElement;
    fireEvent.click(passage);
    expect(folded()).toBe(false);
    expect(rail()).toBeNull();
    const post = scrolled.at(-1);
    expect(post?.closest("#pane-discussion")).not.toBeNull();
    expect(post?.hasAttribute("data-active")).toBe(true);
    expect(stored()).toEqual({ width: null, collapsed: false });
  });

  it("opens the folded discussion for a link to a post", async () => {
    window.localStorage.setItem(SPLIT_STORAGE_KEY, '{"width":null,"collapsed":true}');
    const target = (await demoProposalSource.load("XINI", "XIP-0004", ERIK.id)).posts[1]?.id ?? "";
    window.history.replaceState(null, "", `/#${target}`);
    await renderPage();
    await nextFrame();
    expect(folded()).toBe(false);
    expect(scrolled.at(-1)?.id).toBe(target);
    expect(document.getElementById(target)?.hasAttribute("data-active")).toBe(true);
  });

  it("opens the folded discussion when the link changes while on the page", async () => {
    window.localStorage.setItem(SPLIT_STORAGE_KEY, '{"width":null,"collapsed":true}');
    await renderPage();
    await nextFrame();
    expect(folded()).toBe(true);
    const target = (await demoProposalSource.load("XINI", "XIP-0004", ERIK.id)).posts[2]?.id ?? "";
    act(() => {
      window.history.replaceState(null, "", `/#${target}`);
      window.dispatchEvent(new HashChangeEvent("hashchange"));
    });
    expect(folded()).toBe(false);
    expect(scrolled.at(-1)?.id).toBe(target);
  });

  it("leaves the folded state alone on a narrow screen and shows the discussion tab", async () => {
    wide = false;
    window.localStorage.setItem(SPLIT_STORAGE_KEY, '{"width":null,"collapsed":true}');
    await renderPage();
    fireEvent.click(document.getElementById("passage-modifier-slot") as HTMLElement);
    expect(screen.getByRole("tab", { name: "Discussion" }).getAttribute("aria-selected")).toBe("true");
    expect(stored()).toEqual({ width: null, collapsed: true });
  });
});
