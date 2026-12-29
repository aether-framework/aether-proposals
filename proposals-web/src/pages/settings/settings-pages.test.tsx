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

import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { createApiClient } from "@/api/client.ts";
import tokenContract from "@/api/contract/agent-token-create.json";
import { inFours } from "@/pages/account/account-page.tsx";
import { jsonResponse, recordedResponses, recordedServer, type Override } from "@/api/recorded/recorded-server.ts";
import { App } from "@/app/app.tsx";
import { startTarget } from "@/pages/start/start-page.tsx";
import "@/i18n/i18n.ts";

afterEach(() => {
  window.history.replaceState(null, "", "/");
});

/** An answer: a status and a body, or a function of the request's body. */
type Answer = readonly [number, unknown] | ((body: unknown) => readonly [number, unknown]);

/** A request the stand-in saw. */
interface Seen {
  /** The method. */
  readonly method: string;
  /** The address. */
  readonly url: string;
  /** The parsed body. */
  readonly body: unknown;
}

/**
 * Renders the application at an address; requests named in `answers` (by `METHOD path`, query left out) get those
 * answers, everything else the recorded ones.
 *
 * @param path - the address
 * @param answers - the answers by request
 * @param base - a further override, asked after the answers
 * @returns the requests the answers served
 */
function renderAt(path: string, answers: Readonly<Record<string, Answer>>, base?: Override): Seen[] {
  const seen: Seen[] = [];
  const override: Override = (request) => {
    const key = `${request.method} ${request.url.split("?")[0] ?? ""}`;
    const answer = answers[key];
    if (answer === undefined) return base?.(request);
    seen.push({ method: request.method, url: request.url, body: request.body });
    const [status, body] = typeof answer === "function" ? answer(request.body) : answer;
    if (status === 204) return new Response(null, { status: 204 });
    return jsonResponse(status, body, status >= 400 ? "application/problem+json" : "application/json");
  };
  window.history.replaceState(null, "", path);
  render(<App api={createApiClient({ fetch: recordedServer(recordedResponses(), override).fetch, cookies: () => "XSRF-TOKEN=recorded" })} />);
  return seen;
}

/**
 * A problem answer of a kind.
 *
 * @param status - the status
 * @param name - the problem's name
 * @returns the answer
 */
function problem(status: number, name: string): readonly [number, unknown] {
  return [status, { type: `urn:aether-proposals:problem:${name}`, title: name, status }];
}

/** The signed-in account the recordings use, an administrator. */
const ADMIN = recordedResponses().session;

/** The same person as a member. */
const MEMBER = { ...ADMIN, role: "MEMBER" };

describe("startTarget", () => {
  it("opens the default project only on the start page, never on the full list", () => {
    expect(startTarget("start", { name: null, defaultProject: "xini", showDemo: false })).toBe("/p/xini");
    expect(startTarget("all", { name: null, defaultProject: "xini", showDemo: false })).toBeNull();
  });

  it("shows the list when there is no default, a blank one, or no answer at all", () => {
    expect(startTarget("start", { name: null, defaultProject: null, showDemo: false })).toBeNull();
    expect(startTarget("start", { name: null, defaultProject: " ", showDemo: false })).toBeNull();
    expect(startTarget("start", null)).toBeNull();
  });
});

describe("the start page", () => {
  it("opens the default project's proposals and does not come back to the start", async () => {
    const seen = renderAt("/", { "GET /api/v1/instance": [200, { name: null, defaultProject: "xini" }] });
    expect((await screen.findByRole("heading", { level: 1, name: "XINI" })).textContent).toBe("XINI");
    expect(window.location.pathname).toBe("/p/xini");
    expect(screen.getByRole("link", { name: "All projects" }).getAttribute("href")).toBe("/projects");
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(window.location.pathname).toBe("/p/xini");
    expect(seen.filter((request) => request.url === "/api/v1/instance")).toHaveLength(1);
  });

  it("keeps the full list at /projects even with a default project", async () => {
    renderAt("/projects", { "GET /api/v1/instance": [200, { name: "Studio", defaultProject: "xini" }] });
    expect((await screen.findByRole("link", { name: /XINI/u })).getAttribute("href")).toBe("/p/xini");
    expect(window.location.pathname).toBe("/projects");
  });

  it("shows the list, named after the instance, when there is no default project", async () => {
    renderAt("/", { "GET /api/v1/instance": [200, { name: "Studio", defaultProject: null }] });
    expect((await screen.findByRole("heading", { level: 1, name: "Studio" })).textContent).toBe("Studio");
    expect(await screen.findByRole("link", { name: /XINI/u })).toBeTruthy();
    expect(window.location.pathname).toBe("/");
  });

  it("shows a fresh instance's members no demo proposal on the start page", async () => {
    renderAt("/", { "GET /api/v1/instance": [200, { name: "Studio", defaultProject: null, showDemo: false }] });
    expect(await screen.findByRole("link", { name: /XINI/u })).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Look at the demo proposal" })).toBeNull();
  });

  it("offers the demo proposal where an administrator turned it on", async () => {
    renderAt("/", { "GET /api/v1/instance": [200, { name: "Studio", defaultProject: null, showDemo: true }] });
    expect((await screen.findByRole("link", { name: "Look at the demo proposal" })).getAttribute("href")).toBe("/demo");
  });

  it("shows the list, never an error, when the instance cannot be read", async () => {
    renderAt("/", { "GET /api/v1/instance": problem(500, "server") });
    expect(await screen.findByRole("link", { name: /XINI/u })).toBeTruthy();
    expect(window.location.pathname).toBe("/");
  });
});

