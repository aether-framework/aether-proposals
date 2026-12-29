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
 * Checks that a change to Markdown is drawn as the text reads, never as its syntax, and that no word is lost or
 * invented on the way: the words outside the deletions are the newer text's, the words outside the insertions the
 * older text's.
 *
 * @packageDocumentation
 */

import { cleanup, render } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import type { DiffSegment } from "@/api/types.ts";
import "@/i18n/i18n.ts";
import { parseMarkdown } from "@/markdown/markdown.ts";
import { BlocksView } from "@/markdown/markdown-view.tsx";
import { MarkdownChange } from "@/pages/write/diff-markdown.tsx";
import { diffText } from "@/pages/write/text-diff.ts";

afterEach(cleanup);

/**
 * Draws a change.
 *
 * @param segments - the change
 * @returns the drawn element
 */
function drawn(segments: readonly DiffSegment[]): HTMLElement {
  return render(<MarkdownChange segments={segments} />).container;
}

/**
 * Reads the words of an element, leaving out the elements a selector names.
 *
 * @param element - the element
 * @param without - the elements to leave out
 * @returns the words, in order
 */
function wordsOf(element: HTMLElement, without: string | null): string[] {
  const copy = element.cloneNode(true) as HTMLElement;
  if (without !== null) for (const gone of copy.querySelectorAll(without)) gone.remove();
  for (const block of copy.querySelectorAll("h1, h2, h3, h4, h5, h6, p, li, pre, td, th")) block.append(" ");
  return (copy.textContent ?? "").split(/\s+/u).filter((word) => word !== "");
}

/**
 * Reads the words of a Markdown text as the page draws it.
 *
 * @param markdown - the text
 * @returns the words, in order
 */
function wordsOfText(markdown: string): string[] {
  const { container } = render(<BlocksView blocks={parseMarkdown(markdown)} tableLabel="table" />);
  const words = wordsOf(container, null);
  container.remove();
  return words;
}

describe("a change to Markdown", () => {
  it("draws an added heading as a heading, marked as added, without its hash marks", () => {
    const view = drawn(diffText("Intro.\n\nRound it.", "Intro.\n\n## Smoothing\n\nRound it."));
    const heading = view.querySelector("h4");
    expect(heading?.textContent).toBe("Smoothing");
    expect(heading?.querySelector("ins")?.textContent).toContain("Smoothing");
    expect(view.textContent).not.toContain("#");
  });

  it("draws an added code block as code, without its fences, its lines marked as added", () => {
    const view = drawn(diffText("Use it.", "Use it.\n\n```xini\n[tiles]\nsize = 16\n```"));
    const code = view.querySelector("pre");
    expect(code?.textContent).toBe("[tiles]\nsize = 16");
    expect(code?.querySelectorAll("ins")).toHaveLength(2);
    expect(view.textContent).not.toContain("```");
  });

  it("draws a changed list item in its list, the old word struck and the new one marked", () => {
    const view = drawn(diffText("- one\n- two", "- one\n- three"));
    const items = view.querySelectorAll("li");
    expect(items).toHaveLength(2);
    expect(items[1]?.querySelector("del")?.textContent).toBe("two");
    expect(items[1]?.querySelector("ins")?.textContent).toBe("three");
    expect(view.textContent).not.toMatch(/^-|\n-/u);
  });

  it("keeps emphasis and inline code inside a removed paragraph", () => {
    const view = drawn([
      { kind: "equal", text: "Kept.\n\n" },
      { kind: "delete", text: "Gone **for good** with `code`." },
    ]);
    expect(view.querySelector("strong del")?.textContent).toBe("for good");
    expect(view.querySelector("del code")?.textContent).toBe("code");
    expect(view.textContent).not.toContain("**");
  });

  it("loses and invents no word, for many seeded changes", () => {
    const pieces = ["## Rounding", "### Detail", "Tiles flip **twice** a frame.", "- one\n- two\n- three", "1. first\n2. second", "> A quote with `code`.", "```xini\n[tiles]\nsize = 16\n```", "Plain words here.", "*Soft* end."];
    const swaps = ["Rounding", "Tiles", "two", "second", "quote", "size", "Plain", "end."];
    let seed = 0x5eed;
    const random = () => {
      seed = (seed * 1_103_515_245 + 12_345) % 2_147_483_648;
      return seed / 2_147_483_648;
    };
    const pick = <T,>(list: readonly T[]): T => list[Math.floor(random() * list.length)] as T;
    for (let run = 0; run < 80; run++) {
      const before = Array.from({ length: 2 + Math.floor(random() * 4) }, () => pick(pieces));
      const after = before.flatMap((piece) => {
        const roll = random();
        if (roll < 0.2) return [];
        if (roll < 0.4) return [piece, pick(pieces)];
        if (roll < 0.6) return [piece.replace(pick(swaps), "changed")];
        return [piece];
      });
      const older = before.join("\n\n");
      const newer = after.join("\n\n");
      const view = drawn(diffText(older, newer));
      expect(wordsOf(view, "del"), `run ${String(run)}: ${JSON.stringify([older, newer])}`).toEqual(wordsOfText(newer));
      expect(wordsOf(view, "ins"), `run ${String(run)}: ${JSON.stringify([older, newer])}`).toEqual(wordsOfText(older));
      cleanup();
    }
  });
});
