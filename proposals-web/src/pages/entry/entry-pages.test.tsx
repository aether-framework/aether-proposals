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

import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { createApiClient } from "@/api/client.ts";
import { jsonResponse, recordedResponses, recordedServer, type Override, type SeenRequest } from "@/api/recorded/recorded-server.ts";
import { App } from "@/app/app.tsx";
import { i18n } from "@/i18n/i18n.ts";
import { invitationTitle } from "@/pages/entry/register-pages.tsx";

/** A token of the shape the server mails. */
const TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_abcde";

/** The rules the server tells. */
const RULES = {
  usernameMinLength: 3,
  usernameMaxLength: 32,
  passwordMinLength: 12,
  passwordMaxLength: 256,
};

afterEach(() => {
  window.history.replaceState(null, "", "/");
  vi.restoreAllMocks();
});

/**
 * A problem document as the server writes it.
 *
 * @param status - the status
 * @param name - the problem's name
 * @param extra - more members, such as `detail`
 * @returns the response
 */
function problem(status: number, name: string | null, extra: Record<string, unknown> = {}): Response {
  return jsonResponse(
    status,
    {
      status,
      ...(name === null ? {} : { type: `urn:aether-proposals:problem:${name}` }),
      ...extra,
    },
    "application/problem+json",
  );
}

/**
 * The answer of a throttled request.
 *
 * @returns the response
 */
function throttled(): Response {
  return new Response(JSON.stringify({ status: 429 }), {
    status: 429,
    headers: {
      "Content-Type": "application/problem+json",
      "Retry-After": "30",
    },
  });
}

/**
 * Renders the application at an address with a signed-out session unless the override answers otherwise.
 *
 * @param path - the address, with its fragment
 * @param override - the answers that differ
 * @returns the requests seen
 */
function renderAt(path: string, override: Override = () => undefined): SeenRequest[] {
  window.history.replaceState(null, "", path);
  const server = recordedServer(recordedResponses(), (request) => {
    const answered = override(request);
    if (answered !== undefined) return answered;
    if (request.method === "GET" && request.url === "/api/v1/session") return problem(401, null);
    return undefined;
  });
  render(
    <App
      api={createApiClient({
        fetch: server.fetch,
        cookies: () => "XSRF-TOKEN=recorded",
      })}
    />,
  );
  return server.seen;
}

/**
 * Answers the registration status with a mode.
 *
 * @param value - the mode
 * @returns the override part
 */
function mode(value: "OPEN" | "INVITATION" | "CLOSED"): Override {
  return (request) =>
    request.method === "GET" && request.url === "/api/v1/registration" ? jsonResponse(200, { mode: value, mailAvailable: true, rules: RULES }) : undefined;
}

/**
 * Chains overrides; the first that answers wins.
 *
 * @param overrides - the overrides
 * @returns one override
 */
