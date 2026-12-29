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

import { ApiError, type ApiClient } from "@/api/client.ts";
import { SETTINGS, fakeClient } from "@/pages/project-settings/settings-fakes.ts";
import { SettingsPage } from "@/pages/project-settings/settings-page.tsx";
import "@/i18n/i18n.ts";

/**
 * A reading client that knows only the project's name.
 *
 * @returns the client
 */
function reader(): ApiClient {
  return { project: () => Promise.resolve({ key: "glazz2d", name: "Glazz2D", visibility: "public" }) } as unknown as ApiClient;
}

describe("the settings page", () => {
  it("names the project, not its key, and shows no sections to a member who may not change them", async () => {
    const client = fakeClient({ settings: () => Promise.reject(new ApiError({ kind: "forbidden", status: 403, problem: "forbidden" })) });
    render(<SettingsPage client={client} api={reader()} project="glazz2d" section="general" viewer={{ id: "m", displayName: "Mia" }} signInHref="/sign-in" />);

    expect(await screen.findByText("Only the owner of Glazz2D can change its settings.")).toBeDefined();
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe("Settings of Glazz2D");
    expect(screen.queryByRole("navigation", { name: "Settings" })).toBeNull();
    expect(screen.queryByRole("link", { name: "Members" })).toBeNull();
  });

  it("keeps the sections for the owner", async () => {
    const client = fakeClient({ settings: () => Promise.resolve(SETTINGS), template: () => new Promise(() => undefined) });
    render(<SettingsPage client={client} api={reader()} project="xini" section="general" viewer={{ id: SETTINGS.owner, displayName: "Erika" }} signInHref="/sign-in" />);
    expect(await screen.findByRole("link", { name: "Members" })).toBeDefined();
    expect(screen.getByRole("navigation", { name: "Settings" })).toBeDefined();
  });
});
