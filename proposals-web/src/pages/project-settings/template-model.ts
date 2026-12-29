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
 * The template editor's model: a working copy of a definition that remembers where each state, field, section and
 * group came from, so that a changed key becomes a rename and a removed part a retirement, and the server keeps every
 * proposal's text across the new version.
 *
 * @packageDocumentation
 */

import type { StateKind } from "@/api/types.ts";
import type {
  FullTemplate,
  Guards,
  TemplateChange,
  TemplateField,
  TemplateGroup,
  TemplateSection,
  TemplateState,
  TemplateTransition,
  TransitionRole,
} from "@/api/settings-client.ts";

/** A part of the working copy with the key it had in the published version, or null if it is new. */
export interface Tracked<Item> {
  /** The key in the published version, or null for a part added here. */
  readonly origin: string | null;
  /** The part as edited. */
  readonly item: Item;
}

/** The working copy of a template. */
export interface TemplateDraft {
  /** The template's name. */
  readonly name: string;
  /** The states, in order. */
  readonly states: readonly Tracked<TemplateState>[];
  /** The moves between states, by the states' current keys. */
  readonly transitions: readonly TemplateTransition[];
  /** The header fields, in order. */
  readonly fields: readonly Tracked<TemplateField>[];
  /** The text sections, in order. */
  readonly sections: readonly Tracked<TemplateSection>[];
  /** The groups. */
  readonly groups: readonly Tracked<TemplateGroup>[];
  /** Whether a decision closes the discussion. */
  readonly afterDecision: "open" | "closed";
}

/** The state kinds that mean a decision was taken. */
export const DECIDED_KINDS: ReadonlySet<StateKind> = new Set<StateKind>(["accepted", "delivered", "closed"]);

/** The guards of a move that checks nothing. */
export const NO_GUARDS: Guards = { requiredFilled: false, decisionNote: false, noOpenObjections: false, minimumReviewDays: 0 };

const track = <Item extends { readonly key: string }>(items: readonly Item[]): Tracked<Item>[] =>
  items.map((item) => ({ origin: item.key, item }));

/**
 * Starts a working copy of a published definition.
 *
 * @param definition - the published definition
 * @returns the working copy, every part tracked to its key
 */
export function draftOf(definition: FullTemplate): TemplateDraft {
  return {
    name: definition.name,
    states: track(definition.states),
    transitions: definition.transitions,
    fields: track(definition.fields),
    sections: track(definition.sections),
    groups: track(definition.groups),
    afterDecision: definition.discussion.afterDecision,
  };
}

/**
 * Turns a working copy back into a definition for the server.
 *
 * @param draft - the working copy
 * @returns the definition
 */
export function definitionOf(draft: TemplateDraft): FullTemplate {
  return {
    name: draft.name,
    states: draft.states.map((state) => state.item),
    transitions: draft.transitions,
    fields: draft.fields.map((field) => field.item),
    sections: draft.sections.map((section) => section.item),
    groups: draft.groups.map((group) => group.item),
    discussion: { afterDecision: draft.afterDecision },
  };
}

const keyed = <Item extends { readonly key: string }>(
  parts: readonly Tracked<Item>[],
  published: readonly string[],
  rename: TemplateChange["kind"] | null,
  retire: TemplateChange["kind"] | null,
): TemplateChange[] => {
  const changes: TemplateChange[] = [];
  for (const key of published) {
    const kept = parts.find((part) => part.origin === key);
    if (kept === undefined) {
      if (retire !== null) changes.push({ kind: retire, from: key, to: null });
    } else if (kept.item.key !== key && rename !== null) {
      changes.push({ kind: rename, from: key, to: kept.item.key });
    }
  }
  return changes;
};

/**
 * Says what the edits mean for existing proposals: every changed key a rename that carries their text along, every
 * removed section, field or group a retirement that moves its text to each proposal's retired part. A removed state
 * has no retirement; the server's preview names the proposals that still sit in it.
 *
 * @param draft     - the working copy
 * @param published - the published definition it started from
 * @param retiredValues - the fields whose refused values move to the retired part
 * @returns the changes, in the order the server applies them
 */
export function changesOf(draft: TemplateDraft, published: FullTemplate, retiredValues: readonly string[] = []): TemplateChange[] {
  return [
    ...keyed(draft.states, published.states.map((state) => state.key), "rename-state", null),
    ...keyed(draft.sections, published.sections.map((section) => section.key), "rename-section", "retire-section"),
    ...keyed(draft.fields, published.fields.map((field) => field.key), "rename-field", "retire-field"),
    ...keyed(draft.groups, published.groups.map((group) => group.key), "rename-group", "retire-group"),
    ...retiredValues.map((key): TemplateChange => ({ kind: "retire-invalid-values", from: key, to: null })),
  ];
}

