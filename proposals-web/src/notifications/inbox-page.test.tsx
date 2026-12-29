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
import { afterEach, describe, expect, it, vi } from "vitest";

import { INBOX_CHANGED } from "@/notifications/use-unread-count.ts";
import { agoOf, InboxPage } from "@/notifications/inbox-page.tsx";
import type { InboxEntry, InboxPage as Page, NotificationsClient } from "@/notifications/notifications-client.ts";
import { ADA, clientOf, entryOf } from "@/notifications/testing/fixtures.ts";
import "@/i18n/i18n.ts";

/** The present the page counts from. */
const NOW = Date.parse("2026-12-27T12:00:00Z");

/** Names Ada in any project. */
const API = { people: vi.fn(() => Promise.resolve([{ id: ADA, username: "ada", displayName: "Ada Lovelace" }])) };

/**
 * Renders the inbox over a scripted client.
 *
 * @param client - the client
 * @param all - whether read entries show too
 */
function show(client: NotificationsClient, all = false): void {
  render(<InboxPage client={client} api={API} signedIn={true} all={all} signInHref="/sign-in?next=%2Finbox" now={() => NOW} />);
}

/**
 * A page of entries.
 *
 * @param entries - the entries
 * @param next - the cursor of the next page
 * @returns the page
 */
function pageOf(entries: readonly InboxEntry[], next: string | null = null): Page {
  return { items: entries, nextCursor: next, next: next === null ? null : `/api/v1/notifications/inbox?cursor=${next}` };
}

afterEach(() => {
  window.history.replaceState(null, "", "/");
});

