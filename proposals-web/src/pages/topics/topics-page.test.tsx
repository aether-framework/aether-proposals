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

import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ApiClient } from "@/api/client.ts";
import type * as Api from "@/api/types.ts";
import { changeLanguage } from "@/i18n/i18n.ts";
import { TopicsPage } from "@/pages/topics/topics-page.tsx";

const ADA = "00000000-0000-4000-8000-00000000000a";

/**
 * Makes a topic as the list reads it.
 *
 * @param number - its number
 * @param title - its title
 * @param more - what differs from an open topic without unread posts
 * @returns the topic
 */
function topic(number: number, title: string, more: Partial<Api.Discussion> = {}): Api.Discussion {
  return {
    number,
    kind: "topic",
    title,
    proposal: null,
    phase: "open",
    lastSeq: 3,
    reviews: [],
    decisions: [],
    read: { lastReadSeq: 3, lastSeq: 3, unreadCount: 0 },
    createdAt: "2026-12-20T10:00:00Z",
    createdBy: { person: ADA, kind: "person" },
    ...more,
  } as Api.Discussion;
}

/**
 * Makes a client that answers the topic list with one page.
 *
 * @param items - the topics
 * @param mayOpen - whether the reader may start a topic
 * @returns the client and its list spy
 */
function client(items: Api.Discussion[], mayOpen: boolean) {
  const topics = vi.fn((_key: string, filter?: Api.TopicQuery) =>
    Promise.resolve({ items: items.filter((item) => filter?.q === undefined || filter.q === "" || (item.title ?? "").toLowerCase().includes(filter.q.toLowerCase())), nextCursor: null, mayOpen }),
  );
  const api = {
    project: () => Promise.resolve({ key: "XINI", name: "XINI Format", numberPrefix: "XIP", numberWidth: 4 }),
    topics,
    people: () => Promise.resolve([{ id: ADA, username: "ada", displayName: "Ada Lovelace" }]),
  } as unknown as ApiClient;
  return { api, topics };
}

beforeEach(async () => {
  await changeLanguage("en");
  window.history.replaceState(null, "", "/p/XINI/discussions");
});

afterEach(() => {
  cleanup();
  window.history.replaceState(null, "", "/");
});

describe("the discussions page", () => {
  it("lists the topics with who started them, how far they got and what is new", async () => {
    const { api } = client(
      [
        topic(3, "Should arrays be typed?", { read: { lastReadSeq: 1, lastSeq: 3, unreadCount: 2 } as Api.Discussion["read"] }),
        topic(2, "Comments in values", { resolution: { at: "2026-12-21T10:00:00Z", by: { person: ADA, kind: "person" }, note: "" } }),
        topic(1, "Includes", { phase: "closed", promotedTo: 12 }),
      ],
      true,
    );
    render(<TopicsPage api={api} project="XINI" search="" signedIn signInHref="/sign-in" />);
    const first = await screen.findByRole("link", { name: /Should arrays be typed\?/ });
    expect(first.getAttribute("href")).toBe("/p/XINI/discussions/3");
    expect(screen.getByText("2 new")).toBeTruthy();
    expect(screen.getAllByText("Resolved").length).toBeGreaterThan(1);
    expect(await screen.findByText("Became XIP-0012")).toBeTruthy();
    expect(screen.getAllByText(/Ada Lovelace/).length).toBe(3);
    expect(screen.getByRole("link", { name: "Start a topic" }).getAttribute("href")).toBe("/p/XINI/discussions/new");
    expect(screen.getByRole("link", { name: "Proposals" }).getAttribute("href")).toBe("/p/XINI");
    expect(screen.getByRole("link", { name: "Discussions" }).getAttribute("aria-current")).toBe("page");
  });

  it("asks the server for the filter and the words in the address", async () => {
    const { api, topics } = client([topic(1, "Should arrays be typed?")], true);
    render(<TopicsPage api={api} project="XINI" search="?q=arrays&show=open" signedIn signInHref="/sign-in" />);
    await screen.findByRole("link", { name: /Should arrays be typed\?/ });
    expect(topics).toHaveBeenCalledWith("XINI", { q: "arrays", resolved: false }, expect.objectContaining({ cursor: null }));
    expect((screen.getByRole("searchbox", { name: "Search the discussions" }) as HTMLInputElement).value).toBe("arrays");
  });

  it("writes typed words into the address and clears them with Escape", async () => {
    const { api } = client([topic(1, "Should arrays be typed?")], true);
    render(<TopicsPage api={api} project="XINI" search="" signedIn signInHref="/sign-in" />);
    const box = await screen.findByRole("searchbox", { name: "Search the discussions" });
    fireEvent.change(box, { target: { value: "arrays" } });
    await waitFor(() => expect(window.location.search).toBe("?q=arrays"));
    fireEvent.keyDown(box, { key: "Escape" });
    expect((box as HTMLInputElement).value).toBe("");
  });

  it("invites the first topic, and tells a visitor and a reader what they can do instead", async () => {
    const member = client([], true);
    render(<TopicsPage api={member.api} project="XINI" search="" signedIn signInHref="/sign-in" />);
    expect(await screen.findByText("No discussions yet")).toBeTruthy();
    expect(screen.getAllByRole("link", { name: "Start a topic" }).length).toBeGreaterThan(0);
    cleanup();

    const visitor = client([], false);
    render(<TopicsPage api={visitor.api} project="XINI" search="" signedIn={false} signInHref="/sign-in" />);
    expect((await screen.findByRole("link", { name: "Sign in to start a topic" })).getAttribute("href")).toBe("/sign-in");
    expect(screen.queryByRole("link", { name: "Start a topic" })).toBeNull();
    cleanup();

    const reader = client([], false);
    render(<TopicsPage api={reader.api} project="XINI" search="" signedIn signInHref="/sign-in" />);
    expect(await screen.findByText("You can read this project, but not post in it.")).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Start a topic" })).toBeNull();
  });

  it("says when nothing matches and offers to clear the search", async () => {
    const { api } = client([topic(1, "Should arrays be typed?")], true);
    render(<TopicsPage api={api} project="XINI" search="?q=zebra" signedIn signInHref="/sign-in" />);
    expect(await screen.findByText("No topic matches “zebra”.")).toBeTruthy();
    window.history.replaceState(null, "", "/p/XINI/discussions?q=zebra");
    fireEvent.click(screen.getByRole("button", { name: "Clear the search" }));
    expect((screen.getByRole("searchbox", { name: "Search the discussions" }) as HTMLInputElement).value).toBe("");
    await waitFor(() => expect(window.location.search).toBe(""));
  });

  it("reads in German", async () => {
    await changeLanguage("de");
    const { api } = client([], true);
    render(<TopicsPage api={api} project="XINI" search="" signedIn signInHref="/sign-in" />);
    expect(await screen.findByRole("link", { name: "Diskussionen" })).toBeTruthy();
  });
});
