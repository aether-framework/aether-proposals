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
 * Renders the blocks the Markdown reader produced as React elements; text is always text.
 *
 * @packageDocumentation
 */

import { CircleAlert } from "lucide-react";
import { createContext, Fragment, useContext, useId, type ReactElement, type ReactNode } from "react";

import type { CodeBlock, CodeProblem, CodeRole, CodeSpan } from "@/api/types.ts";
import type { Alignment, Block, Inline } from "@/markdown/markdown.ts";

/** The length from which inline code may wrap; shorter code always stays on one line. */
export const LONG_CODE = 24;

/** The longest piece of long code that is kept on one line; a longer piece may break anywhere rather than overflow. */
const LONGEST_PIECE = 24;

/**
 * Cuts long inline code into the pieces it may wrap between: after a space, a separator such as `.`, `/`, `,`,
 * `;` or `=`, and after a closing bracket.
 *
 * @example
 * ```ts
 * codePieces("server.\"@deprecated\""); // ["server.", "\"@deprecated\""]
 * ```
 *
 * @param text - the code
 * @returns the pieces, which joined give the code again
 */
export function codePieces(text: string): string[] {
  return text.split(/(?<=[\s./,;=)\]}])(?=\S)/u).filter((piece) => piece !== "");
}

/**
 * Renders inline code. Code shorter than {@link LONG_CODE} never wraps, so a token such as `#![name(args)]` stays
 * whole; longer code wraps only between the pieces of {@link codePieces}, and a single piece too long for the line
 * breaks anywhere instead of running out of the pane.
 *
 * @param props - the code
 * @returns the code element
 */
export function InlineCode({ text, className }: { readonly text: string; readonly className?: string }): ReactElement {
  const classes = className === undefined ? "md-code" : `md-code ${className}`;
  if (text.length < LONG_CODE) {
    return <code className={classes}>{text}</code>;
  }
  return (
    <code className={`${classes} md-code-long`}>
      {codePieces(text).map((piece, index) => (
        <Fragment key={index}>
          {index > 0 ? <wbr /> : null}
          <span className={piece.length > LONGEST_PIECE ? "md-code-piece-free" : "md-code-piece"}>{piece}</span>
        </Fragment>
      ))}
    </code>
  );
}

/**
 * What the server said about the fenced code blocks of a text: their colors and the first problem of a block it
 * checked, and how a view words that problem.
 */
export interface CodeColors {
  /** The code blocks of the text, as the server colored them. */
  readonly blocks: readonly CodeBlock[];
  /**
   * Words the first problem of a block that does not parse.
   *
   * @param problem - the problem
   * @param language - the block's language as written, such as `xini`
   * @returns the quiet note shown under the block
   */
  readonly problemLabel: (problem: CodeProblem, language: string) => string;
}

/** The colors of the text being rendered; none outside a {@link BlocksView} that was given some. */
const CodeColorsContext = createContext<CodeColors | null>(null);

/** The roles the server may give a piece of code; any other role is drawn plain. */
const CODE_ROLES: ReadonlySet<string> = new Set<CodeRole>([
  "keyword",
  "string",
  "number",
  "comment",
  "type",
  "name",
  "punctuation",
  "operator",
  "annotation",
  "error",
]);

/** A piece of a code block as drawn: plain text, or text with a role. */
export interface CodeSegment {
  /** The text of the piece. */
  readonly text: string;
  /** The role, or `null` for plain text. */
  readonly role: CodeRole | null;
}

/**
 * Finds the server's view of a fenced code block: the first block with the same info string whose code is the same
 * text, either exactly or once its tabs are read as four spaces each, as the Markdown reader reads them.
 *
 * @param blocks - the server's code blocks of the text
 * @param info - the info string of the block, such as `xini no-check`
 * @param text - the code of the block, as the Markdown reader read it
 * @returns the server's block with its pieces moved to the offsets of `text`, or `null` if no block matches
 */
export function matchCode(blocks: readonly CodeBlock[], info: string, text: string): CodeBlock | null {
  for (const block of blocks) {
    if (block.info !== info) {
      continue;
    }
    if (block.text === text) {
      return block;
    }
    if (block.text.includes("\t") && block.text.replace(/\t/g, "    ") === text) {
      const shift: number[] = [];
      let moved = 0;
      for (let at = 0; at <= block.text.length; at += 1) {
        shift.push(at + moved);
        if (block.text[at] === "\t") {
          moved += 3;
        }
      }
      const spans = block.spans.map((span) => ({ ...span, start: shift[span.start] ?? -1, end: shift[span.end] ?? -1 }));
      return { ...block, text, spans };
    }
  }
  return null;
}

