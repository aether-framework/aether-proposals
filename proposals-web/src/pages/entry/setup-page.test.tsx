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
 * Tests of the first-run setup: a fresh server leads there, the setup sends what the person chose, signs in, and asks
 * for the first project; a server that is set up, or set up by someone else meanwhile, says so.
 *
 * @packageDocumentation
 */

import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import { ApiError, createApiClient } from "@/api/client.ts";
import { jsonResponse, recordedResponses, recordedServer, type Override, type SeenRequest } from "@/api/recorded/recorded-server.ts";
import { createSettingsClient } from "@/api/settings-client.ts";
import { App } from "@/app/app.tsx";
import { changeLanguage, i18n } from "@/i18n/i18n.ts";
import { setupRefusalOf } from "@/pages/entry/setup-page.tsx";

const RULES = { usernameMinLength: 3, usernameMaxLength: 32, passwordMinLength: 12, passwordMaxLength: 256 };

afterEach(async () => {
  window.history.replaceState(null, "", "/");
  await changeLanguage("en");
});

/**
 * A problem document.
 *
 * @param status - the status
 * @param name - the problem's name, or `null`
 * @param extra - more members
 * @returns the response
 */
function problem(status: number, name: string | null, extra: Record<string, unknown> = {}): Response {
  return jsonResponse(status, { status, ...(name === null ? {} : { type: `urn:aether-proposals:problem:${name}` }), ...extra }, "application/problem+json");
}

/** What the stand-in server knows about the setup. */
interface Fresh {
  /** Whether the setup is still needed. */
  readonly required: boolean;
  /** Whether mail reaches anybody. */
  readonly mail?: boolean;
  /** Whether the setup needs a token. */
  readonly tokenRequired?: boolean;
  /** Whether the token is one the server wrote to its log. */
  readonly tokenInLog?: boolean;
  /** The public address the server's configuration names, if any. */
  readonly publicAddress?: string;
}

/**
 * Renders the application at an address over a stand-in server that is signed out and knows the setup status.
 *
 * @param path - the address
 * @param fresh - the setup status
 * @param override - the answers that differ
 * @returns the requests seen
 */