function all(...overrides: Override[]): Override {
  return (request) => {
    for (const override of overrides) {
      const answered = override(request);
      if (answered !== undefined) return answered;
    }
    return undefined;
  };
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

describe("sign-in page", () => {
  it("offers a way to reset the password and to create an account while registration is open", async () => {
    renderAt("/sign-in", mode("OPEN"));
    expect((await screen.findByRole("link", { name: "Forgot password?" })).getAttribute("href")).toBe("/forgot-password");
    expect((await screen.findByRole("link", { name: "Create an account" })).getAttribute("href")).toBe("/register");
    expect(screen.queryByRole("button", { name: /passkey/u })).toBeNull();
    expect(screen.getByLabelText("Username or e-mail").getAttribute("autocomplete")).toBe("username");
    expect(screen.getByLabelText("Password").getAttribute("autocomplete")).toBe("current-password");
  });

  it("says accounts come by invitation, and says nothing while registration is closed", async () => {
    renderAt("/sign-in", mode("INVITATION"));
    expect(await screen.findByText(/Accounts here come by invitation/u)).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Create an account" })).toBeNull();
  });

  it("drops the note about invitations on the second step, where the person already has an account", async () => {
    const step = { methods: ["totp"], username: "dev", displayName: "Dev Admin", expiresAt: "2099-01-01T00:00:00Z" };
    const seen = renderAt(
      "/sign-in",
      all(mode("INVITATION"), (request) => (request.method === "GET" && request.url === "/api/v1/session" ? jsonResponse(202, step) : undefined)),
    );
    expect(await screen.findByText(/Dev Admin/u)).toBeTruthy();
    await vi.waitFor(() => expect(seen.some((request) => request.url === "/api/v1/registration")).toBe(true));
    await new Promise((resolve) => setTimeout(resolve, 10));
    expect(screen.queryByText(/by invitation/u)).toBeNull();
  });

  it("shows no way to register while registration is closed", async () => {
    const seen = renderAt("/sign-in", mode("CLOSED"));
    await screen.findByRole("button", { name: "Sign in" });
    await vi.waitFor(() => expect(seen.some((request) => request.url === "/api/v1/registration")).toBe(true));
    expect(screen.queryByRole("link", { name: "Create an account" })).toBeNull();
    expect(screen.queryByText(/by invitation/u)).toBeNull();
  });

  it("leaves for an external provider through the server's redirect", async () => {
    const assign = vi.spyOn(window.location, "assign").mockImplementation(() => undefined);
    renderAt("/sign-in", (request) => {
      if (request.url === "/api/v1/sign-in/providers") return jsonResponse(200, [{ key: "github", label: "GitHub", type: "GITHUB" }]);
      if (request.method === "POST" && request.url === "/api/v1/sign-in/providers/github")
        return jsonResponse(200, {
          location: "https://github.example/authorize",
        });
      return undefined;
    });
    fireEvent.click(await screen.findByRole("button", { name: "Sign in with GitHub" }));
    await vi.waitFor(() => expect(assign).toHaveBeenCalledWith("https://github.example/authorize"));
  });

  it("offers the demo proposal at sign-in only where the instance offers it", async () => {
    let shown = false;
    const instance: Override = (request) =>
      request.url === "/api/v1/instance" ? jsonResponse(200, { name: null, defaultProject: null, showDemo: shown }) : undefined;
    const first = renderAt("/sign-in", instance);
    await waitFor(() => expect(first.some((request) => request.url === "/api/v1/instance")).toBe(true));
    expect(await screen.findByRole("button", { name: "Sign in" })).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Or look at the demo proposal" })).toBeNull();
    cleanup();
    shown = true;
    renderAt("/sign-in", instance);
    expect((await screen.findByRole("link", { name: "Or look at the demo proposal" })).getAttribute("href")).toBe("/demo");
  });

  it("tells what the server refused when a provider sign-in came back", async () => {
    renderAt("/sign-in?provider=github&problem=link-existing", (request) =>
      request.url === "/api/v1/sign-in/providers" ? jsonResponse(200, [{ key: "github", label: "GitHub", type: "GITHUB" }]) : undefined,
    );
    expect((await screen.findByRole("alert")).textContent).toContain("Sign in with its password, then connect GitHub under Account.");
    const login = screen.getByLabelText("Username or e-mail");
    expect(login.getAttribute("aria-invalid")).toBe("false");
  });

  it("ties a refusal to the fields it is about", async () => {
    renderAt("/sign-in", (request) => (request.method === "POST" && request.url === "/api/v1/session" ? problem(401, null) : undefined));
    await fill("Username or e-mail", "dev");
    await fill("Password", "nope");
    fireEvent.click(await screen.findByRole("button", { name: "Sign in" }));
    const alert = await screen.findByRole("alert", {}, { timeout: 2000 });
    await vi.waitFor(() => expect(alert.textContent).toBe("The username or the password is wrong."));
    expect(screen.getByLabelText("Password").getAttribute("aria-describedby")).toContain(alert.id);
  });
});

describe("registration", () => {
  it("shows the rules up front, registers and turns into the check-your-mail state", async () => {
    const seen = renderAt(
      "/register",
      all(mode("OPEN"), (request) => (request.method === "POST" && request.url === "/api/v1/registration" ? new Response(null, { status: 202 }) : undefined)),
    );
    await screen.findByLabelText("E-mail");
    expect(screen.getByText(/At least 12 characters/u)).toBeTruthy();
    expect(screen.getByText(/3 to 32 characters/u)).toBeTruthy();
    expect(screen.getByLabelText("Password").getAttribute("autocomplete")).toBe("new-password");
    await fill("E-mail", " ada@example.org ");
    await fill("Name", "");
    await fill("Username", "ada");
    await fill("Password", "a long enough phrase");
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    expect(await screen.findByRole("heading", { level: 1, name: "Check your mail" })).toBeTruthy();
    expect(screen.getByText("We sent a link to ada@example.org.")).toBeTruthy();
    expect(seen.find((request) => request.method === "POST" && request.url === "/api/v1/registration")?.body).toEqual({
      email: "ada@example.org",
      username: "ada",
      displayName: null,
      password: "a long enough phrase",
    });
    fireEvent.click(screen.getByRole("button", { name: /Wrong address/u }));
    expect(await screen.findByLabelText("E-mail")).toBeTruthy();
  });

  it("puts a taken username next to the username field", async () => {
    renderAt(
      "/register",
      all(mode("OPEN"), (request) => (request.method === "POST" && request.url === "/api/v1/registration" ? problem(409, "username-taken") : undefined)),
    );
    await fill("E-mail", "ada@example.org");
    await fill("Username", "ada");
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Create account" }));
    const message = await screen.findByText("That username is taken. Pick another one.");
    const username = screen.getByLabelText("Username");
    expect(username.getAttribute("aria-invalid")).toBe("true");
    expect(username.getAttribute("aria-describedby")).toContain(message.id);
  });

  it("shows the closed state when registration closed meanwhile", async () => {
    renderAt(
      "/register",
      all(mode("OPEN"), (request) => (request.method === "POST" && request.url === "/api/v1/registration" ? problem(403, "registration-closed") : undefined)),
    );
    await fill("E-mail", "ada@example.org");
    await fill("Username", "ada");
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Create account" }));
    expect(await screen.findByText("Registration is closed on this instance.")).toBeTruthy();
    expect(screen.queryByLabelText("E-mail")).toBeNull();
  });

  it("says how long to wait when throttled", async () => {
    renderAt(
      "/register",
      all(mode("OPEN"), (request) => (request.method === "POST" && request.url === "/api/v1/registration" ? throttled() : undefined)),
    );
    await fill("E-mail", "ada@example.org");
    await fill("Username", "ada");
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Create account" }));
    expect(await screen.findByText("Too many attempts. Try again in 30 seconds.")).toBeTruthy();
  });

  it("has no form while registration is closed or by invitation", async () => {
    renderAt("/register", mode("CLOSED"));
    expect(await screen.findByText("Registration is closed on this instance.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Create account" })).toBeNull();
  });

  it("confirms with the registration's password and signs in", async () => {
    let signedIn = false;
    const seen = renderAt(`/confirm-registration#${TOKEN}`, (request) => {
      if (request.method === "GET" && request.url === "/api/v1/session") return signedIn ? jsonResponse(200, recordedResponses().session) : problem(401, null);
      if (request.method === "POST" && request.url === "/api/v1/registration/confirmation") {
        signedIn = true;
        return jsonResponse(201, recordedResponses().session);
      }
      return undefined;
    });
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Confirm and sign in" }));
    await vi.waitFor(() => expect(window.location.pathname).toBe("/"));
    expect(seen.find((request) => request.url === "/api/v1/registration/confirmation")?.body).toEqual({
      token: TOKEN,
      password: "a long enough phrase",
      username: null,
    });
  });

  it("asks for another username when the registered one was taken meanwhile, and sends it", async () => {
    const bodies: unknown[] = [];
    renderAt(`/confirm-registration#${TOKEN}`, (request) => {
      if (request.method !== "POST" || request.url !== "/api/v1/registration/confirmation") return undefined;
      bodies.push(request.body);
      return bodies.length === 1 ? problem(409, "username-taken") : jsonResponse(201, recordedResponses().session);
    });
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Confirm and sign in" }));
    expect(await screen.findByText("Somebody took your username meanwhile. Pick another one.")).toBeTruthy();
    await fill("New username", "ada2");
    fireEvent.click(screen.getByRole("button", { name: "Confirm and sign in" }));
    await vi.waitFor(() => expect(bodies).toHaveLength(2));
    expect(bodies[1]).toEqual({
      token: TOKEN,
      password: "a long enough phrase",
      username: "ada2",
    });
  });

  it("keeps the link usable after a wrong password", async () => {
    renderAt(`/confirm-registration#${TOKEN}`, (request) =>
      request.method === "POST" && request.url === "/api/v1/registration/confirmation" ? problem(403, "wrong-password") : undefined,
    );
    await fill("Password", "not the one at all");
    fireEvent.click(await screen.findByRole("button", { name: "Confirm and sign in" }));
    expect(await screen.findByText("That is not the password you chose when you registered.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Confirm and sign in" })).toBeTruthy();
  });

  it("explains an expired link and offers to register again", async () => {
    renderAt(`/confirm-registration#${TOKEN}`, (request) =>
      request.method === "POST" && request.url === "/api/v1/registration/confirmation" ? problem(410, "link-expired") : undefined,
    );
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Confirm and sign in" }));
    expect(await screen.findByText("This link has expired.")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Register again" }).getAttribute("href")).toBe("/register");
  });

  it("explains an address without a token", async () => {
    renderAt("/confirm-registration");
    expect(await screen.findByText(/This page needs the link from the mail/u)).toBeTruthy();
  });
});

