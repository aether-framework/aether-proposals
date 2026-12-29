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
 * Tests of the Markdown reader and view: every construct proposals use, the escaping of everything else, and the
 * marking of quoted passages.
 *
 * @packageDocumentation
 */

import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import { isSafeHref, parseInline, parseMarkdown, plainText, slugify, type Block } from "@/markdown/markdown.ts";
import type { CodeBlock } from "@/api/types.ts";
import { BlocksView, codePieces, codeSegments, InlineCode, LONG_CODE, matchCode } from "@/markdown/markdown-view.tsx";
import { markPassages } from "@/markdown/passages.ts";
import proposal from "@/pages/proposal/demo/xip-0004-attributes.md?raw";

/**
 * Renders a document and returns the element that holds it.
 *
 * @param source - the Markdown
 * @returns the container
 */
function view(source: string): HTMLElement {
  return render(
    <article>
      <BlocksView blocks={parseMarkdown(source)} tableLabel="Table" />
    </article>,
  ).container;
}

describe("the inline reader", () => {
  it("reads code, bold, italic and links", () => {
    expect(parseInline("a **b** *c* `d` [e](https://x.org)")).toEqual([
      { kind: "text", text: "a " },
      { kind: "strong", children: [{ kind: "text", text: "b" }] },
      { kind: "text", text: " " },
      { kind: "em", children: [{ kind: "text", text: "c" }] },
      { kind: "text", text: " " },
      { kind: "code", text: "d" },
      { kind: "text", text: " " },
      { kind: "link", href: "https://x.org", children: [{ kind: "text", text: "e" }] },
    ]);
  });

  it("never reads emphasis inside a code span", () => {
    expect(parseInline("`a*b*c` and `**`")).toEqual([
      { kind: "code", text: "a*b*c" },
      { kind: "text", text: " and " },
      { kind: "code", text: "**" },
    ]);
  });

  it("keeps a snake_case word whole", () => {
    expect(parseInline("a snake_case_name here")).toEqual([{ kind: "text", text: "a snake_case_name here" }]);
  });

  it("reads double backticks around a backtick", () => {
    expect(parseInline("`` a ` b ``")).toEqual([{ kind: "code", text: "a ` b" }]);
  });

  it("drops the link of an unsafe address but keeps its words", () => {
    expect(parseInline("[click](javascript:alert(1))")).toEqual([{ kind: "text", text: "click" }]);
    expect(isSafeHref("JaVaScRiPt:alert(1)")).toBe(false);
    expect(isSafeHref("data:text/html,x")).toBe(false);
    expect(isSafeHref("//evil.example")).toBe(false);
    expect(isSafeHref("#summary")).toBe(true);
    expect(isSafeHref("mailto:a@b.c")).toBe(true);
  });

  it("takes a backslash escape literally", () => {
    expect(plainText(parseInline("\\*not bold\\*"))).toBe("*not bold*");
  });
});

describe("the block reader", () => {
  it("reads headings with unique ids", () => {
    const blocks = parseMarkdown("## Prior art\n\n### Prior art\n\n## Relation to `unsafe`");
    expect(blocks.map((block) => (block.kind === "heading" ? [block.level, block.id] : null))).toEqual([
      [2, "prior-art"],
      [3, "prior-art-2"],
      [2, "relation-to-unsafe"],
    ]);
    expect(slugify("Über Größe")).toBe("uber-grosse");
  });

  it("joins the lines of a paragraph with spaces", () => {
    expect(parseMarkdown("one\ntwo\n\nthree")).toEqual([
      { kind: "paragraph", children: [{ kind: "text", text: "one two" }] },
      { kind: "paragraph", children: [{ kind: "text", text: "three" }] },
    ]);
  });

  it("keeps fenced code verbatim, with its language", () => {
    expect(parseMarkdown("```xini\n#xini 1\n  **x** <b>\n```")).toEqual([
      { kind: "code", language: "xini", info: "xini", text: "#xini 1\n  **x** <b>" },
    ]);
  });

  it("keeps the options after a fence's language, and the block stays a code block", () => {
    expect(parseMarkdown("```xini no-check\na = 1\n```\n\n~~~xini,fails=XINI0221\nb\n~~~")).toEqual([
      { kind: "code", language: "xini", info: "xini no-check", text: "a = 1" },
      { kind: "code", language: "xini", info: "xini,fails=XINI0221", text: "b" },
    ]);
  });

  it("reads list items with continuation lines and nested lists", () => {
    const [list] = parseMarkdown("- **A.** first\n  line\n  - inner\n- second\n\n1. one\n2. two");
    expect(list?.kind).toBe("list");
    const items = (list as Extract<Block, { kind: "list" }>).items;
    expect(items).toHaveLength(2);
    expect(plainText((items[0]?.[0] as Extract<Block, { kind: "paragraph" }>).children)).toBe("A. first line");
    expect(items[0]?.[1]?.kind).toBe("list");
    const ordered = parseMarkdown("1. one\n2. two")[0];
    expect(ordered).toMatchObject({ kind: "list", ordered: true, start: 1 });
  });

  it("reads tables with code that holds a pipe", () => {
    const [table] = parseMarkdown("| A | B |\n|---|--:|\n| `a|b` | c |");
    expect(table).toMatchObject({ kind: "table", align: [null, "right"] });
    const row = (table as Extract<Block, { kind: "table" }>).rows[0];
    expect(row?.[0]).toEqual([{ kind: "code", text: "a|b" }]);
  });

  it("reads quotes and rules", () => {
    expect(parseMarkdown("> quoted\n\n---").map((block) => block.kind)).toEqual(["quote", "rule"]);
  });
});

