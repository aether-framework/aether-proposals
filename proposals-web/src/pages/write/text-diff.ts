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
 * Compares two texts in the browser, for what the server cannot compare yet: the draft being written against the
 * newest version, and two drafts that collided.
 *
 * @packageDocumentation
 */

import type { DiffSegment } from "@/api/types.ts";

/** The most cells a comparison may fill before it compares coarser pieces, so a long text never stalls the page. */
const MOST_CELLS = 2_000_000;

/**
 * Splits a text into words and the spaces between them, so joining the pieces gives the text back.
 *
 * @param text - the text
 * @returns the pieces
 */
function words(text: string): string[] {
  return text.match(/\s+|[^\s]+/gu) ?? [];
}

/**
 * Splits a text into lines, each with its line break, so joining the pieces gives the text back.
 *
 * @param text - the text
 * @returns the pieces
 */
function lines(text: string): string[] {
  return text.match(/[^\n]*\n|[^\n]+$/gu) ?? [];
}

/**
 * Appends a piece to a list of segments, joining it with the last one of the same kind.
 *
 * @param into - the segments
 * @param kind - the kind of the piece
 * @param text - the piece
 */
function push(into: DiffSegment[], kind: DiffSegment["kind"], text: string): void {
  if (text === "") return;
  const last = into.at(-1);
  if (last?.kind === kind) {
    into[into.length - 1] = { kind, text: last.text + text };
  } else {
    into.push({ kind, text });
  }
}

/**
 * Compares two lists of pieces by their longest common run.
 *
 * @param a - the older pieces
 * @param b - the newer pieces
 * @returns the segments, in order
 */
function compare(a: readonly string[], b: readonly string[]): DiffSegment[] {
  let start = 0;
  while (start < a.length && start < b.length && a[start] === b[start]) start++;
  let endA = a.length;
  let endB = b.length;
  while (endA > start && endB > start && a[endA - 1] === b[endB - 1]) {
    endA--;
    endB--;
  }
  const out: DiffSegment[] = [];
  push(out, "equal", a.slice(0, start).join(""));
  const midA = a.slice(start, endA);
  const midB = b.slice(start, endB);
  const width = midB.length + 1;
  const table = new Uint32Array((midA.length + 1) * width);
  for (let i = midA.length - 1; i >= 0; i--) {
    for (let j = midB.length - 1; j >= 0; j--) {
      table[i * width + j] = midA[i] === midB[j] ? (table[(i + 1) * width + j + 1] ?? 0) + 1 : Math.max(table[(i + 1) * width + j] ?? 0, table[i * width + j + 1] ?? 0);
    }
  }
  let i = 0;
  let j = 0;
  while (i < midA.length && j < midB.length) {
    if (midA[i] === midB[j]) {
      push(out, "equal", midA[i] ?? "");
      i++;
      j++;
    } else if ((table[(i + 1) * width + j] ?? 0) >= (table[i * width + j + 1] ?? 0)) {
      push(out, "delete", midA[i] ?? "");
      i++;
    } else {
      push(out, "insert", midB[j] ?? "");
      j++;
    }
  }
  push(out, "delete", midA.slice(i).join(""));
  push(out, "insert", midB.slice(j).join(""));
  push(out, "equal", a.slice(endA).join(""));
  return out;
}

/**
 * Compares two texts word by word, or line by line when they are too long for that, or as a whole when even the
 * lines are too many. Joining the `equal` and `delete` segments gives the older text, joining the `equal` and
 * `insert` segments the newer one.
 *
 * @param before - the older text
 * @param after - the newer text
 * @returns the segments, in order; empty when both texts are empty
 */
export function diffText(before: string, after: string): DiffSegment[] {
  if (before === after) return before === "" ? [] : [{ kind: "equal", text: before }];
  const a = words(before);
  const b = words(after);
  if (a.length * b.length <= MOST_CELLS) return compare(a, b);
  const la = lines(before);
  const lb = lines(after);
  if (la.length * lb.length <= MOST_CELLS) return compare(la, lb);
  const out: DiffSegment[] = [];
  push(out, "delete", before);
  push(out, "insert", after);
  return out;
}
