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

import { describe, expect, it } from "vitest";

import { finderAction, readKey, type FinderKey } from "@/pages/project/finder-keys.ts";

/**
 * Describes a key press on the page's body.
 *
 * @param key - the key
 * @param where - where it went and what was held
 * @returns the press
 */
function press(key: string, where: Partial<FinderKey> = {}): FinderKey {
  return { key, modified: false, inSearch: false, inControl: false, inRow: false, ...where };
}

describe("the finder's keys", () => {
  it("focuses the search with / unless it is already there, where / is typed", () => {
    expect(finderAction(press("/"))).toBe("focus");
    expect(finderAction(press("/", { inSearch: true }))).toBeNull();
  });

  it("moves with the arrows everywhere and with j and k only outside the search", () => {
    expect(finderAction(press("ArrowDown", { inSearch: true }))).toBe("next");
    expect(finderAction(press("ArrowUp", { inRow: true }))).toBe("previous");
    expect(finderAction(press("j"))).toBe("next");
    expect(finderAction(press("k"))).toBe("previous");
    expect(finderAction(press("j", { inSearch: true }))).toBeNull();
    expect(finderAction(press("k", { inSearch: true }))).toBeNull();
  });

  it("opens with Enter, but leaves a focused row's link to follow it alone", () => {
    expect(finderAction(press("Enter", { inSearch: true }))).toBe("open");
    expect(finderAction(press("Enter", { inRow: true }))).toBeNull();
  });

  it("clears with Esc", () => {
    expect(finderAction(press("Escape", { inSearch: true }))).toBe("clear");
  });

  it("leaves other fields, buttons and held modifiers to the browser", () => {
    for (const key of ["/", "j", "Enter", "Escape", "ArrowDown"]) {
      expect(finderAction(press(key, { inControl: true })), key).toBeNull();
      expect(finderAction(press(key, { modified: true })), key).toBeNull();
    }
  });

  it("reads where a press went from the page", () => {
    document.body.innerHTML = `<input id="search"><input id="other"><a data-finder-row href="/p/x/1"><span id="inside">x</span></a><button id="button">b</button><div id="plain"></div>`;
    const search = document.getElementById("search");
    const at = (id: string, init: KeyboardEventInit = {}) => {
      const event = new KeyboardEvent("keydown", { key: "j", bubbles: true, ...init });
      Object.defineProperty(event, "target", { value: document.getElementById(id) });
      return readKey(event, search);
    };
    expect(at("search")).toMatchObject({ inSearch: true, inControl: false, inRow: false });
    expect(at("other")).toMatchObject({ inSearch: false, inControl: true });
    expect(at("inside")).toMatchObject({ inRow: true, inControl: false });
    expect(at("button")).toMatchObject({ inControl: true });
    expect(at("plain")).toMatchObject({ inSearch: false, inControl: false, inRow: false });
    expect(at("plain", { ctrlKey: true }).modified).toBe(true);
    expect(at("plain", { shiftKey: true }).modified).toBe(false);
  });
});
