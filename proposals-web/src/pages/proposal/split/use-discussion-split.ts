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
 * The state of the split between text and discussion on the proposal page: the person's stored choice, the space the
 * window gives, and the width shown while the splitter is dragged.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useLayoutEffect, useRef, useState, type RefObject } from "react";

import { DEFAULT_SPLIT, limitsOf, readSplit, shownWidth, writeSplit, type Limits, type Split } from "@/pages/proposal/split/split-layout.ts";

/** The media query under which text and discussion stand side by side; narrower screens switch between tabs. */
export const SIDE_BY_SIDE_QUERY = "(min-width: 64rem)";

/**
 * The browser's storage, or `null` where the page may not use it.
 *
 * @returns the storage
 */
function storage(): Storage | null {
  try {
    return typeof window === "undefined" ? null : window.localStorage;
  } catch {
    return null;
  }
}

/**
 * Reads the root font size, which the limits are measured in.
 *
 * @returns the size in CSS pixels, 16 where the browser tells none
 */
function rootFontSize(): number {
  const size = Number.parseFloat(getComputedStyle(document.documentElement).fontSize);
  return Number.isFinite(size) && size > 0 ? size : 16;
}

/**
 * Measures the space for text and discussion: the grid's content width less the panes beside them and the gaps.
 *
 * @param grid - the page's grid
 * @param besides - the pane left of the text, which takes a column of its own where it is shown
 * @returns the space in CSS pixels, or 0 where the panes do not stand side by side
 */
function availableIn(grid: HTMLElement, besides: HTMLElement | null): number {
  if (typeof window.matchMedia === "function" && !window.matchMedia(SIDE_BY_SIDE_QUERY).matches) {
    return 0;
  }
  const style = getComputedStyle(grid);
  const number = (value: string) => Number.parseFloat(value) || 0;
  const outline = besides?.offsetWidth ?? 0;
  const gaps = number(style.columnGap) * (outline > 0 ? 2 : 1);
  return Math.max(0, grid.clientWidth - number(style.paddingLeft) - number(style.paddingRight) - outline - gaps);
}

/**
 * The split as the page shows it, and what changes it.
 */
export interface DiscussionSplit {
  /** The person's stored choice. */
  readonly split: Split;
  /** The widths the discussion may take, or `null` while the panes do not stand side by side or are not measured yet. */
  readonly limits: Limits | null;
  /** The width the discussion is shown at in CSS pixels, or `null` when {@link DiscussionSplit.limits} is `null`. */
  readonly width: number | null;
  /** Whether the discussion is shown folded to its rail. */
  readonly collapsed: boolean;
  /** Whether the splitter is being dragged. */
  readonly dragging: boolean;
  /** Whether the discussion was folded or opened since the page opened, so the change may ease in. */
  readonly toggled: boolean;
  /** The root font size in CSS pixels, the unit of the limits and the keyboard step. */
  readonly rem: number;
  /**
   * Shows a width while the splitter is dragged, without keeping it; a folded discussion opens for it.
   *
   * @param width - the width, already within the limits
   */
  readonly preview: (width: number) => void;
  /**
   * Opens the discussion at a width and keeps it.
   *
   * @param width - the width, already within the limits
   */
  readonly commit: (width: number) => void;
  /** Ends a drag that changed nothing, so the kept width shows again. */
  readonly cancel: () => void;
  /** Folds the discussion to its rail. */
  readonly collapse: () => void;
  /** Opens the folded discussion at its kept width. */
  readonly expand: () => void;
  /** Opens the discussion at the default width. */
  readonly reset: () => void;
}

/**
 * Holds the split between text and discussion: read from the browser's storage once, kept there on every change, and
 * kept within the limits whenever the window changes size.
 *
 * @remarks
 * The stored choice is never narrowed by a small window; only the width shown is. Navigating to another proposal
 * reads the same stored choice again, so it is never reset.
 *
 * @example
 * ```tsx
 * const grid = useRef<HTMLDivElement | null>(null);
 * const outline = useRef<HTMLElement | null>(null);
 * const split = useDiscussionSplit(grid, outline);
 * // split.width is null on a phone, a number of pixels where the panes stand side by side
 * ```
 *
 * @param grid - the page's grid that holds the panes
 * @param besides - the pane left of the text, if any
 * @returns the split and what changes it
 */
export function useDiscussionSplit(grid: RefObject<HTMLElement | null>, besides: RefObject<HTMLElement | null>): DiscussionSplit {
  const [split, setSplit] = useState<Split>(() => readSplit(storage()));
  const [live, setLive] = useState<number | null>(null);
  const [space, setSpace] = useState({ available: 0, rem: 16 });
  const [toggled, setToggled] = useState(false);
  const written = useRef<Split>(split);

  useLayoutEffect(() => {
    const element = grid.current;
    if (element === null) {
      return undefined;
    }
    const measure = () => {
      const next = { available: availableIn(element, besides.current), rem: rootFontSize() };
      setSpace((previous) => (previous.available === next.available && previous.rem === next.rem ? previous : next));
    };
    measure();
    window.addEventListener("resize", measure);
    const observer = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(measure);
    observer?.observe(element);
    return () => {
      window.removeEventListener("resize", measure);
      observer?.disconnect();
    };
  }, [grid, besides]);

  // Only a change is written: opening a page never overwrites what another tab has stored since.
  useEffect(() => {
    if (written.current !== split) {
      written.current = split;
      writeSplit(storage(), split);
    }
  }, [split]);

  const limits = space.available > 0 ? limitsOf(space.available, space.rem) : null;
  const preview = useCallback((width: number) => setLive(width), []);
  const commit = useCallback((width: number) => {
    setLive(null);
    setSplit({ width, collapsed: false });
  }, []);
  const cancel = useCallback(() => setLive(null), []);
  const collapse = useCallback(() => {
    setLive(null);
    if (!split.collapsed) {
      setToggled(true);
      setSplit({ ...split, collapsed: true });
    }
  }, [split]);
  const expand = useCallback(() => {
    if (split.collapsed) {
      setToggled(true);
      setSplit({ ...split, collapsed: false });
    }
  }, [split]);
  const reset = useCallback(() => {
    setLive(null);
    setSplit(DEFAULT_SPLIT);
  }, []);

  return {
    split,
    limits,
    width: limits === null ? null : (live ?? shownWidth(split.width, limits)),
    collapsed: split.collapsed && live === null,
    dragging: live !== null,
    toggled,
    rem: space.rem,
    preview,
    commit,
    cancel,
    collapse,
    expand,
    reset,
  };
}
