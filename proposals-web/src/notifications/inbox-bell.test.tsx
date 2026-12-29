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

import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { badgeOf, InboxBell } from "@/notifications/inbox-bell.tsx";
import { createNotificationsClient } from "@/notifications/notifications-client.ts";
import { clientOf } from "@/notifications/testing/fixtures.ts";
import { POLL_INTERVAL_MS } from "@/notifications/use-unread-count.ts";
import "@/i18n/i18n.ts";

describe("InboxBell", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("tells the unread count in its name and announces only a rise", async () => {
    const counts = [2, 2, 5];
    render(<InboxBell client={clientOf({ unreadCount: () => Promise.resolve(counts.shift() ?? 5) })} />);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(screen.getByRole("link", { name: "Inbox, 2 unread" }).getAttribute("href")).toBe("/inbox");
    expect(document.querySelector("[aria-live='polite']")?.textContent).toBe("");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(POLL_INTERVAL_MS * 2);
    });
    expect(screen.getByRole("link", { name: "Inbox, 5 unread" })).toBeTruthy();
    expect(screen.getByText("5 unread in your inbox")).toBeTruthy();
  });

  it("caps the badge", () => {
    expect(badgeOf(7)).toBe("7");
    expect(badgeOf(100)).toBe("99+");
  });
});

describe("createNotificationsClient", () => {
  it("speaks the server's paths", async () => {
    const seen: string[] = [];
    const answers: unknown[] = [
      { items: [], nextCursor: null, next: null },
      { unread: 3 },
      { marked: 2 },
      { project: "xini", target: "proposal", number: 4, watching: true, level: "all", origin: "manual" },
      null,
      { people: [{ id: "1", username: "ada", displayName: "Ada" }] },
    ];
    const fetch = (input: RequestInfo | URL, init?: RequestInit) => {
      seen.push(`${init?.method ?? "GET"} ${String(input)}${typeof init?.body === "string" ? ` ${init.body}` : ""}`);
      const answer = answers.shift();
      return Promise.resolve(
        answer === null ? new Response(null, { status: 204 }) : new Response(JSON.stringify(answer), { status: 200, headers: { "Content-Type": "application/json" } }),
      );
    };
    const client = createNotificationsClient({ fetch, cookies: () => "XSRF-TOKEN=t" });
    await client.inbox({ unread: true, cursor: "c 1", limit: 50 });
    expect(await client.unreadCount()).toBe(3);
    expect(await client.markAllRead()).toBe(2);
    await client.setWatch("xini", "proposal", 4, "all");
    await client.unwatch("xini", "project", 0);
    expect(await client.suggestPeople("xini", "ad")).toHaveLength(1);
    expect(seen).toEqual([
      "GET /api/v1/notifications/inbox?unread=true&cursor=c+1&limit=50",
      "GET /api/v1/notifications/inbox/unread-count",
      "POST /api/v1/notifications/inbox/read-all",
      'PUT /api/v1/notifications/subscriptions/xini/proposal/4 {"level":"all"}',
      "DELETE /api/v1/notifications/subscriptions/xini/project/0",
      "GET /api/v1/projects/xini/people/suggestions?q=ad&limit=8",
    ]);
  });
});
