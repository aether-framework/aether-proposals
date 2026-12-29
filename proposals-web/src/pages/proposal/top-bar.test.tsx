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

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import { TopBar } from "@/pages/proposal/top-bar.tsx";
import "@/i18n/i18n.ts";

describe("the proposal's trail", () => {
  it("leads back to the project from the project's own name, on every width", () => {
    render(
      <TopBar
        project="XINI"
        projectHref="/p/xini"
        number="XIP-0004"
        demo={false}
        viewer={null}
        signInHref="/sign-in"
        onSignOut={null}
        viewers={[]}
        deciderId=""
        onViewerChange={vi.fn()}
        outline={null}
      />,
    );

    const trail = screen.getByRole("navigation", { name: "Breadcrumb" });
    const project = within(trail).getByRole("link", { name: "XINI" });
    expect(project.getAttribute("href")).toBe("/p/xini");
    expect(project.closest("li")?.className).not.toContain("hidden");
    expect(within(trail).getByText("XIP-0004").getAttribute("aria-current")).toBe("page");
  });
});
