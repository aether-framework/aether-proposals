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

import { useEffect, useState } from "react";

/**
 * The personal feed addresses this browser remembers. The server keeps only a fingerprint of a feed key and hands the
 * key out once, when it is made; so the browser that made it keeps the two address patterns for the account that made
 * it, and every feed button of a private project fills in its own ready address from them. The copy goes when the
 * person signs out, turns the feed off or makes a new key, and when the server names a different key.
 *
 * @packageDocumentation
 */

/** The feed addresses of one account as the server handed them out, with the places to fill in. */
export interface RememberedFeed {
  /** The address of a project's feed, with `{project}` where the project key goes. */
  readonly projects: string;
  /** The address of a proposal's feed, with `{project}` and `{number}` where the key and the number go. */
  readonly proposals: string;
  /** When the server made the key, as an ISO time, or `null` if it did not say. */
  readonly createdAt: string | null;
}

/** The storage the addresses live in: `window.localStorage` in the browser. */
export type FeedStorage = Pick<Storage, "getItem" | "setItem" | "removeItem" | "key" | "length">;

/** The part every key of a remembered feed starts with. */
const PREFIX = "aether-proposals:feed:";

/** The event sent on `window` when the remembered addresses change, so open feed buttons fill in or forget them. */
export const FEED_KEY_CHANGED = "aether-proposals:feed-key-changed";

/**
 * Gives the browser's storage, or `null` where there is none or it refuses access.
 *
 * @returns the storage, or `null`
 */
export function feedStorage(): FeedStorage | null {
  try {
    return typeof window === "undefined" ? null : window.localStorage;
  } catch {
    return null;
  }
}

/**
 * Tells whether a value read back has the expected shape.
 *
 * @param value - the parsed value
 * @returns whether it is a remembered feed
 */
function isRemembered(value: unknown): value is RememberedFeed {
  if (typeof value !== "object" || value === null) return false;
  const record = value as Record<string, unknown>;
  return (
    typeof record.projects === "string" &&
    typeof record.proposals === "string" &&
    (record.createdAt === null || typeof record.createdAt === "string")
  );
}

/** Tells the open pages that the remembered addresses changed. */
function announce(): void {
  if (typeof window !== "undefined") window.dispatchEvent(new Event(FEED_KEY_CHANGED));
}

/**
 * Reads the addresses remembered for an account.
 *
 * @param account - the account's id
 * @param storage - the storage, or `null` where there is none
 * @returns the addresses, or `null` when this browser knows none for the account
 */
export function rememberedFeed(account: string, storage: FeedStorage | null = feedStorage()): RememberedFeed | null {
  if (storage === null) return null;
  try {
    const raw = storage.getItem(PREFIX + account);
    if (raw === null) return null;
    const value: unknown = JSON.parse(raw);
    return isRemembered(value) ? value : null;
  } catch {
    return null;
  }
}

/**
 * Remembers the addresses of a key just made, in place of any earlier ones.
 *
 * @param account - the account's id
 * @param feed - the addresses
 * @param storage - the storage, or `null` where there is none
 */
export function rememberFeed(account: string, feed: RememberedFeed, storage: FeedStorage | null = feedStorage()): void {
  if (storage === null) return;
  try {
    storage.setItem(PREFIX + account, JSON.stringify({ projects: feed.projects, proposals: feed.proposals, createdAt: feed.createdAt }));
  } catch {
    // A full or refused storage only means the buttons keep pointing to the account page.
  }
  announce();
}

/**
 * Forgets the addresses of one account, or of every account when none is named.
 *
 * @param account - the account's id, or `null` for all of them
 * @param storage - the storage, or `null` where there is none
 */
export function forgetFeed(account: string | null, storage: FeedStorage | null = feedStorage()): void {
  if (storage === null) return;
  try {
    if (account !== null) {
      storage.removeItem(PREFIX + account);
    } else {
      const keys: string[] = [];
      for (let index = 0; index < storage.length; index += 1) {
        const key = storage.key(index);
        if (key?.startsWith(PREFIX) === true) keys.push(key);
      }
      for (const key of keys) storage.removeItem(key);
    }
  } catch {
    // Nothing to forget where the storage refuses access.
  }
  announce();
}

/**
 * Forgets the remembered addresses when the server's key is not the one they belong to: turned off, or made anew in
 * another browser.
 *
 * @param account - the account's id
 * @param server - whether the server has a key and when it made it
 * @param storage - the storage, or `null` where there is none
 */
export function checkFeed(
  account: string,
  server: { readonly active: boolean; readonly createdAt: string | null },
  storage: FeedStorage | null = feedStorage(),
): void {
  const known = rememberedFeed(account, storage);
  if (known === null) return;
  const sameKey = known.createdAt === null || server.createdAt === null || Date.parse(known.createdAt) === Date.parse(server.createdAt);
  if (!server.active || !sameKey) forgetFeed(account, storage);
}

/**
 * Fills in the ready address of one project's or one proposal's feed.
 *
 * An instance without a public address gives the addresses as paths alone; they are completed with the address
 * this page was opened at, as the server never trusts the address a request names.
 *
 * @example
 * ```ts
 * feedAddressOf(feed, "xini");    // "https://…/api/v1/feeds/<key>/projects/xini.atom"
 * feedAddressOf(feed, "xini", 4); // "https://…/api/v1/feeds/<key>/projects/xini/proposals/4.atom"
 * ```
 *
 * @param feed - the remembered addresses
 * @param project - the project key
 * @param proposal - the proposal number, or `null` for the project's feed
 * @param origin - the address a path alone is completed with; this page's by default, `null` outside a browser
 * @returns the address to paste into a feed reader
 */
export function feedAddressOf(
  feed: RememberedFeed,
  project: string,
  proposal: number | null = null,
  origin: string | null = typeof window === "undefined" ? null : window.location.origin,
): string {
  const key = encodeURIComponent(project);
  const address = proposal === null
    ? feed.projects.replace("{project}", key)
    : feed.proposals.replace("{project}", key).replace("{number}", String(proposal));
  return address.startsWith("/") && origin !== null ? origin + address : address;
}

/**
 * Follows the addresses remembered for an account, also when another tab or page changes them.
 *
 * @param account - the account's id, or `null` when nobody is signed in
 * @returns the addresses, or `null`
 */
export function useRememberedFeed(account: string | null): RememberedFeed | null {
  const [feed, setFeed] = useState<RememberedFeed | null>(() => (account === null ? null : rememberedFeed(account)));
  useEffect(() => {
    const reread = () => setFeed(account === null ? null : rememberedFeed(account));
    reread();
    window.addEventListener(FEED_KEY_CHANGED, reread);
    window.addEventListener("storage", reread);
    return () => {
      window.removeEventListener(FEED_KEY_CHANGED, reread);
      window.removeEventListener("storage", reread);
    };
  }, [account]);
  return feed;
}
