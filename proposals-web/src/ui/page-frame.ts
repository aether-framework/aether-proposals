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
 * The frames of the pages held to the window's height: the proposal page, the project's list and the editor. They
 * keep bars and panes in view and let each pane scroll on its own, which is right for a tall window and wrong for a
 * short one: zoomed to 200 %, a laptop window is about 360 CSS pixels tall, and the text would be left a slot of a few
 * lines under the bars. On a window lower than 36rem (the `short` variant) these frames let go: the page scrolls as a
 * whole and every pane takes the height of what it holds.
 *
 * @packageDocumentation
 */

/** The outermost box of a page held to the window: one window tall and clipped, on a short window as tall as its content. */
export const WINDOW_FRAME = "relative h-dvh overflow-clip text-foreground short:h-auto short:min-h-dvh short:overflow-visible";

/** A grid filling {@link WINDOW_FRAME}; on a short window its rows take the height of what they hold. */
export const WINDOW_GRID = "relative grid h-full short:h-auto short:grid-rows-none";

/** The bar pinned to the window's top; on a short window it scrolls away with the page. */
export const PINNED_BAR = "fixed inset-x-2 top-2 md:inset-x-4 md:top-3 short:relative short:inset-auto short:mx-2 short:mt-2 md:short:mx-4 md:short:mt-3";

/**
 * The pane pinned below {@link PINNED_BAR}, filling the rest of the window; on a short window it follows the bar in
 * the page's flow and grows with what it holds. A page whose bar is higher sets `--pinned-top` (and `--pinned-top-md`
 * from the medium width on) to where the pane starts.
 */
export const PINNED_PANE =
  "fixed inset-x-2 top-(--pinned-top,68px) bottom-2 md:inset-x-4 md:top-(--pinned-top-md,76px) md:bottom-4 short:relative short:inset-auto short:mx-2 short:mt-2 short:mb-2 md:short:mx-4 md:short:mt-3 md:short:mb-4";