describe("the view", () => {
  it("shows raw HTML as text and adds no element of its own", () => {
    const container = view('<script>alert(1)</script>\n\n<img src=x onerror="alert(2)">\n\n**<b>bold</b>**');
    expect(container.querySelector("script")).toBeNull();
    expect(container.querySelector("img")).toBeNull();
    expect(container.querySelector("b")).toBeNull();
    expect(container.textContent).toContain("<script>alert(1)</script>");
    expect(container.textContent).toContain('<img src=x onerror="alert(2)">');
    expect(container.querySelector("strong")?.textContent).toBe("<b>bold</b>");
  });

  it("writes no unsafe address into a link", () => {
    const container = view("[a](javascript:alert(1)) [b](https://example.org)");
    const links = [...container.querySelectorAll("a")];
    expect(links.map((link) => link.getAttribute("href"))).toEqual(["https://example.org"]);
    expect(links[0]?.getAttribute("rel")).toBe("noreferrer noopener");
  });

  it("keeps the page's only first-level heading for the page", () => {
    const container = view("# Title\n\n## Summary");
    expect(container.querySelector("h1")).toBeNull();
    expect([...container.querySelectorAll("h2")].map((heading) => heading.id)).toEqual(["title", "summary"]);
  });

  it("renders the whole of a real proposal", () => {
    const container = view(proposal);
    expect(container.querySelectorAll("h2").length).toBeGreaterThanOrEqual(10);
    expect(container.querySelectorAll("table").length).toBeGreaterThanOrEqual(2);
    expect(container.querySelectorAll("pre").length).toBeGreaterThan(5);
    expect(container.querySelectorAll("li").length).toBeGreaterThan(20);
    const prose = [...container.querySelectorAll("p, li, td, th, h2, h3")].map((element) => element.textContent).join("\n");
    expect(prose).not.toContain("**");
    expect(prose).not.toContain("```");
  });
});

describe("inline code", () => {
  it("keeps a short token whole", () => {
    const { container } = render(<InlineCode text="#![name(args)]" />);
    const code = container.querySelector("code");
    expect(code?.className).toBe("md-code");
    expect(code?.textContent).toBe("#![name(args)]");
    expect(code?.querySelector("wbr")).toBeNull();
  });

  it("lets long code wrap only between its pieces, and loses no character", () => {
    const text = 'server."@deprecated", server.port = 1';
    expect(text.length).toBeGreaterThanOrEqual(LONG_CODE);
    expect(codePieces(text)).toEqual(["server.", '"@deprecated", ', "server.", "port ", "= ", "1"]);
    const { container } = render(<InlineCode text={text} />);
    const code = container.querySelector("code");
    expect(code?.classList.contains("md-code-long")).toBe(true);
    expect(code?.textContent).toBe(text);
    expect(code?.querySelectorAll("wbr")).toHaveLength(5);
  });

  it("lets a piece longer than any line break anywhere rather than overflow", () => {
    const { container } = render(<InlineCode text="averyveryverylongidentifierwithoutanybreak" />);
    expect(container.querySelector(".md-code-piece-free")?.textContent).toBe("averyveryverylongidentifierwithoutanybreak");
  });
});

describe("marked passages", () => {
  it("wraps a passage that spans code and text in one mark, in its own section only", () => {
    const blocks = parseMarkdown("## Summary\n\nwritten `#![name(args)]` in the header for\nthe whole file.\n\n## Design\n\nin the header for the whole file");
    const { blocks: marked, missing } = markPassages(blocks, [
      { id: "p1", section: "summary", text: "#![name(args)] in the header for the whole file" },
      { id: "p2", section: "design", text: "not there" },
    ]);
    expect(missing).toEqual(["p2"]);
    const container = render(
      <BlocksView blocks={marked} tableLabel="Table" renderMark={(id, children) => <mark data-id={id}>{children}</mark>} />,
    ).container;
    const marks = container.querySelectorAll("mark");
    expect(marks).toHaveLength(1);
    expect(marks[0]?.textContent).toBe("#![name(args)] in the header for the whole file");
    expect(marks[0]?.querySelector("code")?.textContent).toBe("#![name(args)]");
  });
});

