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

import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import { formatAgo, formatDate } from "@/lib/time.ts";
import { Marked, splitMarks } from "@/pages/project/finder-format.tsx";

/** The moment the tests count from. */
const NOW = new Date("2026-12-27T12:00:00Z");

describe("the finder's formatting", () => {
  it("splits a text at its marks and keeps every character, whatever the marks say", () => {
    expect(splitMarks("value objects", [{ start: 0, end: 5 }])).toEqual([
      { text: "value", marked: true },
      { text: " objects", marked: false },
    ]);
    let seed = 7;
    const random = () => {
      seed = (seed * 1_103_515_245 + 12_345) % 2_147_483_648;
      return seed / 2_147_483_648;
    };
    for (let round = 0; round < 300; round++) {
      const text = "abcdefghij".slice(0, Math.floor(random() * 11));
      const marks = Array.from({ length: Math.floor(random() * 4) }, () => ({
        start: Math.floor(random() * 14) - 2,
        end: Math.floor(random() * 14) - 2,
      }));
      const pieces = splitMarks(text, marks);
      expect(pieces.map((piece) => piece.text).join(""), JSON.stringify(marks)).toBe(text);
    }
  });

  it("marks the found words in the page", () => {
    const { container } = render(<Marked text="Value objects" marks={[{ start: 6, end: 13 }]} />);
    expect(container.querySelector("mark")?.textContent).toBe("objects");
    expect(container.textContent).toBe("Value objects");
  });

  it("tells recent times relatively and older ones as a date, the year only when it differs", () => {
    expect(formatAgo("2026-12-27T11:59:30Z", NOW, "en")).toBe("now");
    expect(formatAgo("2026-12-27T09:00:00Z", NOW, "en")).toBe("3 hours ago");
    expect(formatAgo("2026-12-26T12:00:00Z", NOW, "en")).toBe("yesterday");
    expect(formatAgo("2026-12-26T12:00:00Z", NOW, "de")).toBe("gestern");
    expect(formatAgo("2026-10-01T12:00:00Z", NOW, "en")).toBe(formatDate("2026-10-01T12:00:00Z", NOW, "en"));
    expect(formatDate("2026-10-01T12:00:00Z", NOW, "en")).not.toContain("2026");
    expect(formatDate("2025-10-01T12:00:00Z", NOW, "en")).toContain("2025");
  });
});
