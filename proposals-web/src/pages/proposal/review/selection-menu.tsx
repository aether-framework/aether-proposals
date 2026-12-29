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
 * The small menu over words selected in the proposal's text: comment on them, or raise a concern on them.
 *
 * @packageDocumentation
 */

import { MessageSquare, TriangleAlert } from "lucide-react";
import { useEffect, useState, type ReactElement, type RefObject } from "react";
import { useTranslation } from "react-i18next";

import { useReview } from "@/pages/proposal/review/review-context.ts";

/** Words selected within one section of the text, and where they are on screen. */
export interface TextSelection {
  /** The page's id of the section. */
  readonly section: string;
  /** The selected words. */
  readonly text: string;
  /** The left edge of the selection on screen, in pixels. */
  readonly left: number;
  /** The top edge of the selection on screen, in pixels. */
  readonly top: number;
}

/**
 * Finds the section a selection lies in, by the last section heading before its start; a selection that runs into
 * the next section has none.
 *
 * @param article - the text's element
 * @param range - the selection
 * @returns the section heading's id, or `null`
 */
export function sectionOfRange(article: HTMLElement, range: Range): string | null {
  let section: string | null = null;
  for (const heading of article.querySelectorAll<HTMLElement>("h2[id]")) {
    const before = range.startContainer.compareDocumentPosition(heading) & Node.DOCUMENT_POSITION_PRECEDING;
    if (before !== 0) {
      section = heading.id;
      continue;
    }
    if (heading.contains(range.startContainer)) return null;
    // The first heading after the start: a selection that reaches it spans two sections.
    return range.intersectsNode(heading) ? null : section;
  }
  return section;
}

/**
 * Reads the person's selection within the text.
 *
 * @param article - the text's element
 * @returns the selection, or `null` when nothing in one section is selected
 */
function readSelection(article: HTMLElement): TextSelection | null {
  const selection = window.getSelection();
  if (selection === null || selection.rangeCount === 0 || selection.isCollapsed) return null;
  const range = selection.getRangeAt(0);
  if (!article.contains(range.commonAncestorContainer)) return null;
  const text = selection.toString().replace(/\s+/g, " ").trim();
  if (text === "") return null;
  const section = sectionOfRange(article, range);
  if (section === null) return null;
  const box = range.getBoundingClientRect();
  return { section, text, left: box.left + box.width / 2, top: box.top };
}

/**
 * The selection menu.
 *
 * @remarks
 * It follows the selection, keyboard selection included, and moves with it when the text scrolls. It sits right
 * after the text in the tab order, and its buttons keep the selection when pressed with the mouse.
 *
 * @param props - the text's element
 * @returns the menu, or nothing while no words are selected or the person may not post
 */
export function SelectionMenu({ article }: { readonly article: RefObject<HTMLElement | null> }): ReactElement | null {
  const { t } = useTranslation();
  const context = useReview();
  const [picked, setPicked] = useState<TextSelection | null>(null);
  const enabled = context !== null && context.data.replying === "open";

  useEffect(() => {
    if (!enabled) return;
    const update = () => {
      const element = article.current;
      setPicked(element === null ? null : readSelection(element));
    };
    // A scroll or a new size moves the words; the menu moves with them.
    document.addEventListener("selectionchange", update);
    window.addEventListener("scroll", update, true);
    window.addEventListener("resize", update);
    // Words may have been selected before this effect ran; no event tells of them again.
    update();
    return () => {
      document.removeEventListener("selectionchange", update);
      window.removeEventListener("scroll", update, true);
      window.removeEventListener("resize", update);
    };
  }, [article, enabled]);

  if (!enabled || picked === null) return null;
  const choose = (concern: boolean) => {
    context.pick({ section: picked.section, text: picked.text, concern });
    window.getSelection()?.removeAllRanges();
    setPicked(null);
  };

  return (
    <div
      role="toolbar"
      aria-label={t("review.selection")}
      style={{ left: picked.left, top: Math.max(8, picked.top - 44) }}
      className="fixed z-30 flex -translate-x-1/2 gap-0.5 rounded-[10px] border border-border bg-glass-solid p-0.5 shadow-[0_8px_24px_rgb(0_0_0/0.18)]"
    >
      <button
        type="button"
        onMouseDown={(event) => event.preventDefault()}
        onClick={() => choose(false)}
        className="flex h-8 items-center gap-1.5 rounded-[8px] px-2.5 text-ui font-semibold hover:bg-glass-hover"
      >
        <MessageSquare className="size-4" strokeWidth={1.75} aria-hidden="true" />
        {t("review.comment")}
      </button>
      <button
        type="button"
        onMouseDown={(event) => event.preventDefault()}
        onClick={() => choose(true)}
        className="flex h-8 items-center gap-1.5 rounded-[8px] px-2.5 text-ui font-semibold text-state-concern-text hover:bg-glass-hover"
      >
        <TriangleAlert className="size-4" strokeWidth={1.75} aria-hidden="true" />
        {t("review.concern")}
      </button>
    </div>
  );
}
