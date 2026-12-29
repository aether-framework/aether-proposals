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

import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { useDebouncedCallback } from "@/pages/project/use-debounced.ts";

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

describe("a debounced call", () => {
  it("makes only the last call, once things stood still for the delay", () => {
    const calls: string[] = [];
    const { result } = renderHook(() => useDebouncedCallback((value: string) => calls.push(value), 200));
    act(() => result.current.schedule("a"));
    act(() => vi.advanceTimersByTime(150));
    act(() => result.current.schedule("ab"));
    act(() => vi.advanceTimersByTime(150));
    expect(calls).toEqual([]);
    expect(result.current.planned()).toBe(true);
    act(() => vi.advanceTimersByTime(50));
    expect(calls).toEqual(["ab"]);
    expect(result.current.planned()).toBe(false);
  });

  it("makes the planned call at once on flush, and never twice", () => {
    const calls: string[] = [];
    const { result } = renderHook(() => useDebouncedCallback((value: string) => calls.push(value), 200));
    act(() => result.current.schedule("4"));
    act(() => result.current.flush());
    act(() => vi.advanceTimersByTime(500));
    act(() => result.current.flush());
    expect(calls).toEqual(["4"]);
  });

  it("drops the planned call on cancel and when the component goes", () => {
    const calls: string[] = [];
    const { result, unmount } = renderHook(() => useDebouncedCallback((value: string) => calls.push(value), 200));
    act(() => result.current.schedule("x"));
    act(() => result.current.cancel());
    act(() => result.current.schedule("y"));
    unmount();
    act(() => vi.advanceTimersByTime(500));
    expect(calls).toEqual([]);
  });

  it("makes the latest callback given, and keeps the same controls across renders", () => {
    const calls: string[] = [];
    const { result, rerender } = renderHook(({ tag }) => useDebouncedCallback((value: string) => calls.push(`${tag}:${value}`), 200), {
      initialProps: { tag: "old" },
    });
    const first = result.current;
    act(() => result.current.schedule("q"));
    rerender({ tag: "new" });
    expect(result.current).toBe(first);
    act(() => vi.advanceTimersByTime(200));
    expect(calls).toEqual(["new:q"]);
  });
});
