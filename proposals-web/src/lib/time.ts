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
 * Every date and time the application writes, one form per kind, so a page never shows the same kind of moment in
 * two ways:
 *
 * - a **day**, `28 Dec` or `28. Dez.` ({@link formatDay});
 * - a **date**, a day with the year once it is not the current one, `28 Dec` or `3 Oct 2025` ({@link formatDate});
 * - a **time** of day, in the short form of the language, `4:49 PM` or `16:49` ({@link formatTime});
 * - a **moment**, day and time, with the year once it is not the current one, `28 Dec, 4:49 PM` ({@link formatMoment});
 * - a time **ago**, `3 hours ago`, falling back to the date after a month ({@link formatAgo}).
 *
 * Days are written day first in both languages, as the rest of a page reads figures in the same order; the time of
 * day follows the language's own clock (twelve hours in English, twenty-four in German).
 *
 * @packageDocumentation
 */

/**
 * Picks the locale days are written in: German, or English day first.
 *
 * @param language - the BCP 47 code of the reader's language
 * @returns the locale for days
 */
function dayLocale(language: string): string {
  return language.startsWith("de") ? "de-DE" : "en-GB";
}

/**
 * Reads an ISO day or moment; a bare day is taken at noon UTC, so it names that day everywhere.
 *
 * @param iso - the day (`2026-12-19`) or moment
 * @returns the instant
 */
function instant(iso: string): Date {
  return new Date(isBareDay(iso) ? `${iso}T12:00:00Z` : iso);
}

/**
 * Tells a bare day from a moment.
 *
 * @param iso - the ISO text
 * @returns whether it names a day without a time
 */
function isBareDay(iso: string): boolean {
  return iso.length === 10;
}

/**
 * Writes a day as day and short month, for example `19 Dec` or `19. Dez.`.
 *
 * @example
 * ```ts
 * formatDay("2026-12-19", "en"); // "19 Dec"
 * ```
 *
 * @param iso - the day or moment, as an ISO date; a moment is written on the reader's own day
 * @param language - the BCP 47 code of the reader's language
 * @returns the day, in that language
 */
export function formatDay(iso: string, language: string): string {
  // A bare day names that day everywhere; a moment is shown on the day it was on the reader's own clock.
  const timeZone = isBareDay(iso) ? "UTC" : undefined;
  return new Intl.DateTimeFormat(dayLocale(language), { day: "numeric", month: "short", timeZone }).format(instant(iso));
}

/**
 * Writes a day as day and short month, with the year once it is not the current one. The day is read in UTC, as the
 * lists that show it count their days that way.
 *
 * @example
 * ```ts
 * formatDate("2025-03-24T10:00:00Z", new Date("2026-12-27"), "en"); // "24 Mar 2025"
 * ```
 *
 * @param iso - the moment
 * @param now - the moment that tells the current year
 * @param language - the BCP 47 code of the reader's language
 * @returns the day, in that language
 */
export function formatDate(iso: string, now: Date, language: string): string {
  const date = instant(iso);
  const sameYear = date.getUTCFullYear() === now.getUTCFullYear();
  return new Intl.DateTimeFormat(dayLocale(language), {
    day: "numeric",
    month: "short",
    year: sameYear ? undefined : "numeric",
    timeZone: "UTC",
  }).format(date);
}

/**
 * Writes the time of day in the short form of the reader's language, for example `4:49 PM` or `16:49`.
 *
 * @example
 * ```ts
 * formatTime("2026-12-28T16:49:33", "en"); // "4:49 PM"
 * ```
 *
 * @param iso - the moment
 * @param language - the BCP 47 code of the reader's language
 * @returns the time, in that language and on the reader's clock
 */
export function formatTime(iso: string, language: string): string {
  return new Intl.DateTimeFormat(language, { timeStyle: "short" }).format(instant(iso));
}

/**
 * Writes a moment as day and time on the reader's clock, with the year once it is not the current one, for example
 * `28 Dec, 4:49 PM`, `3 Oct 2025, 9:05 AM` or `28. Dez., 16:49`.
 *
 * @example
 * ```ts
 * formatMoment("2026-12-28T16:49:33", "en", new Date("2026-12-28T18:00:00")); // "28 Dec, 4:49 PM"
 * ```
 *
 * @param iso - the moment
 * @param language - the BCP 47 code of the reader's language
 * @param now - the moment that tells the current year
 * @returns the moment, in that language
 */
export function formatMoment(iso: string, language: string, now: Date = new Date()): string {
  const date = instant(iso);
  const sameYear = date.getFullYear() === now.getFullYear();
  const day = new Intl.DateTimeFormat(dayLocale(language), {
    day: "numeric",
    month: "short",
    year: sameYear ? undefined : "numeric",
  }).format(date);
  return `${day}, ${formatTime(iso, language)}`;
}

/**
 * Writes how long ago a moment was, for example `3 hours ago` or `gestern`; after a month it gives the date.
 *
 * @example
 * ```ts
 * formatAgo("2026-12-18T10:00:00Z", new Date("2026-12-27T10:00:00Z"), "en"); // "9 days ago"
 * ```
 *
 * @param iso - the moment
 * @param now - the moment to count from
 * @param language - the BCP 47 code of the reader's language
 * @returns the time, in that language
 */
export function formatAgo(iso: string, now: Date, language: string): string {
  const seconds = Math.round((instant(iso).getTime() - now.getTime()) / 1000);
  const relative = new Intl.RelativeTimeFormat(dayLocale(language), { numeric: "auto" });
  const ago = -seconds;
  if (ago < 60) return relative.format(0, "second");
  if (ago < 3600) return relative.format(Math.round(seconds / 60), "minute");
  if (ago < 86_400) return relative.format(Math.round(seconds / 3600), "hour");
  if (ago < 30 * 86_400) return relative.format(Math.round(seconds / 86_400), "day");
  return formatDate(iso, now, language);
}