/**
 * Makes a key from a name: lower case letters, digits and dashes, unique among the taken keys.
 *
 * @param name  - the name
 * @param taken - the keys in use
 * @returns a free key, never empty
 */
export function keyFor(name: string, taken: readonly string[]): string {
  const stem =
    name
      .normalize("NFKD")
      .replace(/[\u0300-\u036f]/gu, "")
      .toLowerCase()
      .replace(/[^a-z0-9]+/gu, "-")
      .replace(/^-+|-+$/gu, "")
      .slice(0, 40) || "part";
  const base = /^[a-z]/u.test(stem) ? stem : `p-${stem}`;
  let key = base;
  for (let suffix = 2; taken.includes(key); suffix++) key = `${base}-${String(suffix)}`;
  return key;
}

/**
 * Moves a part up or down.
 *
 * @param items - the list
 * @param index - the part's position
 * @param delta - -1 for up, 1 for down
 * @returns the reordered list, or the same list if the part is already at the end
 */
export function moved<Item>(items: readonly Item[], index: number, delta: -1 | 1): readonly Item[] {
  const target = index + delta;
  if (target < 0 || target >= items.length) return items;
  const copy = [...items];
  const [item] = copy.splice(index, 1);
  if (item !== undefined) copy.splice(target, 0, item);
  return copy;
}

/**
 * Gives a state a new key and carries the moves and the "required from" marks that point at it along.
 *
 * @param draft - the working copy
 * @param index - the state's position
 * @param key   - the new key
 * @returns the changed copy
 */
export function withStateKey(draft: TemplateDraft, index: number, key: string): TemplateDraft {
  const old = draft.states[index]?.item.key;
  if (old === undefined || old === key) return draft;
  const swap = (value: string | null) => (value === old ? key : value);
  return {
    ...draft,
    states: draft.states.map((state, at) => (at === index ? { ...state, item: { ...state.item, key } } : state)),
    transitions: draft.transitions.map((move) => ({ ...move, from: move.from === old ? key : move.from, to: move.to === old ? key : move.to })),
    fields: draft.fields.map((field) => ({ ...field, item: { ...field.item, requiredFrom: swap(field.item.requiredFrom) } })),
    sections: draft.sections.map((section) => ({ ...section, item: { ...section.item, requiredFrom: swap(section.item.requiredFrom) } })),
  };
}

/**
 * Adds a state at the end, reached from nowhere until a move points at it.
 *
 * @param draft - the working copy
 * @param name  - the state's name
 * @param kind  - what the state means
 * @returns the changed copy
 */
export function withNewState(draft: TemplateDraft, name: string, kind: StateKind): TemplateDraft {
  const key = keyFor(name, draft.states.map((state) => state.item.key));
  const text = kind === "draft" ? "editable" : DECIDED_KINDS.has(kind) ? "frozen" : "amendment";
  return { ...draft, states: [...draft.states, { origin: null, item: { key, name, kind, text, description: null } }] };
}

/**
 * Removes a state with every move that touches it, and clears the "required from" marks that point at it.
 *
 * @param draft - the working copy
 * @param index - the state's position
 * @returns the changed copy
 */
export function withoutState(draft: TemplateDraft, index: number): TemplateDraft {
  const key = draft.states[index]?.item.key;
  if (key === undefined) return draft;
  const clear = (value: string | null) => (value === key ? null : value);
  return {
    ...draft,
    states: draft.states.filter((_, at) => at !== index),
    transitions: draft.transitions.filter((move) => move.from !== key && move.to !== key),
    fields: draft.fields.map((field) => ({ ...field, item: { ...field.item, requiredFrom: clear(field.item.requiredFrom) } })),
    sections: draft.sections.map((section) => ({ ...section, item: { ...section.item, requiredFrom: clear(section.item.requiredFrom) } })),
  };
}

/**
 * Adds a move between two states, by default for the owner, or does nothing if it exists.
 *
 * @param draft - the working copy
 * @param from  - the state it leaves
 * @param to    - the state it enters
 * @returns the changed copy
 */
export function withMove(draft: TemplateDraft, from: string, to: string): TemplateDraft {
  if (from === to || draft.transitions.some((move) => move.from === from && move.to === to)) return draft;
  const entered = draft.states.find((state) => state.item.key === to)?.item.kind;
  const who: TransitionRole[] = entered !== undefined && DECIDED_KINDS.has(entered) ? ["decider"] : ["owner"];
  return { ...draft, transitions: [...draft.transitions, { from, to, who, guards: null, ask: [] }] };
}

/**
 * Changes one move.
 *
 * @param draft  - the working copy
 * @param from   - the state the move leaves
 * @param to     - the state the move enters
 * @param change - what to set
 * @returns the changed copy
 */
