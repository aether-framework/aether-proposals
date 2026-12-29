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
 * The application's router: which page an address shows, and links that change the address without a reload.
 *
 * @packageDocumentation
 */

import { useCallback, useSyncExternalStore, type AnchorHTMLAttributes, type MouseEvent, type ReactElement } from "react";

/** The sections of a project's settings, in the order of their list. */
export const SETTINGS_SECTIONS = ["general", "members", "deciders", "sections", "fields", "flow", "decisions", "groups", "exchange"] as const;

/** A section of a project's settings. */
export type SettingsSection = (typeof SETTINGS_SECTIONS)[number];

/**
 * The pages that lead into an account; each has its own address without parameters, and the token of a mailed link
 * follows `#`.
 */
export const ENTRY_PAGES = ["register", "confirm-registration", "accept-invitation", "forgot-password", "reset-password", "set-up-account", "setup"] as const;

/** One of the {@link ENTRY_PAGES}. */
export type EntryPage = (typeof ENTRY_PAGES)[number];

/**
 * A page of the application and what its address names.
 *
 * - `home`: the start page; it opens the instance's default project when there is one the visitor may read.
 * - `projects`: the list of every project, whatever the default.
 * - `account`: the signed-in person's own settings, at one section.
 * - `admin`: the instance's administration, at one section.
 * - `demo`: the demo proposal, without a server.
 * - `sign-in`: the sign-in, with the address to return to afterwards and what the server said about a provider sign-in.
 * - one of the {@link ENTRY_PAGES}: registering, confirming, accepting an invitation, resetting a password, setting up.
 * - `project`: a project's proposals.
 * - `proposal`: one proposal, by its number, opened on its history when the address ends in `/history`.
 * - `new-project`: the form that creates a project.
 * - `settings`: a project's settings, by section.
 * - `new-proposal`: the editor for a new proposal in a project.
 * - `edit-proposal`: the editor for the shared draft of a proposal.
 * - `topics`: a project's general topics, the discussions that belong to no proposal.
 * - `new-topic`: the form that opens a general topic in a project.
 * - `topic`: a general topic of a project, by its discussion number.
 * - `confirm-email`: confirms a new e-mail address from the link mailed to it (the token is after `#`).
 * - `inbox`: what happened in what the person follows, the unread entries or all of them.
 * - `not-found`: an address no page answers.
 */
export type Route =
  | { readonly page: "home" }
  | { readonly page: "projects" }
  | { readonly page: "account"; readonly section: AccountSection }
  | { readonly page: "admin"; readonly section: AdminSection }
  | { readonly page: "confirm-email" }
  | { readonly page: "demo" }
  | {
      readonly page: "sign-in";
      readonly next: string | null;
      /** The external provider the server sent the browser back from, if any. */
      readonly provider?: string;
      /** Why the provider sign-in was refused, as the server names it, if it was. */
      readonly problem?: string;
    }
  | { readonly page: EntryPage }
  | { readonly page: "project"; readonly project: string }
  | {
      readonly page: "proposal";
      readonly project: string;
      readonly number: number;
      /** Whether the page opens on the proposal's history. */
      readonly history?: true;
    }
  | { readonly page: "new-project" }
  | { readonly page: "settings"; readonly project: string; readonly section: SettingsSection }
  | { readonly page: "new-proposal"; readonly project: string }
  | { readonly page: "edit-proposal"; readonly project: string; readonly number: number }
  | { readonly page: "topics"; readonly project: string }
  | { readonly page: "new-topic"; readonly project: string }
  | { readonly page: "topic"; readonly project: string; readonly discussion: number }
  | { readonly page: "inbox"; readonly all: boolean }
  | { readonly page: "not-found"; readonly path: string };

/** The sections of the account page, in the order of its navigation. */
export const ACCOUNT_SECTIONS = ["profile", "password", "second-factor", "sessions", "agent-tokens", "notifications"] as const;

/** A section of the account page. */
export type AccountSection = (typeof ACCOUNT_SECTIONS)[number];

/** The sections of the administration, in the order of its navigation. */
export const ADMIN_SECTIONS = ["instance", "accounts", "invitations", "providers", "mail"] as const;

/** A section of the administration. */
export type AdminSection = (typeof ADMIN_SECTIONS)[number];

/**
 * Finds the section a segment names among the known ones.
 *
 * @param known - the sections, the first being the one an address without a section shows
 * @param segment - the segment, or `undefined` when the address names none
 * @returns the section, or `null` when the segment names none of them
 */
function sectionOf<T extends string>(known: readonly T[], segment: string | undefined): T | null {
  if (segment === undefined) return known[0] ?? null;
  return known.find((section) => section === segment) ?? null;
}

/**
 * Decodes one segment of a path, or gives `null` for one that does not decode.
 *
 * @param segment - the segment
 * @returns the decoded segment, or `null`
 */
