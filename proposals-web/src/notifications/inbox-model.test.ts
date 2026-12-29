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

import { describe, expect, it } from "vitest";

import { actorsByProject, appendPage, groupEntries, markEntries, replaceEntry, sentenceOf } from "@/notifications/inbox-model.ts";
import type { InboxEntry } from "@/notifications/notifications-client.ts";
import { entryOf } from "@/notifications/testing/fixtures.ts";

/**
 * A seeded random number source, so a failing case can be run again.
 *
 * @param seed - the seed
 * @returns numbers from 0 up to 1
 */
function randomOf(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1_103_515_245 + 12_345) % 2_147_483_648;
    return state / 2_147_483_648;
  };
}

/**
 * Makes a list of entries over a few discussions in two projects.
 *
 * @param random - the random source
 * @returns the entries, unique by id
 */
function entriesOf(random: () => number): InboxEntry[] {
  return Array.from({ length: Math.floor(random() * 12) }, (_, index) =>
    entryOf(`e${String(index)}`, {
      project: random() < 0.5 ? "xini" : "aether",
      discussion: 1 + Math.floor(random() * 4),
      unread: random() < 0.5,
      lastActor: `actor-${String(Math.floor(random() * 3))}`,
    }),
  );
}

describe("groupEntries", () => {
  it("puts the entries of one discussion together, in the order the newest of each came", () => {
    const groups = groupEntries([
      entryOf("a", { discussion: 1, title: "First" }),
      entryOf("b", { discussion: 2, title: "Second" }),
      entryOf("c", { discussion: 1, unread: false }),
    ]);
    expect(groups.map((group) => group.key)).toEqual(["xini/1", "xini/2"]);
    expect(groups[0]?.entries.map((entry) => entry.id)).toEqual(["a", "c"]);
    expect(groups[0]?.unread).toBe(1);
    expect(groups[0]?.title).toBe("First");
  });

  it("keeps the same discussion number of two projects apart", () => {
    const groups = groupEntries([entryOf("a", { discussion: 1 }), entryOf("b", { project: "aether", discussion: 1 })]);
    expect(groups).toHaveLength(2);
  });

  it("loses no entry and shows none twice, over seeded lists", () => {
    for (let seed = 1; seed <= 200; seed += 1) {
      const entries = entriesOf(randomOf(seed));
      const groups = groupEntries(entries);
      const shown = groups.flatMap((group) => group.entries.map((entry) => entry.id));
      expect(shown.toSorted(), `seed ${String(seed)}`).toEqual(entries.map((entry) => entry.id).toSorted());
      for (const group of groups) {
        expect(new Set(group.entries.map((entry) => `${entry.project}/${String(entry.discussion)}`)).size).toBe(1);
        expect(group.unread).toBe(group.entries.filter((entry) => entry.unread).length);
      }
    }
  });
});

describe("appendPage", () => {
  it("adds an older page after the loaded entries and skips entries already shown", () => {
    const loaded = [entryOf("a"), entryOf("b")];
    const merged = appendPage(loaded, [entryOf("b", { unread: false }), entryOf("c")]);
    expect(merged.map((entry) => entry.id)).toEqual(["a", "b", "c"]);
    expect(merged[1]?.unread).toBe(true);
  });
});

describe("markEntries", () => {
  it("marks only the chosen entries, and a read entry keeps the time it was first read", () => {
    const entries = [entryOf("a"), entryOf("b", { unread: false, readAt: "2026-12-26T09:00:00Z" })];
    const read = markEntries(entries, new Set(["a", "b"]), false, "2026-12-27T12:00:00Z");
    expect(read.map((entry) => [entry.unread, entry.readAt])).toEqual([
      [false, "2026-12-27T12:00:00Z"],
      [false, "2026-12-26T09:00:00Z"],
    ]);
    const unread = markEntries(read, new Set(["b"]), true, "2026-12-27T12:00:00Z");
    expect(unread.map((entry) => entry.unread)).toEqual([false, true]);
    expect(unread[1]?.readAt).toBeNull();
  });

  it("marks all, and changes nothing else of an entry, over seeded lists", () => {
    for (let seed = 1; seed <= 100; seed += 1) {
      const entries = entriesOf(randomOf(seed));
      const marked = markEntries(entries, "all", false, "2026-12-27T12:00:00Z");
      expect(marked.every((entry) => !entry.unread && entry.readAt !== null)).toBe(true);
      marked.forEach((entry, index) => {
        expect({ ...entry, unread: true, readAt: null }).toEqual({ ...entries[index], unread: true, readAt: null });
      });
    }
  });
});

