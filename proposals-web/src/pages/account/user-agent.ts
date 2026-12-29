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

/** What the session list can say about a browser: its name and the system it runs on, each `null` when unknown. */
export interface Device {
  /** The browser's product name, such as `Firefox`, or `null` when the agent names none this knows. */
  readonly browser: string | null;
  /** The operating system or device, such as `Android` or `iPhone`, or `null` when unknown. */
  readonly system: string | null;
}

/**
 * The browsers this recognizes, in the order they are tested: browsers built on Chrome name Chrome too, and
 * Chrome names Safari, so the more specific marks come first. The names are product names and stay untranslated.
 */
const BROWSERS: readonly (readonly [RegExp, string])[] = [
  [/\bEdg(?:e|A|iOS)?\//u, "Edge"],
  [/\b(?:OPR|Opera)\//u, "Opera"],
  [/\bSamsungBrowser\//u, "Samsung Internet"],
  [/\b(?:Firefox|FxiOS)\//u, "Firefox"],
  [/\b(?:Chrome|CriOS|Chromium)\//u, "Chrome"],
  [/\bVersion\/[\d.]+.*\bSafari\//u, "Safari"],
];

/** The systems this recognizes, in the order they are tested: Android names Linux, and iPhones name Mac OS X. */
const SYSTEMS: readonly (readonly [RegExp, string])[] = [
  [/\biPhone\b/u, "iPhone"],
  [/\biPad\b/u, "iPad"],
  [/\bAndroid\b/u, "Android"],
  [/\bCrOS\b/u, "ChromeOS"],
  [/\bWindows\b/u, "Windows"],
  [/\bMac OS X\b|\bMacintosh\b/u, "macOS"],
  [/\bLinux\b/u, "Linux"],
];

/**
 * Names the browser and system of a user agent by its well-known marks, enough to tell a person's sessions apart
 * ("Firefox on Linux", "Safari on iPhone"). It does not guess: an agent without a known mark gives `null` for that half.
 *
 * @example
 * ```ts
 * deviceOf("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/143.0 Mobile Safari/537.36");
 * // { browser: "Chrome", system: "Android" }
 * ```
 *
 * @param agent - the user agent the session was signed in with, or `null`/`undefined` when none was kept
 * @returns the browser and system, each `null` when unknown
 */
export function deviceOf(agent: string | null | undefined): Device {
  if (agent === null || agent === undefined || agent === "") return { browser: null, system: null };
  const first = (marks: readonly (readonly [RegExp, string])[]): string | null => marks.find(([mark]) => mark.test(agent))?.[1] ?? null;
  return { browser: first(BROWSERS), system: first(SYSTEMS) };
}