describe("code colored by the server", () => {
  /** A XINI block as the server sends it: a key, an operator and a number. */
  const served: CodeBlock = {
    info: "xini",
    text: "port = 8080",
    spans: [
      { start: 0, end: 4, role: "name" },
      { start: 5, end: 6, role: "operator" },
      { start: 7, end: 11, role: "number" },
    ],
    checked: true,
    problem: null,
  };

  /**
   * Renders a document with the server's code blocks.
   *
   * @param source - the Markdown
   * @param blocks - the server's code blocks
   * @returns the container
   */
  function colored(source: string, blocks: readonly CodeBlock[]): HTMLElement {
    return render(
      <article>
        <BlocksView
          blocks={parseMarkdown(source)}
          tableLabel="Table"
          code={{ blocks, problemLabel: (problem, language) => `Not valid ${language} · line ${problem.line}: ${problem.message}` }}
        />
      </article>,
    ).container;
  }

  it("draws the server's pieces with their role classes and keeps every character", () => {
    const code = colored("```xini\nport = 8080\n```", [served]).querySelector("pre code");
    expect(code?.textContent).toBe("port = 8080");
    expect([...(code?.querySelectorAll("span") ?? [])].map((span) => [span.className, span.textContent])).toEqual([
      ["tok-name", "port"],
      ["tok-operator", "="],
      ["tok-number", "8080"],
    ]);
  });

  it("draws code plain when the server has no block with the same info and text", () => {
    for (const source of ["```xini\nport = 9090\n```", "```xini no-check\nport = 8080\n```", "```\nport = 8080\n```"]) {
      const code = colored(source, [served]).querySelector("pre code");
      expect(code?.querySelector("span")).toBeNull();
    }
    expect(view("```xini\nport = 8080\n```").querySelector("pre code span")).toBeNull();
  });

  it("never trusts the server's pieces: overlapping, out of range, empty or unknown pieces are drawn plain", () => {
    const text = "abcdef";
    const hostile = [
      { start: 0, end: 2, role: "keyword" },
      { start: 1, end: 3, role: "string" },
      { start: 3, end: 3, role: "number" },
      { start: 3, end: 4, role: "<img src=x onerror=alert(1)>" },
      { start: 4, end: 99, role: "type" },
      { start: 4, end: 5, role: "name" },
      { start: -1, end: 6, role: "comment" },
    ] as unknown as CodeBlock["spans"];
    const segments = codeSegments(text, hostile);
    expect(segments.map((segment) => segment.text).join("")).toBe(text);
    expect(segments).toEqual([
      { text: "ab", role: "keyword" },
      { text: "cd", role: null },
      { text: "e", role: "name" },
      { text: "f", role: null },
    ]);
  });

  it("escapes hostile code: markup in the code stays text", () => {
    const text = "<script>alert(1)</script> = \"<b>\"";
    const container = colored("```xini\n" + text + "\n```", [
      { info: "xini", text, spans: [{ start: 0, end: 25, role: "error" }], checked: true, problem: null },
    ]);
    expect(container.querySelector("script, b")).toBeNull();
    expect(container.querySelector("pre code")?.textContent).toBe(text);
  });

  it("matches code whose tabs the reader turned into spaces and moves the pieces with them", () => {
    const block: CodeBlock = { ...served, text: "\tport = 1", spans: [{ start: 1, end: 5, role: "name" }, { start: 8, end: 9, role: "number" }] };
    const match = matchCode([block], "xini", "    port = 1");
    expect(match?.spans).toEqual([
      { start: 4, end: 8, role: "name" },
      { start: 11, end: 12, role: "number" },
    ]);
    expect(matchCode([block], "xini", "  port = 1")).toBeNull();
  });

  it("puts a quiet note with the first problem under a block that does not parse, tied to the block", () => {
    const text = "#feature x\nport = 1";
    const container = colored("```xini\n" + text + "\n```", [
      { info: "xini", text, spans: [], checked: true, problem: { line: 1, column: 1, code: "XINI0221", message: "#feature is reserved" } },
    ]);
    const pre = container.querySelector("pre");
    const note = container.querySelector(".md-code-check");
    expect(pre?.classList.contains("md-pre-invalid")).toBe(true);
    expect(note?.textContent).toBe("Not valid xini · line 1: #feature is reserved");
    expect(note?.querySelector("svg")?.getAttribute("aria-hidden")).toBe("true");
    expect(pre?.getAttribute("aria-describedby")).toBe(note?.id);
    expect(pre?.textContent).toBe(text);
  });

  it("shows no note for a valid block or one the server did not check", () => {
    const container = colored("```xini\nport = 8080\n```\n\n```xini ignore\nx\n```", [
      served,
      { info: "xini ignore", text: "x", spans: [], checked: false, problem: null },
    ]);
    expect(container.querySelector(".md-code-check")).toBeNull();
    expect(container.querySelector("pre[aria-describedby]")).toBeNull();
  });
});