function decode(segment: string): string | null {
  try {
    return decodeURIComponent(segment);
  } catch {
    return null;
  }
}

/**
 * Reads the number of a proposal from an address segment. Both `4` and the display number `XIP-0004` name proposal 4.
 *
 * @param segment - the segment
 * @returns the number, or `null` when the segment names none
 */
export function proposalNumberOf(segment: string): number | null {
  const match = /^(?:[A-Za-z][A-Za-z0-9]*-)?0*(\d{1,9})$/u.exec(segment);
  if (match?.[1] === undefined) return null;
  const number = Number(match[1]);
  return number > 0 ? number : null;
}

/**
 * Tells which page an address shows.
 *
 * @param path - the address's path, for example `/p/xini/4`
 * @param search - the address's query, for example `?next=%2Fp%2Fxini`
 * @returns the page
 */
export function matchRoute(path: string, search = ""): Route {
  const trimmed = path.length > 1 ? path.replace(/\/+$/u, "") : path;
  const segments = trimmed.split("/").slice(1).map(decode);
  if (segments.some((segment) => segment === null)) return { page: "not-found", path };
  const [first, second, third, ...rest] = segments as string[];
  if (trimmed === "/" || trimmed === "") return { page: "home" };
  if (first === "demo" && second === undefined) return { page: "demo" };
  if (first === "projects" && second === undefined) return { page: "projects" };
  if (first === "confirm-email" && second === undefined) return { page: "confirm-email" };
  if (first === "account" && third === undefined) {
    const section = sectionOf(ACCOUNT_SECTIONS, second);
    if (section !== null) return { page: "account", section };
  }
  if (first === "new-project" && second === undefined) return { page: "new-project" };
  if (first === "p" && second !== undefined && second !== "" && third === "settings" && rest.length <= 1) {
    const section = rest[0] ?? "general";
    if ((SETTINGS_SECTIONS as readonly string[]).includes(section)) return { page: "settings", project: second, section: section as SettingsSection };
  }
  if (first === "admin" && third === undefined) {
    const section = sectionOf(ADMIN_SECTIONS, second);
    if (section !== null) return { page: "admin", section };
  }
  if (first === "sign-in" && second === undefined) {
    const query = new URLSearchParams(search);
    const next = query.get("next");
    const provider = query.get("provider");
    const problem = query.get("problem");
    return {
      page: "sign-in",
      next: next !== null && isLocalPath(next) ? next : null,
      ...(provider === null || provider === "" ? {} : { provider }),
      ...(problem === null || problem === "" ? {} : { problem }),
    };
  }
  if (first === "inbox" && second === undefined) return { page: "inbox", all: new URLSearchParams(search).get("show") === "all" };
  if (second === undefined && (ENTRY_PAGES as readonly string[]).includes(first ?? "")) return { page: first as EntryPage };
  if (first === "p" && second !== undefined && second !== "" && rest.length === 0) {
    if (third === undefined) return { page: "project", project: second };
    const number = proposalNumberOf(third);
    if (third === "new") return { page: "new-proposal", project: second };
    if (number !== null) return { page: "proposal", project: second, number };
  }
  if (first === "p" && second !== undefined && second !== "" && third === "discussions" && rest.length === 0) return { page: "topics", project: second };
  if (first === "p" && second !== undefined && second !== "" && third === "discussions" && rest.length === 1 && rest[0] === "new") {
    return { page: "new-topic", project: second };
  }
  if (first === "p" && second !== undefined && second !== "" && third === "discussions" && rest.length === 1 && /^[1-9]\d{0,8}$/u.test(rest[0] ?? "")) {
    return { page: "topic", project: second, discussion: Number(rest[0]) };
  }
  if (first === "p" && second !== undefined && second !== "" && third !== undefined && rest.length === 1 && rest[0] === "history") {
    const number = proposalNumberOf(third);
    if (number !== null) return { page: "proposal", project: second, number, history: true };
  }
  if (first === "p" && second !== undefined && second !== "" && third !== undefined && rest.length === 1 && rest[0] === "edit") {
    const number = proposalNumberOf(third);
    if (number !== null) return { page: "edit-proposal", project: second, number };
  }
  return { page: "not-found", path };
}

/**
 * Tells whether an address stays on this site, so a sign-in can return to it without sending the person elsewhere.
 *
 * @param path - the address
 * @returns whether it is a path of this site
 */
export function isLocalPath(path: string): boolean {
  return path.startsWith("/") && !path.startsWith("//") && !path.startsWith("/\\");
}

/**
 * Builds the address of a page.
 *
 * @param route - the page
 * @returns its address
 */
