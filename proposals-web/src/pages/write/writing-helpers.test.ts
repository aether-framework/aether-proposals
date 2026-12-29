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
 * Tests of the writing helpers that hold words: the browser's copy of a draft, the comparison of two texts and the
 * toolbar's edits. A seeded run checks that a comparison never loses a character, whatever the texts.
 *
 * @packageDocumentation
 */

import { describe, expect, it } from "vitest";

import { applyFormat, shortcutOf } from "@/pages/write/markdown-format.ts";
import { draftKey, isBlank, moveLocalDraft, readLocalDraft, removeLocalDraft, sameText, writeLocalDraft, type DraftStorage, type LocalDraft } from "@/pages/write/local-draft.ts";
import { diffText } from "@/pages/write/text-diff.ts";

/**
 * A storage in memory, optionally one that refuses writes as a full browser storage does.
 *
 * @param full - whether writes fail
 * @returns the storage and its entries
 */
function memory(full = false): DraftStorage & { readonly entries: Map<string, string> } {
  const entries = new Map<string, string>();
  return {
    entries,
    getItem: (key) => entries.get(key) ?? null,
    setItem: (key, value) => {
      if (full) throw new DOMException("full", "QuotaExceededError");
      entries.set(key, value);
    },
    removeItem: (key) => {
      entries.delete(key);
    },
  };
}

/** A copy with words in every part. */
const COPY: LocalDraft = {
  text: { title: "Relative sections", group: null, fields: { target: "0.4" }, sections: { summary: "Every **word** stays.", motivation: "" } },
  baseVersion: 3,
  templateVersion: 1,
  savedAt: "2026-12-27T10:00:00Z",
};

/**
 * A small random number source with a seed, so a failing run can be repeated.
 *
 * @param seed - the seed
 * @returns the next number in [0, 1)
 */
function seeded(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state * 1664525 + 1013904223) >>> 0;
    return state / 2 ** 32;
  };
}

describe("the browser's copy of a draft", () => {
  it("reads back exactly what was written, and keys new and numbered proposals apart", () => {
    const storage = memory();
    expect(draftKey("xini", null)).not.toBe(draftKey("xini", 1));
    expect(writeLocalDraft(storage, draftKey("xini", 4), COPY)).toBe(true);
    expect(readLocalDraft(storage, draftKey("xini", 4))).toEqual(COPY);
    expect(readLocalDraft(storage, draftKey("xini", 5))).toBeNull();
  });

  it("answers a full storage with false instead of throwing, so the editor can say the text is not kept", () => {
    expect(writeLocalDraft(memory(true), "k", COPY)).toBe(false);
    expect(writeLocalDraft(null, "k", COPY)).toBe(false);
  });

  it("ignores a broken copy instead of failing the editor", () => {
    const storage = memory();
    storage.setItem("a", "{not json");
    storage.setItem("b", JSON.stringify({ text: { title: 4 } }));
    expect(readLocalDraft(storage, "a")).toBeNull();
    expect(readLocalDraft(storage, "b")).toBeNull();
  });

  it("moves a copy by writing the new key first, and keeps the old one when the write fails", () => {
    const storage = memory();
    storage.setItem("old", JSON.stringify(COPY));
    moveLocalDraft(storage, "old", "new", COPY);
    expect(storage.entries.has("old")).toBe(false);
    expect(readLocalDraft(storage, "new")).toEqual(COPY);

    const full = memory(true);
    full.entries.set("old", JSON.stringify(COPY));
    moveLocalDraft(full, "old", "new", COPY);
    expect(readLocalDraft(full, "old")).toEqual(COPY);
    removeLocalDraft(full, "old");
    expect(full.entries.size).toBe(0);
  });

  it("compares texts part by part, a missing part counting as empty", () => {
    expect(sameText(COPY.text, { ...COPY.text, sections: { summary: "Every **word** stays." } })).toBe(true);
    expect(sameText(COPY.text, { ...COPY.text, sections: { summary: "Every word stays." } })).toBe(false);
    expect(sameText(COPY.text, { ...COPY.text, group: "core" })).toBe(false);
    expect(isBlank({ title: " ", group: null, fields: { a: "" }, sections: { b: "\n" } })).toBe(true);
    expect(isBlank(COPY.text)).toBe(false);
  });
});