describe("invitation", () => {
  it("fills in the invited address, fixed, and creates the account", async () => {
    const seen = renderAt(`/accept-invitation#${TOKEN}`, (request) => {
      if (request.url === "/api/v1/registration/invitation")
        return jsonResponse(200, {
          email: "ada@example.org",
          expiresAt: "2099-01-01T00:00:00Z",
        });
      if (request.url === "/api/v1/registration/invitation/acceptance") return jsonResponse(201, recordedResponses().session);
      return undefined;
    });
    const email = (await screen.findByLabelText("E-mail")) as HTMLInputElement;
    expect(email.value).toBe("ada@example.org");
    expect(email.readOnly).toBe(true);
    await fill("Username", "ada");
    await fill("Name", "Ada");
    await fill("Password", "a long enough phrase");
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    await vi.waitFor(() => expect(window.location.pathname).toBe("/"));
    expect(seen.find((request) => request.url === "/api/v1/registration/invitation/acceptance")?.body).toEqual({
      token: TOKEN,
      username: "ada",
      displayName: "Ada",
      password: "a long enough phrase",
    });
  });

  it("names who invites to which server and project, and lands in the project after the account is made", async () => {
    renderAt(`/accept-invitation#${TOKEN}`, (request) => {
      if (request.url === "/api/v1/registration/invitation")
        return jsonResponse(200, {
          email: "lea@example.org",
          expiresAt: "2099-01-01T00:00:00Z",
          invitedBy: "Dana Weber",
          server: "Splat Studio",
          project: { key: "glazz2d", name: "Glazz2D", role: "reader" },
        });
      if (request.url === "/api/v1/registration/invitation/acceptance") return jsonResponse(201, recordedResponses().session);
      return undefined;
    });
    expect(await screen.findByRole("heading", { name: "Dana Weber invites you to Splat Studio (Glazz2D)" })).toBeTruthy();
    expect(screen.getByText("Pick a username and a password, and you are in, as a reader of Glazz2D.")).toBeTruthy();
    await fill("Username", "lea");
    await fill("Name", "Lea Brandt");
    await fill("Password", "a long enough phrase");
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    await vi.waitFor(() => expect(window.location.pathname).toBe("/p/glazz2d"));
  });

  it("names what it knows when the server or the inviter is not known", () => {
    const t = i18n.getFixedT("en");
    const base = { email: "lea@example.org", expiresAt: "2099-01-01T00:00:00Z", invitedBy: null, server: null, project: null };
    expect(invitationTitle(null, t)).toBe("Accept the invitation");
    expect(invitationTitle(base, t)).toBe("Accept the invitation");
    expect(invitationTitle({ ...base, invitedBy: "Dana Weber" }, t)).toBe("Dana Weber invites you");
    expect(invitationTitle({ ...base, server: "Splat Studio" }, t)).toBe("You are invited to Splat Studio");
    expect(invitationTitle({ ...base, invitedBy: "Dana Weber", project: { key: "g", name: "Glazz2D", role: "member" } }, t)).toBe(
      "Dana Weber invites you to Glazz2D",
    );
    expect(i18n.getFixedT("de")("invitation.invitesTo", { name: "Dana Weber", where: "Splat Studio (Glazz2D)" })).toBe(
      "Dana Weber lädt dich zu Splat Studio (Glazz2D) ein",
    );
  });

  it("explains a used invitation and who gives a new one", async () => {
    renderAt(`/accept-invitation#${TOKEN}`, (request) => (request.url === "/api/v1/registration/invitation" ? problem(410, "link-used") : undefined));
    expect(await screen.findByText("This link was used already.")).toBeTruthy();
    expect(screen.getByText("Ask the person who invited you for a new invitation.")).toBeTruthy();
  });
});

