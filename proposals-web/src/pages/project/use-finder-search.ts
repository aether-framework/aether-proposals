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
 * The finder's search: runs the search as it settles, reads further pages from the cursor and drops answers that
 * arrive after a newer search started.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useRef, useState } from "react";

import { ApiError, type ApiClient } from "@/api/client.ts";
import type { SearchHit, Understood } from "@/api/types.ts";

/** How many results one page holds. */
export const SEARCH_PAGE = 50;

/** The state before the first answer. */
const LOADING: SearchState = { status: "loading" };

/** Why the server would not run a search, in the parts the finder words itself. */
export interface Refusal {
  /** What is wrong: `unknown-key`, `bad-value`, `too-long` or `too-many`; `null` when the server named nothing. */
  readonly reason: string | null;
  /** The filter key the refusal is about, or `null`. */
  readonly key: string | null;
  /** The part of the search the refusal is about, or `null`. */
  readonly part: string | null;
}

/** What the finder shows of a search. */
export type SearchState =
  | { readonly status: "loading" }
  | { readonly status: "refused"; readonly query: string; readonly refusal: Refusal }
  | { readonly status: "failed"; readonly query: string }
  | {
      readonly status: "ready";
      readonly query: string;
      readonly items: readonly SearchHit[];
      readonly total: number;
      readonly cursor: string | null;
      readonly understood: readonly Understood[];
      readonly more: "idle" | "loading" | "failed";
    };

/** The finder's search and what it offers. */
export interface FinderSearch {
  /** What the finder shows; while a newer search runs it keeps showing the last one. */
  readonly state: SearchState;
  /** Whether a newer search than the one shown is running. */
  readonly pending: boolean;
  /** Reads the next page, if there is one and none is being read. */
  readonly more: () => void;
  /** Runs the shown search again, after a failure. */
  readonly retry: () => void;
}

/**
 * Reads the parts of a refusal from the server's problem.
 *
 * @param error - the error the search failed with
 * @param query - the search
 * @returns the refusal, or `null` when the error is not one
 */
export function refusalOf(error: unknown, query: string): Refusal | null {
  if (!(error instanceof ApiError) || error.status !== 400) return null;
  const { reason, key, start, end } = error.properties;
  const from = typeof start === "number" ? start : null;
  const to = typeof end === "number" ? end : null;
  return {
    reason: typeof reason === "string" ? reason : null,
    key: typeof key === "string" ? key : null,
    part: from !== null && to !== null && from >= 0 && to > from && to <= query.length ? query.slice(from, to) : null,
  };
}

/**
 * Runs a project's search. Only the answer to the latest search is shown; one to an earlier search that arrives late
 * is dropped, and so is a further page of a search that is no longer shown.
 *
 * @param api - the client
 * @param project - the project's key
 * @param query - the search to run, or `null` while it is not known yet
 * @returns the search's state and its actions
 */
export function useFinderSearch(api: ApiClient, project: string, query: string | null): FinderSearch {
  const [state, setState] = useState<SearchState>(LOADING);
  const shownRef = useRef<SearchState>(LOADING);
  const show = useCallback((next: SearchState) => {
    shownRef.current = next;
    setState(next);
  }, []);
  const [attempt, setAttempt] = useState(0);
  const latest = useRef(0);

  useEffect(() => {
    if (query === null) return undefined;
    const ticket = ++latest.current;
    api.search(project, query, { limit: SEARCH_PAGE }).then(
      (page) => {
        if (ticket !== latest.current) return;
        show({
          status: "ready",
          query,
          items: page.items,
          total: page.total,
          cursor: page.nextCursor ?? null,
          understood: page.understood,
          more: "idle",
        });
      },
      (error: unknown) => {
        if (ticket !== latest.current) return;
        const refusal = refusalOf(error, query);
        show(refusal === null ? { status: "failed", query } : { status: "refused", query, refusal });
      },
    );
    return undefined;
  }, [api, project, query, attempt, show]);

  const more = useCallback(() => {
    const shown = shownRef.current;
    if (shown.status !== "ready" || shown.cursor === null || shown.more === "loading") return;
    const ticket = latest.current;
    show({ ...shown, more: "loading" });
    api.search(project, shown.query, { limit: SEARCH_PAGE, cursor: shown.cursor }).then(
      (page) => {
        if (ticket !== latest.current) return;
        const now = shownRef.current;
        if (now.status !== "ready" || now.query !== shown.query) return;
        const known = new Set(now.items.map((item) => item.number));
        show({
          ...now,
          items: [...now.items, ...page.items.filter((item) => !known.has(item.number))],
          total: page.total,
          cursor: page.nextCursor ?? null,
          more: "idle",
        });
      },
      () => {
        if (ticket !== latest.current) return;
        const now = shownRef.current;
        if (now.status === "ready" && now.query === shown.query) show({ ...now, more: "failed" });
      },
    );
  }, [api, project, show]);

  const retry = useCallback(() => {
    show(LOADING);
    setAttempt((value) => value + 1);
  }, [show]);
  const pending = query !== null && (state.status === "loading" || state.query !== query);
  return { state, pending, more, retry };
}
