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

import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import { OutlineList } from "@/pages/proposal/outline.tsx";
import type { Section } from "@/pages/proposal/sections.ts";
import "@/i18n/i18n.ts";

/** Two sections, the second changed in the version shown. */
const SECTIONS: readonly Section[] = [
  { id: "summary", number: 1, title: "Summary", openThreads: 0, changed: false },
  { id: "motivation", number: 2, title: "Motivation", openThreads: 1, changed: true },
];

describe("OutlineList", () => {
  it("marks a changed section with a visible dot that a legend explains, not only on hover", () => {
    const { container } = render(<OutlineList sections={SECTIONS} current={null} version={3} onSelect={() => undefined} />);
    const marks = container.querySelectorAll('[data-mark="changed"]');
    // One dot on the changed section and one in the legend.
    expect(marks).toHaveLength(2);
    expect(screen.getByRole("link", { name: /Motivation/u }).querySelector('[data-mark="changed"]')).not.toBeNull();
    expect(screen.getByRole("link", { name: /Summary/u }).querySelector('[data-mark="changed"]')).toBeNull();
    expect(screen.getByRole("link", { name: /Motivation.*Changed in version 3/u })).toBeTruthy();
    const legend = marks[1]?.parentElement;
    expect(legend?.textContent).toBe("Changed in version 3");
  });

  it("shows no legend while no section changed", () => {
    const { container } = render(
      <OutlineList sections={SECTIONS.map((section) => ({ ...section, changed: false }))} current={null} version={1} onSelect={() => undefined} />,
    );
    expect(container.querySelector('[data-mark="changed"]')).toBeNull();
    expect(container.textContent).not.toContain("Changed in version");
  });
});
