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
 * How the finder writes what it found: found words marked, times told the reader's way, states in their color.
 *
 * @packageDocumentation
 */

import { Fragment, type ReactElement } from "react";

import type { Mark, StateKind } from "@/api/types.ts";

/**
 * Cuts a text at its marks, so the found stretches can be drawn apart. Marks outside the text, empty, overlapping a
 * previous one or out of order are skipped, so a bad answer never repeats or loses text.
 *
 * @example
 * ```ts
 * splitMarks("Go to Attributes", [{ start: 6, end: 10 }]);
 * // [{ text: "Go to ", marked: false }, { text: "Attr", marked: true }, { text: "ibutes", marked: false }]
 * ```
 *
 * @param text - the text
 * @param marks - where the found stretches start and end
 * @returns the pieces in order; joined, they are the text
 */
export function splitMarks(text: string, marks: readonly Mark[]): readonly { readonly text: string; readonly marked: boolean }[] {
  const pieces: { text: string; marked: boolean }[] = [];
  let at = 0;
  for (const mark of marks) {
    if (mark.start < at || mark.end <= mark.start || mark.end > text.length) continue;
    if (mark.start > at) pieces.push({ text: text.slice(at, mark.start), marked: false });
    pieces.push({ text: text.slice(mark.start, mark.end), marked: true });
    at = mark.end;
  }
  if (at < text.length || pieces.length === 0) pieces.push({ text: text.slice(at), marked: false });
  return pieces;
}

/**
 * Draws a text with its found stretches marked.
 *
 * @param props - the text and its marks
 * @returns the text
 */
export function Marked({ text, marks }: { readonly text: string; readonly marks: readonly Mark[] }): ReactElement {
  return (
    <>
      {splitMarks(text, marks).map((piece, index) =>
        piece.marked ? (
          <mark key={index} className="rounded-[3px] bg-wash px-px text-foreground">
            {piece.text}
          </mark>
        ) : (
          <Fragment key={index}>{piece.text}</Fragment>
        ),
      )}
    </>
  );
}

/**
 * The text color a state is written in: review blue, accepted and delivered green, parked and closed quiet, drafts in
 * the text's own color.
 *
 * @param kind - what the state means
 * @returns the color's class
 */
export function stateTone(kind: StateKind): string {
  switch (kind) {
    case "review":
      return "text-state-review-text";
    case "accepted":
    case "delivered":
      return "text-state-done-text";
    case "parked":
    case "closed":
      return "text-text-secondary";
    case "draft":
      return "text-foreground";
  }
}