describe("password reset", () => {
  it("asks for a link and answers the same calm way", async () => {
    const seen = renderAt("/forgot-password", (request) => (request.url === "/api/v1/password-reset" ? new Response(null, { status: 202 }) : undefined));
    await fill("E-mail", "ada@example.org");
    fireEvent.click(await screen.findByRole("button", { name: "Send link" }));
    expect(await screen.findByText(/If an account uses this address/u)).toBeTruthy();
    expect(seen.find((request) => request.url === "/api/v1/password-reset")?.body).toEqual({ email: "ada@example.org" });
  });

  it("says how long to wait when throttled", async () => {
    renderAt("/forgot-password", (request) => (request.url === "/api/v1/password-reset" ? throttled() : undefined));
    await fill("E-mail", "ada@example.org");
    fireEvent.click(await screen.findByRole("button", { name: "Send link" }));
    expect(await screen.findByText("Too many attempts. Try again in 30 seconds.")).toBeTruthy();
  });

  it("sets the new password and leads to the sign-in", async () => {
    const seen = renderAt(`/reset-password#${TOKEN}`, (request) =>
      request.url === "/api/v1/password-reset/confirmation" ? new Response(null, { status: 204 }) : undefined,
    );
    await fill("New password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Set password" }));
    expect(await screen.findByText("Your password is set. Sign in with it now.")).toBeTruthy();
    expect(seen.find((request) => request.url === "/api/v1/password-reset/confirmation")?.body).toEqual({ token: TOKEN, password: "a long enough phrase" });
  });

  it("puts a broken password rule next to the field", async () => {
    renderAt(`/reset-password#${TOKEN}`, (request) =>
      request.url === "/api/v1/password-reset/confirmation"
        ? problem(422, "invalid-request", {
            detail: "The password is too common.",
            field: "password",
            rule: "password-common",
          })
        : undefined,
    );
    await fill("New password", "password1234");
    fireEvent.click(await screen.findByRole("button", { name: "Set password" }));
    const message = await screen.findByText("This is one of the most common passwords, so it is guessed first. Choose another one.");
    expect(screen.getByLabelText("New password").getAttribute("aria-describedby")).toContain(message.id);
  });

  it("explains an expired link and offers a new one", async () => {
    renderAt(`/reset-password#${TOKEN}`, (request) => (request.url === "/api/v1/password-reset/confirmation" ? problem(410, "link-expired") : undefined));
    await fill("New password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Set password" }));
    expect(await screen.findByText("This link has expired.")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Ask for a new link" }).getAttribute("href")).toBe("/forgot-password");
  });
});

