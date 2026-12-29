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
 * What the discussions page of a project reads from its address and shows of each topic, apart from how it looks.
 *
 * @packageDocumentation
 */

import type { Discussion } from "@/api/types.ts";

/** Which topics the list shows: all, the open ones or the resolved ones. */
export type TopicShow = "all" | "open" | "resolved";

/** What the discussions page's address holds. */
export interface TopicAddress {
  /** The words searched for, as typed; empty for none. */
  readonly q: string;
  /** Which topics the list shows. */
  readonly show: TopicShow;
}

/** How long a title may be, as the server takes it; the search takes no more either. */
export const TOPIC_TITLE_LENGTH = 200;

/**
 * Reads the discussions page's address.
 *
 * @example
 * ```ts
 * addressOf("?q=camera&show=open"); // { q: "camera", show: "open" }
 * ```
 *
 * @param search - the address's query part, with or without its `?`
 * @returns the words and the filter; an unknown filter shows all topics
 */
export function addressOf(search: string): TopicAddress {
  const query = new URLSearchParams(search);
  const show = query.get("show");
  return { q: query.get("q") ?? "", show: show === "open" || show === "resolved" ? show : "all" };
}

/**
 * Writes the discussions page's address, leaving out what is the default.
 *
 * @param address - the words and the filter
 * @returns the query part with its `?`, or an empty string
 */
export function searchOf(address: TopicAddress): string {
  const query = new URLSearchParams();
  if (address.q.trim() !== "") query.set("q", address.q.trim());
  if (address.show !== "all") query.set("show", address.show);
  const text = query.toString();
  return text === "" ? "" : `?${text}`;
}

/**
 * Says what the server's `resolved` filter is for a choice of the list.
 *
 * @param show - which topics the list shows
 * @returns `true` for the resolved ones, `false` for the open ones, `undefined` for all
 */
export function resolvedOf(show: TopicShow): boolean | undefined {
  return show === "all" ? undefined : show === "resolved";
}

/** Where a topic stands, as its row says. */
export type TopicStatus = "open" | "resolved" | "became";

/** One topic as its row shows it. */
export interface TopicRow {
  /** The discussion number, the topic's address. */
  readonly number: number;
  /** The title. */
  readonly title: string;
  /** The account id of who started it, or `null` if the server did not say. */
  readonly starter: string | null;
  /** When it was opened, or `null` if the server did not say. */
  readonly openedAt: string | null;
  /** How many posts it has, hidden ones included: the number of the newest post. */
  readonly posts: number;
  /** How many posts by others the reader has not read yet; 0 without a sign-in. */
  readonly unread: number;
  /** Where it stands: became a proposal, resolved, or open. */
  readonly status: TopicStatus;
  /** The number of the proposal it became, or `null`. */
  readonly proposal: number | null;
}

/**
 * Turns a topic from the server into its row.
 *
 * @remarks
 * A topic that became a proposal reads as that first, even if it was also resolved: where the talk went matters more
 * to a reader than that it ended.
 *
 * @param topic - the topic
 * @returns the row
 */
export function rowOf(topic: Discussion): TopicRow {
  const proposal = topic.promotedTo ?? null;
  return {
    number: topic.number,
    title: topic.title ?? "",
    starter: topic.createdBy?.person ?? null,
    openedAt: topic.createdAt ?? null,
    posts: topic.lastSeq,
    unread: topic.read?.unreadCount ?? 0,
    status: proposal !== null ? "became" : topic.resolution !== null && topic.resolution !== undefined ? "resolved" : "open",
    proposal,
  };
}

/** Why the list is empty: no topic at all yet, none for the words, or none for the filter. */
export type TopicEmpty = "none" | "no-match" | "no-open" | "no-resolved";

/**
 * Says why an empty list is empty, so the page invites the first topic only where there is none yet.
 *
 * @param address - the words and the filter the list was read with
 * @returns the reason
 */
export function emptyOf(address: TopicAddress): TopicEmpty {
  if (address.q.trim() !== "") return "no-match";
  if (address.show === "open") return "no-open";
  if (address.show === "resolved") return "no-resolved";
  return "none";
}
