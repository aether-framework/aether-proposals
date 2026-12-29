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
 * Draws a change to Markdown as Markdown: headings, lists, code and emphasis appear as they read on the page, with
 * the words that came in and went away marked inside them, so the reader never meets `##` or a code fence.
 *
 * @remarks
 * The older and the newer text are cut into blocks (runs of lines between blank lines, a fenced code block whole) and
 * the blocks compared, so words of one block never land in another: a block that came or went is marked whole, and
 * a changed block is compared word by word with the block it replaced. Each block's change is laid into one text with
 * private marker characters around each inserted or deleted piece, each line marked on its own. Markers before a line's block syntax (`## `, `- `, `> `) move behind it, and lines that are
 * only structure (a code fence, a rule, a table's separator row) lose them, so the text parses as the document it
 * shows. The parsed words are then split at the markers into marks the view draws as `<ins>` and `<del>`.
 *
 * @packageDocumentation
 */

import { Fragment, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { DiffSegment } from "@/api/types.ts";
import { parseMarkdown, type Block, type Inline } from "@/markdown/markdown.ts";
import { BlocksView } from "@/markdown/markdown-view.tsx";
import { diffText } from "@/pages/write/text-diff.ts";

/** Opens an inserted piece. */
const INSERT_OPEN = "\uE000";
/** Closes an inserted piece. */
const INSERT_CLOSE = "\uE001";
/** Opens a deleted piece. */
const DELETE_OPEN = "\uE002";
/** Closes a deleted piece. */
const DELETE_CLOSE = "\uE003";
/** Any of the markers. */
const MARKERS = /[\uE000-\uE003]/gu;
/** The block syntax at the start of a line, behind which a line's opening markers belong. */
const LINE_SYNTAX = /^(?:\s*(?:>\s?|[-*+]\s+|\d{1,9}[.)]\s+|#{1,6}\s+|\|))*/u;
/** A line that is only structure: a code fence, a rule or a table's separator row. */
const STRUCTURE = /^\s*(?:`{3,}.*|~{3,}.*|(?:[-*_]\s*){3,}|\|?(?:\s*:?-{3,}:?\s*\|)+\s*:?-{0,}:?\s*)$/u;

/** The id of the mark that holds inserted words. */
export const INSERTED = "inserted";
/** The id of the mark that holds deleted words. */
export const DELETED = "deleted";

/**
 * Lays segments into one Markdown text with markers, each line marked on its own and its block syntax kept in front.
 *
 * @param segments - the change
 * @returns the marked text
 */
function markedSource(segments: readonly DiffSegment[]): string {
  let source = "";
  for (const segment of segments) {
    const [open, close] = segment.kind === "insert" ? [INSERT_OPEN, INSERT_CLOSE] : segment.kind === "delete" ? [DELETE_OPEN, DELETE_CLOSE] : ["", ""];
    source += segment.text
      .split("\n")
      .map((piece) => (piece === "" ? "" : `${open}${piece}${close}`))
      .join("\n");
  }
  return source
    .split("\n")
    .map((line) => {
      const bare = line.replace(MARKERS, "");
      if (STRUCTURE.test(bare)) return bare;
      const syntax = LINE_SYNTAX.exec(bare)?.[0].length ?? 0;
      if (syntax === 0) return line;
      // Walk the line until the block syntax is passed, keeping the markers met on the way for behind it.
      let at = 0;
      let seen = 0;
      let moved = "";
      while (seen < syntax && at < line.length) {
        const char = line.charAt(at);
        if (/[\uE000-\uE003]/u.test(char)) moved += char;
        else seen++;
        at++;
      }
      return `${bare.slice(0, syntax)}${moved}${line.slice(at)}`;
    })
    .join("\n");
}

/** Where the walk through the words stands: in plain, inserted or deleted words. */
interface Walk {
  /** The current kind of words. */
  mode: "equal" | "insert" | "delete";
}

/**
 * Splits a text at the markers into plain pieces and marked ones.
 *
 * @param text - the text with markers
 * @param walk - where the walk stands; updated
 * @param wrap - makes a node of a piece of words
 * @returns the nodes
 */
function splitText(text: string, walk: Walk, wrap: (words: string) => Inline): Inline[] {
  const out: Inline[] = [];
  let words = "";
  const flush = () => {
    if (words === "") return;
    const node = wrap(words);
    out.push(walk.mode === "equal" ? node : { kind: "mark", id: walk.mode === "insert" ? INSERTED : DELETED, children: [node] });
    words = "";
  };
  for (const char of text) {
    if (char === INSERT_OPEN || char === DELETE_OPEN || char === INSERT_CLOSE || char === DELETE_CLOSE) {
      flush();
      walk.mode = char === INSERT_OPEN ? "insert" : char === DELETE_OPEN ? "delete" : "equal";
    } else {
      words += char;
    }
  }
  flush();
  return out;
}

/**
 * Turns the markers in running text into marks.
 *
 * @param nodes - the running text
 * @param walk - where the walk stands; updated
 * @returns the running text with marks
 */
function markInlines(nodes: readonly Inline[], walk: Walk): Inline[] {
  return nodes.flatMap((node): Inline[] => {
    switch (node.kind) {
      case "text":
        return splitText(node.text, walk, (text) => ({ kind: "text", text }));
      case "code":
        return splitText(node.text, walk, (text) => ({ kind: "code", text }));
      case "strong":
      case "em":
      case "link":
      case "mark":
        return [{ ...node, children: markInlines(node.children, walk) }];
    }
  });
}

/**
 * Turns the markers in blocks into marks, and lowers the headings below the part's own heading.
 *
 * @param blocks - the parsed blocks
 * @param walk - where the walk stands; updated
 * @param top - whether the blocks stand on their own, not inside a list or quote
 * @returns the blocks with marks
 */
function markBlocks(blocks: readonly Block[], walk: Walk, top = true): Block[] {
  return blocks.map((block): Block => {
    switch (block.kind) {
      case "heading": {
        // The part's name is a third-level heading, so the change's headings stand below it, with ids of their own.
        const level = Math.min(6, block.level + 2) as 3 | 4 | 5 | 6;
        return { ...block, level, id: `change-${block.id}`, children: markInlines(block.children, walk) };
      }
      case "paragraph":
        return { ...block, children: markInlines(block.children, walk) };
      case "code":
        // Code on its own keeps its markers for the view to draw; code inside a list or quote is drawn plain.
        return top ? block : { ...block, text: block.text.replace(MARKERS, "") };
      case "list":
        return { ...block, items: block.items.map((item) => markBlocks(item, walk, false)) };
      case "quote":
        return { ...block, children: markBlocks(block.children, walk, false) };
      case "table":
        return {
          ...block,
          head: block.head.map((cell) => markInlines(cell, walk)),
          rows: block.rows.map((row) => row.map((cell) => markInlines(cell, walk))),
        };
      case "rule":
        return block;
    }
  });
}

/** Above this many block pairs the blocks are not matched: the older ones count as gone, the newer as come. */
const MOST_PAIRS = 250_000;

/**
 * Cuts a Markdown text into blocks: runs of lines between blank lines, a fenced code block whole with its blank
 * lines.
 *
 * @param text - the text
 * @returns the blocks' texts, in order
 */
export function chunksOf(text: string): string[] {
  const chunks: string[] = [];
  let current: string[] = [];
  let fence: string | null = null;
  const flush = () => {
    if (current.length > 0) chunks.push(current.join("\n"));
    current = [];
  };
  for (const line of text.split("\n")) {
    if (fence !== null) {
      current.push(line);
      if (line.trim().startsWith(fence)) {
        fence = null;
        flush();
      }
      continue;
    }
    const opening = /^ {0,3}(`{3,}|~{3,})/u.exec(line);
    if (opening !== null) {
      flush();
      fence = opening[1] ?? "```";
      current.push(line);
    } else if (line.trim() === "") {
      flush();
    } else {
      current.push(line);
    }
  }
  flush();
  return chunks;
}

/**
 * Names the kind of a block by its first line, so a block is only compared word by word with one of its kind: a
 * heading with a heading, a list with a list of the same sort, code with code.
 *
 * @param chunk - the block's text
 * @returns the kind
 */
function kindOf(chunk: string): string {
  const first = chunk.trimStart();
  if (/^(`{3,}|~{3,})/u.test(first)) return "code";
  if (/^#{1,6}\s/u.test(first)) return "heading";
  if (/^[-*+]\s/u.test(first)) return "bullets";
  if (/^\d{1,9}[.)]\s/u.test(first)) return "numbers";
  if (first.startsWith(">")) return "quote";
  if (first.startsWith("|")) return "table";
  return "paragraph";
}

/**
 * Compares two lists of blocks by their longest common run.
 *
 * @param a - the older blocks
 * @param b - the newer blocks
 * @returns each block, in order, as kept, gone or come
 */
function compareChunks(a: readonly string[], b: readonly string[]): { readonly kind: DiffSegment["kind"]; readonly text: string }[] {
  if (a.length * b.length > MOST_PAIRS) return [...a.map((text) => ({ kind: "delete" as const, text })), ...b.map((text) => ({ kind: "insert" as const, text }))];
  const width = b.length + 1;
  const table = new Uint32Array((a.length + 1) * width);
  for (let i = a.length - 1; i >= 0; i--) {
    for (let j = b.length - 1; j >= 0; j--) {
      table[i * width + j] = a[i] === b[j] ? (table[(i + 1) * width + j + 1] ?? 0) + 1 : Math.max(table[(i + 1) * width + j] ?? 0, table[i * width + j + 1] ?? 0);
    }
  }
  const out: { kind: DiffSegment["kind"]; text: string }[] = [];
  let i = 0;
  let j = 0;
  while (i < a.length || j < b.length) {
    if (i < a.length && j < b.length && a[i] === b[j]) {
      out.push({ kind: "equal", text: a[i] ?? "" });
      i++;
      j++;
    } else if (j >= b.length || (i < a.length && (table[(i + 1) * width + j] ?? 0) >= (table[i * width + j + 1] ?? 0))) {
      out.push({ kind: "delete", text: a[i] ?? "" });
      i++;
    } else {
      out.push({ kind: "insert", text: b[j] ?? "" });
      j++;
    }
  }
  return out;
}

/**
 * Turns a change into one change per block: kept blocks plain, blocks that came or went whole, and a block that
 * replaced one of its kind compared with it word by word.
 *
 * @param segments - the change of the whole text
 * @returns the change of each block, in order
 */
function blockChanges(segments: readonly DiffSegment[]): DiffSegment[][] {
  const before = segments.filter((segment) => segment.kind !== "insert").map((segment) => segment.text).join("");
  const after = segments.filter((segment) => segment.kind !== "delete").map((segment) => segment.text).join("");
  const steps = compareChunks(chunksOf(before), chunksOf(after));
  const out: DiffSegment[][] = [];
  let at = 0;
  while (at < steps.length) {
    const step = steps[at];
    if (step === undefined) break;
    if (step.kind === "equal") {
      out.push([{ kind: "equal", text: step.text }]);
      at++;
      continue;
    }
    // A run of changes between kept blocks: pair the gone blocks with the come ones of the same kind, in order.
    const gone: string[] = [];
    const come: string[] = [];
    while (at < steps.length && steps[at]?.kind !== "equal") {
      const change = steps[at];
      if (change?.kind === "delete") gone.push(change.text);
      else if (change !== undefined) come.push(change.text);
      at++;
    }
    while (gone.length > 0 || come.length > 0) {
      const older = gone[0];
      const newer = come[0];
      if (older !== undefined && newer !== undefined && kindOf(older) === kindOf(newer)) {
        out.push(diffText(older, newer));
        gone.shift();
        come.shift();
      } else if (older !== undefined && (newer === undefined || come.length <= gone.length)) {
        out.push([{ kind: "delete", text: older }]);
        gone.shift();
      } else if (newer !== undefined) {
        out.push([{ kind: "insert", text: newer }]);
        come.shift();
      }
    }
  }
  return out;
}

/**
 * Parses a change to Markdown into blocks whose inserted and deleted words are marks with the ids {@link INSERTED}
 * and {@link DELETED}. Code blocks keep the markers in their text, for {@link MarkdownChange} to draw.
 *
 * @example
 * ```ts
 * markedBlocks([{ kind: "equal", text: "Intro.\n\n" }, { kind: "insert", text: "## Smoothing" }]);
 * // [paragraph "Intro.", heading (level 4) with a mark "inserted" around "Smoothing"]
 * ```
 *
 * @param segments - the change
 * @returns the blocks
 */
export function markedBlocks(segments: readonly DiffSegment[]): Block[] {
  return blockChanges(segments).flatMap((change) => markBlocks(parseMarkdown(markedSource(change)), { mode: "equal" }));
}

/**
 * Draws the code of a changed code block, its inserted and deleted lines and words marked.
 *
 * @param props - the code with markers
 * @returns the block
 */
function ChangedCode({ text }: { readonly text: string }): ReactElement {
  const pieces = splitText(text, { mode: "equal" }, (words) => ({ kind: "text", text: words }));
  return (
    <pre className="md-pre">
      <code>
        {pieces.map((piece, index) => (
          <Fragment key={index}>{piece.kind === "mark" ? <Mark id={piece.id}>{piece.children.map((child) => (child.kind === "text" ? child.text : ""))}</Mark> : piece.kind === "text" ? piece.text : null}</Fragment>
        ))}
      </code>
    </pre>
  );
}

/**
 * Draws inserted or deleted words: inserted underlined on the accent wash, deleted struck through, so the change
 * reads without color too.
 *
 * @param props - the mark's id and the words
 * @returns the mark
 */
export function Mark({ id, children }: { readonly id: string; readonly children: ReactNode }): ReactElement {
  const { t } = useTranslation();
  return id === INSERTED ? (
    <ins title={t("write.inserted")} className="rounded-[3px] bg-wash px-px text-foreground underline decoration-accent-text decoration-2 underline-offset-2">
      {children}
    </ins>
  ) : (
    <del title={t("write.deleted")} className="rounded-[3px] bg-state-objection/10 px-px text-state-objection-text line-through decoration-2">
      {children}
    </del>
  );
}

/**
 * Draws a change to a Markdown text as the text reads, with the inserted and deleted words marked in it.
 *
 * @example
 * ```tsx
 * <MarkdownChange segments={diffText(before, after)} />
 * ```
 *
 * @param props - the change
 * @returns the rendered change
 */
export function MarkdownChange({ segments }: { readonly segments: readonly DiffSegment[] }): ReactElement {
  const { t } = useTranslation();
  const blocks = markedBlocks(segments);
  return (
    <div className="prose-proposal text-post break-words">
      {blocks.map((block, index) =>
        block.kind === "code" ? (
          <ChangedCode key={index} text={block.text} />
        ) : (
          <BlocksView key={index} blocks={[block]} tableLabel={t("text.table")} renderMark={(id, children) => <Mark id={id}>{children}</Mark>} />
        ),
      )}
    </div>
  );
}
