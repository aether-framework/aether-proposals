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
 * Checks the one module that writes dates and times: each kind in one form, in English and German.
 *
 * @packageDocumentation
 */

// @vitest-environment node

/// <reference types="node" />

import { readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

import { formatAgo, formatDate, formatDay, formatMoment, formatTime } from "@/lib/time.ts";

describe("formatDay", () => {
  it("writes a bare day as that day, whatever the reader's clock", () => {
    expect(formatDay("2026-12-19", "en")).toBe("19 Dec");
    expect(formatDay("2026-12-19", "de")).toBe("19. Dez.");
  });

  it("writes a moment on the day it was on the reader's own clock", () => {
    // 23:30 UTC is already the next day east of UTC (in Kiritimati, 28 Dec 13:30); run with TZ set to see both sides.
    const moment = "2026-12-27T23:30:00Z";
    const own = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short" }).format(new Date(moment));
    expect(formatDay(moment, "en")).toBe(own);
  });
});

describe("formatTime", () => {
  it("follows the language's own clock, without seconds", () => {
    const moment = new Date(2026, 11, 28, 16, 49, 33).toISOString();
    expect(formatTime(moment, "en")).toMatch(/^4:49\s?PM$/u);
    expect(formatTime(moment, "de")).toBe("16:49");
  });
});

describe("formatMoment", () => {
  const now = new Date(2026, 11, 28, 18, 0);

  it("writes day first and the time of the language, without the current year or seconds", () => {
    const moment = new Date(2026, 11, 28, 16, 49, 33).toISOString();
    expect(formatMoment(moment, "en", now)).toMatch(/^28 Dec, 4:49\s?PM$/u);
    expect(formatMoment(moment, "de", now)).toBe("28. Dez., 16:49");
  });

  it("adds the year once it is another year's", () => {
    const moment = new Date(2025, 9, 3, 9, 5).toISOString();
    expect(formatMoment(moment, "en", now)).toMatch(/^3 Oct 2025, 9:05\s?AM$/u);
    expect(formatMoment(moment, "de", now)).toBe("3. Okt. 2025, 09:05");
  });

  it("names the same day as formatDay for the same moment", () => {
    const late = new Date(2026, 11, 27, 23, 59).toISOString();
    expect(formatMoment(late, "en", now).startsWith(`${formatDay(late, "en")},`)).toBe(true);
  });
});

describe("formatAgo and formatDate", () => {
  const now = new Date("2026-12-27T12:00:00Z");

  it("count back for a month, then give the date", () => {
    expect(formatAgo("2026-12-27T09:00:00Z", now, "en")).toBe("3 hours ago");
    expect(formatAgo("2026-10-01T12:00:00Z", now, "en")).toBe(formatDate("2026-10-01T12:00:00Z", now, "en"));
    expect(formatDate("2026-10-01T12:00:00Z", now, "en")).toBe("1 Oct");
    expect(formatDate("2025-10-01T12:00:00Z", now, "de")).toBe("1. Okt. 2025");
  });
});

describe("one writer of dates", () => {
  /** The source folder of the web application. */
  const SRC = fileURLToPath(new URL("..", import.meta.url));

  /**
   * Lists the source files below a folder, tests left out.
   *
   * @param dir - the folder
   * @returns the paths
   */
  function sources(dir: string): string[] {
    return readdirSync(dir).flatMap((name) => {
      const path = join(dir, name);
      if (statSync(path).isDirectory()) return sources(path);
      return /\.tsx?$/u.test(name) && !/\.test\.tsx?$/u.test(name) ? [path] : [];
    });
  }

  /**
   * The files that may still write a time themselves: the inbox counts its relative times in weeks and months, a
   * kind no other page shows.
   */
  const OWN_KIND = [join("notifications", "inbox-page.tsx")];

  it("leaves every date and time of day to this module, so a page shows one form per kind", () => {
    const writers = sources(SRC)
      .filter((path) => !path.endsWith(join("lib", "time.ts")))
      .filter((path) => !OWN_KIND.some((own) => path.endsWith(own)) || /toLocale(Date|Time)?String\(|Intl\.DateTimeFormat/u.test(readFileSync(path, "utf8")))
      .filter((path) => /toLocale(Date|Time)String\(|Date\([^)]*\)\.toLocaleString\(|Intl\.(DateTimeFormat|RelativeTimeFormat)/u.test(readFileSync(path, "utf8")));
    expect(writers.map((path) => path.slice(SRC.length))).toEqual([]);
  });
});
