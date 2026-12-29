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
 * Checks that Administration \> Mail names every environment variable of the mail server and the restart it needs, in
 * both languages.
 *
 * @packageDocumentation
 */

import { render, screen } from "@testing-library/react";
import { act } from "react";
import { afterEach, describe, expect, it } from "vitest";

import { changeLanguage } from "@/i18n/i18n.ts";
import { MailVariables } from "@/pages/admin/admin-page.tsx";

/** Every variable the server reads for its mail. */
const VARIABLES = ["SPRING_MAIL_HOST", "SPRING_MAIL_PORT", "SPRING_MAIL_USERNAME", "SPRING_MAIL_PASSWORD", "PROPOSALS_MAIL_FROM"];

afterEach(async () => {
  await act(() => changeLanguage("en"));
});

describe("MailVariables", () => {
  it("names every variable with what it sets, and says the server needs a restart", async () => {
    await act(() => changeLanguage("en"));
    render(<MailVariables lead="Lead." />);
    for (const name of VARIABLES) expect(screen.getByText(name).tagName).toBe("CODE");
    expect(screen.getByText("that account's password")).toBeTruthy();
    expect(screen.getByText(/restart it after a change/)).toBeTruthy();
  });

  it("says the same in German", async () => {
    await act(() => changeLanguage("de"));
    render(<MailVariables lead="Einleitung." />);
    for (const name of VARIABLES) expect(screen.getByText(name)).toBeTruthy();
    expect(screen.getByText("das Passwort dieses Kontos")).toBeTruthy();
    expect(screen.getByText(/starte ihn nach einer Änderung neu/)).toBeTruthy();
  });
});
