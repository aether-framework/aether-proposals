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
 * Checks that the page below the moving glass continues the glass's own ground. The glass layer is one window tall
 * and pinned to it, so a full-page capture, print or the overscroll at the bottom shows what lies under it: that
 * must be the glass's still gradient, never the flat page color with a hard line where the glass ends.
 *
 * @packageDocumentation
 */

// @vitest-environment node

/// <reference types="node" />

import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

/** The theme variables. */
const TOKENS = readFileSync(new URL("./tokens.css", import.meta.url), "utf8");

/** The base styles of the document. */
const INDEX = readFileSync(new URL("./index.css", import.meta.url), "utf8");

/** The glass background component. */
const GLASS = readFileSync(new URL("../glass/glass-background.tsx", import.meta.url), "utf8");

/**
 * Returns the body of the first rule whose selector matches.
 *
 * @param css - the style sheet
 * @param selector - a pattern for the selector line
 * @returns the declarations between the braces
 */
function rule(css: string, selector: RegExp): string {
  const match = new RegExp(`${selector.source}\\s*\\{([^}]*)\\}`, "m").exec(css);
  if (match === null) {
    throw new Error(`no rule for ${selector.source}`);
  }
  return match[1] ?? "";
}

describe("the ground under the glass", () => {
  it.each([
    ["light", /^:root/],
    ["dark", /^\.dark/],
  ])("the %s theme names the glass ground and its still gradient", (_theme, selector) => {
    const vars = rule(TOKENS, selector);
    expect(vars).toMatch(/--glass-ground:\s*#[0-9a-f]{6};/);
    expect(vars).toMatch(/--glass-still:\s*linear-gradient\(/);
  });

  it("the body is painted with the still gradient, fixed to the window, never the flat page color", () => {
    const body = rule(INDEX, /^\s*body/);
    expect(body).not.toMatch(/bg-background/);
    expect(body).toMatch(/background-color:\s*var\(--glass-ground\)/);
    expect(body).toMatch(/background-image:\s*var\(--glass-still\)/);
    expect(body).toMatch(/background-attachment:\s*fixed/);
  });

  it("the glass layer draws the same ground and gradient, so the two never meet with a step", () => {
    expect(GLASS).toContain("bg-(--glass-ground)");
    expect(GLASS).toContain("bg-(image:--glass-still)");
    expect(GLASS).not.toMatch(/#e3e9e6|#090a07|#eef2f0/);
  });
});
