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
import { describe, expect, it, vi } from "vitest";

import type { ApiClient } from "@/api/client.ts";
import type { ProjectPage } from "@/api/types.ts";
import { HomePage } from "@/pages/home/home-page.tsx";
import "@/i18n/i18n.ts";

/**
 * A client that answers the list of projects with one page.
 *
 * @param page - the page the server answers
 * @returns the client
 */
function listing(page: ProjectPage): ApiClient {
  return { projects: vi.fn(() => Promise.resolve(page)) } as unknown as ApiClient;
}

const XINI = { key: "xini", name: "XINI", description: null, visibility: "public" as const, openProposals: 3, inReview: 0 };

describe("the start page", () => {
  it("invites a person who may start a project on an empty server to start the first one", async () => {
    const { unmount } = render(<HomePage api={listing({ items: [], nextCursor: null, next: null, mayCreateProject: true })} signedIn />);
    expect(await screen.findByText("No projects you can read yet. Start the first one.")).toBeDefined();
    expect(screen.getByRole("link", { name: "Start a project" }).getAttribute("href")).toBe("/new-project");
    expect(screen.queryByRole("link", { name: "New project" })).toBeNull();
    unmount();

    render(<HomePage api={listing({ items: [], nextCursor: null, next: null, mayCreateProject: false })} signedIn />);
    expect(await screen.findByText("There are no projects you can read yet.")).toBeDefined();
    expect(screen.queryByRole("link", { name: "Start a project" })).toBeNull();
  });

  it("offers a new project only when the server says this person may start one", async () => {
    const { unmount } = render(<HomePage api={listing({ items: [XINI], nextCursor: null, next: null, mayCreateProject: true })} signedIn />);
    expect(await screen.findByRole("link", { name: "New project" })).toBeDefined();
    unmount();

    render(<HomePage api={listing({ items: [XINI], nextCursor: null, next: null, mayCreateProject: false })} signedIn />);
    await screen.findByText("XINI");
    expect(screen.queryByRole("link", { name: "New project" })).toBeNull();
  });

  it("offers no new project to an older server that does not say", async () => {
    render(<HomePage api={listing({ items: [XINI], nextCursor: null, next: null })} signedIn />);
    await screen.findByText("XINI");
    expect(screen.queryByRole("link", { name: "New project" })).toBeNull();
  });
});
