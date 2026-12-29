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

import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

import { describe, expect, it } from "vitest";

import { cn, FONT_SIZES } from "@/lib/cn.ts";

/**
 * Reads the font sizes the design tokens declare, as `--text-<name>:` without a line height.
 *
 * @returns the names after `text-`, sorted
 */
function declaredFontSizes(): string[] {
  const tokens = readFileSync(join(dirname(fileURLToPath(import.meta.url)), "..", "styles", "tokens.css"), "utf8");
  return [...new Set([...tokens.matchAll(/--text-([a-z]+):\s*[0-9.]+rem/g)].map((match) => match[1] ?? ""))].sort();
}

describe("cn", () => {
  it("keeps the last of two conflicting utilities and drops false conditions", () => {
    expect(cn("px-2 text-sm", false, "font-medium", "px-4")).toBe("text-sm font-medium px-4");
  });

  it("keeps a type-scale size beside a text color, in either order", () => {
    for (const size of FONT_SIZES) {
      expect(cn(`text-${size}`, "text-text-secondary")).toBe(`text-${size} text-text-secondary`);
      expect(cn("text-foreground", `text-${size}`)).toBe(`text-foreground text-${size}`);
    }
  });

  it("lets a later type-scale size replace an earlier one, also a Tailwind default size", () => {
    expect(cn("text-ui font-semibold", "text-post")).toBe("font-semibold text-post");
    expect(cn("text-sm", "text-caption")).toBe("text-caption");
  });

  it("knows exactly the font sizes the design tokens declare", () => {
    expect([...FONT_SIZES].sort()).toEqual(declaredFontSizes());
  });

  it("returns an empty string for nothing", () => {
    expect(cn()).toBe("");
  });
});
