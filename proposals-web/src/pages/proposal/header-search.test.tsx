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


import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import { createApiClient } from "@/api/client.ts";
import { jsonResponse, recordedResponses, recordedServer, type Override } from "@/api/recorded/recorded-server.ts";
import { App } from "@/app/app.tsx";
import { searchOptions, typedNumber } from "@/pages/proposal/header-search.tsx";
import "@/i18n/i18n.ts";

afterEach(() => {
  window.history.replaceState(null, "", "/");
});

/**
 * Opens proposal 4 over the recorded responses and waits for its bar.
 *
 * @param override - answers some requests differently
 * @returns the search box and the requests the stand-in saw
 */
async function proposalPage(override?: Override) {
  window.history.replaceState(null, "", "/p/xini/4");
  const server = recordedServer(recordedResponses(), override);
  render(<App api={createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" })} />);
  await screen.findByRole("heading", { level: 1, name: "Attributes" });
  return { box: screen.getByRole("combobox", { name: "Search this project's proposals" }), seen: server.seen };
}

/**
 * Types into the box and waits for the server's answer to show.
 *
 * @param box - the search box
 * @param text - what to type
 * @param found - the status line the answer must bring
 */
async function type(box: HTMLElement, text: string, found: RegExp) {
  act(() => box.focus());
  fireEvent.change(box, { target: { value: text } });
  await waitFor(() => expect(screen.getByRole("status").textContent).toMatch(found));
}

/**
 * Reads the lines of the open list.
 *
 * @returns the text of each option
 */
function lines(): string[] {
  return within(screen.getByRole("listbox", { name: "Proposals found", hidden: true })).queryAllByRole("option", { hidden: true }).map((option) => option.textContent ?? "");
}

describe("typedNumber", () => {
  it("reads a number with or without the project's prefix, and nothing else", () => {
    expect(typedNumber("12")).toBe(12);
    expect(typedNumber(" #12 ")).toBe(12);
    expect(typedNumber("0012")).toBe(12);
    expect(typedNumber("XIP-0012")).toBe(12);
    expect(typedNumber("gla-7")).toBe(7);
    expect(typedNumber("0")).toBeNull();
    expect(typedNumber("12 attributes")).toBeNull();
    expect(typedNumber("is:review")).toBeNull();
    expect(typedNumber("")).toBeNull();
  });
});

describe("searchOptions", () => {
  const hit = (number: number) => ({ number, displayNumber: `XIP-${String(number).padStart(4, "0")}`, title: `T${String(number)}` });

  it("puts the jump first unless the number was found, and always ends with the list", () => {
    expect(searchOptions("", [])).toEqual([]);
    expect(searchOptions("12", []).map((option) => option.kind)).toEqual(["number", "all"]);
    const found = searchOptions("12", [hit(12), hit(120)] as never);
    expect(found.map((option) => option.kind)).toEqual(["hit", "hit", "all"]);
    expect(searchOptions("words", [hit(1), hit(2), hit(3), hit(4), hit(5), hit(6), hit(7)] as never)).toHaveLength(7);
  });
});

describe("searchOptions with topics", () => {
  const hit = (number: number) => ({ number, displayNumber: `XIP-${String(number).padStart(4, "0")}`, title: `T${String(number)}` });

  it("lists at most three topics after the proposals and adds the discussions only when topics were found", () => {
    const topic = (number: number) => ({ number, title: `Topic ${String(number)}` });
    expect(searchOptions("words", [hit(1)] as never, []).map((option) => option.kind)).toEqual(["hit", "all"]);
    expect(searchOptions("words", [hit(1)] as never, [topic(1), topic(2), topic(3), topic(4)] as never).map((option) => option.kind)).toEqual(["hit", "topic", "topic", "topic", "all", "topics"]);
  });
});

describe("HeaderSearch", () => {
  it("is a working box, never a disabled one", async () => {
    const { box } = await proposalPage();
    expect(box).not.toHaveProperty("disabled", true);
    expect(box.getAttribute("aria-expanded")).toBe("false");
  });

  it("shows results as the person types and opens the chosen one with Enter", async () => {
    const { box, seen } = await proposalPage();
    await type(box, "process", /1 proposal found/u);
    expect(seen.some((request) => request.url.startsWith("/api/v1/projects/xini/proposals/search?q=process"))).toBe(true);
    expect(lines()[0]).toContain("The XIP process");
    expect(box.getAttribute("aria-expanded")).toBe("true");
    fireEvent.keyDown(box, { key: "Enter" });
    await waitFor(() => expect(window.location.pathname).toBe("/p/xini/42"));
  });

  it("moves through the lines with the arrow keys and wraps around", async () => {
    const { box } = await proposalPage();
    await type(box, "e", /3 proposals found/u);
    expect(lines()).toHaveLength(4);
    const active = () => document.getElementById(box.getAttribute("aria-activedescendant") ?? "")?.textContent ?? "";
    expect(active()).toContain("Value objects");
    fireEvent.keyDown(box, { key: "ArrowDown" });
    expect(active()).toContain("The XIP process");
    fireEvent.keyDown(box, { key: "ArrowUp" });
    fireEvent.keyDown(box, { key: "ArrowUp" });
    expect(active()).toContain("Show all 3 results");
    fireEvent.keyDown(box, { key: "Enter" });
    await waitFor(() => expect(window.location.pathname + window.location.search).toBe("/p/xini?q=e"));
  });

  it("jumps by number, even to a proposal the search does not list", async () => {
    const { box } = await proposalPage();
    await type(box, "XIP-0012", /0 proposals found/u);
    expect(lines()[0]).toBe("Go to proposal 12");
    expect(lines()[1]).toContain("Nothing matches");
    fireEvent.keyDown(box, { key: "Enter" });
    await waitFor(() => expect(window.location.pathname).toBe("/p/xini/12"));
  });

  it("closes with Escape, clears with a second Escape, and opens on click of a line", async () => {
    const { box } = await proposalPage();
    await type(box, "line", /1 proposal found/u);
    fireEvent.keyDown(box, { key: "Escape" });
    expect(box.getAttribute("aria-expanded")).toBe("false");
    expect((box as HTMLInputElement).value).toBe("line");
    fireEvent.keyDown(box, { key: "Escape" });
    expect((box as HTMLInputElement).value).toBe("");
    await type(box, "line", /1 proposal found/u);
    fireEvent.click(screen.getByRole("option", { name: /Command-line refinements/u }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/xini/41"));
  });

  it("focuses with / from the page but not while the person writes", async () => {
    const { box } = await proposalPage();
    fireEvent.keyDown(document.body, { key: "/" });
    await waitFor(() => expect(document.activeElement).toBe(box));
    act(() => box.blur());
    const field = document.createElement("textarea");
    document.body.append(field);
    field.focus();
    fireEvent.keyDown(field, { key: "/" });
    expect(document.activeElement).toBe(field);
    field.remove();
  });

  it("says a search could not be read and still offers the list", async () => {
    const { box } = await proposalPage((request) =>
      request.url.startsWith("/api/v1/projects/xini/proposals/search?") ? jsonResponse(400, { type: "invalid", title: "Invalid", detail: "is:nothing" }) : undefined,
    );
    await type(box, "is:nothing", /could not be read/u);
    expect(lines()).toEqual(["Search “is:nothing” in the list"]);
  });

  it("shows only the answer to the latest text when answers arrive out of order", async () => {
    window.history.replaceState(null, "", "/p/xini/4");
    const server = recordedServer(recordedResponses());
    let release: () => void = () => undefined;
    const held = new Promise<void>((resolve) => {
      release = resolve;
    });
    const fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input).startsWith("/api/v1/projects/xini/proposals/search?q=objects")) await held;
      return server.fetch(input, init);
    };
    render(<App api={createApiClient({ fetch, cookies: () => "XSRF-TOKEN=recorded" })} />);
    await screen.findByRole("heading", { level: 1, name: "Attributes" });
    const box = screen.getByRole("combobox", { name: "Search this project's proposals" });
    act(() => box.focus());
    fireEvent.change(box, { target: { value: "objects" } });
    await new Promise((resolve) => window.setTimeout(resolve, 250));
    await type(box, "process", /1 proposal found/u);
    await act(async () => {
      release();
      await held;
    });
    expect(screen.getByRole("status").textContent).toMatch(/1 proposal found/u);
    expect(lines()[0]).toContain("The XIP process");
  });
});
