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
 * The typed client of the server's API: it sends the CSRF token on every changing request, keeps the session cookie
 * with the browser, and turns problem documents into {@link ApiError}s.
 *
 * @packageDocumentation
 */

import type {
  Account,
  AccountId,
  AccountSummary,
  AskDecline,
  Discussion,
  Draft,
  DraftEdit,
  NewPost,
  Page,
  PersonName,
  Position,
  Preview,
  Post,
  PostHistory,
  Project,
  ProjectPage,
  Proposal,
  ProposalDiff,
  Promoted,
  ProposalSummary,
  ReadMarker,
  SeenVersion,
  Revision,
  RevisionSummary,
  SavedView,
  SearchCount,
  SearchPage,
  Session,
  SignInStep,
  Stance,
  StateChange,
  TemplateVersion,
  TopicPage,
  TopicQuery,
  TrailEntry,
  DecisionInput,
  DecisionView,
} from "@/api/types.ts";
import { createEntryApi, type EntryApi } from "@/entry/entry-api.ts";

/** The cookie the server keeps the CSRF token in. */
export const CSRF_COOKIE = "XSRF-TOKEN";

/** The header changing requests carry the CSRF token in. */
export const CSRF_HEADER = "X-XSRF-TOKEN";

/** The part every problem type of the server starts with. */
const PROBLEM_PREFIX = "urn:aether-proposals:problem:";

/**
 * What kind of failure a request met, so a view can answer it without reading status codes.
 *
 * - `network`: the server did not answer.
 * - `unauthorized`: nobody is signed in, or the sign-in failed.
 * - `forbidden`: the person may not do this.
 * - `not-found`: there is no such thing, or the person may not see it.
 * - `conflict`: someone else changed it first, or its state does not allow this.
 * - `invalid`: the request is wrong, the problem document says how.
 * - `too-many`: too many attempts; {@link ApiError.retryAfter} says how long to wait.
 * - `server`: the server failed.
 */
export type ApiErrorKind = "network" | "unauthorized" | "forbidden" | "not-found" | "conflict" | "invalid" | "too-many" | "server";

/**
 * A request that failed, with what the server's problem document says.
 *
 * @example
 * ```ts
 * try {
 *   await api.writePost("xini", 4, { body: "Agreed." });
 * } catch (error) {
 *   if (error instanceof ApiError && error.problem === "discussion-closed") showClosed();
 * }
 * ```
 */
export class ApiError extends Error {
  /** What kind of failure it is. */
  readonly kind: ApiErrorKind;
  /** The HTTP status, or 0 when the server did not answer. */
  readonly status: number;
  /** The problem's name, the part after `urn:aether-proposals:problem:`, or `null` for a problem without one. */
  readonly problem: string | null;
  /** The problem document's title, or `null`. */
  readonly title: string | null;
  /** The problem document's detail, or `null`. */
  readonly detail: string | null;
  /** The extension members of the problem document. */
  readonly properties: Readonly<Record<string, unknown>>;
  /** How many seconds to wait before trying again, from `Retry-After`, or `null`. */
  readonly retryAfter: number | null;

  /**
   * Creates an error.
   *
   * @param init - what the failure was
   */
  constructor(init: {
    readonly kind: ApiErrorKind;
    readonly status: number;
    readonly problem?: string | null;
    readonly title?: string | null;
    readonly detail?: string | null;
    readonly properties?: Readonly<Record<string, unknown>>;
    readonly retryAfter?: number | null;
  }) {
    super(init.detail ?? init.title ?? `request failed (${init.kind}, ${init.status})`);
    this.name = "ApiError";
    this.kind = init.kind;
    this.status = init.status;
    this.problem = init.problem ?? null;
    this.title = init.title ?? null;
    this.detail = init.detail ?? null;
    this.properties = init.properties ?? {};
    this.retryAfter = init.retryAfter ?? null;
  }
}

/**
 * Tells the kind of failure an HTTP status stands for.
 *
 * @param status - the status
 * @returns the kind
 */
export function kindOf(status: number): ApiErrorKind {
  if (status === 401) return "unauthorized";
  if (status === 403) return "forbidden";
  if (status === 404) return "not-found";
  if (status === 409 || status === 412) return "conflict";
  if (status === 429) return "too-many";
  if (status >= 500) return "server";
  return "invalid";
}

/** The members every problem document may have; the rest are extensions. */
const STANDARD_MEMBERS = new Set(["type", "title", "status", "detail", "instance"]);

/**
 * Reads a failed answer into an error, using its problem document when it has one.
 *
 * @param response - the answer
 * @returns the error
 */