describe("set-up link", () => {
  const settingUp = {
    ...recordedResponses().session,
    required: ["sign-in-method"],
  };

  it("spends the link, then sets the first password", async () => {
    const seen = renderAt(`/set-up-account#${TOKEN}`, (request) => {
      if (request.url === "/api/v1/sign-in/set-up-link") return jsonResponse(200, settingUp);
      if (request.url === "/api/v1/account/password") return new Response(null, { status: 204 });
      return undefined;
    });
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Set password" }));
    expect(await screen.findByText("Your account is ready. Your username is dev: you sign in with it and your new password.")).toBeTruthy();
    const order = seen.filter((request) => request.method !== "GET").map((request) => request.url);
    expect(order).toEqual(["/api/v1/sign-in/set-up-link", "/api/v1/account/password"]);
    expect(seen.find((request) => request.url === "/api/v1/account/password")?.body).toEqual({ currentPassword: null, newPassword: "a long enough phrase" });
  });

  it("never spends the link twice when the password is refused", async () => {
    let attempts = 0;
    const seen = renderAt(`/set-up-account#${TOKEN}`, (request) => {
      if (request.url === "/api/v1/sign-in/set-up-link") return jsonResponse(200, settingUp);
      if (request.url === "/api/v1/account/password") {
        attempts += 1;
        return attempts === 1
          ? problem(422, "invalid-request", {
              detail: "The password is too common.",
            })
          : new Response(null, { status: 204 });
      }
      return undefined;
    });
    await fill("Password", "password1234");
    fireEvent.click(await screen.findByRole("button", { name: "Set password" }));
    expect(await screen.findByText("The password is too common.")).toBeTruthy();
    await fill("Password", "a long enough phrase");
    fireEvent.click(screen.getByRole("button", { name: "Set password" }));
    expect(await screen.findByText("Your account is ready. Your username is dev: you sign in with it and your new password.")).toBeTruthy();
    expect(seen.filter((request) => request.url === "/api/v1/sign-in/set-up-link")).toHaveLength(1);
  });

  it("names the username before the password when the link was spent already", async () => {
    renderAt("/set-up-account", (request) => (request.url === "/api/v1/session" && request.method === "GET" ? jsonResponse(200, settingUp) : undefined));
    expect(await screen.findByText("Your username is dev. You sign in with it from now on.")).toBeTruthy();
  });

  it("explains a used set-up link and who gives a new one", async () => {
    renderAt(`/set-up-account#${TOKEN}`, (request) => (request.url === "/api/v1/sign-in/set-up-link" ? problem(410, "link-used") : undefined));
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Set password" }));
    expect(await screen.findByText("This link was used already.")).toBeTruthy();
    expect(screen.getByText("Ask your administrator for a new set-up link.")).toBeTruthy();
  });

  it("asks for a new link when the set-up waited too long", async () => {
    renderAt(`/set-up-account#${TOKEN}`, (request) => {
      if (request.url === "/api/v1/sign-in/set-up-link") return jsonResponse(200, settingUp);
      if (request.url === "/api/v1/account/password") return problem(403, "confirmation-required");
      return undefined;
    });
    await fill("Password", "a long enough phrase");
    fireEvent.click(await screen.findByRole("button", { name: "Set password" }));
    expect(await screen.findByText("That took too long. Ask your administrator for a new set-up link.")).toBeTruthy();
  });
});

