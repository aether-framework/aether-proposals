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
 * A small Markdown reader for the subset proposals are written in: headings, paragraphs, bold and italic, inline code,
 * fenced code, lists, block quotes, tables, rules and links.
 *
 * @remarks
 * The reader produces a tree of plain data, never HTML. Whatever it does not understand, raw HTML included, stays text,
 * and the view renders text as text, so nothing in a document can add markup, script or style to the page. A link is
 * kept only when its address is `http:`, `https:` or `mailto:`, or points into the same site (`/`, `#`); any other
 * address leaves its words as plain text.
 *
 * @packageDocumentation
 */

/** A piece of running text inside a block. */
export type Inline =
  | { readonly kind: "text"; readonly text: string }
  | { readonly kind: "code"; readonly text: string }
  | { readonly kind: "strong"; readonly children: readonly Inline[] }
  | { readonly kind: "em"; readonly children: readonly Inline[] }
  | { readonly kind: "link"; readonly href: string; readonly children: readonly Inline[] }
  | { readonly kind: "mark"; readonly id: string; readonly children: readonly Inline[] };

/** How the cells of a table column are aligned. */
export type Alignment = "left" | "center" | "right" | null;

/** A block of a document. */
export type Block =
  | { readonly kind: "heading"; readonly level: 1 | 2 | 3 | 4 | 5 | 6; readonly id: string; readonly children: readonly Inline[] }
  | { readonly kind: "paragraph"; readonly children: readonly Inline[] }
  | { readonly kind: "code"; readonly language: string | null; readonly info: string; readonly text: string }
  | { readonly kind: "list"; readonly ordered: boolean; readonly start: number; readonly items: readonly (readonly Block[])[] }
  | { readonly kind: "quote"; readonly children: readonly Block[] }
  | {
      readonly kind: "table";
      readonly align: readonly Alignment[];
      readonly head: readonly (readonly Inline[])[];
      readonly rows: readonly (readonly (readonly Inline[])[])[];
    }
  | { readonly kind: "rule" };

/**
 * A line that opens a fenced code block, with the fence and the info string: the language and any options after it,
 * such as `xini no-check` or `xini,ignore`.
 */
const FENCE = /^ {0,3}(`{3,}|~{3,})\s*([^`]*?)\s*$/;
/** What ends the language in an info string. */
const INFO_SEPARATOR = /[\s,]/;
/** A heading line. */
const HEADING = /^ {0,3}(#{1,6})\s+(.*?)\s*#*\s*$/;
/** A list item's first line: its indentation, marker and content. */
const LIST_ITEM = /^( {0,3})([-*+]|\d{1,9}[.)])(\s+)(.*)$/;
/** A thematic break. */
const RULE = /^ {0,3}([-*_])(\s*\1){2,}\s*$/;
/** The delimiter row under a table's head. */
const TABLE_DELIMITER = /^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$/;

/**
 * Nests the headings of one section's text under the section's own second-level heading: the text's highest
 * headings become third-level ones and the rest keep their distance below them, so only the section heading opens a
 * section. Lines inside fenced code are left alone.
 *
 * @example
 * ```ts
 * nestHeadings("## Rounding\n\n### Detail"); // "### Rounding\n\n#### Detail"
 * ```
 *
 * @param source - the section's text in Markdown, without its own heading
 * @returns the text with its headings at the third level or below, at most the sixth
 */
