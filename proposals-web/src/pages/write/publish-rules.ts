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
 * The rules the editor applies around publishing, so the author learns before clicking what a move still waits for:
 * the parts a state change checks, as the server checks them, the fields the editor fills in by itself, and the words
 * beside a required part.
 *
 * @packageDocumentation
 */

import type { FieldDefinition, TemplateDefinition } from "@/api/types.ts";
import type { DraftText } from "@/pages/write/local-draft.ts";

/** The keys of a text field the editor fills with the writer's name when it is empty. */
const AUTHOR_KEYS: readonly string[] = ["author", "authors"];

/** The key of a date field the editor fills with the day when it is empty. */
const CREATED_KEY = "created";

/**
 * Checks whether a part is required in a state, as the server does: from the state the part names on, by the order of
 * the template's states, except in a closed state.
 *
 * @param template - the template
 * @param requiredFrom - the first state that requires the part, or `null`/absent for never
 * @param state - the state to check
 * @returns whether the part must be filled in that state
 */
function requiredIn(template: TemplateDefinition, requiredFrom: string | null | undefined, state: string): boolean {
  if (requiredFrom == null) return false;
  const start = template.states.findIndex((candidate) => candidate.key === requiredFrom);
  const position = template.states.findIndex((candidate) => candidate.key === state);
  return start >= 0 && position >= start && template.states[position]?.kind !== "closed";
}

/**
 * Lists the parts a move would still wait for if a text were the newest version: the same check the server makes when
 * the move's template rule asks for the required parts.
 *
 * @param template - the template
 * @param text - the text that would be published
 * @param from - the state the proposal is in
 * @param to - the state it would move to
 * @returns the keys of the empty parts (`title`, `group`, then fields and sections in template order); empty when
 *     nothing is missing or the move does not check the parts
 */
export function missingFor(template: TemplateDefinition, text: DraftText, from: string, to: string): readonly string[] {
  const transition = (template.transitions ?? []).find((candidate) => candidate.from === from && candidate.to === to);
  if (transition?.guards?.requiredFilled !== true) return [];
  const missing: string[] = [];
  if (text.title.trim() === "") missing.push("title");
  if (template.groups.length > 0 && !template.groups.some((group) => group.key === text.group)) missing.push("group");
  for (const field of template.fields ?? []) {
    if (requiredIn(template, field.requiredFrom, to) && (text.fields[field.key] ?? "").trim() === "") missing.push(field.key);
  }
  for (const section of template.sections) {
    if (requiredIn(template, section.requiredFrom, to) && (text.sections[section.key] ?? "").trim() === "") missing.push(section.key);
  }
  return missing;
}

/**
 * Tells which value the editor puts into a header field when it is empty: a text or person field with the key `author`
 * (or `authors`) gets the writer's name, a date field with the key `created` the day.
 *
 * @param field - the field
 * @returns `writer`, `day`, or `null` for a field the editor leaves alone
 */
export function autoFillOf(field: FieldDefinition): "writer" | "day" | null {
  if (AUTHOR_KEYS.includes(field.key) && (field.type === "text" || field.type === "person")) return "writer";
  if (field.key === CREATED_KEY && field.type === "date") return "day";
  return null;
}

/** What the editor knows to fill in by itself. */
export interface AutoValues {
  /** The name of the signed-in person, or `null` when unknown. */
  readonly writer: string | null;
  /** The day to put into an empty Created, as `YYYY-MM-DD`, or `null` to leave it. */
  readonly day: string | null;
}

/**
 * Fills the header fields a template keeps for the writer and the date when they are empty, as {@link autoFillOf}
 * says. Nothing anyone wrote is ever replaced.
 *
 * @param template - the template, for the fields and their types
 * @param text - the text
 * @param values - the writer and the day
 * @returns the text with the empty fields filled; the same object when nothing changed
 */
export function autoFilled(template: TemplateDefinition, text: DraftText, values: AutoValues): DraftText {
  const fields: Record<string, string> = { ...text.fields };
  let changed = false;
  for (const field of template.fields ?? []) {
    if ((fields[field.key] ?? "").trim() !== "") continue;
    const fill = autoFillOf(field);
    const value = fill === "writer" ? (values.writer?.trim() ?? null) : fill === "day" ? values.day : null;
    if (value === null || value === "") continue;
    fields[field.key] = value;
    changed = true;
  }
  return changed ? { ...text, fields } : text;
}

/**
 * Writes a moment as its calendar day in the browser's time zone.
 *
 * @param moment - the moment
 * @returns the day as `YYYY-MM-DD`
 */
export function localDay(moment: Date): string {
  const pad = (value: number) => String(value).padStart(2, "0");
  return `${String(moment.getFullYear())}-${pad(moment.getMonth() + 1)}-${pad(moment.getDate())}`;
}

/**
 * When a required part must be filled, in the words the hint beside it uses.
 * - `leave`: needed from the first state on, so before the proposal can leave it.
 * - `reach`: needed from a later state on, so before the proposal can move there.
 */
export interface RequiredRule {
  /** Which of the two the rule is. */
  readonly kind: "leave" | "reach";
  /** The name of the state. */
  readonly state: string;
}

/**
 * Says when a part is needed. Publishing never checks the parts; only a move does, into the named state or a later
 * one, so a part needed from the first state on is needed before the proposal leaves it.
 *
 * @param template - the template
 * @param requiredFrom - the first state that requires the part, or `null`/absent for never
 * @returns the rule, or `null` when the part is never needed
 */
export function requiredRule(template: TemplateDefinition, requiredFrom: string | null | undefined): RequiredRule | null {
  if (requiredFrom == null) return null;
  const index = template.states.findIndex((state) => state.key === requiredFrom);
  const state = template.states[index];
  if (state === undefined) return null;
  return { kind: index === 0 ? "leave" : "reach", state: state.name };
}
