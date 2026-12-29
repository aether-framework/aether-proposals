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

import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import { ENTRY_PAGES, Link, matchRoute, navigate, pathOf, proposalNumberOf, useRoute, type Route } from "@/app/router.tsx";
import { tokenOf } from "@/entry/entry-api.ts";

afterEach(() => {
  window.history.replaceState(null, "", "/");
});

describe("matchRoute", () => {
  it("names every page", () => {
    expect(matchRoute("/")).toEqual({ page: "home" });
    expect(matchRoute("/demo")).toEqual({ page: "demo" });
    expect(matchRoute("/sign-in")).toEqual({ page: "sign-in", next: null });
    expect(matchRoute("/p/xini")).toEqual({ page: "project", project: "xini" });
    expect(matchRoute("/p/xini/")).toEqual({ page: "project", project: "xini" });
    expect(matchRoute("/p/xini/4")).toEqual({ page: "proposal", project: "xini", number: 4 });
    expect(matchRoute("/p/xini/XIP-0004")).toEqual({ page: "proposal", project: "xini", number: 4 });
    expect(matchRoute("/p/xini/4/history")).toEqual({ page: "proposal", project: "xini", number: 4, history: true });
    expect(matchRoute("/p/xini/XIP-0004/history")).toEqual({ page: "proposal", project: "xini", number: 4, history: true });
    expect(matchRoute("/p/xini/0/history")).toEqual({ page: "not-found", path: "/p/xini/0/history" });
    expect(matchRoute("/p/xini/4/history/x")).toEqual({ page: "not-found", path: "/p/xini/4/history/x" });
    expect(matchRoute("/new-project")).toEqual({ page: "new-project" });
    expect(matchRoute("/p/xini/settings")).toEqual({ page: "settings", project: "xini", section: "general" });
    expect(matchRoute("/p/xini/settings/flow")).toEqual({ page: "settings", project: "xini", section: "flow" });
    expect(matchRoute("/projects")).toEqual({ page: "projects" });
    expect(matchRoute("/confirm-email")).toEqual({ page: "confirm-email" });
    expect(matchRoute("/account")).toEqual({ page: "account", section: "profile" });
    expect(matchRoute("/account/sessions")).toEqual({ page: "account", section: "sessions" });
    expect(matchRoute("/admin")).toEqual({ page: "admin", section: "instance" });
    expect(matchRoute("/admin/mail/")).toEqual({ page: "admin", section: "mail" });
    expect(matchRoute("/inbox")).toEqual({ page: "inbox", all: false });
    expect(matchRoute("/inbox", "?show=all")).toEqual({ page: "inbox", all: true });
    expect(matchRoute("/p/xini/discussions/12")).toEqual({ page: "topic", project: "xini", discussion: 12 });
    expect(matchRoute("/p/xini/discussions")).toEqual({ page: "topics", project: "xini" });
    expect(matchRoute("/p/xini/discussions/new")).toEqual({ page: "new-topic", project: "xini" });
    expect(pathOf({ page: "topics", project: "xini" })).toBe("/p/xini/discussions");
    expect(pathOf({ page: "new-topic", project: "xini" })).toBe("/p/xini/discussions/new");
  });

  it("answers addresses no page has with not-found", () => {
    for (const path of ["/p", "/p/", "/p/xini/0", "/p/xini/four", "/p/xini/4/more", "/demo/x", "/p/%E0%A4%A", "/projects/x", "/confirm-email/x", "/account/nope", "/admin/accounts/x", "/p/xini/settings/nope", "/new-project/x", "/p/xini/discussions/0", "/p/xini/discussions/new/x", "/p/xini/discussions/x", "/p/xini/discussions/4/more"]) {
      expect(matchRoute(path).page, path).toBe("not-found");
    }
  });

  it("returns from a sign-in only to an address of this site", () => {
    expect(matchRoute("/sign-in", "?next=%2Fp%2Fxini%2F4")).toEqual({ page: "sign-in", next: "/p/xini/4" });
    expect(matchRoute("/sign-in", "?next=https%3A%2F%2Felsewhere.example")).toEqual({ page: "sign-in", next: null });
    expect(matchRoute("/sign-in", "?next=%2F%2Felsewhere.example")).toEqual({ page: "sign-in", next: null });
    expect(matchRoute("/sign-in", "?next=%2F%5Celsewhere.example")).toEqual({ page: "sign-in", next: null });
  });

  it("reads a page's own address back to the same page", () => {
    const routes: Route[] = [
      { page: "home" },
      { page: "demo" },
      { page: "sign-in", next: null },
      { page: "sign-in", next: "/p/a b/2?x=1" },
      { page: "project", project: "a b/c" },
      { page: "proposal", project: "xini", number: 12 },
      { page: "proposal", project: "xini", number: 12, history: true },
      { page: "new-project" },
      { page: "settings", project: "xini", section: "general" },
      { page: "settings", project: "a b", section: "exchange" },
      { page: "projects" },
      { page: "confirm-email" },
      { page: "account", section: "profile" },
      { page: "account", section: "agent-tokens" },
      { page: "admin", section: "instance" },
      { page: "admin", section: "providers" },
      { page: "inbox", all: false },
      { page: "inbox", all: true },
      { page: "topic", project: "a b", discussion: 7 },
    ];
    for (const route of routes) {
      const path = pathOf(route);
      const query = path.indexOf("?");
      expect(matchRoute(query < 0 ? path : path.slice(0, query), query < 0 ? "" : path.slice(query))).toEqual(route);
    }
  });
});

