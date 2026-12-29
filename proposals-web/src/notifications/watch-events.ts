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

/** The window event that tells every watch control on the page to read the watch again. */
export const WATCH_CHANGED = "proposals:watch-changed";

/** What a {@link WATCH_CHANGED} event names: the proposal whose watch may have changed. */
export interface WatchChange {
  /** The project key. */
  readonly project: string;
  /** The proposal number. */
  readonly number: number;
}

/**
 * Tells the watch controls that the server may have changed the person's watch on a proposal: writing a post or
 * deciding makes the person watch it, and a control that still showed the old state would undo that with its next
 * press.
 *
 * @param project - the project key
 * @param number - the proposal number
 */
export function announceWatchChanged(project: string, number: number): void {
  window.dispatchEvent(new CustomEvent<WatchChange>(WATCH_CHANGED, { detail: { project, number } }));
}
