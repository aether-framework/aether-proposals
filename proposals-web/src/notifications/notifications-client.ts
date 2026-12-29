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
 * The typed client of the server's notifications: the inbox, watches and mutes, mention suggestions and the Atom
 * feed addresses.
 *
 * @packageDocumentation
 */

import { createRequester, type ApiClientOptions } from "@/api/client.ts";
import type { AccountId, Page, PersonName } from "@/api/types.ts";

/**
 * Why an inbox entry is there. Posts fold into one entry per discussion under their strongest reason: a decision
 * outweighs a mention, a mention a quote of the person's post, a quote a concern, a concern plain activity. News
 * without a post of its own has an entry per kind beside it: a request to move the proposal, the decline of the
 * person's own request, a move (`moved`), a move that fulfilled the person's request (`granted`), an answer to the
 * person's post in a version (`answered`), a new membership in the project or a changed role there (`member`), a
 * position someone took on a version (`position`, its stance in `to`, its version in `version` and its reason as the
 * excerpt), the acceptance of an invitation the person sent into a project (`joined`) and a new version of a proposal
 * the person holds a position on or follows (`version`, its number in `version` and the author's note as the
 * excerpt). Their link leads to the proposal, to the answered post, to the project or to its members.
 */
export type InboxReason =
  | "activity"
  | "concern"
  | "quote"
  | "mention"
  | "declined"
  | "request"
  | "decision"
  | "moved"
  | "granted"
  | "answered"
  | "member"
  | "position"
  | "joined"
  | "version";

/** One proposal or topic with news; events in one discussion fold into one entry while it is unread. */
export interface InboxEntry {
  /** The entry's id. */
  readonly id: string;
  /** The project key. */
  readonly project: string;
  /** The project's name. */
  readonly projectName: string;
  /** The discussion number. */
  readonly discussion: number;
  /** The proposal number; `null` for a general topic. */
  readonly proposal: number | null;
  /** The proposal's label, such as `XIP-0004`; `null` for a general topic. */
  readonly label: string | null;
  /** The title of the proposal or topic. */
  readonly title: string;
  /** The strongest reason among the unseen events. */
  readonly reason: InboxReason;
  /** How many new posts the entry stands for; 0 for news without a new post. */
  readonly posts: number;
  /** The first unseen post. */
  readonly firstPost: number;
  /** The newest post. */
  readonly lastPost: number;
  /** Who acted last. */
  readonly lastActor: AccountId;
  /** The display name of who acted last; `null` if the account no longer exists. */
  readonly lastActorName: string | null;
  /** The agent that acted last for that person; `null` for the person. */
  readonly lastAgent: string | null;
  /** When the newest event happened, as an ISO instant. */
  readonly updatedAt: string;
  /** When the entry was read; `null` while unread. */
  readonly readAt: string | null;
  /** Whether the entry is unread. */
  readonly unread: boolean;
  /** The path of the first unseen post in the application, such as `/p/xini/4#post-17`. */
  readonly link: string;
  /** Whether one of the unseen posts answers a post of the person. */
  readonly replyToYou: boolean;
  /**
   * The start of the newest unseen answer to the person, else of the newest post, on one line and without the
   * lines it quotes; `null` if that post is hidden or quotes only. For news without a post of its own, the note that
   * came with it: the reason of a move, a request or a decline, or what changed for an answer.
   */
  readonly excerpt: string | null;
  /** For a move, a request or a decline, the state the proposal was in; for a changed role, the role before. */
  readonly from?: string | null;
  /**
   * For a move, a request or a decline, the state it moved to or was asked for; for a new member, a changed role or
   * an accepted invitation, the role in the project now.
   */
  readonly to?: string | null;
  /** For an answer, the version that answers the person's post; otherwise `null`. */
  readonly version?: number | null;
  /** For an answer, whether the answered post raised a concern. */
  readonly concern?: boolean;
}

/** A page of the inbox, the entry with the newest event first. */
export type InboxPage = Page<InboxEntry>;

/** How closely a person follows an item: everything, only mentions and decisions, or nothing (muted). */
export type WatchLevel = "all" | "important" | "none";

/** What can be watched. */
export type WatchTarget = "project" | "proposal" | "discussion";

/** Whether the person watches exactly one project, proposal or topic. */
export interface WatchState {
  /** The project key. */
  readonly project: string;
  /** What is watched. */
  readonly target: WatchTarget;
  /** The proposal or discussion number; 0 for the project. */
  readonly number: number;
  /** Whether there is a watch on exactly this item. */
  readonly watching: boolean;
  /** The watch's level; `null` without a watch. */
  readonly level: WatchLevel | null;
  /** How the watch came about (`chosen`, `authored`, `posted`, `mentioned`, `decided`); `null` without one. */
  readonly origin: string | null;
}

