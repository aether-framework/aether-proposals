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

import type { DecisionView, RevisionSummary, StateDefinition, TrailEntry } from "@/api/types.ts";
import { historyOf, latestMoveOf, type HistoryInput } from "@/pages/proposal/history/history-model.ts";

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

const STATES: readonly StateDefinition[] = [
  { key: "draft", name: "Draft", kind: "draft" },
  { key: "review", name: "Review", kind: "review" },
  { key: "returned", name: "Returned for revision", kind: "parked" },
  { key: "accepted", name: "Accepted", kind: "accepted" },
  { key: "withdrawn", name: "Withdrawn", kind: "closed" },
];

const DANA = "00000000-0000-0000-0000-00000000000d";
const MAX = "00000000-0000-0000-0000-00000000000a";

/**
 * Makes one trail entry.
 *
 * @param seq - its number
 * @param fields - what differs from a move by Dana
 * @returns the entry
 */
function entry(seq: number, fields: Partial<TrailEntry>): TrailEntry {
  return {
    seq,
    kind: "transition",
    at: `2026-12-2${String(Math.min(seq, 9))}T10:00:00Z`,
    actor: { person: DANA, kind: "person" },
    from: "review",
    to: "returned",
    reason: "",
    revision: 1,
    templateVersion: 1,
    ...fields,
  };
}

/**
 * Makes the input of the history.
 *
 * @param trail - the trail
 * @param versions - the published versions
 * @param decisions - the decisions
 * @returns the input
 */
function input(trail: readonly TrailEntry[], versions: readonly RevisionSummary[] = [], decisions: readonly DecisionView[] = []): HistoryInput {
  return {
    trail,
    versions,
    decisions,
    names: new Map([
      [DANA, "Dana Weber"],
      [MAX, "Max Becker"],
    ]),
    states: new Map([[1, STATES]]),
    someone: "Someone",
  };
}

/**
 * Makes a random but well-formed trail with versions and decisions, as the server writes them.
 *
 * @param random - the random source
 * @returns the input
 */
function randomInput(random: () => number): HistoryInput {
  const kinds = ["transition", "asked", "ask-declined", "review-opened", "review-extended", "review-closed", "renamed"];
  const trail: TrailEntry[] = [
    entry(1, {
      kind: "created",
      from: null,
      to: "draft",
      revision: null,
      at: "2026-12-01T09:00:00Z",
    }),
  ];
  const versions: RevisionSummary[] = [];
  const decisions: DecisionView[] = [];
  let state = "draft";
  let clock = Date.parse("2026-12-01T09:00:00Z");
  const count = 1 + Math.floor(random() * 25);
  for (let index = 0; index < count; index += 1) {
    // Equal moments happen: a version published and moved to review in one step.
    clock += random() < 0.3 ? 0 : Math.floor(random() * 86_400_000);
    const at = new Date(clock).toISOString();
    if (random() < 0.3) {
      versions.push({
        number: versions.length + 1,
        title: "T",
        message: random() < 0.5 ? "" : "Changes",
        author: { person: MAX, kind: "person" },
        createdAt: at,
      });
      continue;
    }
    const kind = kinds[Math.floor(random() * kinds.length)] ?? "transition";
    const to = kind === "transition" ? (STATES[Math.floor(random() * STATES.length)]?.key ?? "review") : state;
    const seq = trail.length + 1;
    const hidden = random() < 0.1;
    trail.push(
      entry(seq, {
        kind,
        at,
        from: state,
        to,
        reason: hidden ? "" : random() < 0.5 ? `reason ${String(seq)}` : "",
        reasonHidden: hidden,
        actor: random() < 0.2 ? { person: "unknown", kind: "agent", agent: "Helper" } : { person: random() < 0.5 ? DANA : MAX, kind: "person" },
      }),
    );
    if (kind === "transition" && to === "accepted") {
      decisions.push({
        post: seq * 10,
        trailSeq: seq,
        decidedAt: at,
        decidedBy: { person: DANA, kind: "person" },
        from: state,
        to,
        revision: versions.length,
        answers: [],
      });
    }
    if (kind === "transition") state = to;
  }
  return { ...input(trail, versions, decisions) };
}

