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
 * Keeps the number of unread inbox entries current at a calm pace: once a minute while the tab is seen, not at all
 * while it is hidden, at once when it is seen again or the inbox changed, and slower after each failure.
 *
 * @packageDocumentation
 */

import { useEffect, useRef, useState } from "react";

/** How long the count rests between two reads while the tab is seen. */
export const POLL_INTERVAL_MS = 60_000;

/** The longest rest after failures. */
export const MAX_POLL_INTERVAL_MS = 15 * 60_000;

/** A count younger than this is not read again when the tab is seen again. */
export const FRESH_ENOUGH_MS = 15_000;

/** The window event that tells the count to read again at once, sent after the inbox changed. */
export const INBOX_CHANGED = "proposals:inbox-changed";

/** Tells every unread count on the page that the inbox changed, so it reads again now. */
export function announceInboxChanged(): void {
  window.dispatchEvent(new Event(INBOX_CHANGED));
}

/**
 * Returns how long to rest before the next read.
 *
 * @param failures - how many reads in a row failed
 * @returns the rest in milliseconds: the interval, doubled for each failure, at most {@link MAX_POLL_INTERVAL_MS}
 */
export function nextPollDelay(failures: number): number {
  return Math.min(POLL_INTERVAL_MS * 2 ** Math.max(0, Math.min(failures, 10)), MAX_POLL_INTERVAL_MS);
}

/** The count and what to announce about it. */
export interface UnreadCount {
  /** The number of unread entries; `null` until the first read answered. */
  readonly count: number | null;
  /**
   * The count when it last rose since the page opened, for a polite announcement; `null` while it did not or after
   * the count fell again. A count that stays or falls is never announced.
   */
  readonly risen: number | null;
}

/** The count before the first read and while nobody is signed in. */
const NOTHING: UnreadCount = { count: null, risen: null };

/**
 * Reads the unread count while `enabled`.
 *
 * @param read - reads the count from the server
 * @param enabled - whether somebody is signed in; reading stops and the count clears otherwise
 * @returns the count and its last rise
 */
export function useUnreadCount(read: () => Promise<number>, enabled: boolean): UnreadCount {
  const [state, setState] = useState<UnreadCount>(NOTHING);
  const reader = useRef(read);
  useEffect(() => {
    reader.current = read;
  });

  useEffect(() => {
    if (!enabled) return;
    let live = true;
    let timer: ReturnType<typeof setTimeout> | null = null;
    let failures = 0;
    let readAt = 0;
    let busy = false;
    // A change announced while a read is under way may not be in its answer; it is read once more right after.
    let again = false;
    let last: number | null = null;

    const hidden = () => typeof document !== "undefined" && document.visibilityState === "hidden";
    const rest = (delay: number) => {
      if (timer !== null) clearTimeout(timer);
      timer = hidden() ? null : setTimeout(tick, delay);
    };
    const tick = () => {
      timer = null;
      if (!live || hidden()) return;
      if (busy) {
        again = true;
        return;
      }
      busy = true;
      again = false;
      reader.current().then(
        (count) => {
          busy = false;
          if (!live) return;
          failures = 0;
          readAt = Date.now();
          const rose = last !== null && count > last;
          last = count;
          // A fall clears the last rise, so the announcement never names a count that no longer holds.
          setState((previous) => ({ count, risen: rose ? count : last !== null && previous.count !== null && count < previous.count ? null : previous.risen }));
          rest(again ? 0 : nextPollDelay(0));
        },
        () => {
          busy = false;
          if (!live) return;
          failures += 1;
          rest(nextPollDelay(failures));
        },
      );
    };
    const seen = () => {
      if (hidden()) {
        if (timer !== null) clearTimeout(timer);
        timer = null;
      } else if (Date.now() - readAt >= FRESH_ENOUGH_MS) {
        tick();
      } else {
        rest(readAt + POLL_INTERVAL_MS - Date.now());
      }
    };
    const changed = () => tick();

    tick();
    document.addEventListener("visibilitychange", seen);
    window.addEventListener(INBOX_CHANGED, changed);
    return () => {
      live = false;
      // A person signed out leaves no count behind for the next one.
      setState(NOTHING);
      if (timer !== null) clearTimeout(timer);
      document.removeEventListener("visibilitychange", seen);
      window.removeEventListener(INBOX_CHANGED, changed);
    };
  }, [enabled]);

  return enabled ? state : NOTHING;
}