export function pathOf(route: Route): string {
  switch (route.page) {
    case "home":
      return "/";
    case "projects":
      return "/projects";
    case "account":
      return route.section === ACCOUNT_SECTIONS[0] ? "/account" : `/account/${route.section}`;
    case "admin":
      return route.section === ADMIN_SECTIONS[0] ? "/admin" : `/admin/${route.section}`;
    case "confirm-email":
      return "/confirm-email";
    case "demo":
      return "/demo";
    case "sign-in":
      return route.next === null ? "/sign-in" : `/sign-in?next=${encodeURIComponent(route.next)}`;
    case "project":
      return `/p/${encodeURIComponent(route.project)}`;
    case "proposal":
      return `/p/${encodeURIComponent(route.project)}/${route.number}${route.history === true ? "/history" : ""}`;
    case "new-project":
      return "/new-project";
    case "settings":
      return `/p/${encodeURIComponent(route.project)}/settings${route.section === "general" ? "" : `/${route.section}`}`;
    case "new-proposal":
      return `/p/${encodeURIComponent(route.project)}/new`;
    case "edit-proposal":
      return `/p/${encodeURIComponent(route.project)}/${route.number}/edit`;
    case "topics":
      return `/p/${encodeURIComponent(route.project)}/discussions`;
    case "new-topic":
      return `/p/${encodeURIComponent(route.project)}/discussions/new`;
    case "topic":
      return `/p/${encodeURIComponent(route.project)}/discussions/${route.discussion}`;
    case "inbox":
      return route.all ? "/inbox?show=all" : "/inbox";
    case "not-found":
      return route.path;
    default:
      return `/${route.page}`;
  }
}

/** The event that tells the application the address changed without a reload. */
const CHANGE = "proposals:navigate";

/**
 * Subscribes to address changes.
 *
 * @param listener - called on every change
 * @returns the function that ends the subscription
 */
function subscribe(listener: () => void): () => void {
  window.addEventListener("popstate", listener);
  window.addEventListener(CHANGE, listener);
  return () => {
    window.removeEventListener("popstate", listener);
    window.removeEventListener(CHANGE, listener);
  };
}

/**
 * Reads the current address.
 *
 * @returns path and query
 */
function snapshot(): string {
  return `${window.location.pathname}${window.location.search}`;
}

/**
 * The question a page with unsaved input asks before the address changes, or `null` when nothing would be lost.
 */
let leaveGuard: (() => boolean) | null = null;

/**
 * Registers the question to ask before an in-app navigation leaves the page, so an editor with unsaved input can let
 * the person stay. Only one page guards at a time; the newest registration wins.
 *
 * @param guard - answers `true` when leaving is fine, or `null` to stop guarding
 * @returns a function that removes this guard again, and leaves a newer one in place
 */
export function setLeaveGuard(guard: (() => boolean) | null): () => void {
  leaveGuard = guard;
  return () => {
    if (leaveGuard === guard) leaveGuard = null;
  };
}

/**
 * Moves to another address of the application without a reload, unless a page with unsaved input lets the person
 * stay (see {@link setLeaveGuard}).
 *
 * @param to - the address
 * @param options - whether the move replaces the current entry of the history
 */
export function navigate(to: string, options: { readonly replace?: boolean } = {}): void {
  if (leaveGuard !== null && !leaveGuard()) return;
  if (options.replace === true) {
    window.history.replaceState(null, "", to);
  } else {
    window.history.pushState(null, "", to);
  }
  window.scrollTo?.(0, 0);
  window.dispatchEvent(new Event(CHANGE));
}

/**
 * Follows the address of the page and tells which page it shows.
 *
 * @returns the current page and its address
 */
export function useRoute(): { readonly route: Route; readonly location: string } {
  const location = useSyncExternalStore(subscribe, snapshot, () => "/");
  const query = location.indexOf("?");
  const path = query < 0 ? location : location.slice(0, query);
  return { route: matchRoute(path, query < 0 ? "" : location.slice(query)), location };
}

/** The props of {@link Link}: those of an anchor, with the address it goes to. */
export interface LinkProps extends Omit<AnchorHTMLAttributes<HTMLAnchorElement>, "href"> {
  /** The address of the application the link goes to. */
  readonly to: string;
}

/**
 * A link within the application: a real anchor that opens in a new tab as usual, and moves without a reload on a
 * plain click.
 *
 * @param props - the address, the anchor's props and the content
 * @returns the link
 */
export function Link({ to, onClick, target, ...rest }: LinkProps): ReactElement {
  const follow = useCallback(
    (event: MouseEvent<HTMLAnchorElement>) => {
      onClick?.(event);
      if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
      if (target !== undefined && target !== "_self") return;
      event.preventDefault();
      navigate(to);
    },
    [onClick, target, to],
  );
  return <a {...rest} href={to} target={target} onClick={follow} />;
}