/**
 * Cuts code into the pieces it is drawn in. The server's pieces are never trusted: a piece out of order, out of
 * range, empty, or with a role the client does not know is drawn plain, and every character of the code is drawn
 * exactly once.
 *
 * @example
 * ```ts
 * codeSegments("a = 1", [{ start: 4, end: 5, role: "number" }]);
 * // [{ text: "a = ", role: null }, { text: "1", role: "number" }]
 * ```
 *
 * @param text - the code
 * @param spans - the colored pieces, in order
 * @returns the pieces, which joined give the code again
 */
export function codeSegments(text: string, spans: readonly CodeSpan[]): CodeSegment[] {
  const segments: CodeSegment[] = [];
  let at = 0;
  for (const span of spans) {
    const valid =
      Number.isInteger(span.start) &&
      Number.isInteger(span.end) &&
      span.start >= at &&
      span.end > span.start &&
      span.end <= text.length &&
      CODE_ROLES.has(span.role);
    if (!valid) {
      continue;
    }
    if (span.start > at) {
      segments.push({ text: text.slice(at, span.start), role: null });
    }
    segments.push({ text: text.slice(span.start, span.end), role: span.role });
    at = span.end;
  }
  if (at < text.length) {
    segments.push({ text: text.slice(at), role: null });
  }
  return segments;
}

/**
 * Renders a fenced code block, colored with the server's pieces when the server has the block, plain otherwise. A
 * block the server checked and found broken carries a quiet note under it with the first problem; the block itself
 * stays as written.
 *
 * @param props - the block
 * @returns the code block
 */
function FencedCode({ block }: { readonly block: Extract<Block, { kind: "code" }> }): ReactElement {
  const colors = useContext(CodeColorsContext);
  const noteId = useId();
  const served = colors === null ? null : matchCode(colors.blocks, block.info, block.text);
  const problem = served?.problem ?? null;
  const pre = (
    <pre
      className={problem === null ? "md-pre" : "md-pre md-pre-invalid"}
      tabIndex={0}
      aria-label={block.language ?? undefined}
      aria-describedby={problem === null ? undefined : noteId}
    >
      <code>
        {served === null
          ? block.text
          : codeSegments(block.text, served.spans).map((segment, index) =>
              segment.role === null ? (
                <Fragment key={index}>{segment.text}</Fragment>
              ) : (
                <span key={index} className={`tok-${segment.role}`}>
                  {segment.text}
                </span>
              ),
            )}
      </code>
    </pre>
  );
  if (problem === null || colors === null) {
    return pre;
  }
  return (
    <div className="md-code-block">
      {pre}
      <p id={noteId} className="md-code-check">
        <CircleAlert aria-hidden="true" className="md-code-check-icon" />
        <span>{colors.problemLabel(problem, block.language ?? "")}</span>
      </p>
    </div>
  );
}

/**
 * How a view draws a marked passage.
 *
 * @param id - the mark's id
 * @param children - the passage, rendered
 * @returns the element that holds the passage
 */
export type MarkRenderer = (id: string, children: ReactNode) => ReactNode;

/**
 * How a view draws plain words, for example to mark the mentions in them.
 *
 * @param text - the words
 * @returns what stands for them
 */
export type TextRenderer = (text: string) => ReactNode;

/**
 * Renders running text.
 *
 * @param props - the running text, how marks are drawn, and how plain words are drawn outside links
 * @returns the rendered text
 */
