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
 * A stand-in for the server in tests: it answers with responses recorded from a real server that holds XINI's
 * proposals, and lets a test change any of them or see what the browser sent.
 *
 * @packageDocumentation
 */

import recorded from "@/api/recorded/xini.json";
import type { Mark, SavedView, SearchHit, SearchPage } from "@/api/types.ts";

/** The recorded responses: XINI's project, template, the proposal XIP-0004 with its discussion, and a page of the list. */
export type Recorded = typeof recorded;

/**
 * Gives a fresh copy of the recorded responses, which a test may change freely.
 *
 * @returns the copy
 */
export function recordedResponses(): Recorded {
  return structuredClone(recorded);
}

/** One request the stand-in saw. */
export interface SeenRequest {
  /** The method. */
  readonly method: string;
  /** The path with its query. */
  readonly url: string;
  /** The headers sent. */
  readonly headers: Readonly<Record<string, string>>;
  /** The body, parsed, or `null`. */
  readonly body: unknown;
}

/**
 * Answers one request, or `undefined` to leave it to the recorded responses.
 *
 * @param request - the request
 * @returns the answer, or `undefined`
 */
export type Override = (request: SeenRequest) => Response | undefined;

/** One proposal of the recorded list. */
type Summary = Recorded["list"]["items"][number];

/**
 * Turns a proposal of the recorded list into a search hit, the way the server answers a search without words.
 *
 * @param summary - the proposal
 * @param match - how it matched
 * @param titleMarks - the found words in its title
 * @returns the hit
 */
export function hitOf(summary: Summary, match: SearchHit["match"] = "filters", titleMarks: readonly Mark[] = []): SearchHit {
  return {
    number: summary.number,
    displayNumber: summary.displayNumber,
    title: summary.title,
    titleMarks,
    state: summary.state,
    stateName: summary.stateName,
    stateKind: summary.stateKind as SearchHit["stateKind"],
    group: null,
    groupName: null,
    fields: {},
    authors: [summary.createdBy],
    activityAt: summary.stateEnteredAt,
    decidedAt: null,
    stateEnteredAt: summary.stateEnteredAt,
    lead: "",
    snippet: null,
    match,
  };
}

/**
 * Searches the recorded list the way the server does, for the parts the tests use: an empty search lists everything,
 * a number puts that proposal first and numbers starting with it after, `is:` keeps a state, and words must all stand
 * in the title.
 *
 * @param items - the recorded list
 * @param query - the search
 * @returns the hits
 */
export function recordedSearch(items: readonly Summary[], query: string): readonly SearchHit[] {
  const parts = query.trim().split(/\s+/u).filter((part) => part !== "");
  const states = parts.filter((part) => part.startsWith("is:")).map((part) => part.slice(3));
  const words = parts.filter((part) => !part.includes(":")).map((part) => part.toLowerCase());
  const kept = items.filter((item) => states.length === 0 || states.includes(item.state));
  const digits = words.length === 1 ? /^(?:[a-z]+-)?0*(\d+)$/u.exec(words[0] ?? "")?.[1] : undefined;
  if (digits !== undefined) {
    const exact = kept.filter((item) => String(item.number) === digits).map((item) => hitOf(item, "number"));
    const prefix = kept
      .filter((item) => String(item.number) !== digits && String(item.number).startsWith(digits))
      .map((item) => hitOf(item, "number-prefix"));
    return [...exact, ...prefix];
  }
  return kept
    .filter((item) => words.every((word) => item.title.toLowerCase().includes(word)))
    .map((item) => {
      const title = item.title.toLowerCase();
      const marks = words.map((word) => ({ start: title.indexOf(word), end: title.indexOf(word) + word.length }));
      return hitOf(item, words.length > 0 ? "text" : "filters", marks.sort((a, b) => a.start - b.start));
    });
}

/**
 * Answers a search over the recorded list, a page at a time; the cursor is the offset written as text.
 *
 * @param items - the recorded list
 * @param url - the request's path with its query
 * @returns the page
 */
function searchPage(items: readonly Summary[], url: string): SearchPage {
  const parameters = new URLSearchParams(url.split("?")[1] ?? "");
  const hits = recordedSearch(items, parameters.get("q") ?? "");
  const offset = Number(parameters.get("cursor") ?? "0");
  const limit = Number(parameters.get("limit") ?? "50");
  const end = offset + limit;
  return {
    items: hits.slice(offset, end),
    total: hits.length,
    nextCursor: end < hits.length ? String(end) : null,
    next: end < hits.length ? `${url.split("?")[0] ?? ""}?${new URLSearchParams({ ...Object.fromEntries(parameters), cursor: String(end) }).toString()}` : null,
    understood: [],
  };
}

/**
 * Makes a JSON answer.
 *
 * @param status - the status
 * @param body - the body
 * @param type - the media type
 * @returns the answer
 */
export function jsonResponse(status: number, body: unknown, type = "application/json"): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": type } });
}

/**
 * Creates the stand-in.
 *
 * @param data - the responses to answer with; {@link recordedResponses} by default
 * @param override - answers some requests differently
 * @returns the `fetch` function to give the client, and the requests it saw
 */