describe("replaceEntry", () => {
  it("takes the server's answer for one entry in its place", () => {
    const replaced = replaceEntry([entryOf("a"), entryOf("b")], entryOf("b", { unread: false, posts: 3 }));
    expect(replaced.map((entry) => [entry.id, entry.posts])).toEqual([
      ["a", 1],
      ["b", 3],
    ]);
  });
});

describe("sentenceOf", () => {
  it("tells a request to move on and a declined request as what was done, naming the state when the entry knows it", () => {
    expect(sentenceOf(entryOf("a", { reason: "request", posts: 0, to: "Review" })).key).toBe("request");
    expect(sentenceOf(entryOf("a", { reason: "declined", posts: 0, to: "Review" })).key).toBe("declined");
    expect(sentenceOf(entryOf("a", { reason: "request", posts: 0 })).key).toBe("requestAny");
    expect(sentenceOf(entryOf("a", { reason: "declined", posts: 0, to: null })).key).toBe("declinedAny");
  });

  it("gives every kind of news without a post a sentence of its own, never another kind's", () => {
    expect(sentenceOf(entryOf("a", { reason: "moved", posts: 0, to: "Returned for revision" })).key).toBe("moved");
    expect(sentenceOf(entryOf("a", { reason: "granted", posts: 0, to: "Review" })).key).toBe("granted");
    expect(sentenceOf(entryOf("a", { reason: "answered", posts: 0, version: 2, concern: true })).key).toBe("answeredConcern");
    expect(sentenceOf(entryOf("a", { reason: "answered", posts: 0, version: 2, concern: false })).key).toBe("answered");
    expect(sentenceOf(entryOf("a", { reason: "member", posts: 0, discussion: 0, to: "member" })).key).toBe("member");
    expect(sentenceOf(entryOf("a", { reason: "position", posts: 0, version: 1, to: "support" })).key).toBe("positionSupport");
    expect(sentenceOf(entryOf("a", { reason: "position", posts: 0, version: 1, to: "concern" })).key).toBe("positionConcern");
    expect(sentenceOf(entryOf("a", { reason: "position", posts: 0, version: 1, to: "objection" })).key).toBe("positionObjection");
  });

  it("keeps a concern a concern beside an unread decline of the same proposal", () => {
    const declined = entryOf("a", { reason: "declined", posts: 0, to: "Review" });
    const concern = entryOf("b", { reason: "concern", posts: 1, excerpt: "Tiles that are flipped?" });
    const [group] = groupEntries([concern, declined]);
    expect(group?.entries.map((entry) => sentenceOf(entry).key)).toEqual(["concern", "declined"]);
  });

  it("tells a mention, a concern and a decision as what was done, and activity by the number of posts", () => {
    expect(sentenceOf(entryOf("a", { reason: "mention" })).key).toBe("mention");
    expect(sentenceOf(entryOf("a", { reason: "concern" })).key).toBe("concern");
    expect(sentenceOf(entryOf("a", { reason: "decision", to: "Accepted" })).key).toBe("decision");
    expect(sentenceOf(entryOf("a", { reason: "decision" })).key).toBe("decisionAny");
    expect(sentenceOf(entryOf("a", { posts: 1 }))).toEqual({ key: "post", count: 1 });
    expect(sentenceOf(entryOf("a", { posts: 5 }))).toEqual({ key: "posts", count: 5 });
    expect(sentenceOf(entryOf("a", { posts: 0 }))).toEqual({ key: "news", count: 0 });
  });

  it("tells an answer to the person as an answer, alone or among other posts, but keeps a mention a mention", () => {
    expect(sentenceOf(entryOf("a", { posts: 1, replyToYou: true }))).toEqual({ key: "reply", count: 1 });
    expect(sentenceOf(entryOf("a", { posts: 3, replyToYou: true }))).toEqual({ key: "replies", count: 3 });
    expect(sentenceOf(entryOf("a", { reason: "mention", replyToYou: true })).key).toBe("mention");
    expect(sentenceOf(entryOf("a", { reason: "decision", to: "Accepted", replyToYou: true })).key).toBe("decision");
  });
});

describe("actorsByProject", () => {
  it("asks each project once for each person", () => {
    const wanted = actorsByProject([
      entryOf("a", { lastActor: "p1" }),
      entryOf("b", { lastActor: "p1" }),
      entryOf("c", { project: "aether", lastActor: "p1" }),
      entryOf("d", { lastActor: "p2" }),
    ]);
    expect([...wanted.entries()]).toEqual([
      ["xini", ["p1", "p2"]],
      ["aether", ["p1"]],
    ]);
  });
});