describe("InboxPage", () => {
  it("groups the entries by proposal and tells who did what, linking the exact post", async () => {
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([
              entryOf("a", { reason: "mention", link: "/p/xini/4#post-17" }),
              entryOf("b", { discussion: 9, proposal: 5, label: "XIP-0005", title: "Tabs", posts: 3, link: "/p/xini/5#post-30" }),
            ]),
          ),
      }),
    );
    const mention = await screen.findByRole("link", { name: /Ada Lovelace mentioned you/u });
    expect(mention.getAttribute("href")).toBe("/p/xini/4#post-17");
    expect(screen.getByRole("link", { name: /3 new posts, the latest by Ada Lovelace/u }).getAttribute("href")).toBe("/p/xini/5#post-30");
    const groups = screen.getAllByRole("region");
    expect(groups.map((group) => within(group).getByRole("heading").textContent)).toEqual([
      expect.stringContaining("Section ordering"),
      expect.stringContaining("Tabs"),
    ]);
    expect(within(groups[0] as HTMLElement).getByRole("link", { name: /XIP-0004/u }).getAttribute("href")).toBe("/p/xini/4");
    expect(API.people).toHaveBeenCalledWith("xini", [ADA]);
  });

  it("names a newcomer who has written nothing yet by the name the entry carries, without asking the project", async () => {
    API.people.mockClear();
    show(
      clientOf({
        inbox: () => Promise.resolve(pageOf([entryOf("a", { reason: "joined", discussion: 0, proposal: null, label: null, lastActorName: "Rita Roth", to: "reader" })])),
      }),
    );
    expect(await screen.findByText("Rita Roth")).toBeTruthy();
    expect(screen.queryByText(/Member/u)).toBeNull();
    expect(API.people).not.toHaveBeenCalled();
  });

  it("sits in the same strong glass card as the other pages, empty or full", async () => {
    show(clientOf({ inbox: () => Promise.resolve(pageOf([entryOf("a")])) }));
    const group = await screen.findByRole("region");
    expect(group.closest(".glass-pane-strong")).not.toBeNull();
    cleanup();
    show(clientOf({ inbox: () => Promise.resolve(pageOf([])) }));
    expect((await screen.findByText("You are all caught up.")).closest(".glass-pane-strong")).not.toBeNull();
  });

  it("asks for the unread entries, or for all of them", async () => {
    const inbox = vi.fn(() => Promise.resolve(pageOf([])));
    show(clientOf({ inbox }));
    await screen.findByText("You are all caught up.");
    expect(inbox).toHaveBeenCalledWith({ unread: true, limit: 50 });
    expect(screen.getByRole("link", { name: "Unread" }).getAttribute("aria-current")).toBe("page");
  });

  it("marks one entry read and keeps it shown, and takes the mark back when the server refuses", async () => {
    const markRead = vi
      .fn<NotificationsClient["markRead"]>()
      .mockResolvedValueOnce(entryOf("a", { unread: false, readAt: "2026-12-27T12:00:00Z" }))
      .mockRejectedValueOnce(new Error("down"));
    const changed = vi.fn();
    window.addEventListener(INBOX_CHANGED, changed);
    show(clientOf({ inbox: () => Promise.resolve(pageOf([entryOf("a"), entryOf("b", { discussion: 2 })])), markRead }));
    const [first, second] = await screen.findAllByRole("button", { name: "Mark as read" });
    fireEvent.click(first as HTMLElement);
    await screen.findByRole("button", { name: "Mark as unread" });
    expect(changed).toHaveBeenCalledTimes(1);
    fireEvent.click(second as HTMLElement);
    await screen.findByText("That did not reach the server. Try again.");
    expect(screen.getAllByRole("button", { name: "Mark as read" })).toHaveLength(1);
    window.removeEventListener(INBOX_CHANGED, changed);
  });

  it("marks all read, and restores every entry when that fails", async () => {
    const markAllRead = vi.fn<NotificationsClient["markAllRead"]>().mockRejectedValueOnce(new Error("down")).mockResolvedValueOnce(2);
    show(clientOf({ inbox: () => Promise.resolve(pageOf([entryOf("a"), entryOf("b", { discussion: 2 })])), markAllRead }));
    const all = await screen.findByRole("button", { name: "Mark all read" });
    fireEvent.click(all);
    await screen.findByText("That did not reach the server. Try again.");
    expect(screen.getAllByRole("button", { name: "Mark as read" })).toHaveLength(2);
    fireEvent.click(all);
    await screen.findByText("Marked 2 entries as read.");
    expect(screen.queryAllByRole("button", { name: "Mark as read" })).toHaveLength(0);
    expect((screen.getByRole("button", { name: "Mark all read" }) as HTMLButtonElement).disabled).toBe(true);
  });

  it("marks an entry read when it is opened", async () => {
    const markRead = vi.fn(() => Promise.resolve(entryOf("a", { unread: false })));
    show(clientOf({ inbox: () => Promise.resolve(pageOf([entryOf("a")])), markRead }));
    fireEvent.click(await screen.findByRole("link", { name: /Ada Lovelace wrote a post/u }));
    expect(markRead).toHaveBeenCalledWith("a");
    expect(window.location.pathname).toBe("/p/xini/4");
    expect(window.location.hash).toBe("#post-17");
  });

  it("says that a post answers the person and quotes its start under the sentence", async () => {
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([
              entryOf("a", { replyToYou: true, excerpt: "Yes, nested files work since 0.3." }),
              entryOf("b", { discussion: 9, proposal: 5, label: "XIP-0005", title: "Tabs", posts: 2, replyToYou: true, excerpt: null }),
            ]),
          ),
      }),
    );
    const answer = await screen.findByRole("link", { name: /Ada Lovelace answered your post/u });
    expect(within(answer).getByText("Yes, nested files work since 0.3.")).toBeTruthy();
    expect(screen.getByRole("link", { name: /2 new posts, one of them answers yours/u })).toBeTruthy();
  });

  it("tells a move with its reason, a granted request, an answered concern and a request with its target, each in its own words", async () => {
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([
              entryOf("a", { reason: "moved", posts: 0, to: "Returned for revision", excerpt: "Say what happens to flipped tiles.", link: "/p/xini/4" }),
              entryOf("b", { reason: "granted", posts: 0, to: "Review", link: "/p/xini/4" }),
              entryOf("c", { reason: "answered", posts: 0, version: 2, concern: true, excerpt: "Covered in 3.2.", link: "/p/xini/4#post-3" }),
              entryOf("d", { reason: "request", posts: 0, to: "Review", excerpt: "Ready for a look.", link: "/p/xini/4" }),
              entryOf("e", { reason: "declined", posts: 0, to: "Review", excerpt: "Needs an example first.", link: "/p/xini/4" }),
            ]),
          ),
      }),
    );
    const moved = await screen.findByRole("link", { name: /Ada Lovelace moved it to “Returned for revision”/u });
    expect(within(moved).getByText("Say what happens to flipped tiles.")).toBeTruthy();
    expect(moved.getAttribute("href")).toBe("/p/xini/4");
    expect(screen.getByRole("link", { name: /Ada Lovelace granted your request: it moved to “Review”/u })).toBeTruthy();
    const answered = screen.getByRole("link", { name: /Ada Lovelace answered your concern in version 2/u });
    expect(answered.getAttribute("href")).toBe("/p/xini/4#post-3");
    expect(within(answered).getByText("Covered in 3.2.")).toBeTruthy();
    expect(screen.getByRole("link", { name: /Ada Lovelace asks you to move it to “Review”/u })).toBeTruthy();
    const declined = screen.getByRole("link", { name: /Ada Lovelace declined your request for “Review”/u });
    expect(within(declined).getByText("Needs an example first.")).toBeTruthy();
  });

  it("tells each position by its stance and version, with its reason when one was given", async () => {
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([
              entryOf("a", { reason: "position", posts: 0, version: 2, to: "objection", excerpt: "Too broad for one release.", link: "/p/xini/4" }),
              entryOf("b", { reason: "position", posts: 0, version: 2, to: "concern", excerpt: "The pan speed needs a cap.", link: "/p/xini/5" }),
              entryOf("c", { reason: "position", posts: 0, version: 1, to: "support", excerpt: null, link: "/p/xini/6" }),
            ]),
          ),
      }),
    );
    const objection = await screen.findByRole("link", { name: /Ada Lovelace objects to version 2/u });
    expect(within(objection).getByText("Too broad for one release.")).toBeTruthy();
    expect(objection.getAttribute("href")).toBe("/p/xini/4");
    expect(within(objection).getByText(/^Position:/u)).toBeTruthy();
    const concern = screen.getByRole("link", { name: /Ada Lovelace has reservations about version 2/u });
    expect(within(concern).getByText("The pan speed needs a cap.")).toBeTruthy();
    const support = screen.getByRole("link", { name: /Ada Lovelace supports version 1/u });
    expect(support.getAttribute("href")).toBe("/p/xini/6");
  });

  it("tells two decisions as two entries, each with its outcome and its reason", async () => {
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([
              entryOf("a", { reason: "decision", posts: 0, from: "Accepted", to: "Implemented", excerpt: "Shipped in 0.5.0.", link: "/p/xini/4#post-7" }),
              entryOf("b", { reason: "decision", posts: 0, from: "Review", to: "Accepted", excerpt: "The benchmark shows a clear win.", link: "/p/xini/4#post-5" }),
            ]),
          ),
      }),
    );
    const implemented = await screen.findByRole("link", { name: /Ada Lovelace decided: “Implemented”/u });
    expect(within(implemented).getByText("Shipped in 0.5.0.")).toBeTruthy();
    expect(implemented.getAttribute("href")).toBe("/p/xini/4#post-7");
    const accepted = screen.getByRole("link", { name: /Ada Lovelace decided: “Accepted”/u });
    expect(within(accepted).getByText("The benchmark shows a clear win.")).toBeTruthy();
  });

  it("never words a concern as the decline that came before it", async () => {
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([
              entryOf("a", { reason: "concern", posts: 1, excerpt: "What about flipped tiles?" }),
              entryOf("b", { reason: "declined", posts: 0, to: "Review", link: "/p/xini/4", updatedAt: "2026-12-27T09:00:00Z" }),
            ]),
          ),
      }),
    );
    const concern = await screen.findByRole("link", { name: /Ada Lovelace raised a concern/u });
    expect(within(concern).getByText("What about flipped tiles?")).toBeTruthy();
    expect(concern.textContent).not.toMatch(/declined/u);
  });

  it("tells a new member who added them, to which project and as what, and leads to the project", async () => {
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([
              entryOf("a", {
                reason: "member",
                posts: 0,
                discussion: 0,
                proposal: null,
                label: null,
                title: "",
                to: "member",
                firstPost: 0,
                lastPost: 0,
                projectName: "Glazz2D",
                project: "glazz2d",
                link: "/p/glazz2d",
              }),
            ]),
          ),
      }),
    );
    const line = await screen.findByRole("link", { name: /Ada Lovelace added you to Glazz2D as a member/u });
    expect(line.getAttribute("href")).toBe("/p/glazz2d");
    expect(screen.getByRole("heading", { name: /Glazz2D/u })).toBeTruthy();
    expect(screen.queryByText(/Topic in/u)).toBeNull();
  });

  it("tells a member their new role, and the inviter who accepted their invitation, leading to the members", async () => {
    const membership = { posts: 0, discussion: 0, proposal: null, label: null, title: "", firstPost: 0, lastPost: 0, projectName: "Glazz2D", project: "glazz2d" };
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([
              entryOf("a", { ...membership, reason: "member", from: "member", to: "reader", link: "/p/glazz2d" }),
              entryOf("b", { ...membership, reason: "joined", to: "member", link: "/p/glazz2d/settings/members" }),
            ]),
          ),
      }),
    );
    expect(await screen.findByRole("link", { name: /Ada Lovelace made you a reader of Glazz2D/u })).toBeTruthy();
    expect(screen.queryByText(/added you/u)).toBeNull();
    const joined = screen.getByRole("link", { name: /Ada Lovelace accepted your invitation and is a member of Glazz2D now/u });
    expect(joined.getAttribute("href")).toBe("/p/glazz2d/settings/members");
    expect(within(joined).getByText(/Invitation accepted/u)).toBeTruthy();
  });

  it("tells a new version with its number and the author's note, leading to the proposal, and names an agent that published it", async () => {
    const version = { posts: 0, firstPost: 0, lastPost: 0, link: "/p/xini/4", reason: "version" as const, version: 3 };
    show(
      clientOf({
        inbox: () =>
          Promise.resolve(
            pageOf([entryOf("a", { ...version, excerpt: "Smoothing for slow pans." }), entryOf("b", { ...version, discussion: 9, proposal: 5, label: "XIP-0005", version: 2, excerpt: null, lastAgent: "Drafter" })]),
          ),
      }),
    );
    const line = await screen.findByRole("link", { name: /Ada Lovelace published version 3/u });
    expect(line.getAttribute("href")).toBe("/p/xini/4");
    expect(line.textContent).toContain("Smoothing for slow pans.");
    expect(within(line).getByText(/New version/u)).toBeTruthy();
    expect(screen.getByRole("link", { name: /Ada Lovelace via Drafter published version 2/u })).toBeTruthy();
  });

  it("marks the entries of a proposal read when its title is opened", async () => {
    const markRead = vi.fn((id: string) => Promise.resolve(entryOf(id, { unread: false })));
    show(clientOf({ inbox: () => Promise.resolve(pageOf([entryOf("a"), entryOf("c", { unread: false })])), markRead }));
    const groups = await screen.findAllByRole("region");
    fireEvent.click(within(groups[0] as HTMLElement).getByRole("link", { name: /XIP-0004/u }));
    expect(markRead).toHaveBeenCalledTimes(1);
    expect(markRead).toHaveBeenCalledWith("a");
    expect(window.location.pathname).toBe("/p/xini/4");
  });

  it("loads older entries by the cursor without showing one twice", async () => {
    const inbox = vi
      .fn<NotificationsClient["inbox"]>()
      .mockResolvedValueOnce(pageOf([entryOf("a")], "c1"))
      .mockResolvedValueOnce(pageOf([entryOf("a"), entryOf("b", { discussion: 2, title: "Older" })]));
    show(clientOf({ inbox }), true);
    fireEvent.click(await screen.findByRole("button", { name: "Show older" }));
    await screen.findByText("Older");
    expect(inbox).toHaveBeenLastCalledWith({ unread: false, cursor: "c1", limit: 50 });
    expect(screen.getAllByRole("button", { name: "Mark as read" })).toHaveLength(2);
    expect(screen.queryByRole("button", { name: "Show older" })).toBeNull();
  });

  it("offers a retry when the inbox cannot be read", async () => {
    const inbox = vi.fn<NotificationsClient["inbox"]>().mockRejectedValueOnce(new Error("down")).mockResolvedValueOnce(pageOf([]));
    show(clientOf({ inbox }));
    await screen.findByRole("alert");
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    });
    await screen.findByText("You are all caught up.");
  });

  it("asks somebody signed out to sign in and reads nothing", () => {
    const inbox = vi.fn(() => Promise.resolve(pageOf([])));
    render(<InboxPage client={clientOf({ inbox })} api={API} signedIn={false} all={false} signInHref="/sign-in?next=%2Finbox" />);
    expect(screen.getByRole("link", { name: "Sign in" }).getAttribute("href")).toBe("/sign-in?next=%2Finbox");
    expect(inbox).not.toHaveBeenCalled();
  });

  it("names an agent beside the person it acted for", async () => {
    show(clientOf({ inbox: () => Promise.resolve(pageOf([entryOf("a", { lastAgent: "Reviewer bot" })])) }));
    await waitFor(() => expect(screen.getByRole("link", { name: /Ada Lovelace via Reviewer bot wrote a post/u })).toBeTruthy());
  });
});

describe("agoOf", () => {
  it("tells the time since an event in words", () => {
    expect(agoOf("2026-12-27T09:00:00Z", NOW, "en")).toBe("3 hours ago");
    expect(agoOf("2026-12-27T11:59:30Z", NOW, "en")).toBe("this minute");
    expect(agoOf("2026-12-25T12:00:00Z", NOW, "de")).toBe("vorgestern");
  });
});
