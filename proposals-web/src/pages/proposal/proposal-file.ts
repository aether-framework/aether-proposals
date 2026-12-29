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
 * Reads a proposal written as one Markdown file in the XIP form: a title line, a table of header fields, then the
 * sections.
 *
 * @packageDocumentation
 */

/**
 * A proposal file split into its parts.
 */
export interface ProposalFile {
  /** The title line's words after the number, for example `Attributes`. */
  readonly title: string;
  /** The header fields by name, for example `Author` to `Erik Pförtner`. */
  readonly fields: ReadonlyMap<string, string>;
  /** Everything from the first second-level heading on. */
  readonly body: string;
}

/**
 * Splits a proposal file into its title, header fields and body.
 *
 * @example
 * ```ts
 * const file = readProposalFile("# XIP-0004: Attributes\n\n| Field | Value |\n|---|---|\n| Author | Erik |\n\n## Summary\n...");
 * file.title; // "Attributes"
 * file.fields.get("Author"); // "Erik"
 * ```
 *
 * @param source - the file's text
 * @returns its parts; a file without a title line or header table has an empty title or no fields
 */
export function readProposalFile(source: string): ProposalFile {
  const text = source.replace(/\r\n?/g, "\n");
  const bodyStart = text.search(/^## /m);
  const head = bodyStart < 0 ? text : text.slice(0, bodyStart);
  const title = /^# [^:\n]*:\s*(.+)$/m.exec(head)?.[1]?.trim() ?? "";
  const fields = new Map<string, string>();
  for (const line of head.split("\n")) {
    const cells = /^\|\s*([^|]+?)\s*\|\s*(.*?)\s*\|\s*$/.exec(line);
    if (cells !== null && cells[1] !== "Field" && !/^-+$/.test(cells[1] ?? "")) {
      fields.set(cells[1] ?? "", (cells[2] ?? "").replace(/^`(.*)`$/, "$1"));
    }
  }
  return { title, fields, body: bodyStart < 0 ? "" : text.slice(bodyStart) };
}
