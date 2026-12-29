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
 * Checks that the pages framed to the window give way on a short window. Zoomed to 200 %, a laptop window is only
 * about 360 CSS pixels tall; a page held to the window's height then leaves the text a slot of a few lines under its
 * bars. Every such page takes its frame from one place, and that frame lets the whole page scroll on a short window.
 *
 * @packageDocumentation
 */

// @vitest-environment node

/// <reference types="node" />

import { readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

import { PINNED_BAR, PINNED_PANE, WINDOW_FRAME, WINDOW_GRID } from "@/ui/page-frame.ts";

/** The source folder. */
const SOURCE = fileURLToPath(new URL("..", import.meta.url));

/** The base styles of the document. */
const INDEX = readFileSync(join(SOURCE, "styles/index.css"), "utf8");

/**
 * Lists the component files below a folder, without tests.
 *
 * @param folder - the folder
 * @returns the paths
 */
function components(folder: string): string[] {
  return readdirSync(folder, { withFileTypes: true }).flatMap((entry) => {
    const path = join(folder, entry.name);
    if (entry.isDirectory()) return components(path);
    return entry.name.endsWith(".tsx") && !entry.name.includes(".test.") ? [path] : [];
  });
}

describe("a page framed to the window", () => {
  it("knows a short window as one below 36rem", () => {
    expect(INDEX).toMatch(/@custom-variant short \(@media \(max-height: 36rem\)\);/u);
  });

  it("scrolls as a whole on a short window, with its panes in the page's flow", () => {
    expect(WINDOW_FRAME.split(" ")).toEqual(expect.arrayContaining(["h-dvh", "overflow-clip", "short:h-auto", "short:min-h-dvh", "short:overflow-visible"]));
    expect(WINDOW_GRID.split(" ")).toEqual(expect.arrayContaining(["h-full", "short:h-auto", "short:grid-rows-none"]));
    expect(PINNED_PANE.split(" ")).toEqual(expect.arrayContaining(["fixed", "short:relative", "short:inset-auto"]));
    expect(PINNED_BAR.split(" ")).toEqual(expect.arrayContaining(["fixed", "short:relative", "short:inset-auto"]));
  });

  it("takes its frame from the one place, never its own window height or pinned pane", () => {
    const own = components(SOURCE)
      .filter((path) => !path.endsWith(join("ui", "page-frame.ts")))
      .filter((path) => /(?<![\w-])h-dvh\b|\bfixed inset-x-2 top-|\bh-screen\b/u.test(readFileSync(path, "utf8")))
      .map((path) => relative(SOURCE, path));
    expect(own).toEqual([]);
  });
});
