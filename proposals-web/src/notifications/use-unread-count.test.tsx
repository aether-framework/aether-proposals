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
import type { ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import {
  announceInboxChanged,
  FRESH_ENOUGH_MS,
  MAX_POLL_INTERVAL_MS,
  nextPollDelay,
  POLL_INTERVAL_MS,
  useUnreadCount,
} from "@/notifications/use-unread-count.ts";

/** What the document's visibility is in the test. */
let visibility: DocumentVisibilityState = "visible";

/**
 * Changes the document's visibility and tells the page, as a browser does when the tab is switched.
 *
 * @param state - the new visibility
 */
function setVisibility(state: DocumentVisibilityState): void {
  visibility = state;
  document.dispatchEvent(new Event("visibilitychange"));
}

/**
 * Shows the count the hook reads.
 *
 * @param props - the reader
 * @returns the count and the rise as text
 */
function Probe({ read, enabled = true }: { readonly read: () => Promise<number>; readonly enabled?: boolean }): ReactElement {
  const { count, risen } = useUnreadCount(read, enabled);
  return (
    <p>
      <span data-testid="count">{count === null ? "none" : String(count)}</span>
      <span data-testid="risen">{risen === null ? "none" : String(risen)}</span>
    </p>
  );
}

/**
 * Lets the timers run on by a span, with the promises they start.
 *
 * @param ms - the span
 */
async function pass(ms: number): Promise<void> {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });
}

beforeEach(() => {
  vi.useFakeTimers();
  visibility = "visible";
  vi.spyOn(document, "visibilityState", "get").mockImplementation(() => visibility);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("nextPollDelay", () => {
  it("waits the interval while the server answers, and doubles it after each failure up to a limit", () => {
    expect(nextPollDelay(0)).toBe(POLL_INTERVAL_MS);
    expect(nextPollDelay(1)).toBe(POLL_INTERVAL_MS * 2);
    expect(nextPollDelay(2)).toBe(POLL_INTERVAL_MS * 4);
    expect(nextPollDelay(30)).toBe(MAX_POLL_INTERVAL_MS);
  });
});

describe("useUnreadCount", () => {
  it("reads at once and then once each interval", async () => {
    const read = vi.fn(() => Promise.resolve(2));
    render(<Probe read={read} />);
    await pass(0);
    expect(screen.getByTestId("count").textContent).toBe("2");
    expect(read).toHaveBeenCalledTimes(1);
    await pass(POLL_INTERVAL_MS - 1);
    expect(read).toHaveBeenCalledTimes(1);
    await pass(1);
    expect(read).toHaveBeenCalledTimes(2);
  });

  it("does not read while the tab is hidden, and reads again when it shows after a while", async () => {
    const read = vi.fn(() => Promise.resolve(1));
    render(<Probe read={read} />);
    await pass(0);
    setVisibility("hidden");
    await pass(POLL_INTERVAL_MS * 10);
    expect(read).toHaveBeenCalledTimes(1);
    setVisibility("visible");
    await pass(0);
    expect(read).toHaveBeenCalledTimes(2);
  });

  it("does not read again on a quick switch back to the tab", async () => {
    const read = vi.fn(() => Promise.resolve(1));
    render(<Probe read={read} />);
    await pass(0);
    setVisibility("hidden");
    await pass(FRESH_ENOUGH_MS / 3);
    setVisibility("visible");
    await pass(0);
    expect(read).toHaveBeenCalledTimes(1);
    await pass(POLL_INTERVAL_MS);
    expect(read).toHaveBeenCalledTimes(2);
  });

  it("backs off while the server fails, and keeps the last count it had", async () => {
    let fail = false;
    const read = vi.fn(() => (fail ? Promise.reject(new Error("down")) : Promise.resolve(4)));
    render(<Probe read={read} />);
    await pass(0);
    fail = true;
    await pass(POLL_INTERVAL_MS);
    expect(read).toHaveBeenCalledTimes(2);
    await pass(POLL_INTERVAL_MS * 2 - 1);
    expect(read).toHaveBeenCalledTimes(2);
    await pass(1);
    expect(read).toHaveBeenCalledTimes(3);
    await pass(POLL_INTERVAL_MS * 4);
    expect(read).toHaveBeenCalledTimes(4);
    expect(screen.getByTestId("count").textContent).toBe("4");
    fail = false;
    await pass(POLL_INTERVAL_MS * 8);
    expect(read).toHaveBeenCalledTimes(5);
    await pass(POLL_INTERVAL_MS);
    expect(read).toHaveBeenCalledTimes(6);
  });

  it("reads again when the inbox changes on the page", async () => {
    const read = vi.fn(() => Promise.resolve(3));
    render(<Probe read={read} />);
    await pass(0);
    act(() => announceInboxChanged());
    await pass(0);
    expect(read).toHaveBeenCalledTimes(2);
  });

  it("names a rise once and clears it when the count falls", async () => {
    const counts = [1, 1, 3, 3, 0];
    const read = vi.fn(() => Promise.resolve(counts.shift() ?? 0));
    render(<Probe read={read} />);
    await pass(0);
    expect(screen.getByTestId("risen").textContent).toBe("none");
    await pass(POLL_INTERVAL_MS);
    expect(screen.getByTestId("risen").textContent).toBe("none");
    await pass(POLL_INTERVAL_MS);
    expect(screen.getByTestId("risen").textContent).toBe("3");
    await pass(POLL_INTERVAL_MS);
    expect(screen.getByTestId("risen").textContent).toBe("3");
    await pass(POLL_INTERVAL_MS);
    expect(screen.getByTestId("count").textContent).toBe("0");
    expect(screen.getByTestId("risen").textContent).toBe("none");
  });

  it("reads nothing and forgets the count while nobody is signed in", async () => {
    const read = vi.fn(() => Promise.resolve(3));
    const { rerender } = render(<Probe read={read} />);
    await pass(0);
    rerender(<Probe read={read} enabled={false} />);
    await pass(POLL_INTERVAL_MS * 3);
    expect(read).toHaveBeenCalledTimes(1);
    expect(screen.getByTestId("count").textContent).toBe("none");
  });
});