export async function problemOf(response: Response): Promise<ApiError> {
  const retry = response.headers.get("Retry-After");
  const retryAfter = retry !== null && /^\d+$/u.test(retry) ? Number(retry) : null;
  const base = { kind: kindOf(response.status), status: response.status, retryAfter };
  const type = response.headers.get("Content-Type") ?? "";
  if (!type.includes("json")) {
    return new ApiError(base);
  }
  let document: unknown;
  try {
    document = await response.json();
  } catch {
    return new ApiError(base);
  }
  if (typeof document !== "object" || document === null) {
    return new ApiError(base);
  }
  const members = document as Record<string, unknown>;
  const text = (name: string) => (typeof members[name] === "string" ? members[name] : null);
  const uri = text("type");
  const properties: Record<string, unknown> = {};
  for (const [name, value] of Object.entries(members)) {
    if (!STANDARD_MEMBERS.has(name)) properties[name] = value;
  }
  return new ApiError({
    ...base,
    problem: uri !== null && uri.startsWith(PROBLEM_PREFIX) ? uri.slice(PROBLEM_PREFIX.length) : null,
    title: text("title"),
    detail: text("detail"),
    properties,
  });
}

/**
 * Reads one cookie of a `document.cookie` string.
 *
 * @param cookies - the cookie string
 * @param name - the cookie's name
 * @returns its value, or `null`
 */
export function cookieValue(cookies: string, name: string): string | null {
  for (const part of cookies.split(";")) {
    const at = part.indexOf("=");
    if (at > 0 && part.slice(0, at).trim() === name) {
      return decodeURIComponent(part.slice(at + 1).trim());
    }
  }
  return null;
}

/**
 * What the client needs from its surroundings; the defaults are the browser's.
 */
export interface ApiClientOptions {
  /** The address the API paths are relative to; empty for the page's own server. */
  readonly baseUrl?: string;
  /** Sends a request; the browser's `fetch` by default. */
  readonly fetch?: typeof fetch;
  /** Returns the page's cookies; `document.cookie` by default. */
  readonly cookies?: () => string;
  /**
   * Returns the language of the screens, sent as `Accept-Language` so that what the server writes for the person
   * (such as a project template made from a preset) is in that language; by default the `lang` of the page's root
   * element, which the translations keep current. Empty sends no header, and the browser's own applies.
   */
  readonly language?: () => string;
}

/** How many people one request to name people asks for at most; the server's limit. */
const PEOPLE_BATCH = 100;

/** How many searches one request for counts carries at most; the server's limit. */
export const COUNTS_BATCH = 12;

/** The query values of a list request. */
export interface PageRequest {
  /** Where the page starts: the cursor the previous page named; absent for the first page. */
  readonly cursor?: string | null;
  /** How many items the page holds at most. */
  readonly limit?: number;
}

/**
 * The server's API, one method per request the browser application makes.
 */
