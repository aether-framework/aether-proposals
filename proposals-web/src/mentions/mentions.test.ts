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

import { applyMention, MAX_MENTION, mentionAt } from "@/mentions/mentions.ts";

/**
 * Finds the mention at the end of a text.
 *
 * @param text - the text, the caret after it
 * @returns the mention, or `null`
 */
function atEnd(text: string) {
  return mentionAt(text, text.length);
}

describe("mentionAt", () => {
  it("finds the name being typed after an at sign", () => {
    expect(atEnd("Thanks @")).toEqual({ start: 7, prefix: "" });
    expect(atEnd("@ad")).toEqual({ start: 0, prefix: "ad" });
    expect(atEnd("(@mara")).toEqual({ start: 1, prefix: "mara" });
    expect(atEnd("line\n@to-m_as")).toEqual({ start: 5, prefix: "to-m_as" });
  });

  it("stops where the server would not read a mention", () => {
    expect(atEnd("mail me at erik@splatgames")).toBeNull();
    expect(atEnd("@@ada")).toBeNull();
    expect(atEnd("@_ada")).toBeNull();
    expect(atEnd("@ada lovelace")).toBeNull();
    expect(atEnd(`@${"a".repeat(MAX_MENTION + 1)}`)).toBeNull();
    expect(atEnd("no at sign")).toBeNull();
  });

  it("finds nothing inside code", () => {
    expect(atEnd("write `@ada")).toBeNull();
    expect(atEnd("```\n@ada")).toBeNull();
    expect(atEnd("```\ncode\n```\n@ada")).toEqual({ start: 13, prefix: "ada" });
    expect(atEnd("`code` @ada")).toEqual({ start: 7, prefix: "ada" });
  });

  it("looks at the caret, not at the end of the text", () => {
    expect(mentionAt("@ada and more", 4)).toEqual({ start: 0, prefix: "ada" });
    expect(mentionAt("@ada and more", 8)).toBeNull();
  });
});

describe("applyMention", () => {
  it("writes the username and a space, and puts the caret after them", () => {
    const text = "Thanks @ad";
    const written = applyMention(text, { start: 7, prefix: "ad" }, text.length, "ada");
    expect(written).toEqual({ text: "Thanks @ada ", caret: 12 });
  });

  it("keeps the words after the caret and does not double a space", () => {
    expect(applyMention("@ma, see", { start: 0, prefix: "ma" }, 3, "mara")).toEqual({ text: "@mara , see", caret: 6 });
    expect(applyMention("@ma see", { start: 0, prefix: "ma" }, 3, "mara")).toEqual({ text: "@mara see", caret: 6 });
  });

  it("replaces the rest of a name the caret stands in", () => {
    expect(applyMention("@adxx later", { start: 0, prefix: "ad" }, 3, "ada")).toEqual({ text: "@ada later", caret: 5 });
  });
});
