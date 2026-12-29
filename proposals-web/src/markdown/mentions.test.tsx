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
 * Tests of mentions in running text: they are found exactly where the server finds the people it tells, linked to
 * the person's proposals, and marked once more for the person reading.
 *
 * @packageDocumentation
 */

import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import { AccountContext } from "@/account/account-menu.tsx";
import type { Account, AccountId } from "@/api/types.ts";
import { parseInline } from "@/markdown/markdown.ts";
import { InlineView } from "@/markdown/markdown-view.tsx";
import { MentionText, splitMentions } from "@/markdown/mentions.tsx";
import "@/i18n/i18n.ts";

/** The signed-in person in these tests. */
const MAX: Account = { id: "a-max" as AccountId, username: "max", displayName: "Max Becker", role: "MEMBER" };

/**
 * Lists the user names a text mentions.
 *
 * @param text - the text
 * @returns the user names, in order
 */
function mentioned(text: string): readonly string[] {
  return splitMentions(text).flatMap((part) => (part.kind === "mention" ? [part.username] : []));
}

afterEach(() => window.history.replaceState(null, "", "/"));

describe("splitMentions", () => {
  it("finds a mention at the start, after a space or a bracket, and ends it at punctuation", () => {
    expect(mentioned("@max  schau mal, und @rita auch?")).toEqual(["max", "rita"]);
    expect(mentioned("(@lea) and @Dana-Weber_2.")).toEqual(["lea", "dana-weber_2"]);
    expect(mentioned("Grüße an @jürgen!")).toEqual(["jürgen"]);
  });

  it("finds none in an e-mail address, a doubled @, after a dot or a dash, or one letter long", () => {
    expect(mentioned("mail lea@example.org or me.@max, x-@max, @@max and @a")).toEqual([]);
    expect(mentioned(`@${"a".repeat(33)}`)).toEqual([]);
    expect(mentioned(`@${"a".repeat(32)}`)).toHaveLength(1);
  });

  it("gives the text back whole: its parts joined are the text, for any text", () => {
    const alphabet = ["@", "a", "Z", "ü", "1", "_", "-", ".", " ", "!", "\n", "😀"];
    let seed = 7;
    for (let round = 0; round < 500; round++) {
      let text = "";
      const length = round % 40;
      for (let index = 0; index < length; index++) {
        seed = (seed * 1103515245 + 12345) % 2147483648;
        text += alphabet[seed % alphabet.length] ?? "";
      }
      const parts = splitMentions(text);
      expect(parts.map((part) => part.text).join("")).toBe(text);
      expect(parts.every((part) => part.text.length > 0)).toBe(true);
    }
  });
});

describe("MentionText", () => {
  it("links each mention to the person's proposals in the project and marks the one that names the reader", () => {
    window.history.replaceState(null, "", "/p/glazz2d/1");
    const { container } = render(
      <AccountContext value={MAX}>
        <p>
          <InlineView nodes={parseInline("@Max look, and **@rita** too; see [@lea](https://example.org)")} renderText={(text) => <MentionText text={text} />} />
        </p>
      </AccountContext>,
    );
    const own = screen.getByText("@Max");
    expect(own.closest("a")?.getAttribute("href")).toBe("/p/glazz2d?q=by%3Amax");
    expect(own.hasAttribute("data-you")).toBe(true);
    expect(own.getAttribute("title")).toBe("This mentions you");
    const rita = screen.getByText("@rita");
    expect(rita.closest("a")?.getAttribute("href")).toBe("/p/glazz2d?q=by%3Arita");
    expect(rita.hasAttribute("data-you")).toBe(false);
    expect(rita.closest("strong")).not.toBeNull();
    expect(container.querySelector('[data-mention="lea"]')).toBeNull();
    expect(screen.getByText("@lea").closest("a")?.getAttribute("href")).toBe("https://example.org");
    expect(container.querySelectorAll("a a")).toHaveLength(0);
  });

  it("marks a mention without a link where the page belongs to no project, and nobody as the reader when signed out", () => {
    window.history.replaceState(null, "", "/demo");
    render(<MentionText text="ask @max" />);
    const max = screen.getByText("@max");
    expect(max.tagName).toBe("SPAN");
    expect(max.hasAttribute("data-you")).toBe(false);
    expect(max.getAttribute("title")).toBe("@max: see the proposals by this person");
  });
});
