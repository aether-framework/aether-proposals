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
 * Checks that the problem of a broken code block is told in the reader's language: a problem the catalog knows by
 * its code in its own words, any other with the parser's words framed and marked as the parser's.
 *
 * @packageDocumentation
 */

import { describe, expect, it } from "vitest";

import { i18n } from "@/i18n/i18n.ts";
import { de } from "@/i18n/locales/de.ts";
import { en } from "@/i18n/locales/en.ts";
import { codeProblemText } from "@/markdown/code-problem-text.ts";

/** The parser's problem with an open section header, as the server sends it. */
const OPEN_HEADER = { line: 1, column: 9, code: "XINI0020", message: "section header is not closed; missing `]`" };

describe("the problem of a broken code block", () => {
  it("is told in German by its code, with line and column, and none of the parser's English", () => {
    const text = codeProblemText(OPEN_HEADER, "xini", i18n.getFixedT("de"));
    expect(text).toBe("Kein gültiges xini · Zeile 1, Spalte 9: Der Abschnittskopf ist nicht geschlossen, es fehlt `]`.");
    expect(text).not.toContain("section header");
  });

  it("is told in English by its code as well", () => {
    expect(codeProblemText(OPEN_HEADER, "xini", i18n.getFixedT("en"))).toBe(
      "Not valid xini · line 1, column 9: The section header is not closed; `]` is missing.",
    );
  });

  it("keeps the parser's words for a code the catalog does not know, framed in the reader's language", () => {
    const unknown = { line: 3, column: 2, code: "XINI9999", message: "something new" };
    expect(codeProblemText(unknown, "xini", i18n.getFixedT("de"))).toBe("Kein gültiges xini · Zeile 3, Spalte 2. Der Parser meldet auf Englisch: „something new“");
    expect(codeProblemText({ ...unknown, code: null }, "xini", i18n.getFixedT("en"))).toBe("Not valid xini · line 3, column 2. The parser says: “something new”");
  });

  it("has a sentence for every code in both languages", () => {
    expect(Object.keys(de.codeProblem).sort()).toEqual(Object.keys(en.codeProblem).sort());
    expect(Object.keys(en.codeProblem).every((code) => /^XINI\d{4}$/u.test(code))).toBe(true);
  });
});