describe("the project's default toggle", () => {
  it("makes the project the default for an administrator and undoes it from the toast", async () => {
    let chosen: string | null = null;
    const seen = renderAt("/p/xini", {
      "GET /api/v1/instance-settings/default-project": () => [200, { project: chosen === null ? null : { key: chosen, name: "XINI" }, suggestion: null }],
      "PUT /api/v1/instance-settings/default-project": (body) => {
        chosen = (body as { project: string }).project;
        return [200, { project: { key: chosen, name: "XINI" }, suggestion: null }];
      },
      "DELETE /api/v1/instance-settings/default-project": () => {
        chosen = null;
        return [204, null];
      },
    });
    const toggle = await screen.findByRole("button", { name: "Make default project" });
    expect(toggle.getAttribute("aria-pressed")).toBe("false");
    fireEvent.click(toggle);
    expect(await screen.findByText("XINI now opens at the start.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Default project" }).getAttribute("aria-pressed")).toBe("true");
    fireEvent.click(screen.getByRole("button", { name: "Undo" }));
    expect(await screen.findByRole("button", { name: "Make default project" })).toBeTruthy();
    expect(seen.map((request) => request.method).filter((method) => method !== "GET")).toEqual(["PUT", "DELETE"]);
  });

  it("is not offered to a member", async () => {
    renderAt("/p/xini", { "GET /api/v1/session": [200, MEMBER] });
    expect(await screen.findByRole("heading", { level: 1, name: "XINI" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Make default project" })).toBeNull();
  });
});

describe("the address confirmation", () => {
  it("confirms the new address from the link", async () => {
    const seen = renderAt("/confirm-email#tok123", { "POST /api/v1/account/email/confirmation": [200, { email: "new@example.org" }] });
    expect(await screen.findByText("Mail now goes to new@example.org.")).toBeTruthy();
    expect(seen[0]?.body).toEqual({ token: "tok123" });
  });

  it("says when the link has expired", async () => {
    renderAt("/confirm-email#old", { "POST /api/v1/account/email/confirmation": problem(410, "link-expired") });
    expect(await screen.findByText("This link has expired. Request a new one.")).toBeTruthy();
  });
});

/** A pending address change that is none. */
const NO_PENDING = [200, { email: null, expiresAt: null }] as const;

describe("the account page", () => {
  it("asks for the sign-in when nobody is signed in", async () => {
    renderAt("/account", { "GET /api/v1/session": problem(401, "unauthorized") });
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Sign in to see your settings.");
  });

  it("saves the display name", async () => {
    const seen = renderAt("/account", {
      "GET /api/v1/account": [200, ADMIN],
      "GET /api/v1/account/email": NO_PENDING,
      "PATCH /api/v1/account": (body) => [200, { ...ADMIN, displayName: (body as { displayName: string }).displayName }],
    });
    const name = await screen.findByLabelText("Display name");
    fireEvent.change(name, { target: { value: "Dev Writer" } });
    fireEvent.click(screen.getByRole("button", { name: "Save name" }));
    expect(await screen.findByText("Saved.")).toBeTruthy();
    expect(seen.find((request) => request.method === "PATCH")?.body).toEqual({ displayName: "Dev Writer" });
  });

  it("says when the new address belongs to another account", async () => {
    renderAt("/account/profile", {
      "GET /api/v1/account": [200, ADMIN],
      "GET /api/v1/account/email": NO_PENDING,
      "POST /api/v1/account/email": problem(409, "email-taken"),
    });
    fireEvent.change(await screen.findByLabelText("New address"), { target: { value: "taken@example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Send confirmation link" }));
    expect(await screen.findByText("Another account already uses this address.")).toBeTruthy();
  });

  it("says up front that an address cannot change by mail here, and who changes it", async () => {
    const seen = renderAt("/account/profile", {
      "GET /api/v1/account": [200, MEMBER],
      "GET /api/v1/session": [200, MEMBER],
      "GET /api/v1/account/email": NO_PENDING,
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: false, agentAddress: null, agentTokenMaxLifetimeDays: 365 }],
    });
    expect(await screen.findByText("This server sends no mail, so it cannot confirm a new address. An administrator changes it for you in Administration.")).toBeTruthy();
    expect(screen.queryByLabelText("New address")).toBeNull();
    expect(screen.queryByRole("button", { name: "Send confirmation link" })).toBeNull();
    expect(seen.some((request) => request.method === "POST")).toBe(false);
  });

  it("points an administrator without mail to the accounts list to change an address", async () => {
    renderAt("/account/profile", {
      "GET /api/v1/account": [200, ADMIN],
      "GET /api/v1/account/email": NO_PENDING,
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: false, agentAddress: null, agentTokenMaxLifetimeDays: 365 }],
    });
    const where = await screen.findByRole("link", { name: "Administration > Accounts" });
    expect(where.getAttribute("href")).toBe("/admin/accounts");
    expect(screen.queryByLabelText("New address")).toBeNull();
  });

  it("keeps the address form where mail goes out", async () => {
    renderAt("/account/profile", {
      "GET /api/v1/account": [200, ADMIN],
      "GET /api/v1/account/email": NO_PENDING,
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: true, agentAddress: null, agentTokenMaxLifetimeDays: 365 }],
    });
    expect(await screen.findByLabelText("New address")).toBeTruthy();
    expect(screen.queryByText(/This server sends no mail/u)).toBeNull();
  });

  it("changes the password, and refuses two different new ones", async () => {
    const seen = renderAt("/account/password", { "GET /api/v1/account": [200, ADMIN], "PUT /api/v1/account/password": [204, null] });
    fireEvent.change(await screen.findByLabelText("Current password"), { target: { value: "old-password-1234" } });
    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "new-password-1234" } });
    fireEvent.change(screen.getByLabelText("Repeat the new password"), { target: { value: "new-password-9999" } });
    const submit = screen.getByRole("button", { name: "Change password" });
    expect((submit as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(screen.getByLabelText("Repeat the new password"), { target: { value: "new-password-1234" } });
    fireEvent.click(submit);
    expect(await screen.findByText("The password is changed. Your other sessions have ended, and your agent tokens and feed addresses no longer work.")).toBeTruthy();
    expect(seen.find((request) => request.method === "PUT")?.body).toEqual({ currentPassword: "old-password-1234", newPassword: "new-password-1234" });
  });

  it("says when the current password is wrong", async () => {
    renderAt("/account/password", { "GET /api/v1/account": [200, ADMIN], "PUT /api/v1/account/password": problem(422, "wrong-password") });
    fireEvent.change(await screen.findByLabelText("Current password"), { target: { value: "wrong" } });
    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "new-password-1234" } });
    fireEvent.change(screen.getByLabelText("Repeat the new password"), { target: { value: "new-password-1234" } });
    fireEvent.click(screen.getByRole("button", { name: "Change password" }));
    expect(await screen.findByText("The current password is wrong.")).toBeTruthy();
  });

  it("writes the authenticator key in fours, whatever its length", () => {
    expect(inFours("UVT75ZHT2VHR53CVWW2GTSISQBWXPZ7U")).toBe("UVT7 5ZHT 2VHR 53CV WW2G TSIS QBWX PZ7U");
    expect(inFours("ABCDEFGHI")).toBe("ABCD EFGH I");
    expect(inFours("ABC")).toBe("ABC");
    expect(inFours("")).toBe("");
  });

  it("sets up the authenticator app with a QR code and shows the recovery codes once", async () => {
    let since: string | null = null;
    renderAt("/account/second-factor", {
      "GET /api/v1/account/second-factors": () => [200, { totpSince: since, recoveryCodesLeft: since === null ? 0 : 2 }],
      "POST /api/v1/account/second-factors/totp": [200, { secret: "JBSWY3DPEHPK3PXP", uri: "otpauth://totp/Aether:dev?secret=JBSWY3DPEHPK3PXP" }],
      "PUT /api/v1/account/second-factors/totp": () => {
        since = "2026-12-27T10:00:00Z";
        return [200, { codes: ["aaaa-bbbb", "cccc-dddd"] }];
      },
    });
    fireEvent.click(await screen.findByRole("button", { name: "Set up an authenticator app" }));
    expect(await screen.findByRole("img", { name: "QR code for the authenticator app" })).toBeTruthy();
    expect(screen.getByText("JBSW Y3DP EHPK 3PXP")).toBeTruthy();
    const writeText = vi.fn(() => Promise.resolve());
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    fireEvent.click(screen.getByRole("button", { name: "Copy" }));
    expect(writeText).toHaveBeenCalledWith("JBSWY3DPEHPK3PXP");
    expect(await screen.findByRole("button", { name: "Copied" })).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Code from the app"), { target: { value: "123456" } });
    fireEvent.click(screen.getByRole("button", { name: "Turn on" }));
    expect((await screen.findByText(/aaaa-bbbb/u)).textContent).toContain("cccc-dddd");
    expect(await screen.findByText("2 recovery codes left.")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "I have saved it" }));
    expect(screen.queryByText(/aaaa-bbbb/u)).toBeNull();
  });

  it("asks for the password again when a change needs a recent confirmation, then runs it", async () => {
    let confirmed = false;
    const seen = renderAt("/account/second-factor", {
      "GET /api/v1/account/second-factors": [200, { totpSince: null, recoveryCodesLeft: 0 }],
      "POST /api/v1/account/second-factors/totp": () => (confirmed ? [200, { secret: "S", uri: "otpauth://totp/x?secret=S" }] : problem(403, "confirmation-required")),
      "POST /api/v1/session/confirmation": () => {
        confirmed = true;
        return [204, null];
      },
    });
    fireEvent.click(await screen.findByRole("button", { name: "Set up an authenticator app" }));
    const dialog = await screen.findByRole("dialog", { name: "Confirm it is you" });
    fireEvent.change(within(dialog).getByLabelText("Password"), { target: { value: "dev-password-1234" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirm" }));
    expect(await screen.findByRole("img", { name: "QR code for the authenticator app" })).toBeTruthy();
    expect(seen.find((request) => request.url === "/api/v1/session/confirmation")?.body).toEqual({ password: "dev-password-1234" });
  });

  it("ends the other sessions after a confirmation that names the consequence", async () => {
    const seen = renderAt("/account/sessions", {
      "GET /api/v1/session/list": [
        200,
        {
          sessions: [
            { id: "h1", current: true, createdAt: "2026-12-27T09:00:00Z", lastActiveAt: "2026-12-27T10:00:00Z", expiresAt: "2027-01-03T09:00:00Z" },
            { id: "h2", current: false, createdAt: "2026-12-20T09:00:00Z", lastActiveAt: "2026-12-21T10:00:00Z", expiresAt: "2026-12-28T09:00:00Z" },
          ],
        },
      ],
      "DELETE /api/v1/session/others": [204, null],
    });
    expect(await screen.findByText("This browser")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Sign out everywhere else" }));
    const dialog = await screen.findByRole("dialog");
    expect(dialog.textContent).toContain("this one stays signed in");
    expect(dialog.textContent).toContain("Your agent tokens and feed addresses stop working too.");
    fireEvent.click(within(dialog).getByRole("button", { name: "Sign out everywhere else" }));
    expect(await screen.findByText("The other sessions, your agent tokens and your feed addresses have ended.")).toBeTruthy();
    expect(seen.filter((request) => request.method === "DELETE")).toHaveLength(1);
  });

  it("names each session's browser, and signs out one other browser on its own", async () => {
    const firefox = "Mozilla/5.0 (X11; Linux x86_64; rv:146.0) Gecko/20100101 Firefox/146.0";
    const phone = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36";
    let ended = false;
    const seen = renderAt("/account/sessions", {
      "GET /api/v1/session/list": () => [
        200,
        {
          sessions: [
            { id: "here", current: true, createdAt: "2026-12-27T09:00:00Z", lastActiveAt: "2026-12-27T10:00:00Z", expiresAt: "2027-01-03T09:00:00Z", userAgent: firefox },
            ...(ended ? [] : [{ id: "phone", current: false, createdAt: "2026-12-20T09:00:00Z", lastActiveAt: "2026-12-21T10:00:00Z", expiresAt: "2026-12-28T09:00:00Z", userAgent: phone }]),
            { id: "odd", current: false, createdAt: "2026-12-19T09:00:00Z", lastActiveAt: "2026-12-19T10:00:00Z", expiresAt: "2026-12-26T09:00:00Z", userAgent: "curl/8.11.1" },
          ],
        },
      ],
      "DELETE /api/v1/session/list/phone": () => {
        ended = true;
        return [204, null];
      },
    });
    const here = (await screen.findByText("Firefox on Linux")).closest("li") as HTMLElement;
    expect(here.textContent).toContain("This browser");
    expect(within(here).queryByRole("button")).toBeNull();
    expect(screen.getByText("Chrome on Android")).toBeTruthy();
    expect(screen.getByText("Another browser")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Sign out Chrome on Android" }));
    expect(await screen.findByText("Chrome on Android is signed out.")).toBeTruthy();
    await waitFor(() => expect(screen.queryByRole("button", { name: "Sign out Chrome on Android" })).toBeNull());
    expect(screen.getByRole("button", { name: "Sign out Another browser" })).toBeTruthy();
    expect(seen.filter((request) => request.method === "DELETE").map((request) => request.url)).toEqual(["/api/v1/session/list/phone"]);
  });

  it("offers a retry when the sessions cannot be loaded", async () => {
    renderAt("/account/sessions", { "GET /api/v1/session/list": problem(500, "server") });
    expect(await screen.findByText("This could not be loaded.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Try again" })).toBeTruthy();
  });

  it("creates an agent token and shows its secret once", async () => {
    const seen = renderAt("/account/agent-tokens", {
      "GET /api/v1/agent-tokens": [200, []],
      "POST /api/v1/agent-tokens": [201, { token: { id: "t1", name: "laptop" }, secret: "ap_secret_value" }],
    });
    expect(await screen.findByText("No tokens yet.")).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Name"), { target: { value: "laptop" } });
    fireEvent.click(screen.getByRole("button", { name: "Create token" }));
    expect(await screen.findByText("ap_secret_value")).toBeTruthy();
    const body = seen.find((request) => request.method === "POST")?.body as { name: string; scope: string; neverExpires: boolean };
    expect(body).toMatchObject({ name: "laptop", scope: "read", neverExpires: false });
  });

  it("sends exactly the bodies of the shared contract file, which the server's tests send too", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date(tokenContract.now));
    try {
      const seen = renderAt("/account/agent-tokens", {
        "GET /api/v1/agent-tokens": [200, []],
        "POST /api/v1/agent-tokens": [201, { token: { id: "t1", name: "laptop" }, secret: "apt_secret_value" }],
      });
      await screen.findByText("No tokens yet.");
      for (const request of tokenContract.requests) {
        fireEvent.change(screen.getByLabelText("Name"), { target: { value: request.form.name } });
        fireEvent.click(screen.getByLabelText(request.form.scope === "read" ? "Read only" : "Read and write, like you"));
        fireEvent.change(screen.getByLabelText("Valid for"), { target: { value: String(request.form.days) } });
        fireEvent.click(screen.getByRole("button", { name: "Create token" }));
        await waitFor(() => expect(seen.filter((one) => one.method === "POST")).toHaveLength(tokenContract.requests.indexOf(request) + 1));
      }
      expect(seen.filter((one) => one.method === "POST").map((one) => one.body)).toEqual(tokenContract.requests.map((request) => request.body));
    } finally {
      vi.useRealTimers();
    }
  });

  it("marks the field the server refuses, with the reason, instead of a sentence about the whole form", async () => {
    renderAt("/account/agent-tokens", {
      "GET /api/v1/agent-tokens": [200, []],
      "POST /api/v1/agent-tokens": [400, { title: "Bad Request", status: 400, detail: "The field scope does not take the value", field: "scope", allowed: ["read", "write"] }],
    });
    fireEvent.change(await screen.findByLabelText("Name"), { target: { value: "laptop" } });
    fireEvent.click(screen.getByRole("button", { name: "Create token" }));
    await waitFor(() => expect(screen.getByRole("radiogroup", { name: "What it may do" }).getAttribute("aria-invalid")).toBe("true"));
    expect(screen.getByText("Pick what the token may do.")).toBeTruthy();
    expect(screen.queryByText(/Some of this is not valid/u)).toBeNull();
  });

  it("marks the name when the server refuses it, and the lifetime with the server's longest", async () => {
    let answer: readonly [number, unknown] = [422, { title: "Unprocessable", status: 422, detail: "The name is longer than 60 characters", field: "name" }];
    renderAt("/account/agent-tokens", { "GET /api/v1/agent-tokens": [200, []], "POST /api/v1/agent-tokens": () => answer });
    fireEvent.change(await screen.findByLabelText("Name"), { target: { value: "laptop" } });
    fireEvent.click(screen.getByRole("button", { name: "Create token" }));
    await waitFor(() => expect(screen.getByLabelText("Name").getAttribute("aria-invalid")).toBe("true"));
    expect(screen.getByText("Use 1 to 60 letters, digits and spaces.")).toBeTruthy();
    answer = [422, { title: "Unprocessable", status: 422, detail: "at most 30 days", field: "expiresAt", maxLifetimeDays: 30 }];
    fireEvent.click(screen.getByRole("button", { name: "Create token" }));
    await waitFor(() => expect(screen.getByLabelText("Valid for").getAttribute("aria-invalid")).toBe("true"));
    expect(screen.getByLabelText("Name").getAttribute("aria-invalid")).toBe("false");
    expect(screen.getByText("This server lets a token live at most 30 days. Pick a shorter time.")).toBeTruthy();
  });

  it("offers only the lifetimes the server allows, and no end only where it lifted the bound", async () => {
    renderAt("/account/agent-tokens", {
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: true, agentAddress: null, agentTokenMaxLifetimeDays: 90 }],
      "GET /api/v1/agent-tokens": [200, []],
    });
    await screen.findByText("No tokens yet.");
    await waitFor(() => expect(screen.queryByRole("option", { name: "365 days" })).toBeNull());
    expect(screen.getByRole("option", { name: "90 days" })).toBeTruthy();
    expect(screen.queryByRole("option", { name: "No end" })).toBeNull();
  });

  it("shows where agents connect, and after a new token the ready command and client settings with it", async () => {
    renderAt("/account/agent-tokens", {
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: true, agentAddress: "https://proposals.example/mcp", agentTokenMaxLifetimeDays: 365 }],
      "GET /api/v1/agent-tokens": [200, []],
      "POST /api/v1/agent-tokens": [201, { token: { id: "t1", name: "laptop" }, secret: "apt_secret_value" }],
    });
    expect(await screen.findByText("https://proposals.example/mcp")).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Name"), { target: { value: "laptop" } });
    fireEvent.click(screen.getByRole("button", { name: "Create token" }));
    const command = await screen.findByLabelText("Claude Code: run this in a terminal");
    expect(command.textContent).toBe('claude mcp add --transport http aether-proposals https://proposals.example/mcp --header "Authorization: Bearer apt_secret_value"');
    const config = JSON.parse(screen.getByLabelText("Other MCP clients: add this to their server settings").textContent ?? "") as unknown;
    expect(config).toEqual({ mcpServers: { "aether-proposals": { type: "http", url: "https://proposals.example/mcp", headers: { Authorization: "Bearer apt_secret_value" } } } });
    fireEvent.click(screen.getByRole("button", { name: "I have saved it" }));
    await waitFor(() => expect(screen.queryByLabelText("Claude Code: run this in a terminal")).toBeNull());
    expect(screen.getByText("https://proposals.example/mcp")).toBeTruthy();
  });

  it("falls back to this page's own address for agents while the server has no public address", async () => {
    renderAt("/account/agent-tokens", { "GET /api/v1/agent-tokens": [200, []] });
    expect(await screen.findByText(`${window.location.origin}/mcp`)).toBeTruthy();
  });

  it("shows read tokens as reading only, as the server writes the scope", async () => {
    renderAt("/account/agent-tokens", {
      "GET /api/v1/agent-tokens": [200, [{ id: "a", name: "Reader", scope: "read", hint: "x9Qa", createdAt: LATER, expiresAt: LATER, lastUsedAt: null, revokedAt: null, live: true }]],
    });
    expect(await screen.findByText(/^reads ·/u)).toBeTruthy();
  });

  it("says when a token of that name exists", async () => {
    renderAt("/account/agent-tokens", { "GET /api/v1/agent-tokens": [200, []], "POST /api/v1/agent-tokens": problem(409, "agent-token-name-taken") });
    fireEvent.change(await screen.findByLabelText("Name"), { target: { value: "laptop" } });
    fireEvent.click(screen.getByRole("button", { name: "Create token" }));
    expect(await screen.findByText("You already have a token with this name.")).toBeTruthy();
  });

  it("says above the mail choices that this server sends no mail yet", async () => {
    renderAt("/account/notifications", {
      "GET /api/v1/notifications/settings": [200, { email: "immediate", importantImmediately: true, language: "en" }],
      "GET /api/v1/notifications/subscriptions": [200, []],
      "GET /api/v1/notifications/feed-key": [200, { active: false, createdAt: null }],
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: false, agentAddress: null, agentTokenMaxLifetimeDays: 365 }],
    });
    expect(await screen.findByText("This server sends no mail yet. Once an administrator sets up a mail server, these choices take effect.")).toBeTruthy();
    expect(await screen.findByLabelText("Once a day, as a digest")).toBeTruthy();
  });

  it("lists every readable project with its ready private feed address once the key is made, and forgets them when it is turned off", async () => {
    const made = {
      key: "k3y",
      projects: "https://proposals.example/api/v1/feeds/k3y/projects/{project}.atom",
      proposals: "https://proposals.example/api/v1/feeds/k3y/projects/{project}/proposals/{number}.atom",
      createdAt: "2026-12-28T12:00:00Z",
    };
    let active = false;
    renderAt("/account/notifications", {
      "GET /api/v1/notifications/settings": [200, { email: "immediate", importantImmediately: true, language: "en" }],
      "GET /api/v1/notifications/subscriptions": [200, []],
      "GET /api/v1/notifications/feed-key": () => [200, active ? { active: true, createdAt: made.createdAt } : { active: false, createdAt: null }],
      "POST /api/v1/notifications/feed-key": () => {
        active = true;
        return [200, made];
      },
      "DELETE /api/v1/notifications/feed-key": () => {
        active = false;
        return [204, null];
      },
      "GET /api/v1/projects": [
        200,
        {
          items: [
            { key: "xini", name: "XINI", description: null, visibility: "public", openProposals: 1, inReview: 0 },
            { key: "secret", name: "Secret Lab", description: null, visibility: "private", openProposals: 0, inReview: 0 },
          ],
          nextCursor: null,
          next: null,
        },
      ],
    });
    fireEvent.click(await screen.findByRole("button", { name: "Create feed addresses" }));
    const list = await screen.findByRole("list", { name: "Feed addresses" });
    expect(within(list).getByText("https://proposals.example/api/v1/feeds/k3y/projects/secret.atom")).toBeTruthy();
    expect(within(list).getByText("https://proposals.example/api/v1/feeds/k3y/projects/xini.atom")).toBeTruthy();
    expect(within(list).getByText("Secret Lab")).toBeTruthy();
    expect(within(list).queryByText(/[{}]/u)).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Turn off the feed" }));
    fireEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Turn off the feed" }));
    expect(await screen.findByText("The feed is off.")).toBeTruthy();
    await waitFor(() => expect(screen.queryByRole("list", { name: "Feed addresses" })).toBeNull());
    expect(window.localStorage.getItem(`aether-proposals:feed:${ADMIN.id}`)).toBeNull();
  });

  it("says where the feed addresses went when the key was made in another browser", async () => {
    window.localStorage.removeItem(`aether-proposals:feed:${ADMIN.id}`);
    renderAt("/account/notifications", {
      "GET /api/v1/notifications/settings": [200, { email: "immediate", importantImmediately: true, language: "en" }],
      "GET /api/v1/notifications/subscriptions": [200, []],
      "GET /api/v1/notifications/feed-key": [200, { active: true, createdAt: "2026-12-01T12:00:00Z" }],
    });
    expect(await screen.findByText(/were made in another browser or before you last signed out/u)).toBeTruthy();
    expect(screen.getByRole("button", { name: "New addresses" })).toBeTruthy();
  });

  it("says nothing about missing mail where mail goes out", async () => {
    renderAt("/account/notifications", {
      "GET /api/v1/notifications/settings": [200, { email: "immediate", importantImmediately: true, language: "en" }],
      "GET /api/v1/notifications/subscriptions": [200, []],
      "GET /api/v1/notifications/feed-key": [200, { active: false, createdAt: null }],
    });
    expect(await screen.findByLabelText("Once a day, as a digest")).toBeTruthy();
    expect(screen.queryByText(/sends no mail/u)).toBeNull();
  });

  it("saves how notifications arrive", async () => {
    const seen = renderAt("/account/notifications", {
      "GET /api/v1/notifications/settings": [200, { email: "immediate", importantImmediately: true, language: "en" }],
      "PUT /api/v1/notifications/settings": (body) => [200, body],
      "GET /api/v1/notifications/subscriptions": [200, []],
      "GET /api/v1/notifications/feed-key": [200, { active: false, createdAt: null }],
    });
    fireEvent.click(await screen.findByLabelText("Once a day, as a digest"));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByText("Saved.")).toBeTruthy();
    expect(seen.find((request) => request.method === "PUT")?.body).toMatchObject({ email: "daily" });
  });

  it("names each followed item by label and title, grouped by project with a sentence that sums it up", async () => {
    const own = Array.from({ length: 8 }, (_, index) => ({
      project: "glazz2d",
      projectName: "Glazz2D",
      target: "proposal",
      number: index + 1,
      label: `GLA-000${String(index + 1)}`,
      title: index === 0 ? "Pixel-snapped camera" : `Idea ${String(index + 1)}`,
      level: "all",
      origin: "authored",
    }));
    const watches = [
      ...own,
      { project: "glazz2d", projectName: "Glazz2D", target: "discussion", number: 3, label: null, title: "Release plan", level: "none", origin: "chosen" },
      { project: "xini", projectName: "XINI", target: "project", number: 0, label: null, title: null, level: "important", origin: "chosen" },
    ];
    const seen = renderAt("/account/notifications", {
      "GET /api/v1/notifications/settings": [200, { email: "immediate", importantImmediately: true, language: "en" }],
      "GET /api/v1/notifications/subscriptions": [200, watches],
      "DELETE /api/v1/notifications/subscriptions/glazz2d/proposal/1": [204, null],
      "GET /api/v1/notifications/feed-key": [200, { active: false, createdAt: null }],
    });
    const glazz = (await screen.findByRole("heading", { name: "Glazz2D" })).closest("section");
    expect(glazz).not.toBeNull();
    const block = within(glazz as HTMLElement);
    expect(block.getByText("You follow 8 proposals. All of them are your own. You muted 1.")).toBeTruthy();
    expect(block.getByText("GLA-0001")).toBeTruthy();
    expect(block.getByText("Pixel-snapped camera")).toBeTruthy();
    expect(block.getAllByText("· every post · you wrote it")).toHaveLength(6);
    expect(block.queryByText("Release plan")).toBeNull();
    fireEvent.click(block.getByRole("button", { name: "Show all 9" }));
    expect(block.getByText("Release plan")).toBeTruthy();
    expect(block.getByText("· muted")).toBeTruthy();
    expect(screen.queryByText(/glazz2d 1/)).toBeNull();
    const xini = within((screen.getByRole("heading", { name: "XINI" }).closest("section") as HTMLElement));
    expect(xini.getByText("You follow what matters in this project.")).toBeTruthy();
    expect(xini.getByText("The whole project")).toBeTruthy();
    fireEvent.click(block.getAllByRole("button", { name: "Stop following" })[0] as HTMLElement);
    await waitFor(() => expect(seen.some((request) => request.method === "DELETE")).toBe(true));
    expect(seen.find((request) => request.method === "DELETE")?.url).toBe("/api/v1/notifications/subscriptions/glazz2d/proposal/1");
  });

  it("offers a retry when the notification settings cannot be loaded", async () => {
    renderAt("/account/notifications", {
      "GET /api/v1/notifications/settings": problem(503, "server"),
      "GET /api/v1/notifications/subscriptions": [200, []],
      "GET /api/v1/notifications/feed-key": [200, { active: false, createdAt: null }],
    });
    expect(await screen.findByText("This could not be loaded.")).toBeTruthy();
  });
});

