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
 * Tests of the rules the editor applies before publishing: which parts a move still waits for, what the editor fills in
 * by itself and what the hint beside a required part says. Seeded runs check the parts against the server's rule for
 * any template and text.
 *
 * @packageDocumentation
 */

import { describe, expect, it } from "vitest";

import type { TemplateDefinition } from "@/api/types.ts";
import type { DraftText } from "@/pages/write/local-draft.ts";
import { autoFilled, localDay, missingFor, requiredRule } from "@/pages/write/publish-rules.ts";

/** A template like XINI's: Target from Draft on, the sections from Review on, groups, Author and Created. */
const XINI: TemplateDefinition = {
  name: "xini",
  states: [
    { key: "draft", name: "Draft", kind: "draft" },
    { key: "review", name: "Review", kind: "review" },
    { key: "accepted", name: "Accepted", kind: "accepted" },
    { key: "withdrawn", name: "Withdrawn", kind: "closed" },
  ],
  sections: [
    { key: "summary", title: "Summary" },
    { key: "motivation", title: "Motivation", requiredFrom: "review" },
    { key: "design", title: "Design", requiredFrom: "review" },
  ],
  groups: [{ key: "core", name: "Core" }],
  fields: [
    { key: "target", name: "Target", type: "text", requiredFrom: "draft" },
    { key: "author", name: "Author", type: "text" },
    { key: "created", name: "Created", type: "date" },
  ],
  transitions: [
    { from: "draft", to: "review", who: ["author"], guards: { requiredFilled: true } },
    { from: "draft", to: "withdrawn", who: ["author"], guards: { requiredFilled: false } },
    { from: "review", to: "accepted", who: ["owner"] },
  ],
};

/** A text with only a title and a summary. */
const THIN: DraftText = { title: "Faster parser", group: null, fields: {}, sections: { summary: "Parse it once." } };

describe("the parts a move waits for", () => {
  it("names the empty required parts in the server's order: title, group, fields, sections", () => {
    expect(missingFor(XINI, { ...THIN, title: " " }, "draft", "review")).toEqual(["title", "group", "target", "motivation", "design"]);
    expect(missingFor(XINI, { ...THIN, group: "core", fields: { target: "1.2" }, sections: { motivation: "x", design: "y" } }, "draft", "review")).toEqual([]);
  });

  it("asks nothing for a move whose template does not check the parts, or a closed state", () => {
    expect(missingFor(XINI, THIN, "draft", "withdrawn")).toEqual([]);
    expect(missingFor(XINI, THIN, "review", "accepted")).toEqual([]);
    expect(missingFor(XINI, THIN, "draft", "nowhere")).toEqual([]);
  });

  it("counts a group the template no longer has as empty", () => {
    expect(missingFor(XINI, { ...THIN, group: "gone" }, "draft", "review")).toContain("group");
  });

  it("matches the server's rule for any template and text", () => {
    let seed = 20261227;
    const next = () => {
      seed = (seed * 1103515245 + 12345) % 2147483648;
      return seed / 2147483648;
    };
    const kinds = ["draft", "review", "accepted", "closed"] as const;
    for (let run = 0; run < 300; run++) {
      const states = Array.from({ length: 2 + Math.floor(next() * 4) }, (_, index) => ({ key: `s${String(index)}`, name: `S${String(index)}`, kind: kinds[Math.floor(next() * kinds.length)] ?? "draft" }));
      const pick = () => (next() < 0.3 ? null : (states[Math.floor(next() * states.length)]?.key ?? null));
      const fields = Array.from({ length: Math.floor(next() * 4) }, (_, index) => ({ key: `f${String(index)}`, name: `F${String(index)}`, type: "text", requiredFrom: pick() }));
      const sections = Array.from({ length: Math.floor(next() * 4) }, (_, index) => ({ key: `c${String(index)}`, title: `C${String(index)}`, requiredFrom: pick() }));
      const groups = next() < 0.5 ? [] : [{ key: "g", name: "G" }];
      const to = states[Math.floor(next() * states.length)]?.key ?? "s0";
      const template: TemplateDefinition = { name: "t", states, fields, sections, groups, transitions: [{ from: "s0", to, who: ["author"], guards: { requiredFilled: true } }] };
      const text: DraftText = {
        title: next() < 0.2 ? "  " : "T",
        group: next() < 0.5 ? null : next() < 0.5 ? "g" : "other",
        fields: Object.fromEntries(fields.map((field) => [field.key, next() < 0.5 ? "" : "v"])),
        sections: Object.fromEntries(sections.map((section) => [section.key, next() < 0.5 ? " \n" : "w"])),
      };
      const index = (key: string | null) => states.findIndex((state) => state.key === key);
      const target = index(to);
      const required = (from: string | null | undefined) => from != null && index(from) >= 0 && target >= index(from) && states[target]?.kind !== "closed";
      const expected = [
        ...(text.title.trim() === "" ? ["title"] : []),
        ...(groups.length > 0 && text.group !== "g" ? ["group"] : []),
        ...fields.filter((field) => required(field.requiredFrom) && (text.fields[field.key] ?? "").trim() === "").map((field) => field.key),
        ...sections.filter((section) => required(section.requiredFrom) && (text.sections[section.key] ?? "").trim() === "").map((section) => section.key),
      ];
      expect(missingFor(template, text, "s0", to), `run ${String(run)}`).toEqual(expected);
    }
  });
});

describe("what the editor fills in by itself", () => {
  const values = { writer: "Alex Autor", day: "2026-12-27" };

  it("puts the writer into an empty Author and the day into an empty Created", () => {
    expect(autoFilled(XINI, THIN, values).fields).toEqual({ author: "Alex Autor", created: "2026-12-27" });
  });

  it("never overwrites what someone wrote, and leaves a template without such fields alone", () => {
    const written = { ...THIN, fields: { author: "Nora", created: "2026-01-02" } };
    expect(autoFilled(XINI, written, values)).toEqual(written);
    const plain: TemplateDefinition = { ...XINI, fields: [{ key: "target", name: "Target", type: "text" }] };
    expect(autoFilled(plain, THIN, values)).toEqual(THIN);
  });

  it("fills only what it knows: no writer, no Author; no day, no Created; a Created that is no date stays alone", () => {
    expect(autoFilled(XINI, THIN, { writer: null, day: null })).toEqual(THIN);
    expect(autoFilled(XINI, THIN, { writer: "  ", day: "2026-12-27" }).fields).toEqual({ created: "2026-12-27" });
    const textual: TemplateDefinition = { ...XINI, fields: [{ key: "created", name: "Created", type: "text" }] };
    expect(autoFilled(textual, THIN, values)).toEqual(THIN);
  });

  it("is the same text when applied twice", () => {
    const once = autoFilled(XINI, THIN, values);
    expect(autoFilled(XINI, once, values)).toEqual(once);
  });

  it("writes the day as the browser's own calendar day", () => {
    expect(localDay(new Date(2026, 0, 5, 23, 59))).toBe("2026-01-05");
  });
});

describe("the hint beside a required part", () => {
  it("says a part needed from the first state on must be there before the proposal leaves it", () => {
    expect(requiredRule(XINI, "draft")).toEqual({ kind: "leave", state: "Draft" });
  });

  it("says a part needed from a later state on must be there before the proposal moves there", () => {
    expect(requiredRule(XINI, "review")).toEqual({ kind: "reach", state: "Review" });
  });

  it("says nothing for a part that is never needed or names a state the template lacks", () => {
    expect(requiredRule(XINI, null)).toBeNull();
    expect(requiredRule(XINI, "gone")).toBeNull();
  });
});