describe("the history of a proposal", () => {
  it("shows every trail entry and every version exactly once, newest first, over seeded trails", () => {
    for (let seed = 1; seed <= 300; seed += 1) {
      const given = randomInput(randomOf(seed));
      const lines = historyOf(given);
      const keys = lines.map((line) => line.key);
      const expected = [...given.trail.map((item) => `trail-${String(item.seq)}`), ...given.versions.map((version) => `version-${String(version.number)}`)];
      expect(keys.toSorted(), `seed ${String(seed)}`).toEqual(expected.toSorted());
      expect(new Set(keys).size, `seed ${String(seed)}`).toBe(keys.length);
      const times = lines.map((line) => Date.parse(line.at));
      expect(
        times.every((time, index) => index === 0 || time <= (times[index - 1] ?? time)),
        `seed ${String(seed)}`,
      ).toBe(true);
    }
  });

  it("never shows a reason the server withheld, and links every decision to its post, over seeded trails", () => {
    for (let seed = 1; seed <= 300; seed += 1) {
      const given = randomInput(randomOf(seed));
      for (const line of historyOf(given)) {
        if (line.kind === "published") continue;
        const source = given.trail.find((item) => item.seq === line.seq);
        if (source?.reasonHidden === true) {
          expect(line.reason, `seed ${String(seed)}`).toBe("");
          expect(line.reasonHidden, `seed ${String(seed)}`).toBe(true);
        }
        const decision = given.decisions.find((item) => item.trailSeq === line.seq);
        expect(line.post, `seed ${String(seed)}`).toBe(decision === undefined ? null : `post-${String(decision.post)}`);
      }
    }
  });

  it("puts a move above the version published at the same moment, as it happened after it", () => {
    const at = "2026-12-24T10:00:00Z";
    const lines = historyOf(
      input(
        [
          entry(1, {
            kind: "created",
            from: null,
            to: "draft",
            revision: null,
            at: "2026-12-20T10:00:00Z",
          }),
          entry(2, { at, from: "draft", to: "review" }),
        ],
        [
          {
            number: 1,
            title: "T",
            message: "",
            author: { person: MAX, kind: "person" },
            createdAt: at,
          },
        ],
      ),
    );
    expect(lines.map((line) => line.key)).toEqual(["trail-2", "version-1", "trail-1"]);
  });

  it("names people, falls back for those it cannot name, and names the agent that acted for someone", () => {
    const lines = historyOf(
      input([
        entry(1, {
          kind: "created",
          from: null,
          to: "draft",
          actor: { person: "gone", kind: "person" },
        }),
        entry(2, { actor: { person: MAX, kind: "agent", agent: "Helper" } }),
      ]),
    );
    expect(lines.find((line) => line.key === "trail-1")?.actor).toEqual({
      name: "Someone",
      agent: null,
    });
    expect(lines.find((line) => line.key === "trail-2")?.actor).toEqual({
      name: "Max Becker",
      agent: "Helper",
    });
  });

  it("names states in the words of the template version the entry was written in, and keeps an unknown key readable", () => {
    const given = input([entry(1, { from: "review", to: "returned", templateVersion: 2 }), entry(2, { from: "returned", to: "gone", templateVersion: 1 })]);
    const lines = historyOf({
      ...given,
      states: new Map([
        ...given.states,
        [
          2,
          [
            {
              key: "returned",
              name: "Back with the author",
              kind: "parked" as const,
            },
          ],
        ],
      ]),
    });
    const second = lines.find((line) => line.key === "trail-1");
    const first = lines.find((line) => line.key === "trail-2");
    expect(second?.kind === "published" ? null : second?.to).toEqual({
      key: "returned",
      name: "Back with the author",
      kind: "parked",
    });
    expect(first?.kind === "published" ? null : first?.to).toEqual({
      key: "gone",
      name: "gone",
      kind: "review",
    });
  });
});

