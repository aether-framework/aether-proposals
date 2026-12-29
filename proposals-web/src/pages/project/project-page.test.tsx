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
import { hitOf, jsonResponse, recordedResponses, recordedServer, type Override } from "@/api/recorded/recorded-server.ts";
import { App } from "@/app/app.tsx";
import { navigate } from "@/app/router.tsx";
import "@/i18n/i18n.ts";

afterEach(() => {
  window.history.replaceState(null, "", "/");
});

/**
 * Renders the finder at an address, over the recorded responses.
 *
 * @param path - the address
 * @param override - answers some requests differently
 * @returns the requests the stand-in saw
 */
function finderAt(path: string, override?: Override) {
  window.history.replaceState(null, "", path);
  const server = recordedServer(recordedResponses(), override);
  render(<App api={createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" })} />);
  return server.seen;
}

/**
 * Finds the search field.
 *
 * @returns the field
 */
function field(): HTMLInputElement {
  return screen.getByRole("searchbox", { name: "Find a proposal" });
}

/**
 * Names the rows of the results in order.
 *
 * @returns each row's text
 */
async function rows(): Promise<string[]> {
  const list = await screen.findByRole("list", { name: "Results" });
  return within(list)
    .getAllByRole("link")
    .map((row) => row.textContent);
}

/**
 * Presses a key on the page.
 *
 * @param key - the key
 * @param target - where it goes; the page's body by default
 */
function key(key: string, target: Element = document.body): void {
  fireEvent.keyDown(target, { key, bubbles: true });
}

describe("the proposal finder", () => {
  it("puts a typed number first as Go to, with the numbers starting with it after, and opens it with Enter", async () => {
    finderAt("/p/xini");
    await rows();
    fireEvent.change(field(), { target: { value: "4" } });
    await waitFor(() => expect(window.location.search).toBe("?q=4"));
    expect(await screen.findByText("Numbers starting with 4")).toBeTruthy();
    fireEvent.change(field(), { target: { value: "43" } });
    await waitFor(async () => expect((await rows())[0]).toContain("Go to"));
    expect((await rows())[0]).toContain("XIP-0043");
    key("Enter", field());
    expect(window.location.pathname).toBe("/p/xini/43");
  });

  it("opens a typed number on Enter before the results have followed the typing", async () => {
    finderAt("/p/xini");
    await rows();
    fireEvent.change(field(), { target: { value: "XIP-0042" } });
    key("Enter", field());
    expect(window.location.pathname).toBe("/p/xini/42");
  });

  it("focuses the search with /, moves with j, k and the arrows, and clears with Esc", async () => {
    finderAt("/p/xini?q=is%3Adraft");
    await rows();
    key("/");
    expect(document.activeElement).toBe(field());
    const current = () => screen.getByRole("list", { name: "Results" }).querySelector("[aria-current='true']")?.textContent ?? "";
    expect(current()).toContain("XIP-0043");
    key("ArrowDown", field());
    expect(current()).toContain("XIP-0042");
    key("j");
    key("j");
    key("j");
    expect(current()).toContain("XIP-0041");
    key("k");
    key("ArrowUp");
    expect(current()).toContain("XIP-0043");
    key("Escape", field());
    expect(field().value).toBe("");
    expect(window.location.search).toBe("");
  });

  it("writes the search into the address once typing pauses, and follows the address back", async () => {
    finderAt("/p/xini");
    await rows();
    fireEvent.change(field(), { target: { value: "process" } });
    expect(window.location.search).toBe("");
    await waitFor(() => expect(window.location.search).toBe("?q=process"));
    expect(await rows()).toHaveLength(1);
    fireEvent.click(screen.getByRole("link", { name: /In review/u }));
    expect(window.location.search).toBe("?view=review");
    expect(field().value).toBe("is:review");
    act(() => navigate("/p/xini?q=objects"));
    expect(field().value).toBe("objects");
    await waitFor(async () => expect(await rows()).toHaveLength(1));
  });

  it("keeps what is being typed when the address follows it, a trailing space included", async () => {
    finderAt("/p/xini");
    await rows();
    fireEvent.change(field(), { target: { value: "is:review " } });
    await waitFor(() => expect(window.location.search).toBe("?view=review"));
    expect(field().value).toBe("is:review ");
    expect(screen.getByRole("link", { name: /In review/u }).getAttribute("aria-current")).toBe("page");
  });

  it("says which part of a search it cannot read, and offers everything", async () => {
    finderAt("/p/xini?q=color%3Ared", (request) =>
      request.url.startsWith("/api/v1/projects/xini/proposals/search?")
        ? jsonResponse(
            400,
            { status: 400, type: "urn:aether-proposals:problem:query-invalid", reason: "unknown-key", key: "color", start: 0, end: 6 },
            "application/problem+json",
          )
        : undefined,
    );
    expect((await screen.findByRole("alert")).textContent).toBe("There is no filter “color:”.");
    fireEvent.click(screen.getByRole("button", { name: "everything" }));
    expect(window.location.search).toBe("");
  });

  it("shows the recently active proposals and says so when the address names a view that is gone", async () => {
    finderAt("/p/xini?view=99");
    expect(await screen.findByText("That view no longer exists. Showing the recently active proposals.")).toBeTruthy();
    expect(await rows()).toHaveLength(3);
  });

  it("saves a search as a view, deletes it and brings it back with Undo", async () => {
    const seen = finderAt("/p/xini?q=is%3Adraft");
    await rows();
    fireEvent.click(await screen.findByRole("button", { name: "Save as view" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Name" }), { target: { value: "Drafts" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    const tab = await screen.findByRole("link", { name: /Drafts/u });
    expect(tab.getAttribute("aria-current")).toBe("page");
    expect(screen.getByRole("status").textContent).toBe("Saved as “Drafts”.");
    fireEvent.click(screen.getByRole("button", { name: "Options for Drafts" }));
    fireEvent.click(screen.getByRole("button", { name: "Delete view" }));
    await waitFor(() => expect(screen.queryByRole("link", { name: /Drafts/u })).toBeNull());
    expect(screen.getByRole("status").textContent).toContain("“Drafts” deleted.");
    fireEvent.click(screen.getByRole("button", { name: "Undo" }));
    expect(await screen.findByRole("link", { name: /Drafts/u })).toBeTruthy();
    expect(seen.filter((request) => request.method === "POST" && request.url === "/api/v1/projects/xini/views")).toHaveLength(2);
    expect(seen.filter((request) => request.method === "DELETE")[0]?.url).toBe("/api/v1/projects/xini/views/1?version=0");
  });

  it("reads the views again and says so when a view was changed elsewhere", async () => {
    let lists = 0;
    finderAt("/p/xini", (request) => {
      if (request.url === "/api/v1/projects/xini/views" && request.method === "GET") {
        lists += 1;
        const version = lists === 1 ? 0 : 3;
        return jsonResponse(200, [
          { number: 5, name: "Kabuki", query: "process", position: 0, version, createdAt: "2026-12-01T00:00:00Z", updatedAt: "2026-12-01T00:00:00Z" },
        ]);
      }
      if (request.method === "PATCH") return jsonResponse(409, { status: 409, type: "urn:aether-proposals:problem:version-conflict" }, "application/problem+json");
      return undefined;
    });
    fireEvent.click(await screen.findByRole("link", { name: /Kabuki/u }));
    fireEvent.click(await screen.findByRole("button", { name: "Options for Kabuki" }));
    fireEvent.click(screen.getByRole("button", { name: "Rename" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Name" }), { target: { value: "Process" } });
    fireEvent.click(screen.getByRole("button", { name: "Rename" }));
    expect(await screen.findByText("This view was changed elsewhere. It now shows what is saved; try again.")).toBeTruthy();
    await waitFor(() => expect(lists).toBe(2));
    expect(screen.getByRole("link", { name: /Kabuki/u })).toBeTruthy();
  });

  it("shows in each row where the discussion stands, and says it in words to screen readers", async () => {
    const data = recordedResponses();
    const busy = data.list.items[0];
    const quiet = data.list.items[1];
    if (busy === undefined || quiet === undefined) throw new Error("The recorded list holds two proposals.");
    finderAt("/p/xini", (request) => {
      const path = request.url.split("?")[0];
      if (request.method === "GET" && path === "/api/v1/projects/xini/proposals/search") {
        const items = [
          { ...hitOf(busy), talk: { posts: 12, openConcerns: 2, unread: 3 } },
          { ...hitOf(quiet), talk: { posts: 0, openConcerns: 0, unread: 0 } },
        ];
        return jsonResponse(200, { items, total: 2, nextCursor: null, understood: [] });
      }
      return undefined;
    });
    const list = await screen.findByRole("list", { name: "Results" });
    const [first, second] = within(list).getAllByRole("link");
    if (first === undefined || second === undefined) throw new Error("Two rows are shown.");
    expect(within(first).getByText("12 posts, 2 open concerns, 3 new for you")).toBeTruthy();
    expect(within(first).getByText("3 new")).toBeTruthy();
    expect(first.querySelector("[data-finder-talk]")).not.toBeNull();
    expect(second.querySelector("[data-finder-talk]")).toBeNull();
  });

  it("offers its owner the first steps in an empty project", async () => {
    const data = recordedResponses();
    const empty = (owner: string, mayCreateProposal: boolean) => (request: { readonly method: string; readonly url: string }) => {
      const path = request.url.split("?")[0];
      if (request.method === "GET" && path === "/api/v1/projects/xini") return jsonResponse(200, { ...data.project, owner, mayCreateProposal });
      if (request.method === "GET" && path === "/api/v1/projects/xini/proposals/search") return jsonResponse(200, { items: [], total: 0, nextCursor: null, understood: [] });
      return undefined;
    };
    finderAt("/p/xini", empty(data.session.id, true));
    expect((await screen.findByRole("link", { name: "Write the first proposal" })).getAttribute("href")).toBe("/p/xini/new");
    expect(screen.getByRole("link", { name: "Add members" }).getAttribute("href")).toBe("/p/xini/settings/members");
    expect(screen.getByText("This project has no proposals yet.")).toBeTruthy();
  });

  it("shows a reader of an empty project the note without steps it cannot take", async () => {
    const data = recordedResponses();
    finderAt("/p/xini", (request) => {
      const path = request.url.split("?")[0];
      if (request.method === "GET" && path === "/api/v1/projects/xini") return jsonResponse(200, { ...data.project, owner: "00000000-0000-0000-0000-000000000009", mayCreateProposal: false });
      if (request.method === "GET" && path === "/api/v1/projects/xini/proposals/search") return jsonResponse(200, { items: [], total: 0, nextCursor: null, understood: [] });
      return undefined;
    });
    expect(await screen.findByText("This project has no proposals yet.")).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Write the first proposal" })).toBeNull();
    expect(screen.queryByRole("link", { name: "Add members" })).toBeNull();
  });
});
