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
 * Work that waits until the page has shown its content.
 *
 * @packageDocumentation
 */

/**
 * How long work may wait for an idle moment once the content has painted, in milliseconds. A page that is never
 * idle still gets its work this soon after.
 */
export const IDLE_WAIT_MS = 300;

/**
 * Runs work once the browser has painted the frame that is being built now and then found an idle moment.
 *
 * The first animation frame runs before that paint, the second after it, so the work starts in the second one. There
 * it waits for an idle moment, at most {@link IDLE_WAIT_MS}, where the browser offers one; otherwise it runs at once.
 * The background uses it to start its renderer: setting up drawing blocks the main thread, and on a machine without
 * a graphics processor it would hold back the content the person came for.
 *
 * @param work - the work to run
 * @returns a function that cancels the work if it has not run yet; calling it later does nothing
 */
export function afterFirstPaint(work: () => void): () => void {
  let canceled = false;
  let frame = requestAnimationFrame(() => {
    frame = requestAnimationFrame(() => {
      frame = 0;
      if (canceled) {
        return;
      }
      if (typeof window.requestIdleCallback !== "function") {
        work();
        return;
      }
      idle = window.requestIdleCallback(
        () => {
          idle = 0;
          if (!canceled) {
            work();
          }
        },
        { timeout: IDLE_WAIT_MS },
      );
    });
  });
  let idle = 0;
  return () => {
    canceled = true;
    if (frame !== 0) {
      cancelAnimationFrame(frame);
    }
    if (idle !== 0) {
      window.cancelIdleCallback(idle);
    }
  };
}
