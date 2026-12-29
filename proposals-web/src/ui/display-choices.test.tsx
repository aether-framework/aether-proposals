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

import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import { i18n } from "@/i18n/i18n.ts";
import { activeThemeChoice, setThemeChoice } from "@/theme/theme.ts";
import { DisplayChoices, DisplayMenu } from "@/ui/display-choices.tsx";

afterEach(async () => {
  cleanup();
  setThemeChoice("system");
  await i18n.changeLanguage("en");
});

describe("the language and the theme", () => {
  it("names its button for a screen reader and opens a menu with both groups", () => {
    render(<DisplayMenu />);
    const button = screen.getByRole("button", { name: "Display" });
    const menu = document.getElementById(button.getAttribute("popovertarget") ?? "");
    if (menu === null) throw new Error("the button opens no menu");
    expect(menu.getAttribute("popover")).toBe("auto");
    expect(within(menu).getByRole("group", { name: "Language" })).toBeTruthy();
    expect(within(menu).getByRole("group", { name: "Theme" })).toBeTruthy();
  });

  it("switches the theme and the language and shows the choice as checked", async () => {
    render(<DisplayChoices />);
    fireEvent.click(screen.getByRole("radio", { name: "Night" }));
    expect(activeThemeChoice()).toBe("dark");
    expect((screen.getByRole("radio", { name: "Night" }) as HTMLInputElement).checked).toBe(true);
    fireEvent.click(screen.getByRole("radio", { name: "Deutsch" }));
    expect(await screen.findByRole("group", { name: "Sprache" })).toBeTruthy();
    expect((screen.getByRole("radio", { name: "Deutsch" }) as HTMLInputElement).checked).toBe(true);
  });

  it("keeps two menus on one page apart, so choosing in one never unchecks the other", () => {
    render(
      <>
        <DisplayChoices />
        <DisplayChoices />
      </>,
    );
    const names = screen.getAllByRole("radio", { name: "Day" }).map((radio) => radio.getAttribute("name"));
    expect(new Set(names).size).toBe(2);
  });
});
