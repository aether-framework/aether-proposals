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
 * The splitter between the proposal text and the discussion.
 *
 * @packageDocumentation
 */

import { useEffect, useRef, type KeyboardEvent, type PointerEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { cn } from "@/lib/cn.ts";
import type { DiscussionSplit } from "@/pages/proposal/split/use-discussion-split.ts";
import { clampWidth, percentOf, stepWidth } from "@/pages/proposal/split/split-layout.ts";

/** How far, in CSS pixels, a pointer must travel before a press on the splitter counts as a drag. */
const DRAG_THRESHOLD = 3;

/** A drag in progress. */
interface Drag {
  /** The pointer that drags. */
  readonly pointer: number;
  /** Where the pointer went down, in client pixels. */
  readonly startX: number;
  /** The discussion's width when the pointer went down; 0 when it was folded. */
  readonly startWidth: number;
  /** Where the pointer is now, in client pixels. */
  x: number;
  /** The animation frame that will show the newest position, or 0. */
  frame: number;
  /** Whether the pointer has traveled far enough to count as a drag. */
  moved: boolean;
}

/**
 * What the splitter needs.
 */
export interface SplitterProps {
  /** The split it moves. */
  readonly split: DiscussionSplit;
  /** The id of the pane whose width it sets. */
  readonly controls: string;
  /** Classes that place it in the page's grid. */
  readonly className?: string;
}

/**
 * The splitter between text and discussion, after the window splitter pattern of WAI-ARIA.
 *
 * @remarks
 * A mouse, a pen or a finger drags it; the arrow keys move it in steps of 2rem, Home and End go to the limits, Enter
 * folds the discussion and opens it again, and a double click gives back the default width. The width shown follows
 * the pointer once per frame and is kept when the pointer lets go. The value it reports is the discussion's share of
 * the space in percent, 0 when the discussion is folded. Nothing is shown while the panes do not stand side by side.
 *
 * @example
 * ```tsx
 * <Splitter split={split} controls="pane-discussion" className="lg:col-start-2" />
 * ```
 *
 * @param props - the split and where the splitter stands
 * @returns the splitter, or `null` where the panes do not stand side by side
 */
export function Splitter({ split, controls, className }: SplitterProps): ReactElement | null {
  const { t } = useTranslation();
  const drag = useRef<Drag | null>(null);
  const latest = useRef(split);

  useEffect(() => {
    latest.current = split;
  });

  useEffect(
    () => () => {
      cancelAnimationFrame(drag.current?.frame ?? 0);
    },
    [],
  );

  const { limits, width, collapsed } = split;
  if (limits === null || width === null) {
    return null;
  }

  const widthAt = (current: Drag) => {
    const now = latest.current.limits;
    return now === null ? current.startWidth : clampWidth(current.startWidth + current.startX - current.x, now);
  };

  const down = (event: PointerEvent<HTMLDivElement>) => {
    if (event.pointerType === "mouse" && event.button !== 0) {
      return;
    }
    // No text is selected while the splitter moves; the focus stays where it was, as with any pointer drag.
    event.preventDefault();
    event.currentTarget.setPointerCapture(event.pointerId);
    drag.current = { pointer: event.pointerId, startX: event.clientX, startWidth: collapsed ? 0 : width, x: event.clientX, frame: 0, moved: false };
  };

  const move = (event: PointerEvent<HTMLDivElement>) => {
    const current = drag.current;
    if (current === null || current.pointer !== event.pointerId) {
      return;
    }
    current.x = event.clientX;
    current.moved ||= Math.abs(current.x - current.startX) >= DRAG_THRESHOLD;
    if (current.moved && current.frame === 0) {
      current.frame = requestAnimationFrame(() => {
        current.frame = 0;
        latest.current.preview(widthAt(current));
      });
    }
  };

  const end = (event: PointerEvent<HTMLDivElement>, keep: boolean) => {
    const current = drag.current;
    if (current === null || current.pointer !== event.pointerId) {
      return;
    }
    drag.current = null;
    cancelAnimationFrame(current.frame);
    if (event.currentTarget.hasPointerCapture(event.pointerId)) {
      event.currentTarget.releasePointerCapture(event.pointerId);
    }
    if (keep && current.moved) {
      latest.current.commit(widthAt(current));
    } else {
      latest.current.cancel();
    }
  };

  const key = (event: KeyboardEvent<HTMLDivElement>) => {
    if (event.key === "Enter") {
      event.preventDefault();
      if (collapsed) split.expand();
      else split.collapse();
      return;
    }
    const next = collapsed
      ? event.key === "ArrowLeft" || event.key === "Home"
        ? limits.min
        : event.key === "End"
          ? limits.max
          : null
      : stepWidth(width, event.key, limits, split.rem);
    if (next !== null) {
      event.preventDefault();
      split.commit(next);
    }
  };

  const percent = collapsed ? 0 : percentOf(width, limits);
  return (
    <div
      role="separator"
      tabIndex={0}
      aria-orientation="vertical"
      aria-controls={controls}
      aria-label={t("split.label")}
      aria-valuemin={0}
      aria-valuemax={percentOf(limits.max, limits)}
      aria-valuenow={percent}
      aria-valuetext={collapsed ? t("split.folded") : t("split.share", { percent })}
      title={t("split.hint")}
      data-dragging={split.dragging ? "" : undefined}
      onPointerDown={down}
      onPointerMove={move}
      onPointerUp={(event) => end(event, true)}
      onPointerCancel={(event) => end(event, false)}
      onLostPointerCapture={(event) => end(event, true)}
      onKeyDown={key}
      onDoubleClick={split.reset}
      className={cn(
        "group relative z-10 hidden w-6 cursor-col-resize touch-none items-center justify-center self-stretch select-none focus-visible:outline-none lg:flex",
        className,
      )}
    >
      <span
        aria-hidden="true"
        className="h-12 w-1 rounded-full bg-foreground/16 transition-[background-color,height] duration-150 group-hover:h-16 group-hover:bg-foreground/36 group-focus-visible:h-16 group-focus-visible:bg-accent-text group-focus-visible:outline-2 group-focus-visible:outline-offset-[3px] group-focus-visible:outline-ring group-data-[dragging]:h-20 group-data-[dragging]:bg-accent-text group-data-[dragging]:transition-none"
      />
    </div>
  );
}
