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
 * A call that waits until things have stood still for a moment, so the finder writes its address once typing pauses.
 *
 * @packageDocumentation
 */

import { useEffect, useMemo, useRef } from "react";

/** A call that waits, with ways to make it now or not at all. */
export interface Debounced<Value> {
  /** Plans the call with this value; a value planned before it is dropped and the wait starts again. */
  readonly schedule: (value: Value) => void;
  /** Makes the planned call now, if one is planned. */
  readonly flush: () => void;
  /** Drops the planned call. */
  readonly cancel: () => void;
  /** Whether a call is planned. */
  readonly planned: () => boolean;
}

/**
 * Makes a call once the value it is planned with has not changed for the given time. Only the last value counts; a
 * planned call is dropped when the component goes.
 *
 * @example
 * ```tsx
 * const write = useDebouncedCallback((query: string) => navigate(`?q=${query}`, { replace: true }), 200);
 * <input onChange={(event) => write.schedule(event.target.value)} />;
 * ```
 *
 * @typeParam Value - what the call is made with
 * @param callback - the call; the latest one given is made
 * @param delay - how long the value must stand still, in milliseconds
 * @returns the planned call's controls, the same object for the component's whole life
 */
export function useDebouncedCallback<Value>(callback: (value: Value) => void, delay: number): Debounced<Value> {
  const latest = useRef(callback);
  const timer = useRef<number | null>(null);
  const waiting = useRef<{ readonly value: Value } | null>(null);

  useEffect(() => {
    latest.current = callback;
  }, [callback]);

  const controls = useMemo<Debounced<Value>>(() => {
    const cancel = () => {
      if (timer.current !== null) window.clearTimeout(timer.current);
      timer.current = null;
      waiting.current = null;
    };
    const flush = () => {
      const planned = waiting.current;
      cancel();
      if (planned !== null) latest.current(planned.value);
    };
    return {
      schedule: (value) => {
        cancel();
        waiting.current = { value };
        timer.current = window.setTimeout(flush, delay);
      },
      flush,
      cancel,
      planned: () => waiting.current !== null,
    };
  }, [delay]);

  useEffect(() => controls.cancel, [controls]);
  return controls;
}
