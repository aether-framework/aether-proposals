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
 * Joining class names.
 *
 * @packageDocumentation
 */

import { clsx, type ClassValue } from "clsx";
import { extendTailwindMerge } from "tailwind-merge";

/**
 * The font sizes of the application's type scale, the names after `text-` in `src/styles/tokens.css`.
 *
 * @remarks
 * The class merger knows only Tailwind's default sizes. Without this list it would read `text-ui` as a text color and
 * drop it as soon as a real color such as `text-text-secondary` follows. A test keeps the list equal to the tokens.
 */
export const FONT_SIZES: readonly string[] = ["caption", "ui", "post", "heading", "reading", "section", "title"];

/** The class merger, taught the type scale's font sizes. */
const twMerge = extendTailwindMerge({ extend: { theme: { text: [...FONT_SIZES] } } });

/**
 * Joins class names and resolves conflicting Tailwind utilities, the last one winning.
 *
 * @remarks
 * Accepts everything `clsx` accepts: strings, arrays and objects whose truthy keys are included. Conflicts such as
 * `px-2` followed by `px-4` keep only `px-4`, so a component's default classes can be overridden by a caller's
 * `className`. The type scale's sizes ({@link FONT_SIZES}) count as sizes, so `text-ui` and a text color both stay.
 *
 * @example
 * ```ts
 * cn("px-2 text-sm", isActive && "font-medium", "px-4"); // "text-sm font-medium px-4"
 * ```
 *
 * @param inputs - the class names, arrays or condition objects to join
 * @returns the joined class string without conflicting utilities
 */
export function cn(...inputs: ClassValue[]): string {
  return twMerge(clsx(inputs));
}
