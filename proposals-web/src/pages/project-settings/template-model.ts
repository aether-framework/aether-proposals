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

/**
 * Resolves which published part each part of the working copy stands for. A part added here (origin null) whose key
 * is a published key no other part comes from is that published part: it keeps the key, so it is neither new nor a
 * reason to retire the published one. Without this, the editor would send a retirement of a key the new definition
 * still has, and the server would refuse it.
 *
 * @param parts     - the parts of the working copy
 * @param published - the keys of the published parts of the same kind
 * @returns the parts, each with the published key it stands for, or null if it is new
 */
export function claimedParts<Item extends { readonly key: string }>(parts: readonly Tracked<Item>[], published: readonly string[]): readonly Tracked<Item>[] {
  const known = new Set(published);
  const claimed = new Set(parts.flatMap((part) => (part.origin === null ? [] : [part.origin])));
  return parts.map((part) => {
    if (part.origin !== null || !known.has(part.item.key) || claimed.has(part.item.key)) return part;
    claimed.add(part.item.key);
    return { ...part, origin: part.item.key };
  });
}

/**
 * Lists the published parts no part of the working copy stands for, the ones publishing would retire.
 *
 * @param parts     - the parts of the working copy
 * @param published - the published parts of the same kind
 * @returns the removed published parts, in their published order
 */
export function removedParts<Item extends { readonly key: string }>(parts: readonly Tracked<Item>[], published: readonly Item[]): Item[] {
  const claimed = claimedParts(parts, published.map((item) => item.key));
  return published.filter((item) => !claimed.some((part) => part.origin === item.key));
}

/** How a kind of part is named, so that a part can be added, or brought back, by the name a person types. */
export interface PartNaming<Item> {
  /**
   * Reads a part's name.
   *
   * @param item - the part
   * @returns its name, as a person reads it
   */
  readonly nameOf: (item: Item) => string;
  /**
   * Gives a part another name and keeps everything else.
   *
   * @param item - the part
   * @param name - the new name
   * @returns the renamed part
   */
  readonly named: (item: Item, name: string) => Item;
  /**
   * Makes a new part with nothing set but its key and name.
   *
   * @param key  - the new part's key
   * @param name - its name
   * @returns the part
   */
  readonly fresh: (key: string, name: string) => Item;
}

/** How a text section is named: by its title. */
export const SECTION_NAMING: PartNaming<TemplateSection> = {
  nameOf: (item) => item.title,
  named: (item, title) => ({ ...item, title }),
  fresh: (key, title) => ({ key, title, help: null, requiredFrom: null }),
};

/** How a header field is named; a new one holds text. */
export const FIELD_NAMING: PartNaming<TemplateField> = {
  nameOf: (item) => item.name,
  named: (item, name) => ({ ...item, name }),
  fresh: (key, name) => ({ key, name, type: "text", choices: [], requiredFrom: null, help: null }),
};

/** How a group is named. */
export const GROUP_NAMING: PartNaming<TemplateGroup> = {
  nameOf: (item) => item.name,
  named: (item, name) => ({ ...item, name }),
  fresh: (key, name) => ({ key, name, description: null }),
};

/**
 * Finds the removed published part a typed name means: the one with the same name (ignoring case and the spaces
 * around it), or else the one whose key the name would get.
 *
 * @param removed - the removed published parts
 * @param name    - the typed name
 * @param nameOf  - reads a part's name
 * @param key     - the key the name would get
 * @returns the part, or undefined if the name means a new one
 */
function removedNamed<Item extends { readonly key: string }>(removed: readonly Item[], name: string, nameOf: (item: Item) => string, key: string): Item | undefined {
  const wanted = name.trim().toLowerCase();
  return removed.find((item) => nameOf(item).trim().toLowerCase() === wanted) ?? removed.find((item) => item.key === key);
}

