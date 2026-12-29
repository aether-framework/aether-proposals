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
 * Tests what the discussions page reads from its address and shows of each topic.
 *
 * @packageDocumentation
 */

import { describe, expect, it } from "vitest";

import type { Discussion } from "@/api/types.ts";
import { addressOf, emptyOf, resolvedOf, rowOf, searchOf, type TopicShow } from "@/pages/topics/topics-model.ts";

/** A topic as the server sends it, open and unread. */
const TOPIC: Discussion = {
  number: 7,
  kind: "topic",
  title: "Camera shake",
  proposal: null,
  promotedTo: null,
  resolution: null,
  createdAt: "2026-12-20T10:00:00Z",
  createdBy: { person: "11111111-1111-1111-1111-111111111111", kind: "person" },
  phase: "open",
  lastSeq: 4,
  reviews: [],
  decisions: [],
  read: null,
};

describe("the address", () => {
  it("reads and writes the words and the filter, leaving the defaults out", () => {
    expect(addressOf("")).toEqual({ q: "", show: "all" });
    expect(addressOf("?q=camera%20shake&show=resolved")).toEqual({ q: "camera shake", show: "resolved" });
    expect(addressOf("show=nonsense").show).toBe("all");
    expect(searchOf({ q: "  ", show: "all" })).toBe("");
    expect(searchOf({ q: " 100% ", show: "open" })).toBe("?q=100%25&show=open");
  });

  it("survives a round trip for every filter", () => {
    for (const show of ["all", "open", "resolved"] as const satisfies readonly TopicShow[]) {
      const address = { q: "a & b?", show };
      expect(addressOf(searchOf(address))).toEqual(address);
    }
  });

  it("asks the server for exactly the chosen topics", () => {
    expect(resolvedOf("all")).toBeUndefined();
    expect(resolvedOf("open")).toBe(false);
    expect(resolvedOf("resolved")).toBe(true);
  });
});

describe("a row", () => {
  it("shows an open topic with its starter, posts and nothing unread without a sign-in", () => {
    expect(rowOf(TOPIC)).toEqual({
      number: 7,
      title: "Camera shake",
      starter: "11111111-1111-1111-1111-111111111111",
      openedAt: "2026-12-20T10:00:00Z",
      posts: 4,
      unread: 0,
      status: "open",
      proposal: null,
    });
  });

  it("says resolved, and that it became a proposal before that it was resolved", () => {
    const resolution = { at: "2026-12-21T10:00:00Z", by: { person: "00000000-0000-4000-8000-00000000000a", kind: "person" } as const, note: "" };
    expect(rowOf({ ...TOPIC, resolution }).status).toBe("resolved");
    expect(rowOf({ ...TOPIC, resolution, promotedTo: 3, phase: "closed" })).toMatchObject({ status: "became", proposal: 3 });
    // Closed alone is not resolved: a promoted topic is closed to posts without a resolution.
    expect(rowOf({ ...TOPIC, phase: "closed" }).status).toBe("open");
  });

  it("counts what the reader has not read", () => {
    expect(rowOf({ ...TOPIC, read: { lastSeq: 4, lastReadSeq: 1, unreadCount: 2 } }).unread).toBe(2);
  });

  it("stands up to an older server that leaves the new fields out", () => {
    const older: Discussion = { ...TOPIC };
    delete (older as { createdBy?: unknown }).createdBy;
    delete (older as { createdAt?: unknown }).createdAt;
    delete (older as { resolution?: unknown }).resolution;
    expect(rowOf(older)).toMatchObject({ starter: null, openedAt: null, status: "open" });
  });
});

describe("an empty list", () => {
  it("invites the first topic only when there is none at all", () => {
    expect(emptyOf({ q: "", show: "all" })).toBe("none");
    expect(emptyOf({ q: "x", show: "all" })).toBe("no-match");
    expect(emptyOf({ q: "x", show: "open" })).toBe("no-match");
    expect(emptyOf({ q: " ", show: "open" })).toBe("no-open");
    expect(emptyOf({ q: "", show: "resolved" })).toBe("no-resolved");
  });
});