describe("proposalNumberOf", () => {
  it("reads plain and display numbers", () => {
    expect(proposalNumberOf("12")).toBe(12);
    expect(proposalNumberOf("ADR-012")).toBe(12);
    expect(proposalNumberOf("0")).toBeNull();
    expect(proposalNumberOf("-4")).toBeNull();
    expect(proposalNumberOf("4.5")).toBeNull();
  });
});

/**
 * Shows the current page's name, for the tests.
 *
 * @returns the page's name
 */
function Where() {
  const { route } = useRoute();
  return (
    <div>
      <p data-testid="page">{route.page}</p>
      <Link to="/p/xini">XINI</Link>
    </div>
  );
}

describe("useRoute and Link", () => {
  it("follows navigation, links and the back button", () => {
    render(<Where />);
    expect(screen.getByTestId("page").textContent).toBe("home");
    fireEvent.click(screen.getByRole("link", { name: "XINI" }));
    expect(window.location.pathname).toBe("/p/xini");
    expect(screen.getByTestId("page").textContent).toBe("project");
    act(() => navigate("/demo"));
    expect(screen.getByTestId("page").textContent).toBe("demo");
    act(() => {
      // What the browser does on its back button: the address changes, then popstate follows.
      window.history.replaceState(null, "", "/p/xini");
      window.dispatchEvent(new PopStateEvent("popstate"));
    });
    expect(screen.getByTestId("page").textContent).toBe("project");
  });

  it("leaves a click with a modifier key to the browser", () => {
    render(<Where />);
    const link = screen.getByRole("link", { name: "XINI" });
    // fireEvent tells whether the default action is left to the browser.
    expect(fireEvent.click(link, { ctrlKey: true })).toBe(true);
    expect(fireEvent.click(link, { button: 1 })).toBe(true);
    expect(fireEvent.click(link)).toBe(false);
    expect(screen.getByRole("link", { name: "XINI" }).getAttribute("href")).toBe("/p/xini");
  });
});

describe("pages into an account", () => {
  it("reads the addresses the server's mails link to, and what a provider sign-in came back with", () => {
    for (const page of ENTRY_PAGES) {
      expect(matchRoute(`/${page}`)).toEqual({ page });
      expect(pathOf({ page })).toBe(`/${page}`);
      expect(matchRoute(`/${page}/more`).page).toBe("not-found");
    }
    expect(matchRoute("/sign-in", "?provider=github&problem=link-existing")).toEqual({ page: "sign-in", next: null, provider: "github", problem: "link-existing" });
  });

  it("reads a mailed link's token only from a well-formed fragment", () => {
    expect(tokenOf("#AbC-_123456789")).toBe("AbC-_123456789");
    expect(tokenOf("")).toBeNull();
    expect(tokenOf("#short")).toBeNull();
    expect(tokenOf("#bad token!")).toBeNull();
  });
});