/**
 * Adds a part at the end by the name a person typed. If a published part was removed under that name (or under the
 * key the name would get), that part comes back instead, with its key, help and settings and the typed name, so
 * publishing keeps what proposals hold in it rather than retiring it and starting an empty part. A new part gets a
 * key no part of the working copy has or comes from.
 *
 * @example
 * ```ts
 * // "design" was published and then removed here
 * withAddedPart(draft.sections, published.sections, "Design", SECTION_NAMING);
 * // [..., { origin: "design", item: { key: "design", title: "Design", ... } }]
 * ```
 *
 * @param parts     - the parts of the working copy
 * @param published - the published parts of the same kind
 * @param name      - the typed name
 * @param naming    - how this kind of part is named
 * @returns the parts with the new or restored part at the end
 */
export function withAddedPart<Item extends { readonly key: string }>(parts: readonly Tracked<Item>[], published: readonly Item[], name: string, naming: PartNaming<Item>): Tracked<Item>[] {
  const typed = name.trim();
  const taken = [...parts.map((part) => part.item.key), ...parts.flatMap((part) => (part.origin === null ? [] : [part.origin]))];
  const key = keyFor(typed, taken);
  const back = removedNamed(removedParts(parts, published), typed, naming.nameOf, key);
  if (back !== undefined) return [...parts, { origin: back.key, item: naming.named(back, typed) }];
  return [...parts, { origin: null, item: naming.fresh(key, typed) }];
}

const keyed = <Item extends { readonly key: string }>(
  parts: readonly Tracked<Item>[],
  published: readonly string[],
  rename: TemplateChange["kind"] | null,
  retire: TemplateChange["kind"] | null,
): TemplateChange[] => {
  const changes: TemplateChange[] = [];
  const claimed = claimedParts(parts, published);
  for (const key of published) {
    const kept = claimed.find((part) => part.origin === key);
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
 * Brings a removed published state back at the end, with the published moves between it and the states the working
 * copy has.
 *
 * @param draft     - the working copy
 * @param published - the published definition
 * @param key       - the published state's key
 * @param name      - the name it comes back under, or its published name if omitted
 * @returns the changed copy, or the same copy if the published definition has no such state
 */
export function withRestoredState(draft: TemplateDraft, published: FullTemplate, key: string, name?: string): TemplateDraft {
  const state = published.states.find((item) => item.key === key);
  if (state === undefined) return draft;
  const has = (other: string) => draft.states.some((part) => part.item.key === other);
  const moves = published.transitions.filter((move) => (move.from === key || move.to === key) && has(move.from === key ? move.to : move.from));
  return { ...draft, states: [...draft.states, { origin: key, item: { ...state, name: name ?? state.name } }], transitions: [...draft.transitions, ...moves] };
}

/**
 * Adds a state at the end, reached from nowhere until a move points at it. If a published state was removed under
 * that name (ignoring case and the spaces around it), or under the key the name would get, that state comes back
 * instead, with its kind, text policy and moves and the typed name, so proposals in it keep their step.
 *
 * @param draft     - the working copy
 * @param name      - the state's name
 * @param kind      - what the state means; a state that comes back keeps its published kind
 * @param published - the published definition, to bring a removed state back from; without it the state is always new
 * @returns the changed copy
 */
export function withNewState(draft: TemplateDraft, name: string, kind: StateKind, published?: FullTemplate): TemplateDraft {
  const typed = name.trim();
  const taken = [...draft.states.map((state) => state.item.key), ...draft.states.flatMap((state) => (state.origin === null ? [] : [state.origin]))];
  const key = keyFor(typed, taken);
  if (published !== undefined) {
    const back = removedNamed(removedParts(draft.states, published.states), typed, (state) => state.name, key);
    if (back !== undefined) return withRestoredState(draft, published, back.key, typed);
  }
  const text = kind === "draft" ? "editable" : DECIDED_KINDS.has(kind) ? "frozen" : "amendment";
  return { ...draft, states: [...draft.states, { origin: null, item: { key, name: typed, kind, text, description: null } }] };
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
  const states = claimedParts(draft.states, published.states.map((state) => state.key));
  for (const part of states) {
    if (part.origin !== null) {
      current.set(part.origin, part.item.key);
      originOf.set(part.item.key, part.origin);
    }
  }
  const draftName = (key: string) => draft.states.find((part) => part.item.key === key)?.item.name ?? key;
  const publishedName = (key: string) => published.states.find((state) => state.key === key)?.name ?? key;
  for (const part of states) {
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