export function InlineView({
  nodes,
  renderMark,
  renderText,
}: {
  readonly nodes: readonly Inline[];
  readonly renderMark?: MarkRenderer;
  readonly renderText?: TextRenderer;
}): ReactElement {
  return (
    <>
      {nodes.map((node, index) => {
        switch (node.kind) {
          case "text":
            return <Fragment key={index}>{renderText === undefined ? node.text : renderText(node.text)}</Fragment>;
          case "code":
            return (
              <InlineCode key={index} text={node.text} />
            );
          case "strong":
            return (
              <strong key={index} className="font-semibold">
                <InlineView nodes={node.children} renderMark={renderMark} renderText={renderText} />
              </strong>
            );
          case "em":
            return (
              <em key={index}>
                <InlineView nodes={node.children} renderMark={renderMark} renderText={renderText} />
              </em>
            );
          case "link":
            return (
              <a key={index} href={node.href} className="md-link" rel="noreferrer noopener" target={node.href.startsWith("#") ? undefined : "_blank"}>
                <InlineView nodes={node.children} renderMark={renderMark} />
              </a>
            );
          case "mark": {
            const children = <InlineView nodes={node.children} renderMark={renderMark} renderText={renderText} />;
            return <Fragment key={index}>{renderMark === undefined ? <mark>{children}</mark> : renderMark(node.id, children)}</Fragment>;
          }
        }
      })}
    </>
  );
}

/**
 * The text alignment class of a table column.
 *
 * @param align - the column's alignment
 * @returns the class, or an empty string for the default
 */
function alignClass(align: Alignment | undefined): string {
  return align === "center" ? "text-center" : align === "right" ? "text-right" : "text-left";
}

/**
 * Renders one block.
 *
 * @param props - the block, how marks are drawn and the label of a scrolling table
 * @returns the rendered block
 */
function BlockView({
  block,
  renderMark,
  tableLabel,
}: {
  readonly block: Block;
  readonly renderMark?: MarkRenderer;
  readonly tableLabel: string;
}): ReactElement {
  switch (block.kind) {
    case "heading": {
      // The page's own title is its only first-level heading, so a document's headings start one level lower at most.
      const level = Math.max(block.level, 2);
      const Tag = `h${level}` as "h2" | "h3" | "h4" | "h5" | "h6";
      return (
        <Tag id={block.id} tabIndex={-1} className={`md-h${Math.min(level, 4)}`}>
          <InlineView nodes={block.children} renderMark={renderMark} />
        </Tag>
      );
    }
    case "paragraph":
      return (
        <p className="md-p">
          <InlineView nodes={block.children} renderMark={renderMark} />
        </p>
      );
    case "code":
      return <FencedCode block={block} />;
    case "list": {
      const items = block.items.map((item, index) => (
        <li key={index}>
          <BlocksView blocks={item} renderMark={renderMark} tableLabel={tableLabel} />
        </li>
      ));
      return block.ordered ? (
        <ol className="md-ol" start={block.start === 1 ? undefined : block.start}>
          {items}
        </ol>
      ) : (
        <ul className="md-ul">{items}</ul>
      );
    }
    case "quote":
      return (
        <blockquote className="md-quote">
          <BlocksView blocks={block.children} renderMark={renderMark} tableLabel={tableLabel} />
        </blockquote>
      );
    case "table":
      return (
        <div className="md-table" role="region" aria-label={tableLabel} tabIndex={0}>
          <table>
            <thead>
              <tr>
                {block.head.map((cell, index) => (
                  <th key={index} scope="col" className={alignClass(block.align[index])}>
                    <InlineView nodes={cell} renderMark={renderMark} />
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {block.rows.map((row, rowIndex) => (
                <tr key={rowIndex}>
                  {row.map((cell, index) => (
                    <td key={index} className={alignClass(block.align[index])}>
                      <InlineView nodes={cell} renderMark={renderMark} />
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      );
    case "rule":
      return <hr className="md-rule" />;
  }
}

/**
 * Renders a run of blocks.
 *
 * @param props - the blocks, how marks are drawn, the accessible name of a table that scrolls sideways, and the
 *   server's colors for the code blocks; without colors, code is drawn plain
 * @returns the rendered blocks
 */
export function BlocksView({
  blocks,
  renderMark,
  tableLabel,
  code,
}: {
  readonly blocks: readonly Block[];
  readonly renderMark?: MarkRenderer;
  readonly tableLabel: string;
  readonly code?: CodeColors;
}): ReactElement {
  const rendered = (
    <>
      {blocks.map((block, index) => (
        <BlockView key={index} block={block} renderMark={renderMark} tableLabel={tableLabel} />
      ))}
    </>
  );
  return code === undefined ? rendered : <CodeColorsContext value={code}>{rendered}</CodeColorsContext>;
}
