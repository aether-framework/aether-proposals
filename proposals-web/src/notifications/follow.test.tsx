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

import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AccountContext } from "@/account/account-menu.tsx";
import type { Account } from "@/api/types.ts";

import { forgetFeed, rememberFeed } from "@/notifications/feed-key.ts";
import { FeedLink, ProjectWatch, ProposalWatch, projectChoiceOf } from "@/notifications/follow.tsx";
import { clientOf, watchOf } from "@/notifications/testing/fixtures.ts";
import { announceWatchChanged } from "@/notifications/watch-events.ts";
import { i18n } from "@/i18n/i18n.ts";

describe("ProposalWatch", () => {
  it("watches a proposal with one press and goes back to mentions and the decision with the next", async () => {
    const setWatch = vi.fn((_project: string, _target: string, _number: number, level: "all" | "important" | "none") =>
      Promise.resolve(watchOf(level)),
    );
    render(<ProposalWatch client={clientOf({ watch: () => Promise.resolve(watchOf(null)), setWatch })} project="xini" number={4} />);
    const button = await screen.findByRole("button", { name: "Watch" });
    expect(button.getAttribute("aria-pressed")).toBe("false");
    fireEvent.click(button);
    await waitFor(() => expect(screen.getByRole("button", { name: "Watching" }).getAttribute("aria-pressed")).toBe("true"));
    expect(setWatch).toHaveBeenLastCalledWith("xini", "proposal", 4, "all");
    fireEvent.click(screen.getByRole("button", { name: "Watching" }));
    // The lower level names itself, so it never reads like no watch at all.
    const lower = await screen.findByRole("button", { name: "Watching: mentions only" });
    expect(lower.getAttribute("aria-pressed")).toBe("false");
    expect(screen.queryByRole("button", { name: "Watch" })).toBeNull();
    expect(setWatch).toHaveBeenLastCalledWith("xini", "proposal", 4, "important");
  });

  it("shows the watch writing a post started, so the next press does not silence the answer", async () => {
    // The server makes whoever posts watch the proposal; the button read the watch before the post.
    let server: "all" | "important" | "none" | null = null;
    const watch = vi.fn(() => Promise.resolve(watchOf(server)));
    const setWatch = vi.fn((_project: string, _target: string, _number: number, level: "all" | "important" | "none") => {
      server = level;
      return Promise.resolve(watchOf(level));
    });
    render(<ProposalWatch client={clientOf({ watch, setWatch })} project="xini" number={4} />);
    await screen.findByRole("button", { name: "Watch" });

    server = "all";
    announceWatchChanged("xini", 5);
    announceWatchChanged("other", 4);
    expect(watch).toHaveBeenCalledTimes(1);
    announceWatchChanged("xini", 4);
    const watching = await screen.findByRole("button", { name: "Watching" });
    expect(watching.getAttribute("aria-pressed")).toBe("true");

    // A button still showing "Watch" would turn watching off with this press, and the answer would never arrive.
    fireEvent.click(watching);
    await screen.findByRole("button", { name: "Watching: mentions only" });
    expect(setWatch).toHaveBeenCalledTimes(1);
    expect(setWatch).toHaveBeenLastCalledWith("xini", "proposal", 4, "important");
  });

  it("keeps the shown watch when reading it again fails", async () => {
    const watch = vi.fn().mockResolvedValueOnce(watchOf("all")).mockRejectedValueOnce(new Error("down"));
    render(<ProposalWatch client={clientOf({ watch })} project="xini" number={4} />);
    await screen.findByRole("button", { name: "Watching" });
    announceWatchChanged("xini", 4);
    await waitFor(() => expect(watch).toHaveBeenCalledTimes(2));
    expect(screen.getByRole("button", { name: "Watching" })).toBeTruthy();
  });

  it("keeps the state the server confirmed when a change fails, and says so", async () => {
    render(
      <ProposalWatch
        client={clientOf({ watch: () => Promise.resolve(watchOf("important")), setWatch: () => Promise.reject(new Error("down")) })}
        project="xini"
        number={4}
      />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Watching: mentions only" }));
    await screen.findByText("That did not reach the server. Try again.");
    expect(screen.getByRole("button", { name: "Watching: mentions only" }).getAttribute("aria-pressed")).toBe("false");
  });

  it("shows a muted proposal as muted, and watching it again hears everything", async () => {
    const setWatch = vi.fn(() => Promise.resolve(watchOf("all")));
    render(<ProposalWatch client={clientOf({ watch: () => Promise.resolve(watchOf("none")), setWatch })} project="xini" number={4} />);
    fireEvent.click(await screen.findByRole("button", { name: "Muted" }));
    await screen.findByRole("button", { name: "Watching" });
    expect(setWatch).toHaveBeenCalledWith("xini", "proposal", 4, "all");
  });

  it("says in German that the person watches, not that the proposal is watched", async () => {
    await i18n.changeLanguage("de");
    try {
      const setWatch = vi.fn(() => Promise.resolve(watchOf("important")));
      render(<ProposalWatch client={clientOf({ watch: () => Promise.resolve(watchOf("all")), setWatch })} project="xini" number={4} />);
      fireEvent.click(await screen.findByRole("button", { name: "Du beobachtest" }));
      await screen.findByRole("button", { name: "Du beobachtest: nur Erwähnungen" });
    } finally {
      await i18n.changeLanguage("en");
    }
  });

  it("shows nothing while the watch cannot be read, as for somebody signed out", async () => {
    const watch = vi.fn(() => Promise.reject(new Error("401")));
    const { container } = render(<ProposalWatch client={clientOf({ watch })} project="xini" number={4} />);
    await waitFor(() => expect(watch).toHaveBeenCalled());
    expect(container.textContent).toBe("");
  });
});

describe("ProjectWatch", () => {
  it("offers the four levels and mutes a project", async () => {
    const setWatch = vi.fn(() => Promise.resolve(watchOf("none", "project")));
    render(<ProjectWatch client={clientOf({ watch: () => Promise.resolve(watchOf(null, "project")), setWatch })} project="xini" />);
    await screen.findByRole("button", { name: "Watch" });
    expect((screen.getByRole("radio", { name: /What involves you/u }) as HTMLInputElement).checked).toBe(true);
    expect(screen.getByText("Nothing from this project. A mention of you by name still reaches you.")).toBeTruthy();
    fireEvent.click(screen.getByRole("radio", { name: /^Muted/u }));
    await screen.findByRole("button", { name: "Muted" });
    expect(setWatch).toHaveBeenCalledWith("xini", "project", 0, "none");
  });

  it("goes back to what involves the person by removing the subscription", async () => {
    const unwatch = vi.fn(() => Promise.resolve());
    const reads = [watchOf("all", "project"), watchOf(null, "project")];
    const watch = vi.fn(() => Promise.resolve(reads.shift() ?? watchOf(null, "project")));
    render(<ProjectWatch client={clientOf({ watch, unwatch })} project="xini" />);
    await screen.findByRole("button", { name: "Watching" });
    fireEvent.click(screen.getByRole("radio", { name: /What involves you/u }));
    await screen.findByRole("button", { name: "Watch" });
    expect(unwatch).toHaveBeenCalledWith("xini", "project", 0);
  });

  it("stays the same size as the feed link beside it, whatever the person chose", async () => {
    render(
      <>
        <ProjectWatch client={clientOf({ watch: () => Promise.resolve(watchOf("all", "project")) })} project="xini" />
        <FeedLink project="xini" visibility="public" />
      </>,
    );
    const watch = await screen.findByRole("button", { name: "Watching" });
    const feed = screen.getByRole("button", { name: /Feed/u });
    const sizing = (element: HTMLElement) => element.className.split(/\s+/u).filter((name) => /^(h-|px-|text-ui|font-)/u.test(name)).sort();
    expect(sizing(watch)).toEqual(sizing(feed));
  });

  it("names each state's choice", () => {
    expect(projectChoiceOf(watchOf(null, "project"))).toBe("default");
    expect(projectChoiceOf(watchOf("important", "project"))).toBe("important");
  });
});

describe("FeedLink", () => {
  it("hands out a public feed's address to copy instead of opening raw XML", async () => {
    const writeText = vi.fn<(text: string) => Promise<void>>(() => Promise.resolve());
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    render(<FeedLink project="xini" proposal={4} visibility="public" />);
    expect(screen.queryByRole("link", { name: "Feed" })).toBeNull();
    const button = screen.getByRole("button", { name: "Feed" });
    const note = document.getElementById(button.getAttribute("popovertarget") ?? "") as HTMLElement;
    expect(note.getAttribute("popover")).toBe("auto");
    const address = `${window.location.origin}/api/v1/projects/xini/proposals/4/feed.atom`;
    expect((within(note).getByRole("textbox", { name: "Feed address", hidden: true }) as HTMLInputElement).value).toBe(address);
    fireEvent.click(within(note).getByRole("button", { name: "Copy the feed address", hidden: true }));
    expect(writeText).toHaveBeenCalledWith(address);
    expect(await within(note).findByText("Copied. Paste it into your feed reader.")).toBeTruthy();
    expect(within(note).getByRole("link", { name: "Open the raw feed", hidden: true }).getAttribute("href")).toBe("/api/v1/projects/xini/proposals/4/feed.atom");
  });

  it("says so when the browser will not copy, so the person selects the address", async () => {
    Object.defineProperty(navigator, "clipboard", { value: { writeText: () => Promise.reject(new Error("denied")) }, configurable: true });
    render(<FeedLink project="xini" visibility="public" />);
    const note = document.getElementById(screen.getByRole("button", { name: "Feed" }).getAttribute("popovertarget") ?? "") as HTMLElement;
    fireEvent.click(within(note).getByRole("button", { name: "Copy the feed address", hidden: true }));
    expect(await within(note).findByText("Copying did not work here. Select the address and copy it yourself.")).toBeTruthy();
  });

  it("sends a private project's readers to their feed key", () => {
    const { rerender } = render(<FeedLink project="xini" proposal={4} visibility="public" />);
    rerender(<FeedLink project="xini" visibility="private" />);
    expect(screen.queryByRole("link", { name: "Feed" })).toBeNull();
    const button = screen.getByRole("button", { name: "Feed" });
    const note = document.getElementById(button.getAttribute("popovertarget") ?? "");
    expect(note?.getAttribute("popover")).toBe("auto");
    expect(within(note as HTMLElement).getByText("A private feed needs your personal feed key")).toBeTruthy();
    expect(within(note as HTMLElement).getByRole("link", { name: "Get your feed addresses", hidden: true }).getAttribute("href")).toBe("/account/notifications");
  });
});

describe("FeedLink of a private project once this browser made a feed key", () => {
  /** The signed-in person. */
  const ada: Account = { id: "acc-ada", username: "ada", displayName: "Ada Lovelace", role: "MEMBER" };

  afterEach(async () => {
    window.localStorage.clear();
    await i18n.changeLanguage("en");
  });

  /** Remembers Ada's feed addresses. */
  const remember = (): void => {
    rememberFeed(ada.id, {
      projects: "https://proposals.example/api/v1/feeds/k3y/projects/{project}.atom",
      proposals: "https://proposals.example/api/v1/feeds/k3y/projects/{project}/proposals/{number}.atom",
      createdAt: "2026-12-28T12:00:00Z",
    });
  };

  it("hands out the proposal's own private address to copy, never a pattern to fill in", () => {
    const writeText = vi.fn<(text: string) => Promise<void>>(() => Promise.resolve());
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    remember();
    render(
      <AccountContext value={ada}>
        <FeedLink project="xini" proposal={4} visibility="private" />
      </AccountContext>,
    );
    const note = document.getElementById(screen.getByRole("button", { name: "Feed" }).getAttribute("popovertarget") ?? "") as HTMLElement;
    const address = "https://proposals.example/api/v1/feeds/k3y/projects/xini/proposals/4.atom";
    expect(within(note).getByText("Follow it in a feed reader, privately")).toBeTruthy();
    expect((within(note).getByRole("textbox", { name: "Feed address", hidden: true }) as HTMLInputElement).value).toBe(address);
    fireEvent.click(within(note).getByRole("button", { name: "Copy the feed address", hidden: true }));
    expect(writeText).toHaveBeenCalledWith(address);
    expect(within(note).queryByRole("link", { name: "Get your feed addresses", hidden: true })).toBeNull();
  });

  it("fills in the project's address when the key arrives while the page is open, and forgets it at sign-out", async () => {
    render(
      <AccountContext value={ada}>
        <FeedLink project="xini" visibility="private" />
      </AccountContext>,
    );
    const button = screen.getByRole("button", { name: "Feed" });
    const note = () => document.getElementById(screen.getByRole("button", { name: "Feed" }).getAttribute("popovertarget") ?? "") as HTMLElement;
    expect(button.getAttribute("title")).toMatch(/private/u);
    remember();
    await waitFor(() =>
      expect((within(note()).getByRole("textbox", { name: "Feed address", hidden: true }) as HTMLInputElement).value).toBe(
        "https://proposals.example/api/v1/feeds/k3y/projects/xini.atom",
      ),
    );
    forgetFeed(null);
    await waitFor(() => expect(within(note()).getByText("A private feed needs your personal feed key")).toBeTruthy());
  });

  it("keeps another person's addresses out of the note", () => {
    remember();
    render(
      <AccountContext value={{ ...ada, id: "acc-erik", username: "erik" }}>
        <FeedLink project="xini" visibility="private" />
      </AccountContext>,
    );
    const note = document.getElementById(screen.getByRole("button", { name: "Feed" }).getAttribute("popovertarget") ?? "") as HTMLElement;
    expect(within(note).queryByRole("textbox", { hidden: true })).toBeNull();
  });

  it("says it in German", async () => {
    await i18n.changeLanguage("de");
    remember();
    render(
      <AccountContext value={ada}>
        <FeedLink project="xini" visibility="private" />
      </AccountContext>,
    );
    const note = document.getElementById(screen.getByRole("button", { name: "Feed" }).getAttribute("popovertarget") ?? "") as HTMLElement;
    expect(within(note).getByText("Privat in einem Feedreader verfolgen")).toBeTruthy();
    expect(within(note).getByRole("button", { name: "Feed-Adresse kopieren", hidden: true })).toBeTruthy();
  });
});
