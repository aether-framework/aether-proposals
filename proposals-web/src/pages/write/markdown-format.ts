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
 * The toolbar steps of the Markdown editor as plain text edits, so they behave the same from a button and a
 * shortcut and can be tested without a page.
 *
 * @packageDocumentation
 */

/** A step of the toolbar. */
export type FormatKind = "bold" | "code" | "link" | "bullets" | "numbers";

/** A text with its selection, as a textarea holds it. */
export interface Selected {
  /** The whole text. */
  readonly text: string;
  /** Where the selection starts. */
  readonly start: number;
  /** Where the selection ends, exclusive; equal to `start` for a caret. */
  readonly end: number;
}

/**
 * Wraps the selection in a mark, or takes the mark away if it is already there.
 *
 * @param value - the text and selection
 * @param mark - the mark on both sides, such as `**`
 * @param placeholder - what is wrapped when nothing is selected
 * @returns the new text and selection
 */
function wrap(value: Selected, mark: string, placeholder: string): Selected {
  const { text, start, end } = value;
  const before = text.slice(0, start);
  const after = text.slice(end);
  if (before.endsWith(mark) && after.startsWith(mark)) {
    return { text: before.slice(0, -mark.length) + text.slice(start, end) + after.slice(mark.length), start: start - mark.length, end: end - mark.length };
  }
  const inner = start === end ? placeholder : text.slice(start, end);
  return { text: before + mark + inner + mark + after, start: start + mark.length, end: start + mark.length + inner.length };
}

/**
 * Starts every line the selection touches with a list marker, or takes the markers away if all lines have them.
 *
 * @param value - the text and selection
 * @param numbered - whether the list is numbered
 * @returns the new text and selection
 */
function list(value: Selected, numbered: boolean): Selected {
  const { text, start, end } = value;
  const lineStart = text.lastIndexOf("\n", start - 1) + 1;
  const nextBreak = text.indexOf("\n", end > start && text[end - 1] === "\n" ? end - 1 : end);
  const lineEnd = nextBreak < 0 ? text.length : nextBreak;
  const block = text.slice(lineStart, lineEnd).split("\n");
  const marker = numbered ? /^\d+\.\s/u : /^[-*]\s/u;
  const remove = block.every((line) => marker.test(line));
  const changed = block.map((line, index) => (remove ? line.replace(marker, "") : `${numbered ? `${String(index + 1)}.` : "-"} ${line}`)).join("\n");
  return { text: text.slice(0, lineStart) + changed + text.slice(lineEnd), start: lineStart, end: lineStart + changed.length };
}

/**
 * Applies a toolbar step to a text and its selection.
 *
 * @example
 * ```ts
 * applyFormat({ text: "a word", start: 2, end: 6 }, "bold", "text");
 * // { text: "a **word**", start: 4, end: 8 }
 * ```
 *
 * @param value - the text and selection
 * @param kind - the step
 * @param placeholder - what a step inserts when nothing is selected, in the person's language
 * @returns the new text and the selection to set, around what the person types next
 */
export function applyFormat(value: Selected, kind: FormatKind, placeholder: string): Selected {
  switch (kind) {
    case "bold":
      return wrap(value, "**", placeholder);
    case "code":
      return wrap(value, "`", placeholder);
    case "link": {
      const { text, start, end } = value;
      const label = start === end ? placeholder : text.slice(start, end);
      const inserted = `[${label}](https://)`;
      const urlStart = start + label.length + 3;
      return { text: text.slice(0, start) + inserted + text.slice(end), start: urlStart, end: urlStart + "https://".length };
    }
    case "bullets":
      return list(value, false);
    case "numbers":
      return list(value, true);
  }
}

/**
 * Tells which toolbar step a key press asks for: Ctrl or Cmd with B (bold), E (code) or K (link).
 *
 * @param event - the key and its modifiers
 * @returns the step, or `null` for none
 */
export function shortcutOf(event: { readonly key: string; readonly ctrlKey: boolean; readonly metaKey: boolean; readonly altKey: boolean; readonly shiftKey: boolean }): FormatKind | null {
  if (!(event.ctrlKey || event.metaKey) || event.altKey || event.shiftKey) return null;
  switch (event.key.toLowerCase()) {
    case "b":
      return "bold";
    case "e":
      return "code";
    case "k":
      return "link";
    default:
      return null;
  }
}
