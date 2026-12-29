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
 * Checks that every style sheet closes each comment it opens. An unclosed comment does not fail the build: the CSS
 * tool quietly takes the rest of the file as comment, and every rule after it, such as the light theme on `:root`,
 * is gone from the page.
 */

import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

/** The folder of the style sheets; tests run from the application's root. */
const FOLDER = join(process.cwd(), "src", "styles");

/** The style sheets in that folder, by file name. */
const SHEETS = readdirSync(FOLDER).filter((name) => name.endsWith(".css"));

/**
 * Finds the first comment that a style sheet opens and never closes, skipping text inside quoted strings.
 *
 * @param css - the style sheet's text
 * @returns the line the unclosed comment starts on, or `null` when every comment is closed
 */
function unclosedComment(css: string): number | null {
  let quote: string | null = null;
  for (let at = 0; at < css.length; at++) {
    const char = css[at];
    if (quote !== null) {
      if (char === "\\") {
        at++;
      } else if (char === quote) {
        quote = null;
      }
    } else if (char === '"' || char === "'") {
      quote = char;
    } else if (char === "/" && css[at + 1] === "*") {
      const end = css.indexOf("*/", at + 2);
      if (end < 0) {
        return css.slice(0, at).split("\n").length;
      }
      at = end + 1;
    }
  }
  return null;
}

describe("style sheets", () => {
  it("are found", () => {
    expect(SHEETS).toContain("tokens.css");
  });

  it.each(SHEETS)("%s closes every comment it opens", (name) => {
    const css = readFileSync(join(FOLDER, name), "utf8");
    expect(unclosedComment(css)).toBeNull();
  });

  it("finds an unclosed comment", () => {
    expect(unclosedComment("a { color: red; }\n/* open\n:root { --x: 1; }")).toBe(2);
    expect(unclosedComment('a { content: "/*"; }')).toBeNull();
  });
});