function renderAt(path: string, fresh: Fresh, override: Override = () => undefined): SeenRequest[] {
  window.history.replaceState(null, "", path);
  let signedIn = false;
  const server = recordedServer(recordedResponses(), (request) => {
    const answered = override(request);
    if (answered !== undefined) {
      if (request.url === "/api/v1/setup" && request.method === "POST" && answered.status === 201) signedIn = true;
      return answered;
    }
    if (request.method === "GET" && request.url === "/api/v1/session") return signedIn ? jsonResponse(200, recordedResponses().session) : problem(401, null);
    if (request.method === "GET" && request.url === "/api/v1/setup")
      return jsonResponse(200, {
        required: fresh.required && !signedIn,
        tokenRequired: fresh.tokenRequired === true,
        tokenInLog: fresh.tokenInLog === true,
        publicAddress: fresh.publicAddress ?? null,
      });
    if (request.method === "GET" && request.url === "/api/v1/registration")
      return jsonResponse(200, { mode: "CLOSED", mailAvailable: fresh.mail !== false, rules: RULES });
    return undefined;
  });
  const options = { fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" };
  render(<App api={createApiClient(options)} settings={createSettingsClient(options)} />);
  return server.seen;
}

/**
 * Fills a field by its label once it is there.
 *
 * @param label - the label
 * @param value - the value
 */
async function fill(label: string, value: string): Promise<void> {
  fireEvent.change(await screen.findByLabelText(label), { target: { value } });
}

/**
 * Answers the setup with the new administrator.
 *
 * @param request - the request
 * @returns the answer, or `undefined` for any other request
 */
const created: Override = (request) => (request.url === "/api/v1/setup" && request.method === "POST" ? jsonResponse(201, recordedResponses().session) : undefined);

/** Fills the setup form with an administrator. */
async function fillAdministrator(): Promise<void> {
  await fill("Instance name", "Lovelace Labs");
  await fill("Username", "dev");
  await fill("Password", "a long enough phrase");
}

describe("first-run setup", () => {
  it("leads a stranger on a fresh server from the start page and the sign-in to the setup", async () => {
    renderAt("/", { required: true });
    expect(await screen.findByRole("heading", { name: "Set up this instance" })).toBeTruthy();
    expect(window.location.pathname).toBe("/setup");
  });

  it("leads from the sign-in too, since no account exists to sign in with", async () => {
    renderAt("/sign-in", { required: true });
    expect(await screen.findByRole("heading", { name: "Set up this instance" })).toBeTruthy();
    expect(window.location.pathname).toBe("/setup");
  });

  it("leaves the start page alone on a server that is set up", async () => {
    const seen = renderAt("/", { required: false });
    await waitFor(() => expect(seen.some((request) => request.url === "/api/v1/setup")).toBe(true));
    expect(window.location.pathname).toBe("/");
  });

  it("sends the name, the administrator and the chosen registration mode, then asks for the first project", async () => {
    const seen = renderAt("/setup", { required: true }, created);
    await fillAdministrator();
    await fill("E-mail", "dev@example.org");
    fireEvent.click(screen.getByRole("radio", { name: /People with an invitation/u }));
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    expect(await screen.findByRole("heading", { name: "Your first project" })).toBeTruthy();
    expect(screen.getByText("You are signed in as dev. What should people write proposals for?")).toBeTruthy();
    expect(seen.find((request) => request.url === "/api/v1/setup" && request.method === "POST")?.body).toEqual({
      instanceName: "Lovelace Labs",
      displayName: null,
      username: "dev",
      email: "dev@example.org",
      password: "a long enough phrase",
      registrationMode: "INVITATION",
      token: null,
      publicAddress: window.location.origin,
    });
  });

  it("asks for the public address, filled in from this page, so the first invitation has links that work", async () => {
    const seen = renderAt("/setup", { required: true }, created);
    const address = (await screen.findByLabelText("Public address")) as HTMLInputElement;
    expect(address.value).toBe(window.location.origin);
    expect(address.required).toBe(true);
    await fillAdministrator();
    fireEvent.change(address, { target: { value: "https://proposals.example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    expect(await screen.findByRole("heading", { name: "Your first project" })).toBeTruthy();
    expect(seen.find((request) => request.url === "/api/v1/setup" && request.method === "POST")?.body).toMatchObject({
      publicAddress: "https://proposals.example.org",
    });
  });

  it("does not ask for the public address when the server's configuration names one, and sends none", async () => {
    const seen = renderAt("/setup", { required: true, publicAddress: "https://proposals.example.org" }, created);
    await fillAdministrator();
    expect(screen.queryByLabelText("Public address")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    expect(await screen.findByRole("heading", { name: "Your first project" })).toBeTruthy();
    expect(seen.find((request) => request.url === "/api/v1/setup" && request.method === "POST")?.body).toMatchObject({ publicAddress: null });
  });

  it("marks a refused public address at its field, not at the e-mail", async () => {
    const detail = '"ftp://example.org" is no public address; it looks like https://proposals.example.org';
    renderAt("/setup", { required: true }, (request) =>
      request.url === "/api/v1/setup" && request.method === "POST" ? problem(422, "invalid", { detail, field: "publicAddress", rule: "public-address-invalid" }) : undefined,
    );
    await fillAdministrator();
    await fill("Public address", "ftp://example.org");
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    await waitFor(() => expect(screen.getByLabelText("Public address").getAttribute("aria-invalid")).toBe("true"));
    expect(screen.getByLabelText("E-mail").getAttribute("aria-invalid")).toBe("false");
  });

  it("starts the first project from its name and lands in it", async () => {
    const seen = renderAt("/setup", { required: true }, (request) => {
      if (request.url === "/api/v1/projects" && request.method === "POST") return jsonResponse(201, { key: "glazz2d" });
      return created(request);
    });
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    await fill("Project name", "Glazz2D");
    fireEvent.click(screen.getByRole("button", { name: "Start the project" }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/glazz2d"));
    expect(seen.find((request) => request.url === "/api/v1/projects" && request.method === "POST")?.body).toMatchObject({
      key: "glazz2d",
      name: "Glazz2D",
      visibility: "private",
      numberPrefix: "GLA",
      preset: "reviewed",
    });
  });

  it("keeps \u201cStart the project\u201d reachable while the name is empty and says what is missing", async () => {
    const seen = renderAt("/setup", { required: true }, created);
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    const start = await screen.findByRole("button", { name: "Start the project" });
    // A disabled button would drop out of the Tab order and tell a keyboard or screen reader user nothing.
    expect(start.hasAttribute("disabled")).toBe(false);
    expect(start.getAttribute("aria-disabled")).toBe("true");
    expect(document.getElementById(start.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Name the project first");
    fireEvent.click(start);
    expect(document.activeElement).toBe(screen.getByLabelText("Project name"));
    expect(seen.some((request) => request.url === "/api/v1/projects" && request.method === "POST")).toBe(false);
    await fill("Project name", "Glazz2D");
    expect(start.getAttribute("aria-disabled")).toBe("false");
    expect(start.hasAttribute("aria-describedby")).toBe(false);
  });

  it("lets the first project wait and keeps a project refusal on the step", async () => {
    renderAt("/setup", { required: true }, (request) => {
      if (request.url === "/api/v1/projects" && request.method === "POST") return problem(409, "project-key-taken", { detail: "The project key glazz2d is taken; choose another" });
      return created(request);
    });
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    await fill("Project name", "Glazz2D");
    fireEvent.click(screen.getByRole("button", { name: "Start the project" }));
    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(screen.getByRole("heading", { name: "Your first project" })).toBeTruthy();
    expect(screen.getByRole("link", { name: "Not now" }).getAttribute("href")).toBe("/projects");
  });

  it("marks a taken username at its field and keeps the form", async () => {
    renderAt("/setup", { required: true }, (request) => (request.url === "/api/v1/setup" && request.method === "POST" ? problem(409, "username-taken") : undefined));
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    expect(await screen.findByText("That username is taken. Pick another one.")).toBeTruthy();
    expect((screen.getByLabelText("Username") as HTMLInputElement).getAttribute("aria-invalid")).toBe("true");
  });

  it("says the username rule the server checks, turns capitals lower-case as typed and sends them so", async () => {
    const seen = renderAt("/setup", { required: true }, created);
    const field = (await screen.findByLabelText("Username")) as HTMLInputElement;
    const rule = "3 to 32 characters: lower-case letters, digits, dots, dashes and underscores, starting with a letter or digit.";
    expect(document.getElementById(field.getAttribute("aria-describedby") ?? "")?.textContent).toBe(rule);
    await fillAdministrator();
    fireEvent.change(field, { target: { value: "Ada.Lovelace" } });
    expect(field.value).toBe("ada.lovelace");
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    expect(await screen.findByRole("heading", { name: "Your first project" })).toBeTruthy();
    expect(seen.find((request) => request.url === "/api/v1/setup" && request.method === "POST")?.body).toMatchObject({ username: "ada.lovelace" });
  });

  it("answers a refused username with the same rule at its field, not with the server's English", async () => {
    renderAt("/setup", { required: true }, (request) =>
      request.url === "/api/v1/setup" && request.method === "POST"
        ? problem(422, "invalid-request", { detail: "The username \"-x\" is invalid; use 3 to 32 lower-case letters", field: "username", rule: "username-invalid", min: 3, max: 32 })
        : undefined,
    );
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    const field = screen.getByLabelText("Username");
    await waitFor(() => expect(field.getAttribute("aria-invalid")).toBe("true"));
    expect(screen.getAllByText(/starting with a letter or digit/u)).toHaveLength(2);
    expect(screen.queryByText(/is invalid/u)).toBeNull();
  });

  it("keeps a password that is the username at the password, not at the username", async () => {
    renderAt("/setup", { required: true }, (request) =>
      request.url === "/api/v1/setup" && request.method === "POST"
        ? problem(422, "invalid-request", { detail: "The password is the username; choose another one", field: "password", rule: "password-is-username" })
        : undefined,
    );
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    expect(await screen.findByText("The password can't be the username. Choose another one.")).toBeTruthy();
    expect(screen.getByLabelText("Password").getAttribute("aria-invalid")).toBe("true");
    expect(screen.getByLabelText("Username").getAttribute("aria-invalid")).toBe("false");
  });

  it("puts a refusal at the field the server names and says it in German, never in the server's English", async () => {
    await changeLanguage("de");
    const short = new ApiError({ kind: "invalid", status: 422, detail: "The password needs at least 12 characters", properties: { field: "password", rule: "password-too-short", min: 12 } });
    expect(setupRefusalOf(short, i18n.t, RULES)).toEqual({ fields: { password: "Ein Passwort braucht mindestens 12 Zeichen." }, form: null });
    const address = new ApiError({ kind: "invalid", status: 422, detail: "\"ftp://x\" is no public address", properties: { field: "publicAddress", rule: "public-address-invalid" } });
    expect(setupRefusalOf(address, i18n.t, RULES).fields).toEqual({ publicAddress: "Das ist keine Adresse. Eine sieht aus wie https://proposals.example.org." });
    const unnamed = new ApiError({ kind: "invalid", status: 422, detail: "Something the page has no words for" });
    expect(setupRefusalOf(unnamed, i18n.t, RULES)).toEqual({ fields: {}, form: "Etwas davon ist ungültig. Prüf die Felder." });
  });

  it("says the server is set up when someone else finished the setup first", async () => {
    renderAt("/setup", { required: true }, (request) => (request.url === "/api/v1/setup" && request.method === "POST" ? problem(409, "setup-done") : undefined));
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    expect(await screen.findByRole("heading", { name: "This instance is set up" })).toBeTruthy();
    expect(screen.getByRole("link", { name: "Sign in" }).getAttribute("href")).toBe("/sign-in");
  });

  it("shows a set-up server's setup page as locked", async () => {
    renderAt("/setup", { required: false });
    expect(await screen.findByRole("heading", { name: "This instance is set up" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Create my account" })).toBeNull();
  });

  it("sends someone who is signed in already to the start page, not to the sign-in", async () => {
    renderAt("/setup", { required: false }, (request) => (request.method === "GET" && request.url === "/api/v1/session" ? jsonResponse(200, recordedResponses().session) : undefined));
    expect(await screen.findByRole("link", { name: "To the start page" })).toBeTruthy();
    expect(screen.getByRole("link", { name: "To the start page" }).getAttribute("href")).toBe("/");
    expect(screen.queryByText(/Sign in with your account/u)).toBeNull();
  });

  it("keeps the first project's step for the administrator after a reload while the server has no project", async () => {
    renderAt("/setup", { required: false }, (request) => {
      if (request.method === "GET" && request.url === "/api/v1/session") return jsonResponse(200, recordedResponses().session);
      if (request.method === "GET" && request.url.startsWith("/api/v1/projects?")) return jsonResponse(200, { items: [], nextCursor: null, next: null, mayCreateProject: true });
      return undefined;
    });
    expect(await screen.findByRole("heading", { name: "Your first project" })).toBeTruthy();
    expect(screen.getByLabelText("Project name")).toBeTruthy();
  });

  it("offers open registration only when the server can send mail, and says why", async () => {
    renderAt("/setup", { required: true, mail: false });
    const open = await screen.findByRole("radio", { name: /Anybody/u });
    expect((open as HTMLInputElement).disabled).toBe(true);
    expect(screen.getByText(/Needs a mail server/u)).toBeTruthy();
    expect((screen.getByRole("radio", { name: /People with an invitation/u }) as HTMLInputElement).disabled).toBe(false);
    expect((screen.getByRole("radio", { name: /Only the administrators/u }) as HTMLInputElement).checked).toBe(true);
  });

  it("asks for the setup token when the server has one and marks a wrong one", async () => {
    renderAt("/setup", { required: true, tokenRequired: true }, (request) => (request.url === "/api/v1/setup" && request.method === "POST" ? problem(403, null) : undefined));
    await fill("Setup token", "wrong");
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    expect(await screen.findByText("This token is not the one the server was started with.")).toBeTruthy();
  });

  it("brings a refused token into view, focuses its field and announces the refusal", async () => {
    renderAt("/setup", { required: true, tokenRequired: true }, (request) => (request.url === "/api/v1/setup" && request.method === "POST" ? problem(403, null) : undefined));
    await fill("Setup token", "wrong");
    await fillAdministrator();
    fireEvent.click(screen.getByRole("button", { name: "Create my account" }));
    await waitFor(() =>
      expect(screen.getAllByRole("alert").map((alert) => alert.textContent)).toContain("This token is not the one the server was started with."),
    );
    await waitFor(() => expect(document.activeElement).toBe(screen.getByLabelText("Setup token")));
  });

  it("tells where the token is when the server drew it and wrote it to its log", async () => {
    renderAt("/setup", { required: true, tokenRequired: true, tokenInLog: true });
    expect(await screen.findByText(/wrote a token to its log at start/u)).toBeTruthy();
    expect(screen.getByText(/the service's logs in Portainer/u)).toBeTruthy();
    expect(screen.queryByText(/compose file, its Portainer stack/u)).toBeNull();
  });

  it("tells where the configured token is set, in words an operator finds it by", async () => {
    renderAt("/setup", { required: true, tokenRequired: true, tokenInLog: false });
    expect(await screen.findByText("It is set as PROPOSALS_SETUP_TOKEN in the server's compose file, its Portainer stack or its environment.")).toBeTruthy();
    expect(screen.queryByText(/wrote a token to its log/u)).toBeNull();
  });
});
