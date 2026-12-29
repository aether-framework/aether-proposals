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
 * The mark of Aether Proposals: a sheet and the yes to it.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

/** The outline of the sheet. */
const SHEET = "M20 42A22 22 0 0 1 42 20L110.2 20A14 14 0 0 1 120.1 24.1L163.9 67.9A14 14 0 0 1 168 77.8L168 202A22 22 0 0 1 146 224L42 224A22 22 0 0 1 20 202Z";

/** The outline of the check, the yes. */
const YES =
  "M65.9 195.6A18 18 0 0 1 65.9 170.1L94.1 141.9A18 18 0 0 1 119.6 141.9L150.3 172.6A8 8 0 0 0 161.7 172.6L210.4 123.9A18 18 0 0 1 235.9 123.9L264.1 152.1A18 18 0 0 1 264.1 177.6L174.4 267.4A26 26 0 0 1 137.6 267.4Z";

/**
 * The mark, as decoration beside the product's name.
 *
 * @param props - the size in pixels
 * @returns the mark, hidden from assistive technology
 */
export function BrandMark({ size = 22 }: { readonly size?: number }): ReactElement {
  return (
    <svg width={size} height={size} viewBox="0 0 296 296" aria-hidden="true" className="flex-none">
      <defs>
        <clipPath id="brand-mark-sheet">
          <path d={SHEET} />
        </clipPath>
        <clipPath id="brand-mark-beyond">
          <path d="M206 0L296 0L296 296L206 296Z" />
        </clipPath>
      </defs>
      <path d={SHEET} fill="#607a06" />
      <path d={YES} fill="#a7c814" />
      <path d={YES} fill="#d9ef72" clipPath="url(#brand-mark-beyond)" />
      <path d={YES} fill="#2b3a00" clipPath="url(#brand-mark-sheet)" />
    </svg>
  );
}
