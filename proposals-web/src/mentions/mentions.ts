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
 * Finds the mention being typed at the caret and writes a chosen one, by the same rule the server reads mentions
 * with: an at sign not preceded by a letter, digit, `_`, `@`, `.` or `-`, then a username of letters, digits, `_`
 * and `-`, outside code.
 *
 * @packageDocumentation
 */

/** The longest username, and so the longest name after an at sign. */
export const MAX_MENTION = 32;

/** The mention being typed. */
export interface TypedMention {
  /** Where its at sign stands in the text. */
  readonly start: number;
  /** What is typed after the at sign so far, possibly nothing. */
  readonly prefix: string;
}

/** A character that may not stand right before a mention's at sign. */
const BEFORE = /[\p{L}\p{N}_@.-]/u;

/** The characters of a username. */
const NAME = /^[\p{L}\p{N}_-]*$/u;

/**
 * Finds the mention the caret stands at the end of.
 *
 * @param text - the post's words
 * @param caret - where the caret stands
 * @returns the mention, or `null` when the caret is not right after an at sign and a partial username, or stands in
 *   code
 */
export function mentionAt(text: string, caret: number): TypedMention | null {
  const before = text.slice(0, caret);
  const at = before.lastIndexOf("@");
  if (at < 0) return null;
  const prefix = before.slice(at + 1);
  if (prefix.length > MAX_MENTION || !NAME.test(prefix)) return null;
  if (prefix.length > 0 && !/^[\p{L}\p{N}]/u.test(prefix)) return null;
  const previous = at > 0 ? before.charAt(at - 1) : "";
  if (previous !== "" && BEFORE.test(previous)) return null;
  if (inCode(before.slice(0, at))) return null;
  return { start: at, prefix };
}

/**
 * Tells whether a position is inside code: a fenced block that is still open, or an inline code span on its line.
 *
 * @param before - the text before the position
 * @returns whether the position is in code
 */
function inCode(before: string): boolean {
  const lines = before.split("\n");
  const fences = lines.slice(0, -1).filter((line) => /^\s{0,3}(```|~~~)/u.test(line)).length;
  if (fences % 2 === 1) return true;
  const line = lines[lines.length - 1] ?? "";
  return (line.match(/`/gu)?.length ?? 0) % 2 === 1;
}

/**
 * Writes a chosen username over the mention being typed, followed by a space.
 *
 * @param text - the post's words
 * @param mention - the mention being typed
 * @param caret - where the caret stands; the rest of a name it stands in is replaced as well
 * @param username - the chosen username
 * @returns the new words and where the caret goes
 */
export function applyMention(text: string, mention: TypedMention, caret: number, username: string): { readonly text: string; readonly caret: number } {
  // The rest of a name the caret stands in is replaced too, so choosing inside "@ad|a" never leaves "@ada a".
  const rest = text.slice(caret).replace(/^[\p{L}\p{N}_-]+/u, "");
  const inserted = `@${username}${rest.startsWith(" ") ? "" : " "}`;
  const written = text.slice(0, mention.start) + inserted + rest;
  return { text: written, caret: mention.start + inserted.length + (rest.startsWith(" ") ? 1 : 0) };
}
