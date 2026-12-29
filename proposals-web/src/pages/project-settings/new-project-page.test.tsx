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

import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { NewProject } from "@/api/settings-client.ts";
import { fakeClient, refused, TEMPLATE } from "@/pages/project-settings/settings-fakes.ts";
import { displayNumber, NewProjectPage, prefixFor } from "@/pages/project-settings/new-project-page.tsx";
import "@/i18n/i18n.ts";

afterEach(() => window.history.replaceState(null, "", "/"));

const PRESETS = [
  { preset: "simple" as const, definition: TEMPLATE },
  { preset: "reviewed" as const, definition: TEMPLATE },
];

describe("a new project", () => {
  it("suggests the address and the prefix from the name and opens the project once it exists", async () => {
    const createProject = vi.fn((project: NewProject) => Promise.resolve({ key: project.key }));
    render(<NewProjectPage client={fakeClient({ presets: () => Promise.resolve(PRESETS), createProject })} signedIn signInHref="/sign-in" />);

    fireEvent.change(screen.getByLabelText("Name"), { target: { value: "Star Engine" } });
    fireEvent.click(await screen.findByLabelText(/Simple/u));
    expect(screen.getByText("Proposals are numbered like SE-0001.")).toBeDefined();
    fireEvent.click(screen.getByRole("button", { name: "Start the project" }));

    await vi.waitFor(() => expect(window.location.pathname).toBe("/p/star-engine"));
    expect(createProject).toHaveBeenCalledWith(expect.objectContaining({ key: "star-engine", name: "Star Engine", numberPrefix: "SE", preset: "simple", visibility: "private" }));
  });

  it("shows an example prefix, never a question mark, while the prefix is empty", async () => {
    render(
      <NewProjectPage
        client={fakeClient({ presets: () => Promise.resolve(PRESETS) })}
        signedIn
        signInHref="/sign-in"
      />,
    );
    fireEvent.click(await screen.findByLabelText(/Simple/u));
    fireEvent.change(screen.getByLabelText("Number prefix"), {
      target: { value: "" },
    });
    expect(
      screen.getByText(
        "A few letters that start every proposal number, such as XYZ-0001.",
      ),
    ).toBeDefined();
    expect(document.body.textContent).not.toContain("?-0001");
    expect(
      screen.getByLabelText("Number prefix").getAttribute("placeholder"),
    ).toBe("XYZ");
  });

  it("keeps Start focusable while the name is missing, says why, and leads to the name instead of sending", async () => {
    const createProject = vi.fn((project: NewProject) => Promise.resolve({ key: project.key }));
    render(<NewProjectPage client={fakeClient({ presets: () => Promise.resolve(PRESETS), createProject })} signedIn signInHref="/sign-in" />);
    const start = screen.getByRole("button", { name: "Start the project" });
    expect(start.hasAttribute("disabled")).toBe(false);
    expect(start.getAttribute("aria-disabled")).toBe("true");
    expect(document.getElementById(start.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Name the project first");
    start.focus();
    expect(document.activeElement).toBe(start);
    fireEvent.click(start);
    expect(createProject).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(screen.getByLabelText("Name"));
    fireEvent.change(screen.getByLabelText("Name"), { target: { value: "Star Engine" } });
    expect(start.getAttribute("aria-disabled")).toBe("false");
    expect(start.getAttribute("aria-describedby")).toBeNull();
    expect(screen.queryByText("Name the project first")).toBeNull();
  });

  it("keeps the form and shows why the server refused", async () => {
    const createProject = vi.fn(() => Promise.reject(refused("the key star-engine is taken")));
    render(<NewProjectPage client={fakeClient({ presets: () => Promise.resolve(PRESETS), createProject })} signedIn signInHref="/sign-in" />);

    fireEvent.change(screen.getByLabelText("Name"), { target: { value: "Star Engine" } });
    fireEvent.click(screen.getByRole("button", { name: "Start the project" }));

    expect((await screen.findByRole("alert")).textContent).toContain("the key star-engine is taken");
    expect((screen.getByLabelText("Name") as HTMLInputElement).value).toBe("Star Engine");
    expect(window.location.pathname).toBe("/");
  });

  it("asks a signed-out reader to sign in first", () => {
    render(<NewProjectPage client={fakeClient()} signedIn={false} signInHref="/sign-in" />);
    expect(screen.getByText("Sign in to start a project.")).toBeDefined();
  });

  it("writes numbers like the server", () => {
    expect(prefixFor("aether proposals")).toBe("AP");
    expect(displayNumber("XIP", 4, 4)).toBe("XIP-0004");
  });
});
