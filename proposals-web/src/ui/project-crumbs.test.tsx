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

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import { AppBar } from "@/ui/app-bar.tsx";
import { ProjectCrumbs } from "@/ui/project-crumbs.tsx";
import "@/i18n/i18n.ts";

afterEach(() => {
  cleanup();
});

describe("the project breadcrumb", () => {
  it("leads to all projects and to the project, and names the page", () => {
    render(<ProjectCrumbs project="xini" name="XINI" current="Settings" />);
    const nav = screen.getByRole("navigation", { name: "Breadcrumb" });
    expect(within(nav).getByRole("link", { name: "All projects" }).getAttribute("href")).toBe("/projects");
    expect(within(nav).getByRole("link", { name: "XINI" }).getAttribute("href")).toBe("/p/xini");
    expect(within(nav).getByText("Settings").getAttribute("aria-current")).toBe("page");
  });

  it("makes the project's name the heading on the project's own page", () => {
    render(<ProjectCrumbs project="xini" name="XINI" current="Proposals" projectPage />);
    expect(screen.getByRole("heading", { level: 1, name: "XINI" })).toBeTruthy();
    expect(screen.queryByRole("link", { name: "XINI" })).toBeNull();
  });

  it("gives the project's name the room on a narrow bar and leaves out the page's own crumb there", () => {
    render(<ProjectCrumbs project="glazz2d" name="Glazz2D" current="Proposals" projectPage />);
    // Below the extra-large width the bar holds the name and the actions; two shortened crumbs said neither.
    expect(screen.getByText("Proposals").className.split(" ")).toContain("max-xl:hidden");
    expect(screen.getByRole("heading", { level: 1, name: "Glazz2D" }).className.split(" ")).not.toContain("max-xl:hidden");
  });

  it("moves a project's actions to a row of their own below the extra-large width, so they never lie over the name", () => {
    // 1280 pixels at 200 % zoom leave 640: the actions beside the breadcrumb covered "All projects" there.
    render(<AppBar fixed stacked crumbs={<ProjectCrumbs project="glazz2d" name="Glazz2D" current="Proposals" projectPage />} actions={<button type="button">Watch</button>} />);
    const bar = screen.getByRole("banner");
    expect(bar.className.split(" ")).toEqual(expect.arrayContaining(["max-xl:flex-wrap", "max-xl:h-auto"]));
    expect(screen.getByRole("button", { name: "Watch" }).parentElement?.className.split(" ")).toEqual(expect.arrayContaining(["max-xl:order-last", "max-xl:w-full"]));
  });
});
