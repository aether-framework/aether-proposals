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
 * Tests that the German catalog is complete: every English key has a German text with the same placeholders, and the
 * German texts address the reader with "du".
 *
 * @packageDocumentation
 */

import { describe, expect, it } from "vitest";

import { de } from "@/i18n/locales/de.ts";
import { en } from "@/i18n/locales/en.ts";

/**
 * Flattens a catalog into its keys and texts.
 *
 * @param catalog - the catalog
 * @returns one entry per text, keyed `group.key`
 */
function flatten(catalog: Readonly<Record<string, Readonly<Record<string, string>>>>): Map<string, string> {
  const entries = new Map<string, string>();
  for (const [group, texts] of Object.entries(catalog)) {
    for (const [key, text] of Object.entries(texts)) {
      entries.set(`${group}.${key}`, text);
    }
  }
  return entries;
}

/**
 * Reads the placeholders of a text.
 *
 * @param text - the text
 * @returns its placeholder names, sorted
 */
function placeholders(text: string): string[] {
  return [...text.matchAll(/\{\{(\w+)\}\}/g)].map((match) => match[1] ?? "").sort();
}

describe("the German catalog", () => {
  const english = flatten(en);
  const german = flatten(de);

  it("has a text for every English key and no key of its own", () => {
    expect([...german.keys()].sort()).toEqual([...english.keys()].sort());
  });

  it("keeps every placeholder of the English text", () => {
    for (const [key, text] of english) {
      expect(placeholders(german.get(key) ?? ""), key).toEqual(placeholders(text));
    }
  });

  it("has no empty text", () => {
    for (const [key, text] of german) {
      expect(text.trim().length, key).toBeGreaterThan(0);
    }
  });

  it("addresses the reader with du, never with Sie", () => {
    for (const [key, text] of german) {
      expect(/\b(Sie|Ihr|Ihre|Ihnen)\b/.test(text), key).toBe(false);
    }
  });

  it("writes every ellipsis as one character directly after the word, never after a space or as three dots", () => {
    for (const [key, text] of german) {
      expect(/\s…/u.test(text), key).toBe(false);
      expect(text.includes("..."), key).toBe(false);
    }
  });
});

describe("both catalogs", () => {
  it("name the account modes the same at the first set-up and in Administration", () => {
    for (const catalog of [en, de]) {
      expect(catalog.firstRun.mode_CLOSED).toBe(catalog.admin.registrationClosed);
      expect(catalog.firstRun.mode_INVITATION).toBe(catalog.admin.registrationInvitation);
      expect(catalog.firstRun.mode_OPEN).toBe(catalog.admin.registrationOpen);
    }
  });

  it("name the agent that acted for a person with the same word everywhere", () => {
    expect(en.people.viaAgent).toBe(en.inbox.byAgent);
    expect(de.people.viaAgent).toBe(de.inbox.byAgent);
    expect(en.discussion.viaAgent).toBe("via {{agent}}");
    expect(de.discussion.viaAgent).toBe("über {{agent}}");
  });
});

describe("the German wording", () => {
  it("relates a position to a version with auf and calls the person who runs the instance its administrator", () => {
    const texts = Object.values(de).flatMap((group) => Object.values(group as Record<string, string>));
    expect(texts.filter((text) => text.includes("zu Version {{version}} bezogen"))).toEqual([]);
    expect(texts.filter((text) => text.includes("Betreiber"))).toEqual([]);
  });

  it("promises nothing that is not built: passkeys work, and a refusal names what is missing", () => {
    for (const catalog of [en, de]) {
      const texts = Object.values(catalog).flatMap((group) => Object.values(group as Record<string, string>));
      expect(texts.filter((text) => /coming soon|kommen bald/u.test(text))).toEqual([]);
      expect(catalog.signIn.passkeyOnly).toContain("PROPOSALS_PUBLIC_ADDRESS");
    }
  });
});
