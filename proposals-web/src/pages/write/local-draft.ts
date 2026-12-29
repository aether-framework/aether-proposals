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
 * The copy of an editor's text that the browser keeps while someone writes, so a reload, a crash or a failed save
 * never takes their words away. The copy lives until the server holds the same text or the person discards it.
 *
 * @packageDocumentation
 */

/** The text of a proposal as the editor holds it. */
export interface DraftText {
  /** The title. */
  readonly title: string;
  /** The group key, or `null`. */
  readonly group: string | null;
  /** The header field values by field key. */
  readonly fields: Readonly<Record<string, string>>;
  /** The section texts in Markdown by section key. */
  readonly sections: Readonly<Record<string, string>>;
}

/** What the browser keeps of an editor: the text and the server's save it started from. */
export interface LocalDraft {
  /** The text as last typed. */
  readonly text: DraftText;
  /** The draft's save count the text started from, or `null` for a proposal the server does not have yet. */
  readonly baseVersion: number | null;
  /** The template version the text started from, or `null` if not known yet. */
  readonly templateVersion: number | null;
  /** When the copy was written, as an ISO time. */
  readonly savedAt: string;
}

/** The storage the copies live in: `window.localStorage` in the browser. */
export type DraftStorage = Pick<Storage, "getItem" | "setItem" | "removeItem">;

/** The part every key of a kept copy starts with. */
const PREFIX = "aether-proposals:draft:";

/**
 * Names the copy of one editor.
 *
 * @param project - the project key
 * @param number - the proposal's number, or `null` for a new proposal
 * @returns the storage key
 */
export function draftKey(project: string, number: number | null): string {
  return `${PREFIX}${project}:${number === null ? "new" : String(number)}`;
}

/**
 * Gives the browser's storage, or `null` where there is none or it refuses access.
 *
 * @returns the storage, or `null`
 */
export function browserStorage(): DraftStorage | null {
  try {
    return typeof window === "undefined" ? null : window.localStorage;
  } catch {
    return null;
  }
}

/**
 * Tells whether a value read back is a text of the expected shape.
 *
 * @param value - the value
 * @returns whether it is a text
 */
function isText(value: unknown): value is DraftText {
  if (typeof value !== "object" || value === null) return false;
  const text = value as Record<string, unknown>;
  const isMap = (map: unknown) =>
    typeof map === "object" && map !== null && Object.values(map as Record<string, unknown>).every((entry) => typeof entry === "string");
  return typeof text.title === "string" && (text.group === null || typeof text.group === "string") && isMap(text.fields) && isMap(text.sections);
}

/**
 * Reads the copy of an editor.
 *
 * @param storage - the storage, or `null`
 * @param key - the copy's key, from {@link draftKey}
 * @returns the copy, or `null` when there is none or it does not read
 */
export function readLocalDraft(storage: DraftStorage | null, key: string): LocalDraft | null {
  if (storage === null) return null;
  try {
    const raw = storage.getItem(key);
    if (raw === null) return null;
    const parsed = JSON.parse(raw) as Partial<LocalDraft>;
    if (!isText(parsed.text)) return null;
    return {
      text: parsed.text,
      baseVersion: typeof parsed.baseVersion === "number" ? parsed.baseVersion : null,
      templateVersion: typeof parsed.templateVersion === "number" ? parsed.templateVersion : null,
      savedAt: typeof parsed.savedAt === "string" ? parsed.savedAt : "",
    };
  } catch {
    return null;
  }
}

/**
 * Writes the copy of an editor.
 *
 * @param storage - the storage, or `null`
 * @param key - the copy's key
 * @param draft - the copy
 * @returns whether the browser kept it; a full storage or one that refuses answers `false`
 */
export function writeLocalDraft(storage: DraftStorage | null, key: string, draft: LocalDraft): boolean {
  if (storage === null) return false;
  try {
    storage.setItem(key, JSON.stringify(draft));
    return true;
  } catch {
    return false;
  }
}

/**
 * Removes the copy of an editor, once the server holds the same text or the person discarded it.
 *
 * @param storage - the storage, or `null`
 * @param key - the copy's key
 */
export function removeLocalDraft(storage: DraftStorage | null, key: string): void {
  if (storage === null) return;
  try {
    storage.removeItem(key);
  } catch {
    // A copy that stays only offers itself again next time; nothing is lost.
  }
}

/**
 * Moves a copy to another key, writing the new one before the old one goes, so a crash in between leaves two copies
 * and never none.
 *
 * @param storage - the storage, or `null`
 * @param from - the old key
 * @param to - the new key
 * @param draft - the copy as it is to stand under the new key
 */
export function moveLocalDraft(storage: DraftStorage | null, from: string, to: string, draft: LocalDraft): void {
  if (writeLocalDraft(storage, to, draft)) removeLocalDraft(storage, from);
}

/**
 * Tells whether two texts are the same, part by part; a missing part counts as empty.
 *
 * @param a - one text
 * @param b - the other
 * @returns whether they are the same
 */
export function sameText(a: DraftText, b: DraftText): boolean {
  if (a.title !== b.title || (a.group ?? null) !== (b.group ?? null)) return false;
  const sameMap = (x: Readonly<Record<string, string>>, y: Readonly<Record<string, string>>) => {
    for (const key of new Set([...Object.keys(x), ...Object.keys(y)])) {
      if ((x[key] ?? "") !== (y[key] ?? "")) return false;
    }
    return true;
  };
  return sameMap(a.fields, b.fields) && sameMap(a.sections, b.sections);
}

/**
 * Tells whether a text holds no words at all, so an untouched new editor keeps no copy.
 *
 * @param text - the text
 * @returns whether every part is blank
 */
export function isBlank(text: DraftText): boolean {
  return (
    text.title.trim() === "" &&
    Object.values(text.fields).every((value) => value.trim() === "") &&
    Object.values(text.sections).every((value) => value.trim() === "")
  );
}
