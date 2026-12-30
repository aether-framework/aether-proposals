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

import { TEMPLATE } from "@/pages/project-settings/settings-fakes.ts";
import {
  changesOf,
  definitionOf,
  draftOf,
  flowChangesOf,
  isChanged,
  keyFor,
  removedParts,
  SECTION_NAMING,
  FIELD_NAMING,
  GROUP_NAMING,
  withAddedPart,
  withMove,
  withMoveChange,
  withNewState,
  withoutMove,
  withoutState,
  withRestoredState,
  withStateKey,
} from "@/pages/project-settings/template-model.ts";

/**
 * Draws numbers from a seed, so that a failing run can be repeated.
 *
 * @param seed - the seed
 * @returns the next number in [0, 1) on each call
 */
function random(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state * 1664525 + 1013904223) >>> 0;
    return state / 2 ** 32;
  };
}

describe("the template's working copy", () => {
  it("is unchanged straight after loading and round-trips the definition", () => {
    const draft = draftOf(TEMPLATE);
    expect(isChanged(draft, TEMPLATE)).toBe(false);
    expect(definitionOf(draft)).toEqual(TEMPLATE);
    expect(changesOf(draft, TEMPLATE)).toEqual([]);
  });

  it("carries the moves and the required-from of a renamed step along and reports the rename", () => {
    const draft = withStateKey(draftOf(TEMPLATE), 1, "discussion");
    const definition = definitionOf(draft);
    expect(definition.transitions.map((move) => `${move.from}>${move.to}`)).toEqual(["draft>discussion", "discussion>accepted"]);
    expect(definition.sections.find((section) => section.key === "motivation")?.requiredFrom).toBe("discussion");
    expect(changesOf(draft, TEMPLATE)).toEqual([{ kind: "rename-state", from: "review", to: "discussion" }]);
  });

  it("drops the moves of a removed step and never reports a step retirement", () => {
    const draft = withoutState(draftOf(TEMPLATE), 1);
    const definition = definitionOf(draft);
    expect(definition.states.map((state) => state.key)).toEqual(["draft", "accepted"]);
    expect(definition.transitions).toEqual([]);
    expect(definition.sections.find((section) => section.key === "motivation")?.requiredFrom).toBeNull();
    expect(changesOf(draft, TEMPLATE)).toEqual([]);
  });

  it("adds, edits and removes a move between steps", () => {
    let draft = withMove(draftOf(TEMPLATE), "draft", "accepted");
    expect(draft.transitions.find((move) => move.from === "draft" && move.to === "accepted")?.who).toEqual(["decider"]);
    draft = withMoveChange(draft, "draft", "accepted", { who: ["owner"], ask: ["author"] });
    expect(draft.transitions.find((move) => move.to === "accepted" && move.from === "draft")).toMatchObject({ who: ["owner"], ask: ["author"] });
    draft = withoutMove(draft, "draft", "accepted");
    expect(definitionOf(draft).transitions).toEqual(TEMPLATE.transitions);
  });

  it("gives a new step a free key and a text policy fitting its kind", () => {
    const draft = withNewState(draftOf(TEMPLATE), "Review", "parked");
    const added = draft.states.at(-1)?.item;
    expect(added?.key).not.toBe("review");
    expect(added?.kind).toBe("parked");
    expect(keyFor("Hello World!", ["hello-world"])).not.toBe("hello-world");
    expect(keyFor("Hello World!", [])).toBe("hello-world");
  });

  it("turns removed parts into retirements and changed keys into renames, never losing a part (seeded)", () => {
    for (let seed = 1; seed <= 200; seed++) {
      const next = random(seed);
      let draft = draftOf(TEMPLATE);
      const renamed = new Map<string, string>();
      const removed = new Set<string>();
      draft = {
        ...draft,
        sections: draft.sections.flatMap((part) => {
          const roll = next();
          if (roll < 0.3 && part.origin !== null) {
            removed.add(part.origin);
            return [];
          }
          if (roll < 0.6 && part.origin !== null) {
            const key = `${part.item.key}-${String(seed)}`;
            renamed.set(part.origin, key);
            return [{ ...part, item: { ...part.item, key } }];
          }
          return [part];
        }),
      };
      const changes = changesOf(draft, TEMPLATE);
      for (const section of TEMPLATE.sections) {
        const kept = draft.sections.some((part) => part.item.key === section.key);
        const accounted =
          kept ||
          changes.some((change) => change.kind === "retire-section" && change.from === section.key) ||
          changes.some((change) => change.kind === "rename-section" && change.from === section.key && change.to === renamed.get(section.key));
        expect(accounted, `seed ${String(seed)}: section ${section.key}`).toBe(true);
      }
      expect(changes.filter((change) => change.kind === "retire-section").map((change) => change.from).sort()).toEqual([...removed].sort());
    }
  });
});