export interface ApiClient {
  /**
   * Reads the browser's session.
   *
   * @returns signed in, halfway through a sign-in, or signed out
   */
  session(): Promise<Session>;
  /**
   * Takes the password step of a sign-in.
   *
   * @param login - the username or the e-mail address
   * @param password - the password
   * @returns signed in, or the second step still needed
   * @throws ApiError `unauthorized` when the login or password is wrong, `too-many` after too many attempts
   */
  signIn(login: string, password: string): Promise<Session>;
  /**
   * Takes the second step of a sign-in.
   *
   * @param method - a code from the authenticator app, or a recovery code
   * @param code - the code as typed
   * @returns the signed-in account
   * @throws ApiError `unauthorized` when the code is wrong; `sign-in-expired` when the first step is too old
   */
  secondStep(method: "totp" | "recovery-code", code: string): Promise<Account>;
  /** Signs the browser out. */
  signOut(): Promise<void>;
  /** The ways into an account: registration, invitations, providers, password reset and set-up links. */
  readonly entry: EntryApi;
  /**
   * Reads a project.
   *
   * @param key - the project key
   * @returns the project
   */
  project(key: string): Promise<Project>;
  /**
   * Reads a page of the projects the reader may see: every public project, and the private ones they belong to.
   *
   * @param page - where the page starts and how many projects it holds
   * @returns the projects, ordered by key, and the cursor of the next page
   */
  projects(page?: PageRequest): Promise<ProjectPage>;
  /**
   * Names the people who acted in a project, as every reader of the project may see them; never their addresses.
   * Asks in batches of 100, so any number of ids may be given.
   *
   * @param key - the project's key
   * @param ids - the ids of the people; repeated ids are asked once
   * @returns the names found; people who never acted in the project are left out
   * @throws ApiError `not-found` if the reader may not read the project
   */
  people(key: string, ids: readonly AccountId[]): Promise<readonly PersonName[]>;
  /**
   * Reads a project's current template.
   *
   * @param key - the project key
   * @returns the template
   */
  template(key: string): Promise<TemplateVersion>;
  /**
   * Reads a page of a project's proposals, highest number first.
   *
   * @param key - the project key
   * @param page - where the page starts and how long it is
   * @returns the page
   */
  proposals(key: string, page?: PageRequest): Promise<Page<ProposalSummary>>;
  /**
   * Reads a proposal and what the asker may do with it.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @returns the proposal
   */
  proposal(key: string, number: number): Promise<Proposal>;
  /**
   * Lists a proposal's versions.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @returns the versions
   */
  revisions(key: string, number: number): Promise<readonly RevisionSummary[]>;
  /**
   * Reads one version of a proposal.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @param revision - the version number
   * @returns the version
   */
  revision(key: string, number: number, revision: number): Promise<Revision>;
  /**
   * Compares two versions of a proposal.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @param from - the older version
   * @param to - the newer version
   * @returns what changed
   */
  diff(key: string, number: number, from: number, to: number): Promise<ProposalDiff>;
  /**
   * Reads one version of a project's template, for a proposal that still follows an older one.
   *
   * @param key - the project key
   * @param version - the template version
   * @returns the template version
   */
  templateVersion(key: string, version: number): Promise<TemplateVersion>;
  /**
   * Starts a proposal; its shared draft then holds the title and nothing else yet.
   *
   * @param key - the project key
   * @param start - the title and, if the template has groups, the group key
   * @returns the new proposal
   */
  createProposal(key: string, start: { readonly title: string; readonly group: string | null }): Promise<Proposal>;
  /**
   * Reads the shared draft of a proposal.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @returns the draft
   */
  draft(key: string, number: number): Promise<Draft>;
  /**
   * Saves the whole shared draft. A save that names an older save count fails with the problem `version-conflict`
   * and the current count in `currentVersion`, so no one overwrites another's words unseen.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @param edit - the complete text and the save count it started from
   * @returns the saved draft
   */
  saveDraft(key: string, number: number, edit: DraftEdit): Promise<Draft>;
  /**
   * Publishes the draft as the next version.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @param publish - the save count of the draft to publish and what the version changes
   * @returns the new version
   */
  publish(key: string, number: number, publish: { readonly draftVersion: number; readonly message: string }): Promise<Revision>;
  /**
   * Renders a section text as a version would show it, with its code blocks colored and checked.
   *
   * @param key - the project key
   * @param markdown - the text
   * @returns the rendering
   */
  preview(key: string, markdown: string): Promise<Preview>;
  /**
   * Withdraws a proposal its asker wrote, into a closed state the template lets authors move it to.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @param change - the state the asker saw, the closed state and the reason
   * @returns the trail entry of the change
   */
  withdraw(key: string, number: number, change: { readonly from: string; readonly to: string; readonly reason: string | null }): Promise<TrailEntry>;
  /**
   * Lists the positions held on a version.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @param revision - the version number
   * @returns the positions
   */
  positions(key: string, number: number, revision: number): Promise<readonly Position[]>;
  /**
   * Reads a proposal's discussion.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @returns the discussion, with the asker's read marker
   */
  proposalDiscussion(key: string, number: number): Promise<Discussion>;
  /**
   * Reads a discussion by its own number: a general topic or the discussion of a proposal.
   *
   * @param key - the project key
   * @param number - the discussion's number
   * @returns the discussion, with the asker's read marker
   */
  discussion(key: string, number: number): Promise<Discussion>;
  /**
   * Reads a page of a project's general topics, highest number first.
   *
   * @param key - the project key
   * @param filter - the words to look for and whether resolved or open topics only
   * @param page - where the page starts and how long it is
   * @returns the page
   */
  topics(key: string, filter?: TopicQuery, page?: PageRequest): Promise<TopicPage>;
  /**
   * Opens a general topic with its first post.
   *
   * @param key - the project key
   * @param topic - the title and the first post, as Markdown
   * @returns the topic
   */
  openTopic(key: string, topic: { readonly title: string; readonly body: string }): Promise<Discussion>;
  /**
   * Resolves a topic or opens it again; only its starter and the moderators may.
   *
   * @param key - the project key
   * @param number - the topic's discussion number
   * @param resolved - `true` to resolve, `false` to open again
   * @param note - a closing line, or why it is opened again; may be empty
   * @returns the topic afterwards
   */
  resolveTopic(key: string, number: number, resolved: boolean, note: string): Promise<Discussion>;
  /**
   * Turns a topic into a proposal: a new draft with the given title (blank for the topic's), linked both ways. The
   * topic takes no new posts afterwards.
   *
   * @param key - the project key
   * @param number - the topic's discussion number
   * @param start - the proposal's title and group
   * @returns the new proposal's number and the topic
   */
  promoteTopic(key: string, number: number, start: { readonly title: string; readonly group: string | null }): Promise<Promoted>;
  /**
   * Reads a page of a discussion's posts, oldest first.
   *
   * @param key - the project key
   * @param discussion - the discussion's number
   * @param page - where the page starts and how long it is
   * @returns the page
   */
  posts(key: string, discussion: number, page?: PageRequest): Promise<Page<Post>>;
  /**
   * Reads every post of a discussion, page after page.
   *
   * @param key - the project key
   * @param discussion - the discussion's number
   * @returns the posts, oldest first
   */
  allPosts(key: string, discussion: number): Promise<readonly Post[]>;
  /**
   * Adds a post to a discussion.
   *
   * @param key - the project key
   * @param discussion - the discussion's number
   * @param post - the post
   * @returns the stored post
   * @throws ApiError `unauthorized` when nobody is signed in, `conflict` (`discussion-closed`) when it takes no posts
   */
  writePost(key: string, discussion: number, post: NewPost): Promise<Post>;
  /**
   * Moves the asker's read marker forward.
   *
   * @param key - the project key
   * @param discussion - the discussion's number
   * @param upTo - the number of the last post read
   * @returns the marker; one already further stays where it is
   */
  markRead(key: string, discussion: number, upTo: number): Promise<ReadMarker>;
  /**
   * Reads the newest version of a proposal the asker has seen.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @returns the version, 0 when the asker never saw one
   * @throws ApiError `unauthorized` when nobody is signed in, `not-found` for a proposal the asker may not read
   */
  seen(key: string, number: number): Promise<SeenVersion>;
  /**
   * Notes that the asker has seen a version of a proposal.
   *
   * @param key - the project key
   * @param number - the proposal's number
   * @param version - the version seen, at least 1 and at most the newest
   * @returns the newest version seen; one already further stays where it is
   * @throws ApiError `unauthorized` when nobody is signed in, `invalid` for a version the proposal does not have
   */
  markSeen(key: string, number: number, version: number): Promise<SeenVersion>;
  /**
   * Reads a page of the instance's accounts; administrators only.
   *
   * @param after - the username the page starts after, or `null`
   * @returns the accounts and the start of the next page
   * @throws ApiError `forbidden` for everyone but administrators
   */
  accounts(after?: string | null): Promise<{ readonly accounts: readonly AccountSummary[]; readonly next?: string | null }>;

