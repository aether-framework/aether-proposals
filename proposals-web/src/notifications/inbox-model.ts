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
 * The inbox as the page shows it: entries grouped by proposal or topic, each told as a sentence of who did what.
 *
 * @packageDocumentation
 */

import type { InboxEntry } from "@/notifications/notifications-client.ts";

/** The entries of one proposal or topic, the newest first. */
export interface InboxGroup {
  /** The group's key: the project and the discussion number. */
  readonly key: string;
  /** The project key. */
  readonly project: string;
  /** The project's name. */
  readonly projectName: string;
  /** The proposal number; `null` for a general topic. */
  readonly proposal: number | null;
  /** The proposal's label; `null` for a general topic. */
  readonly label: string | null;
  /** The title of the proposal or topic, as its newest entry names it. */
  readonly title: string;
  /** The entries, the newest event first. */
  readonly entries: readonly InboxEntry[];
  /** How many of them are unread. */
  readonly unread: number;
}

/**
 * Groups entries by proposal or topic. Groups follow the order of their newest entry, so the inbox's own order
 * (newest event first) holds across groups.
 *
 * @param entries - the entries, newest event first
 * @returns the groups
 */
export function groupEntries(entries: readonly InboxEntry[]): readonly InboxGroup[] {
  const groups = new Map<string, InboxEntry[]>();
  for (const entry of entries) {
    const key = `${entry.project}/${String(entry.discussion)}`;
    const found = groups.get(key);
    if (found === undefined) groups.set(key, [entry]);
    else found.push(entry);
  }
  return [...groups.entries()].map(([key, members]) => {
    const first = members[0] as InboxEntry;
    return {
      key,
      project: first.project,
      projectName: first.projectName,
      proposal: first.proposal,
      label: first.label,
      title: first.title,
      entries: members,
      unread: members.filter((entry) => entry.unread).length,
    };
  });
}

/**
 * Adds a further page to the entries loaded so far. An entry that moved up between two pages is kept once, at its
 * first place.
 *
 * @param loaded - the entries so far
 * @param page - the next page's entries
 * @returns the entries of both, each once
 */
export function appendPage(loaded: readonly InboxEntry[], page: readonly InboxEntry[]): readonly InboxEntry[] {
  const seen = new Set(loaded.map((entry) => entry.id));
  return [...loaded, ...page.filter((entry) => !seen.has(entry.id))];
}

/**
 * Replaces one entry by its new state, keeping its place.
 *
 * @param entries - the entries
 * @param changed - the entry's new state
 * @returns the entries with the change
 */
export function replaceEntry(entries: readonly InboxEntry[], changed: InboxEntry): readonly InboxEntry[] {
  return entries.map((entry) => (entry.id === changed.id ? changed : entry));
}

/**
 * Marks entries read or unread in place, for an answer the server has not given yet.
 *
 * @param entries - the entries
 * @param ids - the entries to mark, or `"all"`
 * @param unread - whether they become unread
 * @param now - the instant they were read, as ISO text
 * @returns the entries with the marks
 */
export function markEntries(entries: readonly InboxEntry[], ids: ReadonlySet<string> | "all", unread: boolean, now: string): readonly InboxEntry[] {
  return entries.map((entry) =>
    ids === "all" || ids.has(entry.id) ? { ...entry, unread, readAt: unread ? null : (entry.readAt ?? now) } : entry,
  );
}

/** The translation key and count that tell an entry as a sentence. */
export interface Sentence {
  /** Which sentence tells the entry. */
  readonly key:
    | "mention"
    | "quote"
    | "concern"
    | "decision"
    | "decisionAny"
    | "request"
    | "requestAny"
    | "declined"
    | "declinedAny"
    | "moved"
    | "granted"
    | "answered"
    | "answeredConcern"
    | "member"
    | "positionSupport"
    | "positionConcern"
    | "positionObjection"
    | "memberChanged"
    | "joined"
    | "version"
    | "reply"
    | "replies"
    | "post"
    | "posts"
    | "news";
  /** The number of posts, for the plural. */
  readonly count: number;
}

/**
 * Chooses the sentence for an entry: a mention, a quote, a concern, a decision (naming its outcome when the entry
 * knows it), a request to move the proposal, the decline of one (naming the state asked for when the entry knows it), a move, a granted request, an answer in a version (to a concern or to another post), a new
 * membership, a changed role, an accepted invitation, a position on a version (by its stance) and a new version are each told as what the last actor did, in a sentence of their own;
 * plain activity as an answer to the person when a post answers one of theirs, else as one post or as several posts,
 * the newest by the last actor.
 *
 * @param entry - the entry
 * @returns the key and count
 */
export function sentenceOf(entry: InboxEntry): Sentence {
  switch (entry.reason) {
    case "mention":
    case "quote":
    case "concern":
      return { key: entry.reason, count: 0 };
    case "decision":
    case "request":
    case "declined":
      return { key: entry.to === undefined || entry.to === null ? `${entry.reason}Any` : entry.reason, count: 0 };
    case "moved":
    case "granted":
    case "joined":
      return { key: entry.reason, count: entry.posts };
    case "member":
      // A role that changed names the new role; a first membership names who added the person.
      return { key: entry.from === undefined || entry.from === null || entry.from === entry.to ? "member" : "memberChanged", count: entry.posts };
    case "answered":
      return { key: entry.concern === true ? "answeredConcern" : "answered", count: 0 };
    case "version":
      return { key: "version", count: 0 };
    case "position":
      return { key: entry.to === "objection" ? "positionObjection" : entry.to === "concern" ? "positionConcern" : "positionSupport", count: 0 };
    case "activity":
      if (entry.replyToYou && entry.posts > 0) return entry.posts > 1 ? { key: "replies", count: entry.posts } : { key: "reply", count: 1 };
      return entry.posts > 1 ? { key: "posts", count: entry.posts } : entry.posts === 1 ? { key: "post", count: 1 } : { key: "news", count: 0 };
  }
}

/**
 * Collects the people to name, by project, since people are named per project.
 *
 * @param entries - the entries
 * @returns the last actors by project key
 */
export function actorsByProject(entries: readonly InboxEntry[]): ReadonlyMap<string, readonly string[]> {
  const found = new Map<string, Set<string>>();
  for (const entry of entries) {
    const set = found.get(entry.project) ?? new Set<string>();
    set.add(entry.lastActor);
    found.set(entry.project, set);
  }
  return new Map([...found.entries()].map(([project, ids]) => [project, [...ids]]));
}