describe("a part added under the name of one just removed", () => {
  const withoutDesign = () => {
    const draft = draftOf(TEMPLATE);
    return { ...draft, sections: draft.sections.filter((part) => part.origin !== "design") };
  };

  it("brings the published section back under the typed title instead of retiring it", () => {
    const draft = withoutDesign();
    expect(changesOf(draft, TEMPLATE)).toEqual([{ kind: "retire-section", from: "design", to: null }]);
    const sections = withAddedPart(draft.sections, TEMPLATE.sections, "  design ", SECTION_NAMING);
    const back = { ...draft, sections };
    expect(sections.at(-1)).toEqual({ origin: "design", item: { key: "design", title: "design", help: null, requiredFrom: null } });
    expect(changesOf(back, TEMPLATE)).toEqual([]);
    expect(removedParts(back.sections, TEMPLATE.sections)).toEqual([]);
  });

  it("keeps the published help and settings of a section it brings back", () => {
    const draft = draftOf(TEMPLATE);
    const without = { ...draft, sections: draft.sections.filter((part) => part.origin !== "motivation") };
    const sections = withAddedPart(without.sections, TEMPLATE.sections, "Motivation", SECTION_NAMING);
    expect(sections.at(-1)).toEqual({ origin: "motivation", item: TEMPLATE.sections[0] });
  });

  it("matches a published part by the key its name would get, too, for fields and groups alike", () => {
    const fields = withAddedPart([], TEMPLATE.fields, "TARGET VERSION", FIELD_NAMING);
    expect(fields).toEqual([{ origin: "target", item: { ...TEMPLATE.fields[0], name: "TARGET VERSION" } }]);
    const byKey = withAddedPart([], TEMPLATE.fields, "Target!", FIELD_NAMING);
    expect(byKey).toEqual([{ origin: "target", item: { ...TEMPLATE.fields[0], name: "Target!" } }]);
    const groups = withAddedPart([], TEMPLATE.groups, "core team", GROUP_NAMING);
    expect(groups).toEqual([{ origin: "core", item: { key: "core", name: "core team", description: null } }]);
  });

  it("adds a genuinely new section as new, with a free key", () => {
    const draft = draftOf(TEMPLATE);
    const sections = withAddedPart(draft.sections, TEMPLATE.sections, "Risks", SECTION_NAMING);
    expect(sections.at(-1)).toEqual({ origin: null, item: { key: "risks", title: "Risks", help: null, requiredFrom: null } });
    expect(changesOf({ ...draft, sections }, TEMPLATE)).toEqual([]);
  });

  it("adds a new section named like one still in the draft as new, never taking the kept one's place", () => {
    const draft = draftOf(TEMPLATE);
    const sections = withAddedPart(draft.sections, TEMPLATE.sections, "Design", SECTION_NAMING);
    expect(sections.at(-1)).toEqual({ origin: null, item: { key: "design-2", title: "Design", help: null, requiredFrom: null } });
    expect(changesOf({ ...draft, sections }, TEMPLATE)).toEqual([]);
  });

  it("still retires a removed section", () => {
    expect(changesOf(withoutDesign(), TEMPLATE)).toEqual([{ kind: "retire-section", from: "design", to: null }]);
    expect(removedParts(withoutDesign().sections, TEMPLATE.sections).map((item) => item.key)).toEqual(["design"]);
  });

  it("treats a new part that carries an unclaimed published key as that part, so it never retires a key it keeps", () => {
    const draft = withoutDesign();
    const typed = { ...draft, sections: [...draft.sections, { origin: null, item: { key: "design", title: "Entwurf", help: null, requiredFrom: null } }] };
    expect(changesOf(typed, TEMPLATE)).toEqual([]);
    expect(removedParts(typed.sections, TEMPLATE.sections)).toEqual([]);
    const fields = { ...draftOf(TEMPLATE), fields: TEMPLATE.fields.map((item) => ({ origin: null, item: { ...item, name: "Release" } })) };
    expect(changesOf(fields, TEMPLATE)).toEqual([]);
  });

  it("never sends a retirement of a key the new definition still has, over seeded edits (seeded)", () => {
    for (let seed = 1; seed <= 300; seed++) {
      const next = random(seed);
      let draft = draftOf(TEMPLATE);
      for (let step = 0; step < 6; step++) {
        const roll = next();
        if (roll < 0.35 && draft.sections.length > 0) {
          const at = Math.floor(next() * draft.sections.length);
          draft = { ...draft, sections: draft.sections.filter((_, index) => index !== at) };
        } else if (roll < 0.7) {
          const names = ["Design", "design", "Motivation", " MOTIVATION ", "Risks"];
          draft = { ...draft, sections: withAddedPart(draft.sections, TEMPLATE.sections, names[Math.floor(next() * names.length)] ?? "Risks", SECTION_NAMING) };
        } else if (draft.sections.length > 0) {
          const at = Math.floor(next() * draft.sections.length);
          // A new part may get a published key typed in; a kept part gets a key of its own.
          const origin = draft.sections[at]?.origin ?? null;
          const keys = origin === null ? ["design", "motivation", "other"] : [`${origin}-renamed`, origin];
          const key = keys[Math.floor(next() * keys.length)] ?? "other";
          if (!draft.sections.some((part, index) => index !== at && (part.item.key === key || part.origin === key))) {
            draft = { ...draft, sections: draft.sections.map((part, index) => (index === at ? { ...part, item: { ...part.item, key } } : part)) };
          }
        }
      }
      const keys = new Set(definitionOf(draft).sections.map((section) => section.key));
      const changes = changesOf(draft, TEMPLATE);
      for (const change of changes) {
        if (change.kind === "retire-section") expect(keys.has(change.from), `seed ${String(seed)}: retires ${change.from}`).toBe(false);
        if (change.kind === "rename-section") expect(keys.has(change.from), `seed ${String(seed)}: renames ${change.from} away`).toBe(false);
      }
      const removed = removedParts(draft.sections, TEMPLATE.sections).map((item) => item.key);
      for (const key of removed) expect(keys.has(key), `seed ${String(seed)}: lists ${key} as removed`).toBe(false);
      for (const section of TEMPLATE.sections) {
        const accounted = keys.has(section.key) || changes.some((change) => change.from === section.key);
        expect(accounted, `seed ${String(seed)}: section ${section.key}`).toBe(true);
      }
    }
  });

  it("brings a removed step back with its moves when a step of the same name is added", () => {
    const without = withoutState(draftOf(TEMPLATE), 1);
    const back = withNewState(without, "review", "draft", TEMPLATE);
    expect(back.states.at(-1)).toEqual({ origin: "review", item: { ...TEMPLATE.states[1], name: "review" } });
    expect(back.transitions).toEqual(withRestoredState(without, TEMPLATE, "review").transitions);
    expect(back.transitions.map((move) => `${move.from}>${move.to}`).sort()).toEqual(TEMPLATE.transitions.map((move) => `${move.from}>${move.to}`).sort());
    expect(changesOf(back, TEMPLATE)).toEqual([]);
    expect(flowChangesOf(back, TEMPLATE)).toEqual([{ kind: "step-renamed", from: "Review", to: "review" }]);
  });

  it("adds a genuinely new step as new", () => {
    const added = withNewState(draftOf(TEMPLATE), "Shelved", "closed", TEMPLATE);
    expect(added.states.at(-1)?.origin).toBeNull();
  });
});

