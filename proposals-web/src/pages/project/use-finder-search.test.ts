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

import { act, renderHook, waitFor } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { hitOf, recordedResponses } from "@/api/recorded/recorded-server.ts";
import type { SearchPage } from "@/api/types.ts";
import { refusalOf, useFinderSearch } from "@/pages/project/use-finder-search.ts";

/** A search answer the test settles by hand. */
interface Asked {
  /** The search asked for. */
  readonly query: string;
  /** The cursor asked for, if any. */
  readonly cursor: string | undefined;
  /** Answers it. */
  readonly answer: (page: SearchPage) => void;
  /** Fails it. */
  readonly fail: (error: unknown) => void;
}

/**
 * Makes a client whose searches wait until the test answers them.
 *
 * @returns the client and the searches asked so far
 */
function waitingApi(): { readonly api: ApiClient; readonly asked: Asked[] } {
  const asked: Asked[] = [];
  const api = {
    search: (_key: string, query: string, page?: { readonly cursor?: string }) =>
      new Promise<SearchPage>((answer, fail) => asked.push({ query, cursor: page?.cursor, answer, fail })),
  } as unknown as ApiClient;
  return { api, asked };
}

/** Three hits of the recording. */
const hits = recordedResponses().list.items.map((item) => hitOf(item));

/**
 * Makes a page of hits.
 *
 * @param numbers - the indexes into the hits
 * @param nextCursor - the next page's cursor
 * @returns the page
 */
function page(numbers: readonly number[], nextCursor: string | null = null): SearchPage {
  return { items: numbers.map((index) => hits[index]).filter((hit) => hit !== undefined), total: 3, nextCursor, next: nextCursor === null ? null : `/api/v1/projects/xini/proposals/search?cursor=${nextCursor}`, understood: [] };
}

describe("the finder's search", () => {
  it("shows only the latest search, whatever order the answers arrive in", async () => {
    const { api, asked } = waitingApi();
    const { result, rerender } = renderHook(({ query }) => useFinderSearch(api, "xini", query), { initialProps: { query: "a" as string | null } });
    rerender({ query: "ab" });
    expect(asked.map((each) => each.query)).toEqual(["a", "ab"]);
    act(() => asked[1]?.answer(page([1])));
    await waitFor(() => expect(result.current.state.status).toBe("ready"));
    act(() => asked[0]?.answer(page([0, 2])));
    await Promise.resolve();
    const state = result.current.state;
    expect(state.status === "ready" ? [state.query, state.items.map((hit) => hit.number)] : null).toEqual(["ab", [hits[1]?.number]]);
    expect(result.current.pending).toBe(false);
  });

  it("keeps showing the last results while a newer search runs, and says that it runs", async () => {
    const { api, asked } = waitingApi();
    const { result, rerender } = renderHook(({ query }) => useFinderSearch(api, "xini", query), { initialProps: { query: "a" } });
    act(() => asked[0]?.answer(page([0])));
    await waitFor(() => expect(result.current.pending).toBe(false));
    rerender({ query: "b" });
    expect(result.current.pending).toBe(true);
    expect(result.current.state.status === "ready" && result.current.state.query).toBe("a");
  });

  it("does not run while the search is unknown", () => {
    const { api, asked } = waitingApi();
    const { result } = renderHook(() => useFinderSearch(api, "xini", null));
    expect(asked).toEqual([]);
    expect(result.current.pending).toBe(false);
  });

  it("drops a further page of a search no longer shown, and never shows a proposal twice", async () => {
    const { api, asked } = waitingApi();
    const { result, rerender } = renderHook(({ query }) => useFinderSearch(api, "xini", query), { initialProps: { query: "a" } });
    act(() => asked[0]?.answer(page([0, 1], "c1")));
    await waitFor(() => expect(result.current.state.status).toBe("ready"));
    act(() => result.current.more());
    act(() => result.current.more());
    expect(asked.filter((each) => each.cursor === "c1")).toHaveLength(1);
    act(() => asked[1]?.answer(page([1, 2])));
    await waitFor(() => expect(result.current.state.status === "ready" && result.current.state.items.length).toBe(3));
    const numbers = result.current.state.status === "ready" ? result.current.state.items.map((hit) => hit.number) : [];
    expect(new Set(numbers).size).toBe(numbers.length);

    rerender({ query: "b" });
    act(() => asked[2]?.answer(page([0], "c2")));
    await waitFor(() => expect(result.current.state.status === "ready" && result.current.state.query).toBe("b"));
    act(() => result.current.more());
    rerender({ query: "c" });
    act(() => asked[3]?.answer(page([1, 2])));
    act(() => asked[4]?.answer(page([2])));
    await waitFor(() => expect(result.current.state.status === "ready" && result.current.state.query).toBe("c"));
    expect(result.current.state.status === "ready" && result.current.state.items.map((hit) => hit.number)).toEqual([hits[2]?.number]);
  });

  it("keeps the shown results when a further page fails, and reads it again on the next try", async () => {
    const { api, asked } = waitingApi();
    const { result } = renderHook(() => useFinderSearch(api, "xini", "a"));
    act(() => asked[0]?.answer(page([0], "c1")));
    await waitFor(() => expect(result.current.state.status).toBe("ready"));
    act(() => result.current.more());
    act(() => asked[1]?.fail(new Error("offline")));
    await waitFor(() => expect(result.current.state.status === "ready" && result.current.state.more).toBe("failed"));
    expect(result.current.state.status === "ready" && result.current.state.items).toHaveLength(1);
    act(() => result.current.more());
    expect(asked[2]?.cursor).toBe("c1");
  });

  it("tells a refusal from a failure, and runs a failed search again on retry", async () => {
    const { api, asked } = waitingApi();
    const { result } = renderHook(() => useFinderSearch(api, "xini", "color:red"));
    const refusal = new ApiError({ kind: "invalid", status: 400, problem: "query-invalid", title: null, detail: null, properties: { reason: "unknown-key", key: "color", start: 0, end: 6 } });
    act(() => asked[0]?.fail(refusal));
    await waitFor(() => expect(result.current.state.status).toBe("refused"));
    expect(result.current.state.status === "refused" && result.current.state.refusal).toEqual({ reason: "unknown-key", key: "color", part: "color:" });
    act(() => result.current.retry());
    act(() => asked[1]?.fail(new Error("offline")));
    await waitFor(() => expect(result.current.state.status).toBe("failed"));
  });

  it("reads only the parts of a refusal that fit the search", () => {
    const outside = new ApiError({ kind: "invalid", status: 400, problem: "query-invalid", title: null, detail: null, properties: { start: 3, end: 99 } });
    expect(refusalOf(outside, "abc")).toEqual({ reason: null, key: null, part: null });
    expect(refusalOf(new Error("x"), "abc")).toBeNull();
  });
});