export function withMoveChange(draft: TemplateDraft, from: string, to: string, change: Partial<Pick<TemplateTransition, "who" | "guards" | "ask">>): TemplateDraft {
  return {
    ...draft,
    transitions: draft.transitions.map((move) => (move.from === from && move.to === to ? { ...move, ...change } : move)),
  };
}

/**
 * Removes one move.
 *
 * @param draft - the working copy
 * @param from  - the state the move leaves
 * @param to    - the state the move enters
 * @returns the changed copy
 */
export function withoutMove(draft: TemplateDraft, from: string, to: string): TemplateDraft {
  return { ...draft, transitions: draft.transitions.filter((move) => !(move.from === from && move.to === to)) };
}

/**
 * Tells whether a working copy differs from the published definition.
 *
 * @param draft     - the working copy
 * @param published - the published definition
 * @returns true if publishing would make a new version with other content
 */
export function isChanged(draft: TemplateDraft, published: FullTemplate): boolean {
  return JSON.stringify(definitionOf(draft)) !== JSON.stringify(definitionOf(draftOf(published)));
}

/** A change to the steps or the moves between them, named by the steps' names, as a person reads it. */
export type FlowChange =
  | { readonly kind: "step-added"; readonly step: string }
  | { readonly kind: "step-removed"; readonly step: string }
  | { readonly kind: "step-renamed"; readonly from: string; readonly to: string }
  | { readonly kind: "move-added"; readonly from: string; readonly to: string; readonly who: readonly TransitionRole[] }
  | { readonly kind: "move-removed"; readonly from: string; readonly to: string }
  | { readonly kind: "who-changed"; readonly from: string; readonly to: string; readonly who: readonly TransitionRole[] }
  | { readonly kind: "ask-changed"; readonly from: string; readonly to: string; readonly ask: readonly TransitionRole[] }
  | { readonly kind: "checks-changed"; readonly from: string; readonly to: string };

/**
 * Lists what a working copy changes in the flow against the published definition: steps added, removed or renamed,
 * moves added or removed, and who makes, asks for or must satisfy a move; a changed minimum time under discussion is
 * left to the measured impact, which names the proposals it concerns. A step that keeps its place under a new
 * key is the same step; the moves of a removed step go with it and are not listed apart.
 *
 * @param draft     - the working copy
 * @param published - the published definition
 * @returns the changes, steps first, then moves in the order of the working copy
 */
export function flowChangesOf(draft: TemplateDraft, published: FullTemplate): FlowChange[] {
  const changes: FlowChange[] = [];
  const current = new Map<string, string>();
  const originOf = new Map<string, string>();
  for (const part of draft.states) {
    if (part.origin !== null) {
      current.set(part.origin, part.item.key);
      originOf.set(part.item.key, part.origin);
    }
  }
  const draftName = (key: string) => draft.states.find((part) => part.item.key === key)?.item.name ?? key;
  const publishedName = (key: string) => published.states.find((state) => state.key === key)?.name ?? key;
  for (const part of draft.states) {
    if (part.origin === null) {
      changes.push({ kind: "step-added", step: part.item.name });
    } else if (publishedName(part.origin) !== part.item.name) {
      changes.push({ kind: "step-renamed", from: publishedName(part.origin), to: part.item.name });
    }
  }
  for (const state of published.states) {
    if (!current.has(state.key)) changes.push({ kind: "step-removed", step: state.name });
  }
  const same = (a: readonly TransitionRole[], b: readonly TransitionRole[]) => a.length === b.length && a.every((role) => b.includes(role));
  for (const move of published.transitions) {
    const from = current.get(move.from);
    const to = current.get(move.to);
    if (from === undefined || to === undefined) continue;
    if (!draft.transitions.some((other) => other.from === from && other.to === to)) {
      changes.push({ kind: "move-removed", from: draftName(from), to: draftName(to) });
    }
  }
  for (const move of draft.transitions) {
    const from = originOf.get(move.from);
    const to = originOf.get(move.to);
    const before = from === undefined || to === undefined ? undefined : published.transitions.find((other) => other.from === from && other.to === to);
    const names = { from: draftName(move.from), to: draftName(move.to) };
    if (before === undefined) {
      changes.push({ kind: "move-added", ...names, who: move.who });
      continue;
    }
    if (!same(before.who, move.who)) changes.push({ kind: "who-changed", ...names, who: move.who });
    if (!same(before.ask, move.ask)) changes.push({ kind: "ask-changed", ...names, ask: move.ask });
    // The minimum time under discussion is told by the server's measure, with the proposals it lets through sooner.
    const checks = (guards: Guards | null) => ({ ...(guards ?? NO_GUARDS), minimumReviewDays: 0 });
    if (JSON.stringify(checks(before.guards)) !== JSON.stringify(checks(move.guards))) changes.push({ kind: "checks-changed", ...names });
  }
  return changes;
}
