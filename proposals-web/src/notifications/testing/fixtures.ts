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
 * Inbox entries and a scripted notifications client for the tests of the inbox, the bell and following.
 *
 * @packageDocumentation
 */

import type { InboxEntry, NotificationsClient, WatchState } from "@/notifications/notifications-client.ts";

/** The id of the person who acts in the entries unless one says otherwise. */
export const ADA = "00000000-0000-4000-8000-00000000000a";

/**
 * Makes an inbox entry.
 *
 * @param id - the entry's id
 * @param change - what differs from an unread single post in proposal 4 of `xini`
 * @returns the entry
 */
export function entryOf(id: string, change: Partial<InboxEntry> = {}): InboxEntry {
  return {
    id,
    project: "xini",
    projectName: "XINI",
    discussion: 7,
    proposal: 4,
    label: "XIP-0004",
    title: "Section ordering",
    reason: "activity",
    posts: 1,
    firstPost: 17,
    lastPost: 17,
    lastActor: ADA,
    lastActorName: null,
    lastAgent: null,
    updatedAt: "2026-12-27T10:00:00Z",
    readAt: null,
    unread: true,
    link: "/p/xini/4#post-17",
    replyToYou: false,
    excerpt: null,
    ...change,
  };
}

/**
 * A watch state.
 *
 * @param level - the level, or `null` for no subscription
 * @param target - project or proposal
 * @returns the state
 */
export function watchOf(level: WatchState["level"], target: "project" | "proposal" = "proposal"): WatchState {
  return { project: "xini", target, number: target === "project" ? 0 : 4, watching: level !== null && level !== "none", level, origin: level === null ? null : "manual" };
}

/**
 * A notifications client whose every method fails until a test gives it an answer.
 *
 * @param methods - the methods the test needs
 * @returns the client
 */
export function clientOf(methods: Partial<NotificationsClient>): NotificationsClient {
  const missing = () => Promise.reject(new Error("not scripted"));
  return {
    inbox: missing,
    unreadCount: missing,
    markRead: missing,
    markUnread: missing,
    markAllRead: missing,
    watch: missing,
    setWatch: missing,
    unwatch: missing,
    suggestPeople: missing,
    ...methods,
  };
}