describe("account menu", () => {
  it("shows the account and, for an administrator, the administration, and signs out on the same page", async () => {
    let signedIn = true;
    renderAt("/", (request) => {
      if (request.url === "/api/v1/session" && request.method === "GET") return signedIn ? jsonResponse(200, recordedResponses().session) : undefined;
      if (request.url === "/api/v1/session" && request.method === "DELETE") {
        signedIn = false;
        return new Response(null, { status: 204 });
      }
      return undefined;
    });
    const trigger = await screen.findByRole("button", {
      name: "Your account: Dev Admin",
    });
    const menu = document.getElementById(trigger.getAttribute("popovertarget") ?? "");
    expect(menu).not.toBeNull();
    const inside = within(menu as HTMLElement);
    expect(inside.getByRole("link", { name: "Account" }).getAttribute("href")).toBe("/account");
    expect(inside.getByRole("link", { name: "Administration" }).getAttribute("href")).toBe("/admin");
    fireEvent.click(inside.getByRole("button", { name: "Sign out" }));
    expect(await screen.findByRole("link", { name: "Sign in" })).toBeTruthy();
    expect(window.location.pathname).toBe("/");
  });

  it("shows no administration to a member", async () => {
    renderAt("/", (request) =>
      request.url === "/api/v1/session" && request.method === "GET" ? jsonResponse(200, { ...recordedResponses().session, role: "MEMBER" }) : undefined,
    );
    const trigger = await screen.findByRole("button", {
      name: "Your account: Dev Admin",
    });
    const inside = within(document.getElementById(trigger.getAttribute("popovertarget") ?? "") as HTMLElement);
    expect(inside.getByRole("link", { name: "Account" })).toBeTruthy();
    expect(inside.queryByRole("link", { name: "Administration" })).toBeNull();
  });

  it("shows the sign-in on the pages into an account while signed out", async () => {
    renderAt("/forgot-password");
    expect(await screen.findByRole("link", { name: "Sign in" })).toBeTruthy();
  });
});