describe("the comparison of two texts", () => {
  it("marks what came in and what went away, word by word", () => {
    expect(diffText("a quick fox", "a slow fox")).toEqual([
      { kind: "equal", text: "a " },
      { kind: "delete", text: "quick" },
      { kind: "insert", text: "slow" },
      { kind: "equal", text: " fox" },
    ]);
    expect(diffText("", "")).toEqual([]);
    expect(diffText("same", "same")).toEqual([{ kind: "equal", text: "same" }]);
  });

  it("gives both texts back from its segments, for seeded random texts of any length", () => {
    const alphabet = ["a", "b", "word", " ", "\n", "**", "ü", "😀", "  "];
    for (let seed = 1; seed <= 200; seed++) {
      const random = seeded(seed);
      const make = () => Array.from({ length: Math.floor(random() * 60) }, () => alphabet[Math.floor(random() * alphabet.length)]).join("");
      const before = make();
      const after = random() < 0.3 ? before : make();
      const segments = diffText(before, after);
      expect(segments.filter((s) => s.kind !== "insert").map((s) => s.text).join(""), `seed ${String(seed)}`).toBe(before);
      expect(segments.filter((s) => s.kind !== "delete").map((s) => s.text).join(""), `seed ${String(seed)}`).toBe(after);
    }
  });

  it("still gives both texts back for texts too long to compare word by word", () => {
    const before = Array.from({ length: 3000 }, (_, i) => `line ${String(i)} word`).join(" ");
    const after = before.replace("line 1500 word", "changed");
    const segments = diffText(before, after);
    expect(segments.filter((s) => s.kind !== "insert").map((s) => s.text).join("")).toBe(before);
    expect(segments.filter((s) => s.kind !== "delete").map((s) => s.text).join("")).toBe(after);
  });
});

describe("the toolbar's edits", () => {
  it("wraps the selection and unwraps it again", () => {
    const bold = applyFormat({ text: "a word", start: 2, end: 6 }, "bold", "text");
    expect(bold).toEqual({ text: "a **word**", start: 4, end: 8 });
    expect(applyFormat(bold, "bold", "text")).toEqual({ text: "a word", start: 2, end: 6 });
    expect(applyFormat({ text: "x", start: 1, end: 1 }, "code", "text")).toEqual({ text: "x`text`", start: 2, end: 6 });
  });

  it("makes a link and selects its address", () => {
    const link = applyFormat({ text: "see docs", start: 4, end: 8 }, "link", "text");
    expect(link.text).toBe("see [docs](https://)");
    expect(link.text.slice(link.start, link.end)).toBe("https://");
  });

  it("starts every touched line with a marker and takes the markers away again", () => {
    const listed = applyFormat({ text: "intro\none\ntwo", start: 7, end: 12 }, "bullets", "text");
    expect(listed.text).toBe("intro\n- one\n- two");
    expect(applyFormat(listed, "bullets", "text").text).toBe("intro\none\ntwo");
    expect(applyFormat({ text: "one\ntwo", start: 0, end: 7 }, "numbers", "text").text).toBe("1. one\n2. two");
  });

  it("knows its shortcuts and nothing else", () => {
    const key = (k: string, more: Partial<{ ctrlKey: boolean; metaKey: boolean; altKey: boolean; shiftKey: boolean }> = {}) => ({ key: k, ctrlKey: true, metaKey: false, altKey: false, shiftKey: false, ...more });
    expect(shortcutOf(key("b"))).toBe("bold");
    expect(shortcutOf(key("K", { ctrlKey: false, metaKey: true }))).toBe("link");
    expect(shortcutOf(key("e"))).toBe("code");
    expect(shortcutOf(key("b", { shiftKey: true }))).toBeNull();
    expect(shortcutOf(key("x"))).toBeNull();
  });
});