describe("the newest move", () => {
  it("is the move that put the proposal where it is, with its reason, even when asks and reviews came after", () => {
    const trail = [
      entry(1, { kind: "created", from: null, to: "draft" }),
      entry(2, {
        from: "draft",
        to: "review",
        actor: { person: MAX, kind: "person" },
      }),
      entry(3, {
        from: "review",
        to: "returned",
        reason: "Say what happens to flipped tiles.",
      }),
      entry(4, {
        kind: "asked",
        from: "returned",
        to: "review",
        reason: "Please look again",
        actor: { person: MAX, kind: "person" },
      }),
    ];
    const move = latestMoveOf(input(trail));
    expect(move?.seq).toBe(3);
    expect(move?.reason).toBe("Say what happens to flipped tiles.");
    expect(move?.actor.name).toBe("Dana Weber");
    expect(move?.to.name).toBe("Returned for revision");
  });

  it("is nothing when the newest move gave no reason, so an older reason never stands for a newer move", () => {
    const trail = [
      entry(1, { kind: "created", from: null, to: "draft" }),
      entry(2, { from: "review", to: "returned", reason: "Old reason" }),
      entry(3, { from: "returned", to: "review", reason: "" }),
    ];
    expect(latestMoveOf(input(trail))).toBeNull();
  });

  it("keeps an acceptance's reason when a delivery without a note follows it, and names the delivery", () => {
    const decision = (seq: number, from: string, to: string): DecisionView => ({
      post: seq * 10,
      trailSeq: seq,
      decidedAt: `2026-12-2${String(seq)}T10:00:00Z`,
      decidedBy: { person: DANA, kind: "person" },
      from,
      to,
      revision: 1,
      answers: [],
    });
    const trail = [
      entry(1, { kind: "created", from: null, to: "draft" }),
      entry(2, { from: "review", to: "accepted", reason: "Good idea, comes in 0.5." }),
      entry(3, { from: "accepted", to: "implemented", reason: "" }),
    ];
    const move = latestMoveOf(input(trail, [], [decision(2, "review", "accepted"), decision(3, "accepted", "implemented")]));
    expect(move?.seq).toBe(2);
    expect(move?.reason).toBe("Good idea, comes in 0.5.");
    expect(move?.then?.to.key).toBe("implemented");
    expect(move?.then?.at).toBe("2026-12-23T10:00:00Z");

    // A move without a note that is no decision, or one after a move that was none, still shows nothing.
    expect(latestMoveOf(input(trail, [], [decision(2, "review", "accepted")]))).toBeNull();
    const reopened = [...trail.slice(0, 2), entry(3, { from: "accepted", to: "review", reason: "" }), entry(4, { from: "review", to: "implemented", reason: "" })];
    expect(latestMoveOf(input(reopened, [], [decision(2, "review", "accepted"), decision(4, "review", "implemented")]))).toBeNull();
  });

  it("stays, without words, when the reason is withheld from the reader", () => {
    const trail = [
      entry(1, { kind: "created", from: null, to: "draft" }),
      entry(2, {
        from: "review",
        to: "accepted",
        reason: "",
        reasonHidden: true,
      }),
    ];
    const move = latestMoveOf(input(trail));
    expect(move?.reasonHidden).toBe(true);
    expect(move?.reason).toBe("");
  });

  it("is nothing for a proposal that never moved", () => {
    expect(
      latestMoveOf(
        input([
          entry(1, {
            kind: "created",
            from: null,
            to: "draft",
            reason: "imported from XIP-0001.md",
          }),
        ]),
      ),
    ).toBeNull();
    expect(latestMoveOf(input([]))).toBeNull();
  });
});