  /**
   * Searches a project's proposals.
   *
   * @param key - the project's key
   * @param query - the search as typed, for example `is:review attributes`; empty lists everything
   * @param page - where the page starts and how many results it holds, at most 100
   * @returns the page of results, how many match in all and how the search was understood
   * @throws ApiError `invalid` (400) for a search the server cannot read, naming the part in its detail; `not-found`
   * for a project the person may not read
   */
  search(key: string, query: string, page?: PageRequest): Promise<SearchPage>;

  /**
   * Counts the results of several searches at once; a refused search does not fail the others.
   *
   * @param key - the project's key
   * @param queries - the searches, sent {@link COUNTS_BATCH} at a time
   * @returns one count per search, in the order asked
   * @throws ApiError `not-found` for a project the person may not read
   */
  searchCounts(key: string, queries: readonly string[]): Promise<readonly SearchCount[]>;

  /**
   * Lists the signed-in person's saved views in a project, in their order.
   *
   * @param key - the project's key
   * @returns the views
   * @throws ApiError `unauthorized` when nobody is signed in
   */
  views(key: string): Promise<readonly SavedView[]>;

  /**
   * Saves a search as a view at the end of the person's views.
   *
   * @param key - the project's key
   * @param view - its name and its search
   * @returns the saved view
   * @throws ApiError `conflict` when the name is taken or the person has the most views allowed; `invalid` for an
   * empty or too long name or a search the server cannot read
   */
  createView(key: string, view: { readonly name: string; readonly query: string }): Promise<SavedView>;

  /**
   * Renames a view or changes its search.
   *
   * @param key - the project's key
   * @param number - the view's number
   * @param change - the new name or search, and the version the change starts from
   * @returns the view as it now is
   * @throws ApiError `conflict` when the view changed since that version or the name is taken
   */
  changeView(
    key: string,
    number: number,
    change: { readonly name?: string; readonly query?: string; readonly version: number },
  ): Promise<SavedView>;

  /**
   * Deletes a view.
   *
   * @param key - the project's key
   * @param number - the view's number
   * @param version - the version the person last saw
   * @throws ApiError `conflict` when the view changed since that version
   */
  deleteView(key: string, number: number, version: number): Promise<void>;

  /**
   * Puts the person's views in a new order.
   *
   * @param key - the project's key
   * @param numbers - every view's number, in the new order
   * @returns the views in their new order
   * @throws ApiError `conflict` when the numbers are not exactly the person's views
   */
  orderViews(key: string, numbers: readonly number[]): Promise<readonly SavedView[]>;
  /**
   * Makes any request of the API, with the session's cookie and CSRF token, for the typed calls that live next to
   * the pages that use them, such as the account and administration settings.
   *
   * @param method - the HTTP method
   * @param path - the path below the server, starting with `/api/`
   * @param body - the JSON body, or `undefined` for none
   * @returns the parsed answer, or `undefined` for `204`
   * @throws ApiError when the server refuses or cannot be reached
   */
  call<Result>(method: string, path: string, body?: unknown): Promise<Result>;

