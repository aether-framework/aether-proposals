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

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import { createApiClient } from "@/api/client.ts";
import { hitOf, jsonResponse, recordedResponses, recordedServer, type Override, type Recorded } from "@/api/recorded/recorded-server.ts";
import { App } from "@/app/app.tsx";
import { navigate } from "@/app/router.tsx";
import "@/i18n/i18n.ts";

afterEach(() => {
  window.history.replaceState(null, "", "/");
});

/**
 * Renders the application at an address, over recorded responses.
 *
 * @param path - the address
 * @param override - answers some requests differently
 * @returns the requests the stand-in saw
 */
function renderAt(path: string, override?: Override) {
  window.history.replaceState(null, "", path);
  const server = recordedServer(recordedResponses(), override);
  render(<App api={createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" })} />);
  return server.seen;
}

/**
 * Answers the session as signed out.
 *
 * @param request - the request
 * @returns the answer, or `undefined` for any other request
 */
const signedOut: Override = (request) =>
  request.method === "GET" && request.url === "/api/v1/session" ? jsonResponse(401, { status: 401 }, "application/problem+json") : undefined;

describe("App", () => {
  it("opens the demo proposal, named in the page's only top-level heading, without asking a server", async () => {
    const seen = renderAt("/demo");
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Attributes");
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    expect(seen).toEqual([]);
  });

  it("lists the projects on the start page, each with what waits in it, leading to its proposals", async () => {
    renderAt("/", signedOut);
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Aether Proposals");
    const link = await screen.findByRole("link", { name: /XINI/u });
    expect(link.textContent).toContain("2 in review");
    expect(link.textContent).toContain("A configuration language.");
    expect(screen.getByText("Private projects you belong to show here once you sign in.")).toBeTruthy();
    fireEvent.click(link);
    expect(window.location.pathname).toBe("/p/xini");
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("XINI");
  });

  it("offers a retry when the list of projects fails", async () => {
    renderAt("/", (request) =>
      request.url.startsWith("/api/v1/projects") && !request.url.startsWith("/api/v1/projects/")
        ? jsonResponse(500, { status: 500 }, "application/problem+json")
        : undefined,
    );
    expect((await screen.findByRole("alert")).textContent).toBe("The projects could not be loaded.");
    expect(screen.getByRole("button", { name: "Try again" })).toBeTruthy();
  });

  it("lists a project's proposals with state and number; a click shows one in the preview, a second opens it", async () => {
    const data = recordedResponses();
    const attributes = { ...data.list.items[2], number: 4, displayNumber: "XIP-0004", title: "Attributes" };
    const hits = [...data.list.items, attributes].map((item) => hitOf(item as Recorded["list"]["items"][number]));
    renderAt("/p/xini", (request) =>
      request.url.startsWith("/api/v1/projects/xini/proposals/search?") ? jsonResponse(200, { items: hits, total: hits.length, nextCursor: null, understood: [] }) : undefined,
    );
    const list = await screen.findByRole("list", { name: "Results" });
    const rows = within(list).getAllByRole("link");
    expect(rows.length).toBe(data.list.items.length + 1);
    expect(rows[0]?.getAttribute("href")).toBe("/p/xini/43");
    expect(rows[0]?.textContent).toContain("XIP-0043");
    expect(rows[0]?.textContent).toContain("Draft");
    fireEvent.click(within(list).getByRole("link", { name: /XIP-0004/u }));
    const preview = screen.getByRole("complementary", { name: "Preview" });
    expect(within(preview).getByRole("heading", { level: 2 }).textContent).toBe("Attributes");
    expect(window.location.pathname).toBe("/p/xini");
    fireEvent.click(within(list).getByRole("link", { name: /XIP-0004/u }));
    expect((await screen.findByRole("heading", { level: 1, name: "Attributes" })).textContent).toBe("Attributes");
  });

  it("reads the next page of the results from the cursor and keeps what it shows when that fails", async () => {
    const data = recordedResponses();
    const [first, ...rest] = data.list.items.map((item) => hitOf(item));
    const total = data.list.items.length;
    let next = 0;
    const seen = renderAt("/p/xini", (request) => {
      if (!request.url.startsWith("/api/v1/projects/xini/proposals/search?")) return undefined;
      if (!request.url.includes("cursor=")) return jsonResponse(200, { items: [first], total, nextCursor: "c1", understood: [] });
      next += 1;
      return next === 1
        ? jsonResponse(503, { status: 503 }, "application/problem+json")
        : jsonResponse(200, { items: rest, total, nextCursor: null, understood: [] });
    });
    await screen.findByText(`1 of ${String(total)} shown · a word or a filter narrows it faster`);
    fireEvent.click(screen.getByRole("button", { name: "Show more" }));
    expect(await screen.findByText("The next proposals could not be loaded.")).toBeTruthy();
    expect(within(screen.getByRole("list", { name: "Results" })).getAllByRole("link")).toHaveLength(1);
    fireEvent.click(screen.getByRole("button", { name: "Show more" }));
    expect(await screen.findByText(`All ${String(total)} proposals`)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Show more" })).toBeNull();
    expect(seen.filter((request) => request.url.includes("cursor=c1"))).toHaveLength(2);
  });

  it("names a project it cannot find", async () => {
    renderAt("/p/nope", (request) => (request.url.startsWith("/api/v1/projects/nope") ? jsonResponse(404, { status: 404 }, "application/problem+json") : undefined));
    expect((await screen.findByRole("alert")).textContent).toBe("There is no project nope, or it is visible only after signing in.");
  });

  it("signs in with the password and the authenticator code, then returns to where the person was", async () => {
    const data = recordedResponses();
    let stage: "out" | "second" | "in" = "out";
    const step = { methods: ["totp"], username: "dev", displayName: "Dev Admin", expiresAt: "2099-01-01T00:00:00Z" };
    const seen = renderAt("/p/xini", (request) => {
      if (request.url === "/api/v1/session" && request.method === "GET") {
        return stage === "in" ? jsonResponse(200, data.session) : stage === "second" ? jsonResponse(202, step) : jsonResponse(401, { status: 401 });
      }
      if (request.url === "/api/v1/session" && request.method === "POST") {
        stage = "second";
        return jsonResponse(202, step);
      }
      if (request.url === "/api/v1/session/totp") {
        if ((request.body as { code: string }).code !== "123456") return jsonResponse(401, { status: 401 }, "application/problem+json");
        stage = "in";
        return jsonResponse(200, data.session);
      }
      return undefined;
    });
    fireEvent.click(await screen.findByRole("link", { name: "Sign in" }));
    expect(window.location.search).toBe("?next=%2Fp%2Fxini");
    expect(screen.queryByRole("button", { name: /passkey/u })).toBeNull();
    fireEvent.change(screen.getByLabelText("Username or e-mail"), { target: { value: "dev" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "dev-password-1234" } });
    fireEvent.click(screen.getByRole("button", { name: "Sign in" }));
    const code = await screen.findByLabelText("Code from your authenticator app");
    fireEvent.change(code, { target: { value: "000 000" } });
    fireEvent.click(screen.getByRole("button", { name: "Confirm" }));
    expect((await screen.findByRole("alert")).textContent).toBe("That code is not right.");
    fireEvent.change(screen.getByLabelText("Code from your authenticator app"), { target: { value: "123 456" } });
    fireEvent.click(screen.getByRole("button", { name: "Confirm" }));
    expect(await screen.findByRole("heading", { level: 1, name: "XINI" })).toBeTruthy();
    expect(window.location.pathname).toBe("/p/xini");
    expect(await screen.findByRole("button", { name: "Your account: Dev Admin" })).toBeTruthy();
    expect(seen.find((request) => request.url === "/api/v1/session" && request.method === "POST")?.body).toEqual({ login: "dev", password: "dev-password-1234" });
  });

  it("says how long to wait after too many attempts and that a wrong password is wrong", async () => {
    let attempts = 0;
    renderAt("/sign-in", (request) => {
      if (request.method === "POST" && request.url === "/api/v1/session") {
        attempts += 1;
        return attempts === 1
          ? jsonResponse(401, { status: 401 }, "application/problem+json")
          : new Response(JSON.stringify({ status: 429 }), { status: 429, headers: { "Content-Type": "application/problem+json", "Retry-After": "42" } });
      }
      return signedOut(request);
    });
    const submit = await screen.findByRole("button", { name: "Sign in" });
    fireEvent.change(screen.getByLabelText("Username or e-mail"), { target: { value: "dev" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "wrong" } });
    fireEvent.click(submit);
    expect((await screen.findByRole("alert", {}, { timeout: 2000 })).textContent).toBe("The username or the password is wrong.");
    expect(screen.getByLabelText("Password").getAttribute("aria-invalid")).toBe("true");
    fireEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect(await screen.findByText("Too many attempts. Try again in 42 seconds.")).toBeTruthy();
  });

  it("offers to create an account beside the sign-in while anyone may register, and only then", async () => {
    const registration = (mode: string): Override => (request) =>
      signedOut(request) ??
      (request.method === "GET" && request.url === "/api/v1/registration"
        ? jsonResponse(200, { mode, mailAvailable: true, rules: { usernameMinLength: 3, usernameMaxLength: 32, passwordMinLength: 12, passwordMaxLength: 256 } })
        : undefined);
    renderAt("/projects", registration("OPEN"));
    const create = await screen.findByRole("link", { name: "Create an account" });
    expect(create.getAttribute("href")).toBe("/register");
    expect(screen.getByRole("link", { name: "Sign in" })).toBeTruthy();
    cleanup();

    const seen = renderAt("/projects", registration("INVITATION"));
    expect(await screen.findByRole("link", { name: "Sign in" })).toBeTruthy();
    await waitFor(() => expect(seen.some((request) => request.url === "/api/v1/registration")).toBe(true));
    await act(async () => {
      await Promise.resolve();
    });
    expect(screen.queryByRole("link", { name: "Create an account" })).toBeNull();
  });

  it("never sends the person off the site after signing in", () => {
    renderAt("/sign-in?next=%2F%2Fevil.example");
    expect(screen.queryByText("evil")).toBeNull();
    act(() => navigate("/nowhere/at/all"));
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe("There is no page at this address.");
  });

  it("signs out from a proposal and shows it again as a signed-out reader", async () => {
    let signedIn = true;
    renderAt("/p/xini/XIP-0004", (request) => {
      if (request.url === "/api/v1/session" && request.method === "DELETE") {
        signedIn = false;
        return new Response(null, { status: 204 });
      }
      return signedIn ? undefined : signedOut(request);
    });
    await screen.findByRole("heading", { level: 1, name: "Attributes" });
    expect(screen.getByRole("textbox", { name: "Your reply" })).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Account and display: Dev Admin" }));
    expect(screen.getByRole("link", { name: "Account" }).getAttribute("href")).toBe("/account");
    expect(screen.getByRole("link", { name: "Administration" }).getAttribute("href")).toBe("/admin");
    fireEvent.click(await screen.findByRole("button", { name: "Sign out" }));
    expect(await screen.findByText("Sign in to reply.")).toBeTruthy();
    expect(screen.queryByRole("textbox", { name: "Your reply" })).toBeNull();
  });
});