export function recordedServer(data: Recorded = recordedResponses(), override: Override = () => undefined) {
  const seen: SeenRequest[] = [];
  let views: SavedView[] = [];
  let nextView = 1;
  const answer = (request: SeenRequest): Response => {
    const changed = override(request);
    if (changed !== undefined) return changed;
    const path = request.url.split("?")[0] ?? "";
    const get = request.method === "GET";
    if (get && path === "/api/v1/session") return jsonResponse(200, data.session);
    if (get && path === "/api/v1/registration")
      return jsonResponse(200, { mode: "CLOSED", mailAvailable: true, rules: { usernameMinLength: 3, usernameMaxLength: 32, passwordMinLength: 12, passwordMaxLength: 256 } });
    if (get && path === "/api/v1/sign-in/providers") return jsonResponse(200, []);
    if (get && path === "/api/v1/setup") return jsonResponse(200, { required: false, tokenRequired: false, tokenInLog: false, publicAddress: null });
    if (get && path === "/api/v1/projects")
      return jsonResponse(200, {
        items: [{ key: "xini", name: "XINI", description: "A configuration language.", visibility: "public", openProposals: 12, inReview: 2 }],
        nextCursor: null,
        next: null,
      });
    if (get && path === "/api/v1/projects/xini") return jsonResponse(200, data.project);
    if (get && path === "/api/v1/projects/xini/template") return jsonResponse(200, data.template);
    if (get && path === "/api/v1/projects/xini/proposals/search") return jsonResponse(200, searchPage(data.list.items, request.url));
    if (get && path === "/api/v1/projects/xini/proposals/search/counts") {
      const queries = new URLSearchParams(request.url.split("?")[1] ?? "").getAll("q");
      return jsonResponse(
        200,
        queries.map((query) => ({ query, count: recordedSearch(data.list.items, query).length, error: null })),
      );
    }
    if (path.startsWith("/api/v1/projects/xini/views")) {
      const answered = answerViews(request, path, views, () => nextView++);
      views = answered.views;
      return answered.response;
    }
    if (get && path === "/api/v1/projects/xini/proposals") return jsonResponse(200, data.list);
    if (get && path === "/api/v1/projects/xini/proposals/4") return jsonResponse(200, data.proposal);
    if (get && path === "/api/v1/projects/xini/proposals/4/revisions") return jsonResponse(200, data.revisions);
    if (get && path === "/api/v1/projects/xini/proposals/4/revisions/1") return jsonResponse(200, data.revision);
    if (get && path === "/api/v1/projects/xini/proposals/4/revisions/1/positions") return jsonResponse(200, data.positions);
    if (get && path === "/api/v1/projects/xini/proposals/4/discussion") return jsonResponse(200, data.discussion);
    if (get && path === "/api/v1/projects/xini/discussions/4/posts") return jsonResponse(200, data.posts);
    if (get && path === "/api/v1/accounts") return jsonResponse(200, { items: [data.session], nextCursor: null, next: null });
    if (get && path === "/api/v1/projects/xini/people") return jsonResponse(200, { people: [data.session] });
    if (request.method === "PUT" && path === "/api/v1/projects/xini/discussions/4/read") return jsonResponse(200, data.read);
    return jsonResponse(404, { title: "Not Found", status: 404, detail: `No recording for ${request.method} ${path}` }, "application/problem+json");
  };
  const fetch = (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const request: SeenRequest = {
      method: init?.method ?? "GET",
      url: String(input),
      headers: { ...(init?.headers as Record<string, string> | undefined) },
      body: typeof init?.body === "string" ? (JSON.parse(init.body) as unknown) : null,
    };
    seen.push(request);
    return Promise.resolve(answer(request));
  };
  return { fetch, seen };
}

/**
 * Answers the saved views' requests over a list kept in memory, with the version checks of the server.
 *
 * @param request - the request
 * @param path - its path
 * @param views - the views as they stand
 * @param number - gives the next view's number
 * @returns the answer and the views after it
 */
function answerViews(
  request: SeenRequest,
  path: string,
  views: readonly SavedView[],
  number: () => number,
): { readonly response: Response; readonly views: SavedView[] } {
  const now = "2026-12-27T10:00:00Z";
  const body = (request.body ?? {}) as { name?: string; query?: string; version?: number; numbers?: number[] };
  const conflict = jsonResponse(409, { status: 409, type: "urn:aether-proposals:problem:version-conflict" }, "application/problem+json");
  const rest = path.slice("/api/v1/projects/xini/views".length);
  if (rest === "" && request.method === "GET") return { response: jsonResponse(200, views), views: [...views] };
  if (rest === "" && request.method === "POST") {
    const created: SavedView = {
      number: number(),
      name: body.name ?? "",
      query: body.query ?? "",
      position: views.length,
      version: 0,
      createdAt: now,
      updatedAt: now,
    };
    return { response: jsonResponse(201, created), views: [...views, created] };
  }
  if (rest === "/order" && request.method === "PUT") {
    const ordered = (body.numbers ?? []).map((wanted) => views.find((view) => view.number === wanted)).filter((view) => view !== undefined);
    if (ordered.length !== views.length) return { response: conflict, views: [...views] };
    const placed = ordered.map((view, position) => ({ ...view, position, version: view.version + 1 }));
    return { response: jsonResponse(200, placed), views: placed };
  }
  const found = views.find((view) => `/${String(view.number)}` === rest);
  if (found === undefined) return { response: jsonResponse(404, { status: 404 }, "application/problem+json"), views: [...views] };
  if (request.method === "PATCH") {
    if (body.version !== found.version) return { response: conflict, views: [...views] };
    const changed = { ...found, name: body.name ?? found.name, query: body.query ?? found.query, version: found.version + 1, updatedAt: now };
    return { response: jsonResponse(200, changed), views: views.map((view) => (view === found ? changed : view)) };
  }
  if (request.method === "DELETE") {
    const version = Number(new URLSearchParams(request.url.split("?")[1] ?? "").get("version"));
    if (version !== found.version) return { response: conflict, views: [...views] };
    return { response: new Response(null, { status: 204 }), views: views.filter((view) => view !== found) };
  }
  return { response: jsonResponse(405, { status: 405 }, "application/problem+json"), views: [...views] };
}