  /**
   * Changes the state of a proposal along its template.
   *
   * @param key - the project's key
   * @param number - the proposal's number
   * @param change - the state seen, the target and the reason
   * @returns the trail entry of the change
   * @throws ApiError `conflict` with problem `decision-required` when the target is a decided state, which only a
   *   decision reaches; `state-changed` when someone else moved it first; `transition-refused` when a rule stands in
   *   the way
   */
  changeState(key: string, number: number, change: StateChange): Promise<TrailEntry>;

  /**
   * Asks those who may for a change of state.
   *
   * @param key - the project's key
   * @param number - the proposal's number
   * @param change - the state seen, the target and the reason
   * @returns the trail entry of the request
   * @throws ApiError `conflict` with problem `ask-open` when a request is already open
   */
  askState(key: string, number: number, change: StateChange): Promise<TrailEntry>;

  /**
   * Declines the open ask for a change of state, with the reason the asker reads.
   *
   * @param key - the project's key
   * @param number - the proposal's number
   * @param decline - the state asked for and why not now
   * @returns the trail entry of the decline
   * @throws ApiError `conflict` with problem `ask-not-open` when no ask for the state is open; `transition-refused`
   *   when the person may not make the move
   */
  declineAsk(key: string, number: number, decline: AskDecline): Promise<TrailEntry>;

  /**
   * Takes or changes the asker's position on the newest version.
   *
   * @param key - the project's key
   * @param number - the proposal's number
   * @param revision - the newest version
   * @param stance - the stance
   * @param reason - why, written into the proposal's discussion as the asker's post and quoted to its authors;
   *   empty or left out for none
   * @returns the position
   * @throws ApiError `conflict` when the version is no longer the newest
   */
  setPosition(key: string, number: number, revision: number, stance: Stance, reason?: string): Promise<Position>;

  /**
   * Withdraws the asker's position on a version.
   *
   * @param key - the project's key
   * @param number - the proposal's number
   * @param revision - the version
   */
  withdrawPosition(key: string, number: number, revision: number): Promise<void>;

  /**
   * Decides a proposal: moves it into a decided state and pins the decision in its discussion.
   *
   * @param key - the project's key
   * @param number - the proposal's number
   * @param decision - the outcome, the reason and the answers
   * @returns the recorded decision
   * @throws ApiError `invalid` with problem `concerns-unanswered` when an open concern has no answer
   */
  decide(key: string, number: number, decision: DecisionInput): Promise<DecisionView>;

  /**
   * Lists the decisions of a proposal, oldest first.
   *
   * @param key - the project's key
   * @param number - the proposal's number
   * @returns the decisions
   */
  decisions(key: string, number: number): Promise<readonly DecisionView[]>;

  /**
   * Reads the decision trail of a proposal, oldest first: every change of state and every request for one.
   *
   * @param key - the project's key
   * @param number - the proposal's number
   * @returns the trail
   */
  trail(key: string, number: number): Promise<readonly TrailEntry[]>;

  /**
   * Resolves a concern the asker raised.
   *
   * @param key - the project's key
   * @param discussion - the discussion's number
   * @param seq - the concern post
   * @param note - what settled it
   * @param revision - the version that settled it, if any
   * @returns the post
   */
  resolveConcern(key: string, discussion: number, seq: number, note: string, revision?: number | null): Promise<Post>;

  /**
   * Opens a resolved concern again.
   *
   * @param key - the project's key
   * @param discussion - the discussion's number
   * @param seq - the concern post
   * @returns the post
   */
  reopenConcern(key: string, discussion: number, seq: number): Promise<Post>;

  /**
   * Marks a post as answered in a version.
   *
   * @param key - the project's key
   * @param discussion - the discussion's number
   * @param seq - the post
   * @param revision - the version that answers it
   * @param note - what the author says about it
   * @returns the post
   */
  addressPost(key: string, discussion: number, seq: number, revision: number, note: string): Promise<Post>;

  /**
   * Replaces the words of one's own post; the earlier wording stays in its history.
   *
   * @param key - the project's key
   * @param discussion - the discussion's number
   * @param seq - the post
   * @param body - the new words
   * @param version - the wording the edit starts from; an edit since is refused with `version-conflict`
   * @returns the post
   */
  editPost(key: string, discussion: number, seq: number, body: string, version: number): Promise<Post>;

  /**
   * Reads every wording of a post.
   *
   * @param key - the project's key
   * @param discussion - the discussion's number
   * @param seq - the post
   * @returns the history
   */
  postHistory(key: string, discussion: number, seq: number): Promise<PostHistory>;

