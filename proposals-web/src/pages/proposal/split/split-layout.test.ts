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
 * Tests of the split arithmetic: limits, keyboard steps, clamping when the space shrinks, and the stored split.
 *
 * @packageDocumentation
 */

import { describe, expect, it } from "vitest";

import {
  clampWidth,
  DEFAULT_SPLIT,
  limitsOf,
  percentOf,
  readSplit,
  shownWidth,
  SPLIT_STORAGE_KEY,
  stepWidth,
  writeSplit,
} from "@/pages/proposal/split/split-layout.ts";

/**
 * Makes a storage in memory, as the browser's would be.
 *
 * @returns the empty storage
 */
function memoryStorage(): Storage {
  const items = new Map<string, string>();
  return {
    get length() {
      return items.size;
    },
    clear: () => items.clear(),
    getItem: (key) => items.get(key) ?? null,
    key: (index) => [...items.keys()][index] ?? null,
    removeItem: (key) => void items.delete(key),
    setItem: (key, value) => void items.set(key, value),
  };
}

describe("the limits", () => {
  it("keep the discussion at 20rem and the text at 36rem", () => {
    expect(limitsOf(1200, 16)).toEqual({ available: 1200, min: 320, max: 624 });
    expect(limitsOf(1200, 20)).toEqual({ available: 1200, min: 400, max: 480 });
  });

  it("shrink both sides alike where the space holds less than both minimums", () => {
    expect(limitsOf(896, 16)).toEqual({ available: 896, min: 320, max: 320 });
    expect(limitsOf(800, 16)).toEqual({ available: 800, min: 286, max: 286 });
    expect(limitsOf(-5, 16)).toEqual({ available: 0, min: 0, max: 0 });
  });
});

describe("the keyboard", () => {
  const limits = limitsOf(1200, 16);

  it("moves the splitter the way the arrow points, 2rem a step", () => {
    expect(stepWidth(400, "ArrowLeft", limits, 16)).toBe(432);
    expect(stepWidth(400, "ArrowRight", limits, 16)).toBe(368);
  });

  it("stops at the limits instead of passing them", () => {
    expect(stepWidth(610, "ArrowLeft", limits, 16)).toBe(624);
    expect(stepWidth(624, "ArrowLeft", limits, 16)).toBe(624);
    expect(stepWidth(330, "ArrowRight", limits, 16)).toBe(320);
    expect(stepWidth(320, "ArrowRight", limits, 16)).toBe(320);
  });

  it("goes to the smallest width with Home and the largest with End", () => {
    expect(stepWidth(400, "Home", limits, 16)).toBe(320);
    expect(stepWidth(400, "End", limits, 16)).toBe(624);
  });

  it("leaves every other key alone", () => {
    for (const key of ["ArrowUp", "ArrowDown", "Enter", " ", "a", "Tab"]) {
      expect(stepWidth(400, key, limits, 16)).toBeNull();
    }
  });
});

describe("clamping", () => {
  it("keeps a width within the limits and in whole pixels", () => {
    const limits = limitsOf(1200, 16);
    expect(clampWidth(100, limits)).toBe(320);
    expect(clampWidth(5000, limits)).toBe(624);
    expect(clampWidth(400.6, limits)).toBe(401);
    expect(clampWidth(Number.NaN, limits)).toBe(320);
  });

  it("narrows a chosen width when the window shrinks and gives it back when it grows", () => {
    const chosen = 600;
    expect(shownWidth(chosen, limitsOf(1400, 16))).toBe(600);
    expect(shownWidth(chosen, limitsOf(1000, 16))).toBe(424);
    expect(shownWidth(chosen, limitsOf(900, 16))).toBe(324);
    expect(shownWidth(chosen, limitsOf(1400, 16))).toBe(600);
  });

  it("shows the default share until a width is chosen, within the limits", () => {
    expect(shownWidth(null, limitsOf(1272, 16))).toBe(600);
    expect(shownWidth(null, limitsOf(980, 16))).toBe(404);
  });

  it("tells the width as a percentage of the space", () => {
    const limits = limitsOf(1200, 16);
    expect(percentOf(600, limits)).toBe(50);
    expect(percentOf(320, limits)).toBe(27);
    expect(percentOf(320, limitsOf(0, 16))).toBe(0);
  });
});

describe("the stored split", () => {
  it("comes back as it was written", () => {
    const storage = memoryStorage();
    writeSplit(storage, { width: 512, collapsed: true });
    expect(readSplit(storage)).toEqual({ width: 512, collapsed: true });
    writeSplit(storage, { width: null, collapsed: false });
    expect(readSplit(storage)).toEqual({ width: null, collapsed: false });
  });

  it("uses one key for every proposal", () => {
    const storage = memoryStorage();
    writeSplit(storage, { width: 400, collapsed: false });
    expect(storage.length).toBe(1);
    expect(storage.getItem(SPLIT_STORAGE_KEY)).toBe('{"width":400,"collapsed":false}');
  });

  it("is the default where nothing or something foreign is stored", () => {
    const storage = memoryStorage();
    expect(readSplit(storage)).toEqual(DEFAULT_SPLIT);
    expect(readSplit(null)).toEqual(DEFAULT_SPLIT);
    for (const raw of ["not json", "null", "42", '"text"', "[]", "{}"]) {
      storage.setItem(SPLIT_STORAGE_KEY, raw);
      expect(readSplit(storage)).toEqual(DEFAULT_SPLIT);
    }
  });

  it("drops a broken width but keeps the collapsed state", () => {
    const storage = memoryStorage();
    for (const width of ["-4", "0", '"wide"', "null", "1e400"]) {
      storage.setItem(SPLIT_STORAGE_KEY, `{"width":${width},"collapsed":true}`);
      expect(readSplit(storage)).toEqual({ width: null, collapsed: true });
    }
  });

  it("survives a storage that refuses access", () => {
    const refusing = {
      getItem: (): string | null => {
        throw new Error("denied");
      },
      setItem: (): void => {
        throw new Error("quota");
      },
    };
    expect(readSplit(refusing)).toEqual(DEFAULT_SPLIT);
    expect(() => writeSplit(refusing, { width: 400, collapsed: true })).not.toThrow();
  });
});