/** The instance's settings as the server reads them. */
const SETTINGS = {
  name: null,
  publicAddress: "https://proposals.example.org",
  registrationMode: "INVITATION",
  mailAvailable: true,
  secondFactorRequired: "OFF",
  securityLogRetentionDays: 90,
  agentTokenMaxLifetimeDays: 90,
  showDemo: false,
  version: 3,
};

/** An expiry far enough ahead that a link counts as open whenever the tests run. */
const LATER = "2099-01-01T00:00:00Z";

/**
 * A member account an administrator just created, without a password yet.
 *
 * @param username - the username
 * @param displayName - the display name
 * @returns the account as the administration lists it
 */
function newcomer(
  username: string,
  displayName: string,
): Omit<typeof MEMBER, "email" | "lastSignInAt"> & { readonly email: string; readonly lastSignInAt: string | null; readonly hasPassword: boolean } {
  return { ...MEMBER, id: `id-${username}`, username, displayName, email: `${username}@example.org`, hasPassword: false, lastSignInAt: null, version: 1 };
}

describe("the administration", () => {
  it("offers the demo proposal only after the administrator turns it on", async () => {
    const seen = renderAt("/admin/instance", {
      "GET /api/v1/instance-settings": [200, SETTINGS],
      "GET /api/v1/instance-settings/default-project": [200, { project: null, suggestion: null }],
      "PATCH /api/v1/instance-settings": (body) => [200, { ...SETTINGS, ...(body as object) }],
    });
    const offer = (await screen.findByLabelText(/Offer the demo proposal/u)) as HTMLInputElement;
    expect(offer.checked).toBe(false);
    fireEvent.click(offer);
    fireEvent.click(screen.getByRole("button", { name: "Save settings" }));
    expect(await screen.findByText("Saved.")).toBeTruthy();
    expect(seen.find((request) => request.method === "PATCH")?.body).toMatchObject({ showDemo: true });
  });

  it("refuses a member", async () => {
    renderAt("/admin", { "GET /api/v1/session": [200, MEMBER] });
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Only administrators see this");
  });

  it("suggests the only project as the start page and saves it only with the form's one button", async () => {
    let chosen: string | null = null;
    const seen = renderAt("/admin", {
      "GET /api/v1/instance-settings": [200, SETTINGS],
      "GET /api/v1/instance-settings/default-project": () => [
        200,
        chosen === null ? { project: null, suggestion: { key: "xini", name: "XINI" } } : { project: { key: chosen, name: "XINI" }, suggestion: null },
      ],
      "PUT /api/v1/instance-settings/default-project": (body) => {
        chosen = (body as { project: string }).project;
        return [200, { project: { key: chosen, name: "XINI" }, suggestion: null }];
      },
      "DELETE /api/v1/instance-settings/default-project": () => {
        chosen = null;
        return [204, null];
      },
    });
    const start = (await screen.findByLabelText("Start page")) as HTMLSelectElement;
    expect(screen.getByText(/XINI is the only project/u)).toBeTruthy();
    expect(start.value).toBe("");
    const save = screen.getByRole("button", { name: "Save settings" }) as HTMLButtonElement;
    expect(save.disabled).toBe(true);
    expect(screen.getAllByRole("button").map((button) => button.textContent)).not.toContain("Apply");

    fireEvent.change(start, { target: { value: "xini" } });
    expect(seen.filter((request) => request.method === "PUT")).toHaveLength(0);
    fireEvent.click(save);
    expect(await screen.findByText("Saved.")).toBeTruthy();
    expect(seen.filter((request) => request.method === "PUT")).toHaveLength(1);
    expect(seen.some((request) => request.method === "PATCH")).toBe(false);
    expect(screen.queryByText(/XINI is the only project/u)).toBeNull();

    fireEvent.change(screen.getByLabelText("Start page"), { target: { value: "" } });
    fireEvent.click(screen.getByRole("button", { name: "Save settings" }));
    await waitFor(() => expect(seen.filter((request) => request.method === "DELETE")).toHaveLength(1));
  });

  it("saves the start page and the other settings together with one click", async () => {
    const seen = renderAt("/admin/instance", {
      "GET /api/v1/instance-settings": [200, SETTINGS],
      "GET /api/v1/instance-settings/default-project": [200, { project: null, suggestion: null }],
      "PUT /api/v1/instance-settings/default-project": [200, { project: { key: "xini", name: "XINI" }, suggestion: null }],
      "PATCH /api/v1/instance-settings": (body) => [200, { ...SETTINGS, ...(body as object) }],
    });
    fireEvent.change(await screen.findByLabelText("Instance name"), { target: { value: "Studio" } });
    fireEvent.change(await screen.findByLabelText("Start page"), { target: { value: "xini" } });
    fireEvent.click(screen.getByRole("button", { name: "Save settings" }));
    expect(await screen.findByText("Saved.")).toBeTruthy();
    expect(seen.map((request) => request.method).filter((method) => method !== "GET")).toEqual(["PATCH", "PUT"]);
  });

  it("keeps the start page unsaved when the other settings are refused", async () => {
    const seen = renderAt("/admin/instance", {
      "GET /api/v1/instance-settings": [200, SETTINGS],
      "GET /api/v1/instance-settings/default-project": [200, { project: null, suggestion: null }],
      "PUT /api/v1/instance-settings/default-project": [200, { project: { key: "xini", name: "XINI" }, suggestion: null }],
      "PATCH /api/v1/instance-settings": problem(409, "version-conflict"),
    });
    fireEvent.change(await screen.findByLabelText("Instance name"), { target: { value: "Studio" } });
    fireEvent.change(await screen.findByLabelText("Start page"), { target: { value: "xini" } });
    fireEvent.click(screen.getByRole("button", { name: "Save settings" }));
    expect(await screen.findByText("Someone changed this in the meantime. Reload and try again.")).toBeTruthy();
    expect(seen.some((request) => request.method === "PUT")).toBe(false);
    expect((screen.getByLabelText("Start page") as HTMLSelectElement).value).toBe("xini");
  });

  it("does not offer registration for anyone without mail, says why and where to set mail up", async () => {
    renderAt("/admin/instance", {
      "GET /api/v1/instance-settings": [200, { ...SETTINGS, mailAvailable: false }],
      "GET /api/v1/instance-settings/default-project": [200, { project: null, suggestion: null }],
    });
    const anyone = (await screen.findByLabelText("Anybody")) as HTMLInputElement;
    expect(anyone.disabled).toBe(true);
    expect(anyone.getAttribute("aria-describedby")).not.toBeNull();
    const reason = document.getElementById(anyone.getAttribute("aria-describedby") ?? "");
    expect(reason?.textContent).toContain("Needs a mail server");
    expect(within(reason as HTMLElement).getByRole("link", { name: "Set up mail" }).getAttribute("href")).toBe("/admin/mail");
    expect((screen.getByLabelText("People with an invitation") as HTMLInputElement).disabled).toBe(false);
  });

  it("keeps registration for anyone that was open before mail went away, and still warns", async () => {
    renderAt("/admin/instance", {
      "GET /api/v1/instance-settings": [200, { ...SETTINGS, registrationMode: "OPEN", mailAvailable: false }],
      "GET /api/v1/instance-settings/default-project": [200, { project: null, suggestion: null }],
    });
    const anyone = (await screen.findByLabelText("Anybody")) as HTMLInputElement;
    expect(anyone.checked).toBe(true);
    expect(anyone.disabled).toBe(false);
    expect(screen.getByText(/Needs a mail server/)).toBeTruthy();
  });

  it("saves the instance's settings, and says when someone else changed them first", async () => {
    let calls = 0;
    const seen = renderAt("/admin/instance", {
      "GET /api/v1/instance-settings": [200, SETTINGS],
      "GET /api/v1/instance-settings/default-project": [200, { project: null, suggestion: null }],
      "PATCH /api/v1/instance-settings": (body) => {
        calls += 1;
        return calls === 1 ? problem(409, "version-conflict") : [200, { ...SETTINGS, ...(body as object) }];
      },
    });
    fireEvent.change(await screen.findByLabelText("Instance name"), { target: { value: "Studio" } });
    fireEvent.click(screen.getByLabelText("Anybody"));
    fireEvent.click(screen.getByRole("button", { name: "Save settings" }));
    expect(await screen.findByText("Someone changed this in the meantime. Reload and try again.")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Save settings" }));
    expect(await screen.findByText("Saved.")).toBeTruthy();
    expect(seen.find((request) => request.method === "PATCH")?.body).toMatchObject({ name: "Studio", registrationMode: "OPEN", agentTokenMaxLifetimeDays: 90 });
  });

  it("searches accounts and creates one with a set-up link shown once", async () => {
    const seen = renderAt("/admin/accounts", {
      "GET /api/v1/accounts": [200, { items: [ADMIN], nextCursor: null, next: null }],
      "POST /api/v1/accounts": [201, { account: newcomer("ana", "ana"), link: "https://proposals.example.org/set-up#abc", mailed: false, expiresAt: LATER }],
    });
    expect(await screen.findByText("You")).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Find an account"), { target: { value: "dev" } });
    fireEvent.click(screen.getByRole("button", { name: "Search" }));
    await waitFor(() => expect(seen.some((request) => request.url.includes("q=dev"))).toBe(true));
    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "ana" } });
    expect((screen.getByRole("button", { name: "Create account" }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(screen.getByLabelText("E-mail address"), { target: { value: "ana@example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    expect(await screen.findByText("https://proposals.example.org/set-up#abc")).toBeTruthy();
    expect(seen.find((request) => request.method === "POST")?.body).toEqual({ username: "ana", displayName: "ana", email: "ana@example.org", role: "MEMBER" });
  });

  it("keeps one set-up link per new account, named after its person, until it is used", async () => {
    let lists = 0;
    renderAt("/admin/accounts", {
      "GET /api/v1/accounts": () => {
        lists += 1;
        // The fourth list comes after Max has set his password.
        const max = { ...newcomer("max", "Max Becker"), hasPassword: lists >= 4 };
        return [200, { items: lists === 1 ? [ADMIN] : lists === 2 ? [ADMIN, max] : [ADMIN, max, newcomer("lea", "Lea Roth")], nextCursor: null, next: null }];
      },
      "POST /api/v1/accounts": (body) => {
        const { username, displayName } = body as { username: string; displayName: string };
        return [201, { account: newcomer(username, displayName), link: `https://proposals.example.org/set-up#${username}`, mailed: false, expiresAt: LATER }];
      },
    });
    for (const [username, displayName] of [
      ["max", "Max Becker"],
      ["lea", "Lea Roth"],
    ]) {
      fireEvent.change(await screen.findByLabelText("Username"), { target: { value: username } });
      fireEvent.change(screen.getByLabelText("Display name"), { target: { value: displayName } });
      fireEvent.change(screen.getByLabelText("E-mail address"), { target: { value: `${username}@example.org` } });
      fireEvent.click(screen.getByRole("button", { name: "Create account" }));
      expect(await screen.findByText(`Set-up link for ${displayName}`)).toBeTruthy();
    }
    expect(screen.getByText("Set-up link for Max Becker")).toBeTruthy();
    expect(screen.getByText("https://proposals.example.org/set-up#max")).toBeTruthy();
    expect(screen.getByText("https://proposals.example.org/set-up#lea")).toBeTruthy();
    expect(document.body.textContent).toContain("“New set-up link” in the list makes another");

    fireEvent.click(screen.getByRole("button", { name: "Search" }));
    await waitFor(() => expect(screen.queryByText("Set-up link for Max Becker")).toBeNull());
    expect(screen.getByText("Set-up link for Lea Roth")).toBeTruthy();
  });

  it("asks for the password when creating an account needs a fresh confirmation, then creates it", async () => {
    let confirmed = false;
    const seen = renderAt("/admin/accounts", {
      "GET /api/v1/accounts": [200, { items: [ADMIN], nextCursor: null, next: null }],
      "POST /api/v1/accounts": () =>
        confirmed
          ? [201, { account: newcomer("ana", "ana"), link: "https://proposals.example.org/set-up#ana", mailed: false, expiresAt: LATER }]
          : problem(403, "confirmation-required"),
      "POST /api/v1/session/confirmation": () => {
        confirmed = true;
        return [204, null];
      },
    });
    fireEvent.change(await screen.findByLabelText("Username"), { target: { value: "ana" } });
    fireEvent.change(screen.getByLabelText("E-mail address"), { target: { value: "ana@example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    const dialog = await screen.findByRole("dialog", { name: "Confirm it is you" });
    expect(document.body.textContent).not.toContain("Confirm this step first.");
    fireEvent.change(within(dialog).getByLabelText("Password"), { target: { value: "dev-password-1234" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirm" }));
    expect(await screen.findByText("Set-up link for ana")).toBeTruthy();
    expect(seen.filter((request) => request.url === "/api/v1/accounts" && request.method === "POST")).toHaveLength(2);
  });

  it("asks for the password when a new set-up link needs a fresh confirmation, then shows the link under its account", async () => {
    let confirmed = false;
    const lea = newcomer("lea", "Lea Roth");
    renderAt("/admin/accounts", {
      "GET /api/v1/accounts": [200, { items: [ADMIN, lea], nextCursor: null, next: null }],
      "POST /api/v1/accounts/lea/set-up-link": () =>
        confirmed
          ? [200, { account: lea, link: "https://proposals.example.org/set-up#again", mailed: false, expiresAt: LATER }]
          : problem(403, "confirmation-required"),
      "POST /api/v1/session/confirmation": () => {
        confirmed = true;
        return [204, null];
      },
    });
    fireEvent.click(await screen.findByRole("button", { name: "New set-up link" }));
    fireEvent.click(within(await screen.findByRole("dialog", { name: "Make a new set-up link for Lea Roth?" })).getByRole("button", { name: "Make link" }));
    const dialog = await screen.findByRole("dialog", { name: "Confirm it is you" });
    fireEvent.change(within(dialog).getByLabelText("Password"), { target: { value: "dev-password-1234" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirm" }));
    expect(await screen.findByText("https://proposals.example.org/set-up#again")).toBeTruthy();
    expect(screen.getByText("Set-up link for Lea Roth").closest("li")?.textContent).toContain("@lea");
  });

  it("asks whether it is you in words that hold for the password and for a code", async () => {
    const lea = newcomer("lea", "Lea Roth");
    renderAt("/admin/accounts", {
      "GET /api/v1/accounts": [200, { items: [ADMIN, lea], nextCursor: null, next: null }],
      "POST /api/v1/accounts/lea/set-up-link": problem(403, "confirmation-required"),
    });
    fireEvent.click(await screen.findByRole("button", { name: "New set-up link" }));
    fireEvent.click(within(await screen.findByRole("dialog", { name: "Make a new set-up link for Lea Roth?" })).getByRole("button", { name: "Make link" }));
    const dialog = await screen.findByRole("dialog", { name: "Confirm it is you" });
    const body = "This change protects your account, so it asks once more whether it is you: with your password or a code.";
    expect(dialog.textContent).toContain(body);
    fireEvent.click(within(dialog).getByRole("button", { name: "Use a code instead" }));
    expect(within(dialog).getByLabelText("Code from the authenticator app")).toBeTruthy();
    expect(dialog.textContent).toContain(body);
    expect(dialog.textContent).not.toContain("asks for your password");
  });

  it("asks for the address up front instead of calling it optional", async () => {
    renderAt("/admin/accounts", { "GET /api/v1/accounts": [200, { items: [], nextCursor: null, next: null }] });
    const email = (await screen.findByLabelText("E-mail address")) as HTMLInputElement;
    expect(email.required).toBe(true);
    expect(document.body.textContent).not.toContain("Optional");
  });

  it("says when a username is taken, at the username", async () => {
    renderAt("/admin/accounts", { "GET /api/v1/accounts": [200, { items: [], nextCursor: null, next: null }], "POST /api/v1/accounts": problem(409, "username-taken") });
    fireEvent.change(await screen.findByLabelText("Username"), { target: { value: "dev" } });
    fireEvent.change(screen.getByLabelText("E-mail address"), { target: { value: "dev@example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    await waitFor(() => expect(screen.getByLabelText("Username").getAttribute("aria-invalid")).toBe("true"));
    expect(screen.getByLabelText("Username").getAttribute("aria-describedby")).toBeTruthy();
    expect(screen.getByText("This username is taken.")).toBeTruthy();
  });

  it("marks the address when the server refuses it, not only the whole form", async () => {
    renderAt("/admin/accounts", {
      "GET /api/v1/accounts": [200, { items: [], nextCursor: null, next: null }],
      "POST /api/v1/accounts": [422, { type: "urn:aether-proposals:problem:invalid", title: "invalid", status: 422, detail: "The e-mail address \"ana@\" is invalid", field: "email", rule: "email-invalid" }],
    });
    fireEvent.change(await screen.findByLabelText("Username"), { target: { value: "ana" } });
    fireEvent.change(screen.getByLabelText("E-mail address"), { target: { value: "ana@example" } });
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    await waitFor(() => expect(screen.getByLabelText("E-mail address").getAttribute("aria-invalid")).toBe("true"));
    expect(screen.getByText("Enter an e-mail address like name@example.org; the set-up link needs one.")).toBeTruthy();
    expect(screen.queryByText(/Some of this is not valid/u)).toBeNull();
  });

  it("disables another account only after a confirmation that names the consequence", async () => {
    const other = { ...MEMBER, id: "o", username: "ana", displayName: "Ana", version: 1 };
    const seen = renderAt("/admin/accounts", {
      "GET /api/v1/accounts": [200, { items: [ADMIN, other], nextCursor: null, next: null }],
      "PATCH /api/v1/accounts/ana": [200, { ...other, state: "DISABLED", version: 2 }],
    });
    fireEvent.click(await screen.findByRole("button", { name: "Disable" }));
    const dialog = await screen.findByRole("dialog", { name: "Disable Ana?" });
    expect(dialog.textContent).toContain("signed out everywhere");
    fireEvent.click(within(dialog).getByRole("button", { name: "Disable" }));
    expect(await screen.findByRole("button", { name: "Enable" })).toBeTruthy();
    expect(seen.find((request) => request.method === "PATCH")?.body).toEqual({ state: "DISABLED", version: 1 });
  });

  it("calls an account without administration a user, so member keeps meaning a project role", async () => {
    const other = { ...MEMBER, id: "o", username: "rita", displayName: "Rita Roth", email: "rita@example.test", version: 1 };
    renderAt("/admin/accounts", { "GET /api/v1/accounts": [200, { items: [ADMIN, other], nextCursor: null, next: null }] });
    const row = (await screen.findByText("rita@example.test", { exact: false })).closest("li");
    expect(row?.textContent).toContain("rita@example.test · user");
    expect(row?.textContent).not.toMatch(/member/iu);
    expect(screen.queryByRole("button", { name: "Take back administration" })).toBeNull();
    expect(within(row as HTMLElement).getByRole("button", { name: "Make administrator" })).toBeTruthy();
  });

  it("changes an account's address in its row, and shows a taken address at the field", async () => {
    const lea = { ...MEMBER, id: "l", username: "lea", displayName: "Lea Brandt", email: "lea@exampel.test", hasPassword: true, version: 4 };
    let tries = 0;
    const seen = renderAt("/admin/accounts", {
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: false, agentAddress: null, agentTokenMaxLifetimeDays: 365 }],
      "GET /api/v1/accounts": [200, { items: [ADMIN, lea], nextCursor: null, next: null }],
      "PUT /api/v1/accounts/lea/email": (body) => {
        tries += 1;
        return tries === 1 ? [409, { type: "urn:aether-proposals:problem:email-taken", title: "Taken", status: 409, detail: "Another account has this address", field: "email" }] : [200, { ...lea, email: (body as { email: string }).email, version: 5 }];
      },
    });
    const row = (await screen.findByText("@lea")).closest("li") as HTMLElement;
    fireEvent.click(within(row).getByRole("button", { name: "Change address" }));
    const field = within(row).getByLabelText("New address for Lea Brandt");
    expect((field as HTMLInputElement).value).toBe("lea@exampel.test");
    fireEvent.change(field, { target: { value: "taken@example.test" } });
    fireEvent.click(within(row).getByRole("button", { name: "Save address" }));
    await waitFor(() => expect(field.getAttribute("aria-invalid")).toBe("true"));
    expect(row.textContent).toContain("Another account already uses this address.");
    fireEvent.change(field, { target: { value: " lea@example.test " } });
    fireEvent.click(within(row).getByRole("button", { name: "Save address" }));
    await waitFor(() => expect(within(row).queryByLabelText("New address for Lea Brandt")).toBeNull());
    expect(row.textContent).toContain("lea@example.test");
    expect(seen.filter((request) => request.method === "PUT").map((request) => request.body)).toEqual([
      { email: "taken@example.test", version: 4 },
      { email: "lea@example.test", version: 4 },
    ]);
  });

  it("hands a reset link over without mail, says so up front, and keeps it although the account has a password", async () => {
    const lea = { ...MEMBER, id: "l", username: "lea", displayName: "Lea Brandt", email: "lea@example.test", hasPassword: true, version: 1 };
    const seen = renderAt("/admin/accounts", {
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: false, agentAddress: null, agentTokenMaxLifetimeDays: 365 }],
      "GET /api/v1/accounts": [200, { items: [ADMIN, lea], nextCursor: null, next: null }],
      "POST /api/v1/accounts/lea/password-reset-link": [200, { account: lea, link: "https://proposals.example.org/reset-password#once", mailed: false, expiresAt: LATER }],
    });
    expect(await screen.findByText("This server sends no mail. Set-up and password reset links are shown to you here, to pass on yourself.")).toBeTruthy();
    fireEvent.click(await screen.findByRole("button", { name: "Reset password" }));
    const dialog = await screen.findByRole("dialog", { name: "Make a password reset link for Lea Brandt?" });
    expect(dialog.textContent).toContain("This server sends no mail");
    expect(dialog.textContent).not.toContain("lea@example.test");
    fireEvent.click(within(dialog).getByRole("button", { name: "Make link" }));
    expect(await screen.findByText("https://proposals.example.org/reset-password#once")).toBeTruthy();
    const panel = screen.getByText("Password reset link for Lea Brandt").closest("li");
    expect(panel?.textContent).toContain("@lea");
    expect(panel?.textContent).toContain("pass it on to Lea Brandt yourself");
    expect(seen.some((request) => request.url === "/api/v1/password-reset")).toBe(false);
    fireEvent.click(screen.getByRole("button", { name: "I have saved it" }));
    await waitFor(() => expect(screen.queryByText("https://proposals.example.org/reset-password#once")).toBeNull());
  });

  it("mails the reset link where mail goes out, and shows no link", async () => {
    const lea = { ...MEMBER, id: "l", username: "lea", displayName: "Lea Brandt", email: "lea@example.test", hasPassword: true, version: 1 };
    const seen = renderAt("/admin/accounts", {
      "GET /api/v1/instance": [200, { name: null, defaultProject: null, showDemo: false, mailAvailable: true, agentAddress: null, agentTokenMaxLifetimeDays: 365 }],
      "GET /api/v1/accounts": [200, { items: [ADMIN, lea], nextCursor: null, next: null }],
      "POST /api/v1/accounts/lea/password-reset-link": [200, { account: lea, link: null, mailed: true, expiresAt: LATER }],
    });
    fireEvent.click(await screen.findByRole("button", { name: "Reset password" }));
    const dialog = await screen.findByRole("dialog", { name: "Reset the password of Lea Brandt?" });
    expect(dialog.textContent).toContain("lea@example.test");
    fireEvent.click(within(dialog).getByRole("button", { name: "Send link" }));
    expect(await screen.findByText("A reset link went to lea@example.test.")).toBeTruthy();
    expect(seen.filter((request) => request.method === "POST").map((request) => request.url)).toEqual(["/api/v1/accounts/lea/password-reset-link"]);
    expect(screen.queryByText(/Password reset link for/u)).toBeNull();
    expect(screen.queryByText(/This server sends no mail/u)).toBeNull();
  });

  it("invites by mail and keeps each invitation's link, named after its address", async () => {
    const open: unknown[] = [];
    renderAt("/admin/invitations", {
      "GET /api/v1/invitations": () => [200, open],
      "POST /api/v1/invitations": (body) => {
        const { email } = body as { email: string };
        const invitation = { id: `i-${email}`, email, createdAt: "2026-12-01T00:00:00Z", expiresAt: LATER };
        open.push(invitation);
        return [201, { invitation, link: `https://proposals.example.org/register#${email}`, mailed: true }];
      },
    });
    for (const email of ["ana@example.org", "max@example.org"]) {
      fireEvent.change(await screen.findByLabelText("E-mail address"), { target: { value: email } });
      fireEvent.click(screen.getByRole("button", { name: "Send invitation" }));
      expect(await screen.findByText(`Invitation for ${email}`)).toBeTruthy();
    }
    expect(screen.getByText("https://proposals.example.org/register#ana@example.org")).toBeTruthy();
    expect(screen.getByText("https://proposals.example.org/register#max@example.org")).toBeTruthy();
  });

  it("asks for the password when an invitation needs a fresh confirmation, then sends it", async () => {
    let confirmed = false;
    renderAt("/admin/invitations", {
      "GET /api/v1/invitations": [200, []],
      "POST /api/v1/invitations": () =>
        confirmed
          ? [
              201,
              {
                invitation: { id: "i1", email: "ana@example.org", createdAt: "2026-12-01T00:00:00Z", expiresAt: LATER },
                link: "https://proposals.example.org/register#xyz",
                mailed: false,
              },
            ]
          : problem(403, "confirmation-required"),
      "POST /api/v1/session/confirmation": () => {
        confirmed = true;
        return [204, null];
      },
    });
    fireEvent.change(await screen.findByLabelText("E-mail address"), { target: { value: "ana@example.org" } });
    fireEvent.change(await screen.findByLabelText("E-mail address"), { target: { value: "ana@example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Send invitation" }));
    const dialog = await screen.findByRole("dialog", { name: "Confirm it is you" });
    expect(document.body.textContent).not.toContain("Confirm this step first.");
    fireEvent.change(within(dialog).getByLabelText("Password"), { target: { value: "dev-password-1234" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirm" }));
    expect(await screen.findByText("https://proposals.example.org/register#xyz")).toBeTruthy();
  });

  it("says invitations work while registration is closed", async () => {
    renderAt("/admin/invitations", { "GET /api/v1/invitations": [200, []] });
    expect(await screen.findByText(/also brings someone in while registration is closed/u)).toBeTruthy();
  });

  it("fills in the address a project's members section sent along", async () => {
    renderAt("/admin/invitations?email=new%40example.org", { "GET /api/v1/invitations": [200, []] });
    expect(((await screen.findByLabelText("E-mail address")) as HTMLInputElement).value).toBe("new@example.org");
  });

  it("says when an invitation needs a public address", async () => {
    renderAt("/admin/invitations", {
      "GET /api/v1/invitations": [200, []],
      "POST /api/v1/invitations": problem(409, "public-address-missing"),
      "GET /api/v1/instance-settings": [200, SETTINGS],
      "GET /api/v1/instance-settings/default-project": [200, { project: null, suggestion: null }],
    });
    fireEvent.change(await screen.findByLabelText("E-mail address"), { target: { value: "ana@example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Send invitation" }));
    expect(await screen.findByText(/public address is missing/u)).toBeTruthy();
    const link = screen.getByRole("link", { name: "Open the instance settings" });
    expect(link.getAttribute("href")).toBe("/admin");
    fireEvent.click(link);
    expect(await screen.findByLabelText("Public address")).toBeTruthy();
  });

  it("adds a sign-in provider", async () => {
    let providers: unknown[] = [];
    const seen = renderAt("/admin/providers", {
      "GET /api/v1/providers": () => [200, providers],
      "POST /api/v1/providers": (body) => {
        const made = { ...(body as object), issuer: "https://gitlab.example.org", hasClientSecret: true, redirectUri: "https://p/x", identities: 0, version: 0 };
        providers = [made];
        return [201, made];
      },
    });
    expect(await screen.findByText("No provider yet; people sign in with a password.")).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Kind"), { target: { value: "GITLAB" } });
    fireEvent.change(screen.getByLabelText("Key"), { target: { value: "gitlab" } });
    fireEvent.change(screen.getByLabelText("Label"), { target: { value: "GitLab" } });
    fireEvent.change(screen.getByLabelText("Issuer address"), { target: { value: "https://gitlab.example.org" } });
    fireEvent.change(screen.getByLabelText("Client ID"), { target: { value: "id" } });
    fireEvent.change(screen.getByLabelText("Client secret"), { target: { value: "secret" } });
    fireEvent.click(screen.getByRole("button", { name: "Add provider" }));
    expect(await screen.findByText("The provider is added.")).toBeTruthy();
    expect(seen.find((request) => request.method === "POST")?.body).toMatchObject({ key: "gitlab", preset: "GITLAB", issuer: "https://gitlab.example.org" });
  });

  it("says when the provider's fields are not valid", async () => {
    renderAt("/admin/providers", { "GET /api/v1/providers": [200, []], "POST /api/v1/providers": problem(422, "invalid") });
    fireEvent.change(await screen.findByLabelText("Key"), { target: { value: "x" } });
    fireEvent.change(screen.getByLabelText("Label"), { target: { value: "X" } });
    fireEvent.change(screen.getByLabelText("Issuer address"), { target: { value: "https://x.example.org" } });
    fireEvent.change(screen.getByLabelText("Client ID"), { target: { value: "id" } });
    fireEvent.change(screen.getByLabelText("Client secret"), { target: { value: "s" } });
    fireEvent.click(screen.getByRole("button", { name: "Add provider" }));
    expect(await screen.findByText("Some of this is not valid. Check the fields.")).toBeTruthy();
  });

  it("sends a test mail to the administrator", async () => {
    renderAt("/admin/mail", {
      "GET /api/v1/instance-settings/mail": [200, { available: true, host: "smtp.example.org", port: 587, username: "mailer", from: "p@example.org", startTls: true }],
      "POST /api/v1/instance-settings/mail/test": [202, { recipient: "dev@example.org" }],
    });
    expect(await screen.findByText("smtp.example.org:587")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Send a test mail to me" }));
    expect(await screen.findByText("A test mail went to dev@example.org.")).toBeTruthy();
  });

  it("says when no mail server is set", async () => {
    renderAt("/admin/mail", {
      "GET /api/v1/instance-settings/mail": [200, { available: false, host: null, port: null, username: null, from: null, startTls: false }],
    });
    expect(await screen.findByText(/No mail server is set/u)).toBeTruthy();
  });
});