/** The most entries one inbox page holds; the server's limit. */
export const INBOX_PAGE_LIMIT = 100;

/** The server's notification requests the browser application makes. */
export interface NotificationsClient {
  /**
   * Reads a page of the inbox.
   *
   * @param options - unread entries only, and the cursor the previous page named
   * @returns the page
   */
  inbox(options?: { readonly unread?: boolean; readonly cursor?: string | null; readonly limit?: number }): Promise<InboxPage>;
  /**
   * Counts the unread entries, for the bell.
   *
   * @returns the count
   */
  unreadCount(): Promise<number>;
  /**
   * Marks one entry read.
   *
   * @param id - the entry's id
   * @returns the entry afterwards
   */
  markRead(id: string): Promise<InboxEntry>;
  /**
   * Marks one entry unread again.
   *
   * @param id - the entry's id
   * @returns the entry afterwards
   */
  markUnread(id: string): Promise<InboxEntry>;
  /**
   * Marks every entry read.
   *
   * @returns how many entries were marked
   */
  markAllRead(): Promise<number>;
  /**
   * Reads the watch on exactly one item.
   *
   * @param project - the project key
   * @param target - project, proposal or discussion
   * @param number - the proposal or discussion number; 0 for the project
   * @returns the state
   */
  watch(project: string, target: WatchTarget, number: number): Promise<WatchState>;
  /**
   * Watches an item at a level; `none` mutes it.
   *
   * @param project - the project key
   * @param target - project, proposal or discussion
   * @param number - the proposal or discussion number; 0 for the project
   * @param level - the level
   * @returns the state afterwards
   */
  setWatch(project: string, target: WatchTarget, number: number, level: WatchLevel): Promise<WatchState>;
  /**
   * Removes the watch on exactly one item; a watch on the project may still cover it.
   *
   * @param project - the project key
   * @param target - project, proposal or discussion
   * @param number - the proposal or discussion number; 0 for the project
   */
  unwatch(project: string, target: WatchTarget, number: number): Promise<void>;
  /**
   * Suggests people of a project to mention.
   *
   * @param project - the project key
   * @param prefix - the letters typed after the at sign
   * @returns the people, those whose username begins with the letters first
   */
  suggestPeople(project: string, prefix: string): Promise<readonly PersonName[]>;
}

/** How many people a mention suggestion asks for. */
export const SUGGESTION_LIMIT = 8;

/**
 * Returns the address of a project's or a proposal's public Atom feed. A private project's feed needs the person's
 * feed key, which the account page hands out.
 *
 * @param project - the project key
 * @param proposal - the proposal number, or `null` for the whole project
 * @returns the path, starting with `/api/v1/`
 */
export function feedPath(project: string, proposal: number | null = null): string {
  const base = `/api/v1/projects/${encodeURIComponent(project)}`;
  return proposal === null ? `${base}/feed.atom` : `${base}/proposals/${String(proposal)}/feed.atom`;
}

/**
 * Creates the notifications client.
 *
 * @example
 * ```ts
 * const notifications = createNotificationsClient();
 * const unread = await notifications.unreadCount();
 * ```
 *
 * @param options - the address, `fetch` and the cookies, for tests
 * @returns the client
 */
export function createNotificationsClient(options: ApiClientOptions = {}): NotificationsClient {
  const { request, query } = createRequester(options);
  const inbox = "/api/v1/notifications/inbox";
  const watch = (project: string, target: WatchTarget, number: number) =>
    `/api/v1/notifications/subscriptions/${encodeURIComponent(project)}/${target}/${String(number)}`;
  return {
    inbox: (page = {}) =>
      request<InboxPage>("GET", `${inbox}${query({ unread: page.unread === true ? true : null, cursor: page.cursor, limit: page.limit })}`),
    unreadCount: async () => (await request<{ readonly unread: number }>("GET", `${inbox}/unread-count`)).unread,
    markRead: (id) => request<InboxEntry>("POST", `${inbox}/${encodeURIComponent(id)}/read`),
    markUnread: (id) => request<InboxEntry>("POST", `${inbox}/${encodeURIComponent(id)}/unread`),
    markAllRead: async () => (await request<{ readonly marked: number }>("POST", `${inbox}/read-all`)).marked,
    watch: (project, target, number) => request<WatchState>("GET", watch(project, target, number)),
    setWatch: (project, target, number, level) => request<WatchState>("PUT", watch(project, target, number), { level }),
    unwatch: async (project, target, number) => {
      await request<unknown>("DELETE", watch(project, target, number));
    },
    suggestPeople: async (project, prefix) =>
      (
        await request<{ readonly people: readonly PersonName[] }>(
          "GET",
          `/api/v1/projects/${encodeURIComponent(project)}/people/suggestions${query({ q: prefix, limit: SUGGESTION_LIMIT })}`,
        )
      ).people,
  };
}