  /**
   * Hides a post, as a moderator, with a reason; the words are kept.
   *
   * @param key - the project's key
   * @param discussion - the discussion's number
   * @param seq - the post
   * @param reason - why
   * @returns the post
   */
  hidePost(key: string, discussion: number, seq: number, reason: string): Promise<Post>;

  /**
   * Shows a hidden post again, as a moderator.
   *
   * @param key - the project's key
   * @param discussion - the discussion's number
   * @param seq - the post
   * @returns the post
   */
  restorePost(key: string, discussion: number, seq: number): Promise<Post>;
}

/** The ways to talk to the server that every typed client builds on. */
export interface Requester {
  /**
   * Sends a request with the CSRF token and the session cookie and returns the raw response.
   *
   * @param method - the HTTP method
   * @param path - the path below the API's address, with its query
   * @param body - the JSON body, a `Blob` sent as it is with its own type, or `undefined` for none
   * @returns the response, whatever its status
   * @throws {@link ApiError} of kind `network` when the server does not answer
   */
  exchange(method: string, path: string, body?: unknown): Promise<Response>;
  /**
   * Sends a request and reads its JSON answer; a 204 answers `undefined`.
   *
   * @param method - the HTTP method
   * @param path - the path below the API's address, with its query
   * @param body - the JSON body, or `undefined` for none
   * @returns the answer
   * @throws {@link ApiError} for every status that is not a success, and when the server does not answer
   */
  request<Result>(method: string, path: string, body?: unknown): Promise<Result>;
  /**
   * Writes a query string, leaving out `null` and `undefined` values.
   *
   * @param values - the values by name
   * @returns `?name=value&…`, or an empty string without values
   */
  query(values: Readonly<Record<string, string | number | boolean | null | undefined>>): string;
}

/**
 * Creates the requester a typed client sends through: changing requests carry the token of the `XSRF-TOKEN` cookie
 * in the `X-XSRF-TOKEN` header, reading the session first when the cookie is not there yet, and every request names
 * the language of the screens in `Accept-Language`.
 *
 * @param options - the address, `fetch` and the cookies, for tests
 * @returns the requester
 */
export function createRequester(options: ApiClientOptions = {}): Requester {
  const base = options.baseUrl ?? "";
  const send = options.fetch ?? ((input: RequestInfo | URL, init?: RequestInit) => globalThis.fetch(input, init));
  const cookies = options.cookies ?? (() => (typeof document === "undefined" ? "" : document.cookie));
  const language = options.language ?? (() => (typeof document === "undefined" ? "" : document.documentElement.lang));

  const exchange = async (method: string, path: string, body?: unknown): Promise<Response> => {
    const headers: Record<string, string> = { Accept: "application/json, application/problem+json" };
    const spoken = language();
    if (spoken !== "") headers["Accept-Language"] = spoken;
    if (method !== "GET") {
      let token = cookieValue(cookies(), CSRF_COOKIE);
      if (token === null) {
        // Reading the session sets the cookie; its status does not matter here.
        await send(`${base}/api/v1/session`, { method: "GET", headers, credentials: "same-origin" }).catch(() => undefined);
        token = cookieValue(cookies(), CSRF_COOKIE);
      }
      if (token !== null) headers[CSRF_HEADER] = token;
    }
    let payload: BodyInit | undefined;
    if (body instanceof Blob) {
      headers["Content-Type"] = body.type === "" ? "application/octet-stream" : body.type;
      payload = body;
    } else if (body !== undefined) {
      headers["Content-Type"] = "application/json";
      payload = JSON.stringify(body);
    }
    let response: Response;
    try {
      response = await send(`${base}${path}`, {
        method,
        headers,
        credentials: "same-origin",
        body: payload,
      });
    } catch (cause) {
      throw new ApiError({ kind: "network", status: 0, detail: cause instanceof Error ? cause.message : null });
    }
    return response;
  };

  const request = async <Result>(method: string, path: string, body?: unknown): Promise<Result> => {
    const response = await exchange(method, path, body);
    if (!response.ok) {
      throw await problemOf(response);
    }
    if (response.status === 204) {
      return undefined as Result;
    }
    // An accepted request, such as a registration whose mail is on its way, may answer without a body.
    const text = await response.text();
    return (text === "" ? undefined : JSON.parse(text)) as Result;
  };

  const query = (values: Readonly<Record<string, string | number | boolean | null | undefined>>): string => {
    const parameters = new URLSearchParams();
    for (const [name, value] of Object.entries(values)) {
      if (value !== null && value !== undefined) parameters.set(name, String(value));
    }
    const text = parameters.toString();
    return text === "" ? "" : `?${text}`;
  };

  return { exchange, request, query };
}

