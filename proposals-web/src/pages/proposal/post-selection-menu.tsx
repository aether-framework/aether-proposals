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
 * The small menu over words selected in a post: quote them in a reply.
 *
 * @packageDocumentation
 */

import { Quote } from "lucide-react";
import { useEffect, useState, type ReactElement, type RefObject } from "react";
import { useTranslation } from "react-i18next";

/** Words selected within the words of one post, and where they are on screen. */
export interface PostSelection {
  /** The post's id. */
  readonly post: string;
  /** The selected words. */
  readonly text: string;
  /** The left edge of the selection's middle on screen, in pixels. */
  readonly left: number;
  /** The top edge of the selection on screen, in pixels. */
  readonly top: number;
}

/**
 * Finds the post whose words hold a node.
 *
 * @param node - the node
 * @returns the element of the post's words, or `null`
 */
function bodyOf(node: Node): HTMLElement | null {
  const element = node instanceof HTMLElement ? node : node.parentElement;
  return element?.closest<HTMLElement>("[data-post-body]") ?? null;
}

/**
 * Reads the person's selection within the words of one post.
 *
 * @param container - the element that holds the posts
 * @returns the selection, or `null` when nothing within one post's words is selected
 */
export function readPostSelection(container: HTMLElement): PostSelection | null {
  const selection = window.getSelection();
  if (selection === null || selection.rangeCount === 0 || selection.isCollapsed) return null;
  const range = selection.getRangeAt(0);
  if (!container.contains(range.commonAncestorContainer)) return null;
  const start = bodyOf(range.startContainer);
  if (start === null || start !== bodyOf(range.endContainer)) return null;
  const post = start.dataset.postBody;
  const text = selection.toString().replace(/\s+/gu, " ").trim();
  if (post === undefined || post === "" || text === "") return null;
  const box = range.getBoundingClientRect();
  return { post, text, left: box.left + box.width / 2, top: box.top };
}

/**
 * The menu over words selected in a post.
 *
 * @remarks
 * It follows the selection, keyboard selection included, and moves with it when the posts scroll. Its button keeps
 * the selection when pressed with the mouse.
 *
 * @param props - the element that holds the posts, whether the person may post, and what quoting does
 * @returns the menu, or nothing while no words of a post are selected
 */
export function PostSelectionMenu({
  container,
  enabled,
  onQuote,
}: {
  readonly container: RefObject<HTMLElement | null>;
  readonly enabled: boolean;
  readonly onQuote: (picked: PostSelection) => void;
}): ReactElement | null {
  const { t } = useTranslation();
  const [picked, setPicked] = useState<PostSelection | null>(null);

  useEffect(() => {
    if (!enabled) return;
    const update = () => {
      const element = container.current;
      setPicked(element === null ? null : readPostSelection(element));
    };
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
  }, [container, enabled]);

  if (!enabled || picked === null) return null;
  return (
    <div
      role="toolbar"
      aria-label={t("quoted.selection")}
      style={{ left: picked.left, top: Math.max(8, picked.top - 44) }}
      className="fixed z-30 flex -translate-x-1/2 rounded-[10px] border border-border bg-glass-solid p-0.5 shadow-[0_8px_24px_rgb(0_0_0/0.18)]"
    >
      <button
        type="button"
        onMouseDown={(event) => event.preventDefault()}
        onClick={() => {
          onQuote(picked);
          window.getSelection()?.removeAllRanges();
          setPicked(null);
        }}
        className="flex h-8 items-center gap-1.5 rounded-[8px] px-2.5 text-ui font-semibold hover:bg-glass-hover"
      >
        <Quote className="size-4" strokeWidth={1.75} aria-hidden="true" />
        {t("quoted.quoteSelection")}
      </button>
    </div>
  );
}