export function nestHeadings(source: string): string {
  const lines = source.split("\n");
  const headings: { readonly at: number; readonly level: number }[] = [];
  let fence: string | null = null;
  lines.forEach((line, at) => {
    if (fence !== null) {
      if (line.trim().startsWith(fence)) fence = null;
      return;
    }
    const opening = FENCE.exec(line);
    if (opening !== null) {
      fence = opening[1] ?? "```";
      return;
    }
    const heading = HEADING.exec(line);
    if (heading !== null) headings.push({ at, level: (heading[1] ?? "#").length });
  });
  const shift = Math.max(0, 3 - Math.min(3, ...headings.map((heading) => heading.level)));
  if (shift === 0) return source;
  for (const { at, level } of headings) {
    const line = lines[at] ?? "";
    lines[at] = line.replace(/#+/u, "#".repeat(Math.min(6, level + shift)));
  }
  return lines.join("\n");
}

/**
 * Turns heading words into an id for the page: lower case, letters and digits joined by hyphens.
 *
 * @example
 * ```ts
 * slugify("Relation to `unsafe`"); // "relation-to-unsafe"
 * ```
 *
 * @param text - the heading's plain text
 * @returns the id, `section` when the words hold no letter or digit
 */
export function slugify(text: string): string {
  const slug = text
    .toLowerCase()
    .replace(/ß/g, "ss")
    .normalize("NFKD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
  return slug.length > 0 ? slug : "section";
}

/**
 * Tells whether a link address may become a link on the page.
 *
 * @example
 * ```ts
 * isSafeHref("https://example.org"); // true
 * isSafeHref("javascript:alert(1)"); // false
 * ```
 *
 * @param href - the address as written
 * @returns `true` for `http:`, `https:` and `mailto:` addresses and for addresses within the site
 */
export function isSafeHref(href: string): boolean {
  const address = href.trim();
  if (address.startsWith("#") || (address.startsWith("/") && !address.startsWith("//"))) {
    return true;
  }
  return /^(https?:\/\/|mailto:)/i.test(address);
}

/**
 * Reads the plain text of running text: the words without their markup.
 *
 * @param nodes - the running text
 * @returns its words, code included
 */
export function plainText(nodes: readonly Inline[]): string {
  return nodes.map((node) => (node.kind === "text" || node.kind === "code" ? node.text : plainText(node.children))).join("");
}

/**
 * Finds where a run of `count` backticks closes, from a position on.
 *
 * @param source - the text
 * @param from - where to start looking
 * @param count - the length of the opening run
 * @returns the index of the closing run, or `-1`
 */
function closingTicks(source: string, from: number, count: number): number {
  let at = from;
  while (at < source.length) {
    const next = source.indexOf("`", at);
    if (next < 0) {
      return -1;
    }
    let run = 0;
    while (source[next + run] === "`") {
      run += 1;
    }
    if (run === count) {
      return next;
    }
    at = next + run;
  }
  return -1;
}

/**
 * Finds the closing emphasis delimiter, skipping code spans so a star inside code never closes anything.
 *
 * @param source - the text
 * @param from - where the content starts
 * @param delimiter - the delimiter to close
 * @returns the index of the closing delimiter, or `-1`
 */
function closingDelimiter(source: string, from: number, delimiter: string): number {
  let at = from;
  while (at < source.length) {
    const char = source[at];
    if (char === "\\") {
      at += 2;
      continue;
    }
    if (char === "`") {
      let run = 0;
      while (source[at + run] === "`") {
        run += 1;
      }
      const close = closingTicks(source, at + run, run);
      at = close < 0 ? at + run : close + run;
      continue;
    }
    if (source.startsWith(delimiter, at) && at > from && source[at - 1] !== " ") {
      // A single star must not be the first of a double one.
      if (delimiter.length === 1 && source[at + 1] === delimiter) {
        at += 2;
        continue;
      }
      return at;
    }
    at += 1;
  }
  return -1;
}

/**
 * Finds the bracket that closes a link's words, minding nested brackets and code spans.
 *
 * @param source - the text
 * @param from - the index after the opening bracket
 * @returns the index of the closing bracket, or `-1`
 */
function closingBracket(source: string, from: number): number {
  let depth = 0;
  for (let at = from; at < source.length; at++) {
    const char = source[at];
    if (char === "\\") {
      at += 1;
    } else if (char === "`") {
      let run = 0;
      while (source[at + run] === "`") {
        run += 1;
      }
      const close = closingTicks(source, at + run, run);
      at = (close < 0 ? at + run : close + run) - 1;
    } else if (char === "[") {
      depth += 1;
    } else if (char === "]") {
      if (depth === 0) {
        return at;
      }
      depth -= 1;
    }
  }
  return -1;
}

/**
 * Finds the parenthesis that closes a link's address, minding balanced parentheses inside it.
 *
 * @param source - the text
 * @param from - the index after the opening parenthesis
 * @returns the index of the closing parenthesis, or `-1`
 */
function closingParenthesis(source: string, from: number): number {
  let depth = 0;
  for (let at = from; at < source.length; at++) {
    const char = source[at];
    if (char === "(") {
      depth += 1;
    } else if (char === ")") {
      if (depth === 0) {
        return at;
      }
      depth -= 1;
    } else if (char === " " && depth === 0 && source[at + 1] !== '"') {
      return -1;
    }
  }
  return -1;
}

/**
 * Reads running text: code spans, bold, italic, links and backslash escapes; everything else is text.
 *
 * @example
 * ```ts
 * parseInline("a **b** `c`");
 * // [{ kind: "text", text: "a " }, { kind: "strong", children: [{ kind: "text", text: "b" }] },
 * //  { kind: "text", text: " " }, { kind: "code", text: "c" }]
 * ```
 *
 * @param source - the text of one block, its lines joined by spaces
 * @returns the running text
 */
export function parseInline(source: string): Inline[] {
  const nodes: Inline[] = [];
  let text = "";
  const flush = () => {
    if (text.length > 0) {
      nodes.push({ kind: "text", text });
      text = "";
    }
  };
  let at = 0;
  while (at < source.length) {
    const char = source[at] ?? "";
    if (char === "\\" && at + 1 < source.length && /[!-/:-@[-`{-~]/.test(source[at + 1] ?? "")) {
      text += source[at + 1];
      at += 2;
      continue;
    }
    if (char === "`") {
      let run = 0;
      while (source[at + run] === "`") {
        run += 1;
      }
      const close = closingTicks(source, at + run, run);
      if (close >= 0) {
        flush();
        let code = source.slice(at + run, close);
        if (code.length > 2 && code.startsWith(" ") && code.endsWith(" ") && code.trim().length > 0) {
          code = code.slice(1, -1);
        }
        nodes.push({ kind: "code", text: code });
        at = close + run;
        continue;
      }
      text += "`".repeat(run);
      at += run;
      continue;
    }
    if (char === "*" || char === "_") {
      const double = source[at + 1] === char;
      const delimiter = double ? char + char : char;
      const opensWord = source[at + delimiter.length] !== undefined && source[at + delimiter.length] !== " ";
      // An underscore inside a word (snake_case) is a letter, not emphasis.
      const insideWord = char === "_" && at > 0 && /[\p{L}\p{N}]/u.test(source[at - 1] ?? "");
      if (opensWord && !insideWord) {
        const close = closingDelimiter(source, at + delimiter.length, delimiter);
        const closesWord = char !== "_" || !/[\p{L}\p{N}]/u.test(source[close + delimiter.length] ?? "");
        if (close >= 0 && closesWord) {
          flush();
          const children = parseInline(source.slice(at + delimiter.length, close));
          nodes.push(double ? { kind: "strong", children } : { kind: "em", children });
          at = close + delimiter.length;
          continue;
        }
      }
      text += delimiter;
      at += delimiter.length;
      continue;
    }
    if (char === "[") {
      const close = closingBracket(source, at + 1);
      if (close >= 0 && source[close + 1] === "(") {
        const end = closingParenthesis(source, close + 2);
        if (end >= 0) {
          const href = source.slice(close + 2, end).trim().split(/\s+/)[0] ?? "";
          const children = parseInline(source.slice(at + 1, close));
          flush();
          if (isSafeHref(href)) {
            nodes.push({ kind: "link", href, children });
          } else {
            nodes.push(...children);
          }
          at = end + 1;
          continue;
        }
      }
    }
    text += char;
    at += 1;
  }
  flush();
  return mergeText(nodes);
}

/**
 * Joins neighboring text nodes, so a document's words lie in as few nodes as possible.
 *
 * @param nodes - the running text
 * @returns the same text with neighboring words joined
 */
function mergeText(nodes: Inline[]): Inline[] {
  const merged: Inline[] = [];
  for (const node of nodes) {
    const last = merged[merged.length - 1];
    if (node.kind === "text" && last?.kind === "text") {
      merged[merged.length - 1] = { kind: "text", text: last.text + node.text };
    } else {
      merged.push(node);
    }
  }
  return merged;
}

/**
 * Splits a table row into its cells, minding escaped pipes and pipes inside code spans.
 *
 * @param line - the row
 * @returns the cells' text, trimmed
 */
function splitRow(line: string): string[] {
  let row = line.trim();
  if (row.startsWith("|")) {
    row = row.slice(1);
  }
  if (row.endsWith("|") && !row.endsWith("\\|")) {
    row = row.slice(0, -1);
  }
  const cells: string[] = [];
  let cell = "";
  let inCode = 0;
  for (let at = 0; at < row.length; at++) {
    const char = row[at];
    if (char === "\\" && row[at + 1] === "|") {
      cell += "|";
      at += 1;
    } else if (char === "`") {
      let run = 0;
      while (row[at + run] === "`") {
        run += 1;
      }
      inCode = inCode === run ? 0 : inCode === 0 ? run : inCode;
      cell += "`".repeat(run);
      at += run - 1;
    } else if (char === "|" && inCode === 0) {
      cells.push(cell.trim());
      cell = "";
    } else {
      cell += char;
    }
  }
  cells.push(cell.trim());
  return cells;
}

/**
 * Reads the alignment of each column from a table's delimiter row.
 *
 * @param line - the delimiter row
 * @returns one alignment per column
 */
function alignments(line: string): Alignment[] {
  return splitRow(line).map((cell) => {
    const left = cell.startsWith(":");
    const right = cell.endsWith(":");
    return left && right ? "center" : right ? "right" : left ? "left" : null;
  });
}

/**
 * Tells whether a line starts a block other than a paragraph, which ends a paragraph running before it.
 *
 * @param line - the line
 * @param next - the line after it, for tables
 * @returns `true` when the line opens another block
 */
function opensBlock(line: string, next: string | undefined): boolean {
  return (
    FENCE.test(line) ||
    HEADING.test(line) ||
    RULE.test(line) ||
    /^ {0,3}>/.test(line) ||
    LIST_ITEM.test(line) ||
    (line.trim().startsWith("|") && next !== undefined && TABLE_DELIMITER.test(next))
  );
}

/**
 * Reads the blocks of a run of lines.
 *
 * @param lines - the lines, without line ends
 * @param ids - the heading ids given so far, so two headings with the same words get different ids
 * @returns the blocks
 */
function parseBlocks(lines: readonly string[], ids: Map<string, number>): Block[] {
  const blocks: Block[] = [];
  let at = 0;
  while (at < lines.length) {
    const line = lines[at] ?? "";
    if (line.trim().length === 0) {
      at += 1;
      continue;
    }
    const fence = FENCE.exec(line);
    if (fence !== null) {
      const marker = fence[1] ?? "```";
      const body: string[] = [];
      at += 1;
      while (at < lines.length && !(lines[at] ?? "").trim().startsWith(marker)) {
        body.push(lines[at] ?? "");
        at += 1;
      }
      at += 1;
      const info = fence[2] ?? "";
      const language = info.split(INFO_SEPARATOR)[0] ?? "";
      blocks.push({ kind: "code", language: language === "" ? null : language, info, text: body.join("\n") });
      continue;
    }
    const heading = HEADING.exec(line);
    if (heading !== null) {
      const children = parseInline(heading[2] ?? "");
      const base = slugify(plainText(children));
      const seen = ids.get(base) ?? 0;
      ids.set(base, seen + 1);
      const level = (heading[1] ?? "#").length as 1 | 2 | 3 | 4 | 5 | 6;
      blocks.push({ kind: "heading", level, id: seen === 0 ? base : `${base}-${seen + 1}`, children });
      at += 1;
      continue;
    }
    if (RULE.test(line)) {
      blocks.push({ kind: "rule" });
      at += 1;
      continue;
    }
    if (/^ {0,3}>/.test(line)) {
      const body: string[] = [];
      while (at < lines.length && /^ {0,3}>/.test(lines[at] ?? "")) {
        body.push((lines[at] ?? "").replace(/^ {0,3}> ?/, ""));
        at += 1;
      }
      blocks.push({ kind: "quote", children: parseBlocks(body, ids) });
      continue;
    }
    if (line.trim().startsWith("|") && at + 1 < lines.length && TABLE_DELIMITER.test(lines[at + 1] ?? "")) {
      const head = splitRow(line);
      const align = alignments(lines[at + 1] ?? "");
      const rows: Inline[][][] = [];
      at += 2;
      while (at < lines.length && (lines[at] ?? "").trim().startsWith("|")) {
        const cells = splitRow(lines[at] ?? "");
        rows.push(head.map((_, index) => parseInline(cells[index] ?? "")));
        at += 1;
      }
      blocks.push({ kind: "table", align: head.map((_, index) => align[index] ?? null), head: head.map((cell) => parseInline(cell)), rows });
      continue;
    }
    const item = LIST_ITEM.exec(line);
    if (item !== null) {
      const ordered = /\d/.test(item[2] ?? "");
      const items: Block[][] = [];
      const start = ordered ? Number.parseInt(item[2] ?? "1", 10) : 1;
      while (at < lines.length) {
        const current = LIST_ITEM.exec(lines[at] ?? "");
        if (current === null || /\d/.test(current[2] ?? "") !== ordered) {
          break;
        }
        const width = (current[1] ?? "").length + (current[2] ?? "").length + Math.min((current[3] ?? " ").length, 4);
        const body = [current[4] ?? ""];
        at += 1;
        while (at < lines.length) {
          const next = lines[at] ?? "";
          if (next.trim().length === 0) {
            const after = lines[at + 1] ?? "";
            if (after.startsWith(" ".repeat(width)) && after.trim().length > 0) {
              body.push("");
              at += 1;
              continue;
            }
            break;
          }
          if (next.startsWith(" ".repeat(width))) {
            body.push(next.slice(width));
          } else if (!opensBlock(next, lines[at + 1]) && body[body.length - 1] !== "") {
            // A lazy continuation line of the item's paragraph.
            body.push(next.trim());
          } else {
            break;
          }
          at += 1;
        }
        items.push(parseBlocks(body, ids));
      }
      blocks.push({ kind: "list", ordered, start, items });
      continue;
    }
    const body: string[] = [line.trim()];
    at += 1;
    while (at < lines.length) {
      const next = lines[at] ?? "";
      if (next.trim().length === 0 || opensBlock(next, lines[at + 1])) {
        break;
      }
      body.push(next.trim());
      at += 1;
    }
    blocks.push({ kind: "paragraph", children: parseInline(body.join(" ")) });
  }
  return blocks;
}

/**
 * Reads a Markdown document into blocks.
 *
 * @example
 * ```ts
 * parseMarkdown("## Summary\n\nXINI gains **attributes**.");
 * // [{ kind: "heading", level: 2, id: "summary", children: [...] }, { kind: "paragraph", children: [...] }]
 * ```
 *
 * @param source - the document
 * @returns its blocks, in order
 */
export function parseMarkdown(source: string): Block[] {
  return parseBlocks(source.replace(/\r\n?/g, "\n").replace(/\t/g, "    ").split("\n"), new Map());
}