/**
 * Creates the client of the server's API.
 *
 * @remarks
 * Changing requests carry the token of the `XSRF-TOKEN` cookie in the `X-XSRF-TOKEN` header. When the cookie is not
 * there yet, the client reads the session first, which sets it. Every failure is an {@link ApiError}; a server that
 * does not answer is one of kind `network`.
 *
 * @example
 * ```ts
 * const api = createApiClient();
 * const first = await api.proposals("xini", { limit: 20 });
 * const second = first.nextCursor ? await api.proposals("xini", { cursor: first.nextCursor }) : null;
 * ```
 *
 * @param options - the address, `fetch` and the cookies, for tests
 * @returns the client
 */
export function createApiClient(options: ApiClientOptions = {}): ApiClient {
  const { exchange, request, query } = createRequester(options);

  const sessionOf = async (response: Response): Promise<Session> => {
    if (response.status === 200) return { status: "signed-in", account: (await response.json()) as Account };
    if (response.status === 202) return { status: "second-step", step: (await response.json()) as SignInStep };
    if (response.status === 401) return { status: "signed-out" };
    throw await problemOf(response);
  };

  const project = (key: string) => `/api/v1/projects/${encodeURIComponent(key)}`;
  const proposal = (key: string, number: number) => `${project(key)}/proposals/${number}`;
  const discussion = (key: string, number: number) => `${project(key)}/discussions/${number}`;

  const posts = (key: string, number: number, page: PageRequest = {}) =>
    request<Page<Post>>("GET", `${discussion(key, number)}/posts${query({ cursor: page.cursor, limit: page.limit })}`);

  return {
    session: async () => sessionOf(await exchange("GET", "/api/v1/session")),
    signIn: async (login, password) => {
      const response = await exchange("POST", "/api/v1/session", { login, password });
      if (response.status === 401) throw await problemOf(response);
      return sessionOf(response);
    },
    secondStep: (method, code) => request<Account>("POST", `/api/v1/session/${method}`, { code }),
    signOut: async () => {
      await request<unknown>("DELETE", "/api/v1/session");
    },
    entry: createEntryApi(request),
    project: (key) => request<Project>("GET", project(key)),
    projects: (page = {}) => request<ProjectPage>("GET", `/api/v1/projects${query({ cursor: page.cursor, limit: page.limit })}`),
    people: async (key, ids) => {
      const wanted = [...new Set(ids)];
      const batches: AccountId[][] = [];
      for (let start = 0; start < wanted.length; start += PEOPLE_BATCH) batches.push(wanted.slice(start, start + PEOPLE_BATCH));
      const pages = await Promise.all(
        batches.map((batch) => {
          const parameters = new URLSearchParams();
          for (const id of batch) parameters.append("id", id);
          return request<{ readonly people: readonly PersonName[] }>("GET", `${project(key)}/people?${parameters.toString()}`);
        }),
      );
      return pages.flatMap((page) => page.people);
    },
    template: (key) => request<TemplateVersion>("GET", `${project(key)}/template`),
    proposals: (key, page = {}) => request<Page<ProposalSummary>>("GET", `${project(key)}/proposals${query({ cursor: page.cursor, limit: page.limit })}`),
    proposal: (key, number) => request<Proposal>("GET", proposal(key, number)),
    revisions: (key, number) => request<readonly RevisionSummary[]>("GET", `${proposal(key, number)}/revisions`),
    revision: (key, number, revision) => request<Revision>("GET", `${proposal(key, number)}/revisions/${revision}`),
    diff: (key, number, from, to) => request<ProposalDiff>("GET", `${proposal(key, number)}/diff${query({ from, to })}`),
    templateVersion: (key, version) => request<TemplateVersion>("GET", `${project(key)}/template/versions/${String(version)}`),
    createProposal: (key, start) => request<Proposal>("POST", `${project(key)}/proposals`, start),
    draft: (key, number) => request<Draft>("GET", `${proposal(key, number)}/draft`),
    saveDraft: (key, number, edit) => request<Draft>("PUT", `${proposal(key, number)}/draft`, edit),
    publish: (key, number, body) => request<Revision>("POST", `${proposal(key, number)}/revisions`, body),
    preview: (key, markdown) => request<Preview>("POST", `${project(key)}/proposals/preview`, { markdown }),
    withdraw: (key, number, change) => request<TrailEntry>("POST", `${proposal(key, number)}/withdrawal`, change),
    positions: (key, number, revision) => request<readonly Position[]>("GET", `${proposal(key, number)}/revisions/${revision}/positions`),
    proposalDiscussion: (key, number) => request<Discussion>("GET", `${proposal(key, number)}/discussion`),
    discussion: (key, number) => request<Discussion>("GET", discussion(key, number)),
    topics: (key, filter = {}, page = {}) =>
      request<TopicPage>(
        "GET",
        `${project(key)}/discussions${query({ q: filter.q?.trim() === "" ? undefined : filter.q?.trim(), resolved: filter.resolved, cursor: page.cursor, limit: page.limit })}`,
      ),
    openTopic: (key, topic) => request<Discussion>("POST", `${project(key)}/discussions`, topic),
    resolveTopic: (key, number, resolved, note) => request<Discussion>("PUT", `${discussion(key, number)}/resolution`, { resolved, note }),
    promoteTopic: (key, number, start) =>
      request<Promoted>("POST", `${discussion(key, number)}/promotion`, start.group === null ? { title: start.title } : start),
    posts,
    allPosts: async (key, number) => {
      const all: Post[] = [];
      const seen = new Set<string>();
      let cursor: string | null | undefined = null;
      do {
        const page: Page<Post> = await posts(key, number, { cursor, limit: 200 });
        all.push(...page.items);
        cursor = page.nextCursor;
        // A cursor that comes back would loop for ever; stop instead.
        if (cursor !== null && cursor !== undefined) {
          if (seen.has(cursor)) break;
          seen.add(cursor);
        }
      } while (cursor !== null && cursor !== undefined);
      return all;
    },
    writePost: (key, number, post) => request<Post>("POST", `${discussion(key, number)}/posts`, post),
    markRead: (key, number, upTo) => request<ReadMarker>("PUT", `${discussion(key, number)}/read`, { upTo }),
    seen: (key, number) => request<SeenVersion>("GET", `${proposal(key, number)}/seen`),
    markSeen: (key, number, version) => request<SeenVersion>("PUT", `${proposal(key, number)}/seen`, { version }),
    accounts: (after = null) => request("GET", `/api/v1/accounts${query({ after, limit: 200 })}`),
    search: (key, text, page = {}) =>
      request<SearchPage>("GET", `${project(key)}/proposals/search${query({ q: text, cursor: page.cursor, limit: page.limit })}`),
    searchCounts: async (key, queries) => {
      const batches: string[][] = [];
      for (let start = 0; start < queries.length; start += COUNTS_BATCH) batches.push(queries.slice(start, start + COUNTS_BATCH));
      const pages = await Promise.all(
        batches.map((batch) => {
          const parameters = new URLSearchParams();
          for (const text of batch) parameters.append("q", text);
          return request<readonly SearchCount[]>("GET", `${project(key)}/proposals/search/counts?${parameters.toString()}`);
        }),
      );
      return pages.flat();
    },
    views: (key) => request<readonly SavedView[]>("GET", `${project(key)}/views`),
    createView: (key, view) => request<SavedView>("POST", `${project(key)}/views`, view),
    changeView: (key, number, change) => request<SavedView>("PATCH", `${project(key)}/views/${number}`, change),
    deleteView: async (key, number, version) => {
      await request<unknown>("DELETE", `${project(key)}/views/${number}${query({ version })}`);
    },
    orderViews: (key, numbers) => request<readonly SavedView[]>("PUT", `${project(key)}/views/order`, { numbers }),
    changeState: (key, number, change) => request<TrailEntry>("POST", `${proposal(key, number)}/state`, change),
    askState: (key, number, change) => request<TrailEntry>("POST", `${proposal(key, number)}/asks`, change),
    declineAsk: (key, number, decline) => request<TrailEntry>("POST", `${proposal(key, number)}/asks/declines`, decline),
    setPosition: (key, number, revision, stance, reason = "") =>
      request<Position>("PUT", `${proposal(key, number)}/revisions/${revision}/positions/mine`, reason.trim() === "" ? { stance } : { stance, reason: reason.trim() }),
    withdrawPosition: async (key, number, revision) => {
      await request<unknown>("DELETE", `${proposal(key, number)}/revisions/${revision}/positions/mine`);
    },
    decide: (key, number, decision) => request<DecisionView>("POST", `${proposal(key, number)}/decisions`, decision),
    decisions: (key, number) => request<readonly DecisionView[]>("GET", `${proposal(key, number)}/decisions`),
    trail: (key, number) => request<readonly TrailEntry[]>("GET", `${proposal(key, number)}/trail`),
    resolveConcern: (key, number, seq, note, revision = null) =>
      request<Post>("POST", `${discussion(key, number)}/posts/${seq}/concern/resolution`, { note, revision }),
    reopenConcern: (key, number, seq) =>
      request<Post>("DELETE", `${discussion(key, number)}/posts/${seq}/concern/resolution`),
    addressPost: (key, number, seq, revision, note) =>
      request<Post>("POST", `${discussion(key, number)}/posts/${seq}/addressed`, { revision, note }),
    editPost: (key, number, seq, body, version) => request<Post>("PUT", `${discussion(key, number)}/posts/${seq}`, { body, version }),
    postHistory: (key, number, seq) => request<PostHistory>("GET", `${discussion(key, number)}/posts/${seq}/history`),
    hidePost: (key, number, seq, reason) => request<Post>("POST", `${discussion(key, number)}/posts/${seq}/hide`, { reason }),
    restorePost: (key, number, seq) => request<Post>("POST", `${discussion(key, number)}/posts/${seq}/restore`, {}),
    call: (method, path, body) => request(method, path, body),
  };
}

