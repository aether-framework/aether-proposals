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
 * Checks the colors of code against WCAG AA: every `--tok-*` color of the light and the dark theme keeps at least
 * 4.5:1 against the ground of a code block, the foreground at 5.5% laid over the solid glass and over the plain card
 * that people who ask for reduced transparency see.
 *
 * @packageDocumentation
 */

// @vitest-environment node

/// <reference types="node" />

import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

/** The theme variables, as the browser reads them. */
const TOKENS = readFileSync(new URL("./tokens.css", import.meta.url), "utf8");

/** The prose styles, which say how a code block's ground is mixed. */
const PROSE = readFileSync(new URL("./prose.css", import.meta.url), "utf8");

/** The roles the server colors. */
const ROLES = ["keyword", "string", "number", "comment", "type", "name", "punctuation", "operator", "annotation", "error"];

/**
 * Reads the variables of one rule of the theme file.
 *
 * @param selector - the rule's selector, `:root` or `.dark`
 * @returns the variables of the first rule with that selector that defines `--foreground`
 */
function variables(selector: string): Map<string, string> {
  const rule = [...TOKENS.matchAll(/([.:\w-]+)\s*\{([^}]*)\}/g)].find(
    (match) => match[1] === selector && (match[2] ?? "").includes("--foreground:"),
  );
  if (rule === undefined) {
    throw new Error(`no rule ${selector}`);
  }
  return new Map([...(rule[2] ?? "").matchAll(/(--[\w-]+):\s*([^;]+);/g)].map((match) => [match[1] ?? "", (match[2] ?? "").trim()]));
}

/**
 * Reads a `#rrggbb` color.
 *
 * @param hex - the color
 * @returns its red, green and blue, from 0 to 255
 */
function rgb(hex: string): [number, number, number] {
  const match = /^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(hex);
  if (match === null) {
    throw new Error(`not a solid color: ${hex}`);
  }
  return [parseInt(match[1] ?? "", 16), parseInt(match[2] ?? "", 16), parseInt(match[3] ?? "", 16)];
}

/**
 * The WCAG relative luminance of a color.
 *
 * @param color - red, green and blue, from 0 to 255
 * @returns the luminance, from 0 to 1
 */
function luminance(color: readonly number[]): number {
  const [r = 0, g = 0, b = 0] = color.map((channel) => {
    const c = channel / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/**
 * The WCAG contrast of two colors.
 *
 * @param a - one color
 * @param b - the other
 * @returns the ratio, from 1 to 21
 */
function contrast(a: readonly number[], b: readonly number[]): number {
  const [light, dark] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return ((light ?? 0) + 0.05) / ((dark ?? 0) + 0.05);
}

/** How much of the foreground a code block lays over its surface, read from the prose styles. */
const SHARE = (() => {
  const match = /\.md-pre \{[^}]*color-mix\(in oklab, var\(--foreground\) ([\d.]+)%, transparent\)/.exec(PROSE);
  if (match === null) {
    throw new Error("the ground of a code block is no longer the foreground over the surface");
  }
  return Number(match[1]) / 100;
})();

describe("code colors", () => {
  for (const [theme, selector] of [
    ["day", ":root"],
    ["night", ".dark"],
  ] as const) {
    const vars = variables(selector);
    const foreground = rgb(vars.get("--foreground") ?? "");
    for (const surface of ["--glass-solid", "--card"]) {
      // Mixing with transparent lays the foreground over the surface at that share.
      const under = rgb(vars.get(surface) ?? "");
      const ground = under.map((channel, index) => channel * (1 - SHARE) + (foreground[index] ?? 0) * SHARE);
      it.each(ROLES)(`keeps %s at 4.5:1 on code by ${theme}, over ${surface}`, (role) => {
        const color = rgb(vars.get(`--tok-${role}`) ?? "");
        expect(contrast(color, ground)).toBeGreaterThanOrEqual(4.5);
      });
    }
  }

  it("gives every role a color in both themes and a rule in the prose styles", () => {
    for (const selector of [":root", ".dark"]) {
      const vars = variables(selector);
      expect(ROLES.filter((role) => !vars.has(`--tok-${role}`))).toEqual([]);
    }
    expect(ROLES.filter((role) => !PROSE.includes(`.tok-${role} {`))).toEqual([]);
  });
});
