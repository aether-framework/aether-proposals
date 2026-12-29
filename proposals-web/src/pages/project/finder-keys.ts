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
 * The finder's keys: `/` to search, `j`/`k` or the arrows to move, Enter to open, Escape to clear.
 *
 * @packageDocumentation
 */

/** What a key asks the finder to do. */
export type FinderAction = "focus" | "next" | "previous" | "open" | "clear";

/** The part of a key press the finder reads. */
export interface FinderKey {
  /** The key's value, as `KeyboardEvent.key` names it. */
  readonly key: string;
  /** Whether Control, Meta or Alt was held; the finder leaves such presses to the browser. */
  readonly modified: boolean;
  /** Whether the press went to the search field. */
  readonly inSearch: boolean;
  /** Whether the press went to another place that takes text, a button or a link. */
  readonly inControl: boolean;
  /** Whether the press went to a result row, a link that follows Enter on its own. */
  readonly inRow: boolean;
}

/**
 * Tells what a key press asks the finder to do. Letters move only outside text fields, so typing `j` into the search
 * stays typing; the arrows and Enter also work from the search field, where they move through the results.
 *
 * @example
 * ```ts
 * finderAction({ key: "j", modified: false, inSearch: false, inControl: false, inRow: false }); // "next"
 * finderAction({ key: "j", modified: false, inSearch: true, inControl: false, inRow: false }); // null
 * ```
 *
 * @param press - the key press
 * @returns the action, or `null` for a press the finder leaves alone
 */
export function finderAction(press: FinderKey): FinderAction | null {
  if (press.modified) return null;
  if (press.inControl) return null;
  switch (press.key) {
    case "/":
      return press.inSearch ? null : "focus";
    case "ArrowDown":
      return "next";
    case "ArrowUp":
      return "previous";
    case "j":
      return press.inSearch ? null : "next";
    case "k":
      return press.inSearch ? null : "previous";
    case "Enter":
      return press.inRow ? null : "open";
    case "Escape":
      return "clear";
    default:
      return null;
  }
}

/**
 * Reads the parts of a browser key press the finder needs.
 *
 * @param event - the key press
 * @param search - the search field
 * @returns the press as {@link finderAction} reads it
 */
export function readKey(event: KeyboardEvent, search: HTMLElement | null): FinderKey {
  const target = event.target instanceof HTMLElement ? event.target : null;
  const inSearch = target !== null && target === search;
  const inRow = target !== null && target.closest("[data-finder-row]") !== null;
  const inControl =
    !inSearch &&
    !inRow &&
    target !== null &&
    (target.isContentEditable || target.closest("input, textarea, select, button, a, [role='menu'], [popover]") !== null);
  return { key: event.key, modified: event.ctrlKey || event.metaKey || event.altKey, inSearch, inControl, inRow };
}