describe("the flow changes a person reads before publishing", () => {
  it("names added and removed moves and new roles by the steps' names", () => {
    let draft = withMove(draftOf(TEMPLATE), "draft", "accepted");
    draft = withMoveChange(draft, "draft", "review", { ask: ["author"], who: ["author", "owner"] });
    draft = withoutMove(draft, "review", "accepted");
    expect(flowChangesOf(draft, TEMPLATE)).toEqual([
      { kind: "move-removed", from: "Review", to: "Accepted" },
      { kind: "who-changed", from: "Draft", to: "Review", who: ["author", "owner"] },
      { kind: "ask-changed", from: "Draft", to: "Review", ask: ["author"] },
      { kind: "move-added", from: "Draft", to: "Accepted", who: ["decider"] },
    ]);
  });

  it("keeps a step under a new key the same step and lists a removed step once, without its moves", () => {
    expect(flowChangesOf(withStateKey(draftOf(TEMPLATE), 1, "discussion"), TEMPLATE)).toEqual([]);
    expect(flowChangesOf(withoutState(draftOf(TEMPLATE), 1), TEMPLATE)).toEqual([{ kind: "step-removed", step: "Review" }]);
    expect(flowChangesOf(withNewState(draftOf(TEMPLATE), "Parked", "parked"), TEMPLATE)).toEqual([{ kind: "step-added", step: "Parked" }]);
  });

  it("reports nothing exactly when the steps and moves are what was published, over seeded random edits", () => {
    for (let seed = 1; seed <= 200; seed += 1) {
      const next = random(seed);
      let draft = draftOf(TEMPLATE);
      for (let step = 0; step < 4; step += 1) {
        const pick = next();
        const keys = draft.states.map((part) => part.item.key);
        const from = keys[Math.floor(next() * keys.length)] ?? "draft";
        const to = keys[Math.floor(next() * keys.length)] ?? "review";
        if (pick < 0.25 && from !== to) draft = withMove(draft, from, to);
        else if (pick < 0.5) draft = withoutMove(draft, from, to);
        else if (pick < 0.7 && draft.transitions.some((move) => move.from === from && move.to === to)) draft = withMoveChange(draft, from, to, { who: next() < 0.5 ? ["owner"] : ["decider"] });
        else if (pick < 0.85) draft = withStateKey(draft, Math.floor(next() * keys.length), `k${String(seed)}`);
        else draft = withMove(withoutMove(draft, from, to), from, to);
      }
      const flow = (definition: ReturnType<typeof definitionOf>) => {
        const name = (key: string) => definition.states.find((state) => state.key === key)?.name ?? key;
        return JSON.stringify({ states: definition.states.map((state) => state.name), moves: definition.transitions.map((move) => ({ ...move, from: name(move.from), to: name(move.to) })).sort((a, b) => `${a.from}>${a.to}`.localeCompare(`${b.from}>${b.to}`)) });
      };
      const unchanged = flow(definitionOf(draft)) === flow(TEMPLATE);
      expect(flowChangesOf(draft, TEMPLATE).length === 0, `seed ${String(seed)}`).toBe(unchanged);
    }
  });
});
