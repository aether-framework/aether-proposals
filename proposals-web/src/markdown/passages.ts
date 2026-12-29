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
 * Marks quoted passages in a read document, so the text can show what the discussion talks about.
 *
 * @packageDocumentation
 */

import { plainText, type Block, type Inline } from "@/markdown/markdown.ts";

/**
 * A passage of a document that something refers to.
 */
export interface Passage {
  /** The id of the mark, unique on the page. */
  readonly id: string;
  /** The id of the second-level heading whose section holds the passage. */
  readonly section: string;
  /** The passage's plain text, as the reader sees it (code without backticks). */
  readonly text: string;
}

/**
 * Cuts the part of running text between two positions of its plain text, keeping its structure.
 *
 * @param nodes - the running text
 * @param start - the first position, counted in plain-text characters
 * @param end - the position after the last
 * @returns the running text of that part
 */
function slice(nodes: readonly Inline[], start: number, end: number): Inline[] {
  const result: Inline[] = [];
  let offset = 0;
  for (const node of nodes) {
    const length = node.kind === "text" || node.kind === "code" ? node.text.length : plainText(node.children).length;
    const from = Math.max(start - offset, 0);
    const to = Math.min(end - offset, length);
    if (from < to) {
      if (node.kind === "text" || node.kind === "code") {
        result.push({ kind: node.kind, text: node.text.slice(from, to) });
      } else {
        result.push({ ...node, children: slice(node.children, from, to) });
      }
    }
    offset += length;
  }
  return result;
}

/**
 * Wraps the first occurrence of a passage in running text into a mark.
 *
 * @param nodes - the running text
 * @param passage - the passage
 * @returns the running text with the mark, or `null` when the passage does not occur in it
 */
function markIn(nodes: readonly Inline[], passage: Passage): Inline[] | null {
  const text = plainText(nodes);
  const start = text.indexOf(passage.text);
  if (start < 0 || passage.text.length === 0) {
    return null;
  }
  const end = start + passage.text.length;
  return [...slice(nodes, 0, start), { kind: "mark", id: passage.id, children: slice(nodes, start, end) }, ...slice(nodes, end, text.length)];
}

/**
 * Marks a passage in the first block of a run that holds it, looking into lists and quotes.
 *
 * @param blocks - the blocks
 * @param passage - the passage
 * @returns the blocks with the mark, or `null` when none holds the passage
 */
function markInBlocks(blocks: readonly Block[], passage: Passage): Block[] | null {
  for (let index = 0; index < blocks.length; index++) {
    const block = blocks[index];
    let replaced: Block | null = null;
    if (block?.kind === "paragraph") {
      const children = markIn(block.children, passage);
      replaced = children === null ? null : { ...block, children };
    } else if (block?.kind === "list") {
      for (let item = 0; item < block.items.length && replaced === null; item++) {
        const marked = markInBlocks(block.items[item] ?? [], passage);
        if (marked !== null) {
          replaced = { ...block, items: block.items.map((existing, at) => (at === item ? marked : existing)) };
        }
      }
    } else if (block?.kind === "quote") {
      const marked = markInBlocks(block.children, passage);
      replaced = marked === null ? null : { ...block, children: marked };
    }
    if (replaced !== null) {
      return blocks.map((existing, at) => (at === index ? replaced : existing));
    }
  }
  return null;
}

/**
 * Marks each passage in its section of a document.
 *
 * @remarks
 * A section runs from its second-level heading to the next one. A passage is marked at its first occurrence in its
 * section; one that no longer occurs there (the text changed since it was quoted) is left out and returned as missing,
 * so the page can say so instead of losing it.
 *
 * @example
 * ```ts
 * const { blocks } = markPassages(parseMarkdown(text), [{ id: "p1", section: "summary", text: "an error" }]);
 * ```
 *
 * @param blocks - the document's blocks
 * @param passages - the passages to mark
 * @returns the blocks with the marks, and the ids of the passages not found
 */
export function markPassages(blocks: readonly Block[], passages: readonly Passage[]): { readonly blocks: Block[]; readonly missing: string[] } {
  const sections: { id: string | null; blocks: Block[] }[] = [{ id: null, blocks: [] }];
  for (const block of blocks) {
    if (block.kind === "heading" && block.level === 2) {
      sections.push({ id: block.id, blocks: [block] });
    } else {
      sections[sections.length - 1]?.blocks.push(block);
    }
  }
  const missing: string[] = [];
  for (const passage of passages) {
    const section = sections.find((candidate) => candidate.id === passage.section);
    const marked = section === undefined ? null : markInBlocks(section.blocks, passage);
    if (section === undefined || marked === null) {
      missing.push(passage.id);
    } else {
      section.blocks = marked;
    }
  }
  return { blocks: sections.flatMap((section) => section.blocks), missing };
}
