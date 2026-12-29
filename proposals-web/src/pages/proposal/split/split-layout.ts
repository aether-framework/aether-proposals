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
 * The arithmetic of the split between the proposal text and the discussion: how wide the discussion may be, how a key
 * moves the splitter, and how the person's choice is kept in the browser.
 *
 * @remarks
 * Every function here is pure apart from {@link readSplit} and {@link writeSplit}, which touch only the storage they
 * are given. Widths are CSS pixels; limits are derived from the root font size, so a person who enlarges the text
 * keeps a readable measure.
 *
 * @packageDocumentation
 */

/** The narrowest the proposal text may become, in rem: about a readable line of 60 characters plus the pane's margins. */
export const TEXT_MIN_REM = 36;

/** The narrowest the discussion may become while it is open, in rem. */
export const DISCUSSION_MIN_REM = 20;

/** How far one arrow key moves the splitter, in rem. */
export const KEY_STEP_REM = 2;

/** The discussion's share of the space for text and discussion until the person chooses a width: the text gets 1.12 parts to its 1. */
export const DEFAULT_SHARE = 1 / 2.12;

/** The key in the browser's storage that holds the split, the same for every proposal. */
export const SPLIT_STORAGE_KEY = "aether-proposals.discussion-split";

/**
 * How the person has arranged the discussion beside the text.
 */
export interface Split {
  /** The width the person chose for the discussion in CSS pixels, or `null` for the default share. */
  readonly width: number | null;
  /** Whether the discussion is folded to a rail at the right edge. */
  readonly collapsed: boolean;
}

/** The split before the person has changed anything: the default width, open. */
export const DEFAULT_SPLIT: Split = { width: null, collapsed: false };

/**
 * The widths the discussion may take in the space at hand.
 */
export interface Limits {
  /** The space for text and discussion together, in CSS pixels. */
  readonly available: number;
  /** The narrowest the discussion may be, in CSS pixels. */
  readonly min: number;
  /** The widest the discussion may be, in CSS pixels. */
  readonly max: number;
}

/**
 * Works out the widths the discussion may take.
 *
 * @remarks
 * Normally the discussion keeps {@link DISCUSSION_MIN_REM} and leaves the text at least {@link TEXT_MIN_REM}. Where
 * the space holds less than both minimums, neither can be kept, and both shrink by the same factor: the discussion
 * then has exactly one width.
 *
 * @example
 * ```ts
 * limitsOf(1200, 16); // { available: 1200, min: 320, max: 624 }
 * limitsOf(800, 16); // { available: 800, min: 286, max: 286 }
 * ```
 *
 * @param available - the space for text and discussion together, in CSS pixels
 * @param rem - the root font size in CSS pixels
 * @returns the limits, all whole pixels
 */
export function limitsOf(available: number, rem: number): Limits {
  const space = Math.max(0, Math.floor(available));
  const textMin = TEXT_MIN_REM * rem;
  const discussionMin = DISCUSSION_MIN_REM * rem;
  if (space < textMin + discussionMin) {
    const width = Math.round((space * discussionMin) / (textMin + discussionMin));
    return { available: space, min: width, max: width };
  }
  return { available: space, min: Math.round(discussionMin), max: Math.floor(space - textMin) };
}

/**
 * Keeps a width within the limits.
 *
 * @param width - the wanted width in CSS pixels
 * @param limits - the limits
 * @returns the nearest allowed width, a whole pixel
 */
export function clampWidth(width: number, limits: Limits): number {
  const whole = Number.isFinite(width) ? Math.round(width) : limits.min;
  return Math.min(limits.max, Math.max(limits.min, whole));
}

/**
 * Tells the width the discussion is shown at: the person's width, or the default share, kept within the limits.
 *
 * @remarks
 * The stored width is never changed by this: a window that becomes narrow and then wide again shows the chosen width
 * once more.
 *
 * @param width - the chosen width, or `null` for the default share
 * @param limits - the limits
 * @returns the width to show, a whole pixel
 */
export function shownWidth(width: number | null, limits: Limits): number {
  return clampWidth(width ?? limits.available * DEFAULT_SHARE, limits);
}

/**
 * Tells where a key moves the splitter between text and discussion.
 *
 * @remarks
 * The splitter stands upright, so the arrow keys move it the way they point: left widens the discussion, right
 * narrows it, by {@link KEY_STEP_REM} each. Home gives the discussion its smallest width and End its largest, as the
 * window splitter pattern of WAI-ARIA prescribes for the pane the splitter controls.
 *
 * @example
 * ```ts
 * const limits = limitsOf(1200, 16);
 * stepWidth(400, "ArrowLeft", limits, 16); // 432
 * stepWidth(400, "End", limits, 16); // 624
 * stepWidth(400, "a", limits, 16); // null
 * ```
 *
 * @param width - the width shown now, in CSS pixels
 * @param key - the key's `KeyboardEvent.key`
 * @param limits - the limits
 * @param rem - the root font size in CSS pixels
 * @returns the new width, or `null` when the key does not move the splitter
 */
export function stepWidth(width: number, key: string, limits: Limits, rem: number): number | null {
  const step = KEY_STEP_REM * rem;
  switch (key) {
    case "ArrowLeft":
      return clampWidth(width + step, limits);
    case "ArrowRight":
      return clampWidth(width - step, limits);
    case "Home":
      return limits.min;
    case "End":
      return limits.max;
    default:
      return null;
  }
}

/**
 * Tells a width as the whole percentage of the space it takes, for the splitter's value.
 *
 * @param width - the width in CSS pixels
 * @param limits - the limits
 * @returns the percentage from 0 to 100, or 0 where there is no space
 */
export function percentOf(width: number, limits: Limits): number {
  return limits.available <= 0 ? 0 : Math.round((width / limits.available) * 100);
}

/**
 * Reads the person's split from the browser's storage.
 *
 * @remarks
 * Anything that is not a split this page wrote, a storage that refuses access, or no storage at all yields the
 * default; a stored width that is not a positive number counts as the default width, and the collapsed state still
 * holds.
 *
 * @param storage - the storage, usually `window.localStorage`, or `null` where there is none
 * @returns the split
 */
export function readSplit(storage: Pick<Storage, "getItem"> | null): Split {
  let raw: string | null;
  try {
    raw = storage?.getItem(SPLIT_STORAGE_KEY) ?? null;
  } catch {
    return DEFAULT_SPLIT;
  }
  if (raw === null) {
    return DEFAULT_SPLIT;
  }
  let value: unknown;
  try {
    value = JSON.parse(raw);
  } catch {
    return DEFAULT_SPLIT;
  }
  if (typeof value !== "object" || value === null) {
    return DEFAULT_SPLIT;
  }
  const { width, collapsed } = value as { readonly width?: unknown; readonly collapsed?: unknown };
  return {
    width: typeof width === "number" && Number.isFinite(width) && width > 0 ? Math.round(width) : null,
    collapsed: collapsed === true,
  };
}

/**
 * Keeps the person's split in the browser's storage.
 *
 * @remarks
 * A storage that is full or refuses access leaves the split as it is shown; it is then only not kept for the next
 * visit.
 *
 * @param storage - the storage, usually `window.localStorage`, or `null` where there is none
 * @param split - the split
 */
export function writeSplit(storage: Pick<Storage, "setItem"> | null, split: Split): void {
  try {
    storage?.setItem(SPLIT_STORAGE_KEY, JSON.stringify({ width: split.width, collapsed: split.collapsed }));
  } catch {
    // Not keeping the split costs only the arrangement on the next visit.
  }
}
