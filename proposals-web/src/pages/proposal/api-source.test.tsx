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
import { describe, expect, it } from "vitest";

import { createApiClient } from "@/api/client.ts";
import { jsonResponse, recordedResponses, recordedServer, type Override, type Recorded } from "@/api/recorded/recorded-server.ts";
import type * as Api from "@/api/types.ts";
import { parseMarkdown, plainText } from "@/markdown/markdown.ts";
import "@/i18n/i18n.ts";
import { WATCH_CHANGED } from "@/notifications/watch-events.ts";
import { createApiProposalSource, extensionOf, initialsOf, opensAtOf, pageDataOf, tintOf } from "@/pages/proposal/api-source.ts";
import { ProposalPage } from "@/pages/proposal/proposal-page.tsx";
import { sectionsOf } from "@/pages/proposal/sections.ts";

/** The id of the account the recordings were made with. */
const DEV = "073f0b10-73ad-4e28-8dd2-972af0ef1e14";
/** Another person's id. */
const OTHER = "5b9d2c41-0000-4000-8000-000000000001";

/** How the tests name a person whose name is not readable. */
const options = { unknownName: (id: string) => `Member ${id.slice(0, 4)}` };

/**
 * Turns recorded responses into the page's data, as the source does.
 *
 * @param data - the responses
 * @param signedIn - whether the session is signed in
 * @returns the page's data
 */
function pageOf(data: Recorded, signedIn = true) {
  return pageDataOf(
    {
      session: signedIn ? { status: "signed-in", account: data.session as Api.Account } : { status: "signed-out" },
      project: data.project as Api.Project,
      template: data.template as Api.TemplateVersion,
      proposal: data.proposal as Api.Proposal,
      revision: data.revision as Api.Revision,
      diff: null,
      positions: data.positions as Api.Position[],
      discussion: data.discussion as Api.Discussion,
      posts: data.posts.items as Api.Post[],
      people: [],
    },
    options,
  );
}

/**
 * Gives the recorded post with the quote.
 *
 * @param data - the responses
 * @returns the post
 */
function quotingPost(data: Recorded) {
  const post = data.posts.items.find((item) => item.quote !== null);
  if (post?.quote === null || post === undefined) throw new Error("the recording has no quoting post");
  return post as typeof post & { quote: NonNullable<(typeof post)["quote"]> };
}

/**
 * Puts a quote's anchor where a later version of the text would find it.
 *
 * @param post - the quoting post
 * @param position - where the anchor now stands
 */
function moveAnchor(post: { quote: unknown }, position: Api.AnchorPosition): void {
  (post.quote as { position: Api.AnchorPosition }).position = position;
}

/**
 * Sets the person's read marker in the recorded discussion.
 *
 * @param data - the responses
 * @param read - the marker
 */
function setRead(data: Recorded, read: Api.ReadMarker): void {
  (data.discussion as { read: Api.ReadMarker }).read = read;
}

describe("the page's data from recorded responses", () => {
  it("shows the newest version's sections, header facts and state", () => {
    const page = pageOf(recordedResponses());
    expect(page.proposal.number).toBe("XIP-0004");
    expect(page.proposal.title).toBe("Attributes");
    expect(page.proposal.version).toBe(1);
    expect(page.proposal.target).toBe("0.2.0");
    expect(page.proposal.languageLevel).toBe("#xini 1.1");
    expect(page.proposal.author).toBe("Erik Pförtner");
    expect(page.proposal.markdown).toMatch(/^## Summary\n\n/u);
    expect(page.proposal.markdown).toContain("\n## Open questions\n");
    expect(page.workflow.current).toEqual({ key: "accepted", kind: "accepted", name: "Accepted" });
    expect(page.workflow.path.map((state) => state.key)).not.toContain("withdrawn");
    expect(page.workflow.closed.every((state) => state.kind === "closed")).toBe(true);
    expect(page.workflow.next?.key).toBe("implemented");
    expect(page.demo).toBe(false);
    expect(page.viewers).toEqual([]);
  });

  it("numbers only the template's sections in the outline, nesting the author's own headings under theirs", () => {
    const data = recordedResponses();
    const sections = (data.revision as { sections: Api.SectionText[] }).sections;
    const design = sections.findIndex((section) => section.markdown.trim() !== "" && section.title !== sections[0]?.title);
    const original = sections[design];
    if (original === undefined) throw new Error("the recording has no second section");
    sections[design] = {
      ...original,
      markdown: "Intro.\n\n## Rounding\n\nRound it.\n\n```md\n## not a heading\n```\n\n### Detail\n\n# Settings\n\nSet it.",
    };
    const page = pageOf(data);
    const template = sections.filter((section) => section.markdown.trim() !== "").map((section) => section.title);
    const blocks = parseMarkdown(page.proposal.markdown);
    expect(sectionsOf(blocks, [], []).map((section) => section.title)).toEqual(template);
    expect(sectionsOf(blocks, [], []).map((section) => section.number)).toEqual(template.map((_title, index) => index + 1));
    const headings = blocks.flatMap((block) => (block.kind === "heading" ? [`${String(block.level)} ${plainText(block.children)}`] : []));
    expect(headings).toEqual(expect.arrayContaining(["4 Rounding", "5 Detail", "3 Settings"]));
    expect(page.proposal.markdown).toContain("```md\n## not a heading\n```");
  });

  it("carries the server's colored code of every section, in order, and none from a recording without it", () => {
    expect(pageOf(recordedResponses()).proposal.code).toEqual([]);
    const data = recordedResponses();
    const sections = (data.revision as Api.Revision).sections;
    const block = (text: string): Api.CodeBlock => ({ info: "xini", text, spans: [{ start: 0, end: 1, role: "name" }], checked: true, problem: null });
    (data.revision as { sections: Api.SectionText[] }).sections = sections.map((section, index) =>
      index === 0 ? { ...section, code: [block("a = 1")] } : index === 1 ? { ...section, code: [block("b = 2"), block("c = 3")] } : section,
    );
    expect(pageOf(data).proposal.code?.map((code) => code.text)).toEqual(["a = 1", "b = 2", "c = 3"]);
  });

  it("marks a quoted passage by the section's heading id, with its words as they stand", () => {
    const page = pageOf(recordedResponses());
    const quoted = page.posts.find((post) => post.quote !== null)?.quote;
    expect(quoted).toMatchObject({ section: "summary", version: 1, anchor: "unchanged", current: "an attribute that is neither built in nor declared is an error" });
  });

  it("lists the open concern before the next state, naming who raised it", () => {
    const page = pageOf(recordedResponses());
    expect(page.checklist).toEqual([{ key: "openConcern", status: "open", people: [expect.objectContaining({ name: "Dev Admin" })], count: 1 }]);
  });

  it("lists a concern the author answered as waiting for its raiser, not as open", () => {
    const data = recordedResponses();
    const concern = data.posts.items.find((post) => (post as Api.Post).concern?.state === "open") as Api.Post;
    (concern as { addressed: Api.Post["addressed"] }).addressed = { revision: 2, note: "", by: concern.author, at: "2026-12-27T10:00:00Z" };
    const page = pageOf(data);
    expect(page.checklist).toEqual([
      { key: "answeredConcern", status: "pending", people: [expect.objectContaining({ name: "Dev Admin" })], count: 1, version: 2 },
    ]);
  });

  it("lets a signed-in person post and note what they read", () => {
    const page = pageOf(recordedResponses());
    expect(page.viewer?.name).toBe("Dev Admin");
    expect(page.replying).toBe("open");
    expect(page.readUpTo).toBe("post-2");
    expect(page.decider.id).toBe(DEV);
  });

  it("asks a signed-out reader to sign in, notes no read, and does not invent names", () => {
    const page = pageOf(recordedResponses(), false);
    expect(page.viewer).toBeNull();
    expect(page.replying).toBe("sign-in");
    expect(page.readUpTo).toBeNull();
    expect(page.fresh).toEqual({ first: null, count: 0 });
    expect(page.posts[0]?.author.name).toBe("Member 073f");
  });

  it("marks a passage that is no longer in the text as outdated and does not look for it", () => {
    const data = recordedResponses();
    const post = quotingPost(data);
    moveAnchor(post, { ...post.quote.position, status: "outdated", text: null, outdatedIn: 2 });
    const quoted = pageOf(data).posts.find((item) => item.quote !== null)?.quote;
    expect(quoted?.anchor).toBe("outdated");
    expect(quoted?.current).toBeNull();
    expect(quoted?.text).toBe("an attribute that is neither built in nor declared is an error");
  });

  it("marks a passage whose words changed with the words it has now, in the section it moved to", () => {
    const data = recordedResponses();
    const post = quotingPost(data);
    moveAnchor(post, { ...post.quote.position, status: "changed", section: "open-questions", text: "an unknown attribute is an error" });
    const quoted = pageOf(data).posts.find((item) => item.quote !== null)?.quote;
    expect(quoted).toMatchObject({ anchor: "changed", section: "open-questions", current: "an unknown attribute is an error", version: 1 });
  });

  it("starts the new posts at the read marker and counts only others' posts", () => {
    const data = recordedResponses();
    const [first, second] = data.posts.items;
    if (first === undefined || second === undefined) throw new Error("the recording has two posts");
    second.author.person = OTHER;
    setRead(data, { lastReadSeq: 1, unreadCount: 1, firstUnreadSeq: 2, lastSeq: 2 });
    expect(pageOf(data).fresh).toEqual({ first: "post-2", count: 1 });

    first.author.person = OTHER;
    second.author.person = DEV;
    setRead(data, { lastReadSeq: 1, unreadCount: 1, firstUnreadSeq: 2, lastSeq: 2 });
    expect(pageOf(data).fresh).toEqual({ first: null, count: 0 });

    setRead(data, { lastReadSeq: 2, unreadCount: 0, firstUnreadSeq: null, lastSeq: 2 });
    const read = pageOf(data);
    expect(read.fresh).toEqual({ first: null, count: 0 });
    // The visit still notes the read: it settles news without a post, such as a move or a declined request.
    expect(read.readUpTo).toBe("post-2");
  });

  it("keeps the agent that wrote a post, by name or without one, and nothing for the person's own post", () => {
    const data = recordedResponses();
    const [first, second] = data.posts.items;
    if (first === undefined || second === undefined) throw new Error("the recording has two posts");
    // The recording only holds people; an agent's name is set here as the server would send it.
    (first as { author: Api.Actor }).author = { ...first.author, kind: "agent", agent: "Walk agent" };
    (second as { author: Api.Actor }).author = { ...second.author, kind: "agent", agent: null };
    const page = pageOf(data);
    expect(page.posts.map((post) => post.agent)).toEqual(["Walk agent", ""]);
    (first as { author: Api.Actor }).author = { ...first.author, kind: "person", agent: null };
    expect(pageOf(data).posts[0]?.agent).toBeNull();
  });

  it("draws no divider on a first visit, yet moves the read marker to the end", () => {
    const data = recordedResponses();
    const [first, second] = data.posts.items;
    if (first === undefined || second === undefined) throw new Error("the recording has two posts");
    first.author.person = OTHER;
    second.author.person = OTHER;
    setRead(data, { lastReadSeq: 0, unreadCount: 2, firstUnreadSeq: 1, lastSeq: 2 });
    const page = pageOf(data);
    expect(page.fresh).toEqual({ first: null, count: 0 });
    expect(page.readUpTo).toBe("post-2");
  });

  it("keeps a hidden post it may not read as a stub without words, and pins an open review round once", () => {
    const data = recordedResponses();
    const [first, second] = data.posts.items;
    if (first === undefined || second === undefined) throw new Error("the recording has two posts");
    (first as { body: string | null }).body = null;
    second.kind = "review";
    (data.discussion as { reviews: unknown[] }).reviews = [
      { round: 1, post: 2, revision: 1, openedAt: "", openedBy: { person: DEV, kind: "person" }, endsOn: "2027-01-09", closed: false, extensions: [] },
    ];
    const page = pageOf(data);
    // Everyone sees that a moderator hid a post, signed in or not; nobody who may not read it sees its words.
    for (const signedIn of [true, false]) {
      const posts = pageOf(data, signedIn).posts;
      expect(posts).toHaveLength(1);
      expect(posts[0]).toMatchObject({ id: `post-${String(first.seq)}`, withheld: true, hidden: true, body: "" });
    }
    expect(page.reviewRound).toMatchObject({ round: 1, ends: "2027-01-09", body: second.body });
  });

  it("pins a round that opened with the review state without a post, names the agent that opened it, and shifts the guard by its extensions", () => {
    const data = recordedResponses();
    (data.discussion as { reviews: unknown[] }).reviews = [
      { round: 1, post: null, revision: 1, openedAt: "", openedBy: { person: DEV, kind: "person" }, endsOn: "2026-12-10", closed: true, extensions: [] },
      {
        round: 2,
        post: null,
        revision: null,
        openedAt: "2026-12-20T09:00:00Z",
        openedBy: { person: DEV, kind: "agent", agent: "Claude" },
        endsOn: "2027-01-06",
        endsAt: "2027-01-06T09:00:00Z",
        closed: false,
        extensions: [{ seq: 1, oldEndsOn: "2027-01-03", newEndsOn: "2027-01-06", at: "", actor: { person: DEV, kind: "person" }, reason: "x" }],
      },
    ];
    const page = pageOf(data);
    expect(page.reviewRound).toMatchObject({ round: 2, agent: "Claude", ends: "2027-01-06", endsAt: "2027-01-06T09:00:00Z", revision: null, body: "" });
    expect(page.posts.length).toBe(data.posts.items.length);
    expect(extensionOf(data.discussion.reviews)).toBe(3 * 24 * 60 * 60 * 1000);
    expect(extensionOf([])).toBe(0);
    const option = { guards: { minimumReviewDays: 14 }, refusals: [{ reason: "review-period" }] } as unknown as Api.TransitionOption;
    expect(opensAtOf(option, "2026-12-20T09:00:00.000Z", extensionOf(data.discussion.reviews))).toBe("2027-01-06T09:00:00.000Z");
  });

  it("keeps the acceptance pinned when a delivery without a note follows, and names the delivery on its card", () => {
    const data = recordedResponses();
    const [first, second] = data.posts.items;
    if (first === undefined || second === undefined) throw new Error("the recording has two posts");
    first.kind = "decision";
    (first as { body: string | null }).body = "Good idea, comes in 0.5.";
    second.kind = "decision";
    (second as { body: string | null }).body = "";
    (data.discussion as { phase: string }).phase = "decided";
    const view = (post: number, from: string, to: string, outcome: string): Api.DecisionView => ({
      post,
      decidedAt: `2026-12-2${String(post + 6)}T10:00:00Z`,
      decidedBy: { person: DEV, kind: "person" },
      from,
      to,
      revision: 1,
      outcome,
      reason: post === first.seq ? "Good idea, comes in 0.5." : "",
      answers: [],
    });
    const decisions = [view(first.seq, "review", "accepted", "Accepted"), view(second.seq, "accepted", "implemented", "Implemented")];
    const page = (given: readonly Api.DecisionView[]) =>
      pageDataOf(
        {
          session: { status: "signed-in", account: data.session as Api.Account },
          project: data.project as Api.Project,
          template: data.template as Api.TemplateVersion,
          proposal: data.proposal as Api.Proposal,
          revision: data.revision as Api.Revision,
          diff: null,
          positions: data.positions as Api.Position[],
          discussion: data.discussion as Api.Discussion,
          posts: data.posts.items as Api.Post[],
          people: [],
          decisions: given,
        },
        options,
      );

    const kept = page(decisions);
    expect(kept.review?.decision).toMatchObject({ post: `post-${String(first.seq)}`, reason: "Good idea, comes in 0.5.", followedBy: { outcome: "Implemented", to: "implemented" } });
    // Neither decision repeats in the stream: the card carries both.
    expect(kept.posts).toHaveLength(0);

    // A newest decision that does not follow the earlier one stays pinned itself, empty as it is.
    const apart = page([decisions[0] as Api.DecisionView, view(second.seq, "review", "implemented", "Implemented")]);
    expect(apart.review?.decision).toMatchObject({ post: `post-${String(second.seq)}`, followedBy: null });
    expect(apart.posts.map((post) => post.id)).toEqual([`post-${String(first.seq)}`]);
  });

  it("names a closed discussion closed", () => {
    const data = recordedResponses();
    data.discussion.phase = "closed";
    expect(pageOf(data).replying).toBe("closed");
  });

  it("tells a reader of the project that they only read, and offers them no position", () => {
    const data = recordedResponses();
    (data.discussion as { mayPost?: boolean }).mayPost = false;
    const page = pageOf(data);
    expect(page.replying).toBe("reader");
    expect(page.review?.mayTakePosition ?? false).toBe(false);
    data.discussion.phase = "closed";
    expect(pageOf(data).replying).toBe("closed");
  });

  it("lets a person post when the server says so or says nothing, as older servers do", () => {
    const data = recordedResponses();
    (data.discussion as { mayPost?: boolean }).mayPost = true;
    expect(pageOf(data).replying).toBe("open");
    delete (data.discussion as { mayPost?: boolean }).mayPost;
    expect(pageOf(data).replying).toBe("open");
  });
});

describe("people", () => {
  it("get initials and a tint that stays", () => {
    expect(initialsOf("Mara Lind")).toBe("ML");
    expect(initialsOf("Tomás de la Ferreira")).toBe("TF");
    expect(initialsOf("dev")).toBe("D");
    expect(initialsOf("  ")).toBe("?");
    expect(tintOf(DEV)).toBe(tintOf(DEV));
  });
});

/**
 * Creates the source over a stand-in of the server.
 *
 * @param data - the responses
 * @param override - answers some requests differently
 * @returns the source and the requests the stand-in saw
 */
function sourceOver(data: Recorded = recordedResponses(), override?: Override) {
  const server = recordedServer(data, override);
  const api = createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" });
  return { source: createApiProposalSource(api, options), seen: server.seen };
}

describe("the source", () => {
  it("loads a proposal by its display number as well as by its number", async () => {
    const { source } = sourceOver();
    expect((await source.load("xini", "XIP-0004", "")).proposal.title).toBe("Attributes");
    expect((await source.load("xini", "4", "")).proposal.title).toBe("Attributes");
  });

  it("names people for a signed-out reader from the project's people, never from the admin-only accounts", async () => {
    const { source, seen } = sourceOver(recordedResponses(), (request) =>
      request.url === "/api/v1/session" ? jsonResponse(401, { type: "about:blank", status: 401 }, "application/problem+json") : undefined,
    );
    const page = await source.load("xini", "4", "");
    expect(page.viewer).toBeNull();
    expect(page.posts[0]?.author.name).toBe("Dev Admin");
    expect(page.decider.name).toBe("Dev Admin");
    expect(seen.some((request) => request.url.startsWith("/api/v1/accounts"))).toBe(false);
    const asked = seen.filter((request) => request.url.startsWith("/api/v1/projects/xini/people?"));
    expect(asked).toHaveLength(1);
    expect(new URLSearchParams(asked[0]?.url.split("?")[1]).getAll("id")).toContain(DEV);
  });

  it("falls back to the given names when naming people fails, and still shows the page", async () => {
    const { source } = sourceOver(recordedResponses(), (request) =>
      request.url.startsWith("/api/v1/session")
        ? jsonResponse(401, { type: "about:blank", status: 401 }, "application/problem+json")
        : request.url.startsWith("/api/v1/projects/xini/people")
          ? jsonResponse(500, { type: "about:blank", status: 500 }, "application/problem+json")
          : undefined,
    );
    const page = await source.load("xini", "4", "");
    expect(page.posts[0]?.author.name).toBe(`Member ${DEV.slice(0, 4)}`);
  });

  it("refuses a number that names no proposal without asking the server", async () => {
    const { source, seen } = sourceOver();
    await expect(source.load("xini", "four", "")).rejects.toMatchObject({ kind: "not-found" });
    expect(seen).toEqual([]);
  });

  it("sends a reply to the thread's first post, and a quote of a whole post or of words picked in it", async () => {
    const { source, seen } = sourceOver(recordedResponses(), (request) =>
      request.method === "POST" ? jsonResponse(201, { seq: 3 }) : undefined,
    );
    await source.load("xini", "4", "");
    await source.reply("xini", "4", { body: "Agreed.", replyTo: "post-1" });
    await source.reply("xini", "4", { body: "Same here.", replyTo: null, quoting: { post: "post-2", text: null } });
    // The words picked read as rendered on the page; the server gets them as written, the code marks included.
    await source.reply("xini", "4", { body: "Yes.", replyTo: null, quoting: { post: "post-2", text: " with --strict turning it " } });
    const posts = seen.filter((request) => request.method === "POST");
    expect(posts.map((request) => request.url)).toEqual(Array.from({ length: 3 }, () => "/api/v1/projects/xini/discussions/4/posts"));
    expect(posts[0]?.body).toEqual({ body: "Agreed.", replyTo: 1 });
    expect(posts[1]?.body).toEqual({ body: "Same here.", quotedPost: { seq: 2 } });
    expect(posts[2]?.body).toEqual({ body: "Yes.", quotedPost: { seq: 2, excerpt: "with `--strict` turning it" } });
    expect(posts.every((request) => request.headers["X-XSRF-TOKEN"] === "recorded")).toBe(true);
  });

  it("finds the discussion of a proposal it has not loaded before posting to it", async () => {
    const { source, seen } = sourceOver(recordedResponses(), (request) =>
      request.method === "POST" ? jsonResponse(201, { seq: 3 }) : undefined,
    );
    await source.reply("xini", "4", { body: "First.", replyTo: null });
    expect(seen.map((request) => `${request.method} ${request.url}`)).toEqual([
      "GET /api/v1/projects/xini/proposals/4/discussion",
      "POST /api/v1/projects/xini/discussions/4/posts",
    ]);
  });

  it("tells the watch controls after a post, since writing one makes the person watch the proposal", async () => {
    const { source } = sourceOver(recordedResponses(), (request) =>
      request.method === "POST" ? jsonResponse(201, { seq: 3 }) : undefined,
    );
    const heard: unknown[] = [];
    const listener = (event: Event) => heard.push((event as CustomEvent).detail);
    window.addEventListener(WATCH_CHANGED, listener);
    try {
      await source.reply("xini", "4", { body: "First.", replyTo: null });
    } finally {
      window.removeEventListener(WATCH_CHANGED, listener);
    }
    expect(heard).toEqual([{ project: "xini", number: 4 }]);
  });

  it("notes a read up to a post", async () => {
    const { source, seen } = sourceOver();
    await source.markRead("xini", "4", "post-2");
    const put = seen.find((request) => request.method === "PUT");
    expect(put?.url).toBe("/api/v1/projects/xini/discussions/4/read");
    expect(put?.body).toEqual({ upTo: 2 });
  });
});

describe("the proposal page over recorded responses", () => {
  it("shows the text, the marked passage and the discussion, and notes the read", async () => {
    const { source, seen } = sourceOver();
    render(<ProposalPage source={source} project="xini" number="4" viewerId="" onViewerChange={() => undefined} />);
    expect(await screen.findByRole("heading", { level: 1, name: "Attributes" })).toBeTruthy();
    expect(screen.queryByText("Demo data")).toBeNull();
    expect(document.getElementById("passage-2")?.textContent).toBe("an attribute that is neither built in nor declared is an error");
    expect(screen.getAllByText("Can a file carry several", { exact: false }).length).toBeGreaterThan(0);
    await waitFor(() => expect(seen.some((request) => request.method === "PUT")).toBe(true));
  });

  it("says honestly that a quoted passage is no longer in the text", async () => {
    const data = recordedResponses();
    const post = quotingPost(data);
    moveAnchor(post, { ...post.quote.position, status: "outdated", text: null, outdatedIn: 2 });
    const { source } = sourceOver(data);
    render(<ProposalPage source={source} project="xini" number="4" viewerId="" onViewerChange={() => undefined} />);
    expect(await screen.findByText("Summary · v1 · No longer in the current text")).toBeTruthy();
    expect(document.getElementById("passage-2")).toBeNull();
    expect(screen.getByRole("note").textContent).toBe("1 quoted passage is no longer in this version of the text.");
  });

  it("posts a reply, empties the field and shows the discussion again", async () => {
    let stored = false;
    const data = recordedResponses();
    const { source, seen } = sourceOver(data, (request) => {
      if (request.method === "POST") {
        stored = true;
        return jsonResponse(201, { seq: 3 });
      }
      return undefined;
    });
    render(<ProposalPage source={source} project="xini" number="4" viewerId="" onViewerChange={() => undefined} />);
    const field = await screen.findByRole("textbox", { name: "Your reply" });
    fireEvent.change(field, { target: { value: "Looks right to me." } });
    fireEvent.click(screen.getByRole("button", { name: "Post" }));
    expect(await screen.findByText("Your reply is posted.")).toBeTruthy();
    expect(stored).toBe(true);
    expect((screen.getByRole("textbox", { name: "Your reply" }) as HTMLTextAreaElement).value).toBe("");
    expect(seen.filter((request) => request.url === "/api/v1/projects/xini/proposals/4").length).toBe(2);
  });

  it("keeps the text and says so when the reply is not stored", async () => {
    const { source } = sourceOver(recordedResponses(), (request) =>
      request.method === "POST" ? jsonResponse(500, { title: "Internal Server Error", status: 500 }, "application/problem+json") : undefined,
    );
    render(<ProposalPage source={source} project="xini" number="4" viewerId="" onViewerChange={() => undefined} />);
    const field = await screen.findByRole("textbox", { name: "Your reply" });
    fireEvent.change(field, { target: { value: "Keep me." } });
    fireEvent.click(screen.getByRole("button", { name: "Post" }));
    expect(await screen.findByText("Your reply was not sent. Your text stays in the field, try again.")).toBeTruthy();
    expect((screen.getByRole("textbox", { name: "Your reply" }) as HTMLTextAreaElement).value).toBe("Keep me.");
  });

  it("asks a signed-out reader to sign in instead of offering a field", async () => {
    const { source } = sourceOver(recordedResponses(), (request) =>
      request.url === "/api/v1/session" ? jsonResponse(401, { status: 401 }, "application/problem+json") : undefined,
    );
    render(
      <ProposalPage source={source} project="xini" number="4" viewerId="" onViewerChange={() => undefined} signInHref="/sign-in?next=%2Fp%2Fxini%2F4" />,
    );
    const discussion = await screen.findByRole("region", { name: "Discussion" });
    expect(within(discussion).queryByRole("textbox")).toBeNull();
    // Reply and Quote would lead nowhere signed out; the sign-in link is the way to take part.
    expect(within(discussion).queryAllByRole("button", { name: "Reply" })).toHaveLength(0);
    expect(within(discussion).queryAllByRole("button", { name: "Quote" })).toHaveLength(0);
    expect(within(discussion).getByRole("link", { name: "Sign in" }).getAttribute("href")).toBe("/sign-in?next=%2Fp%2Fxini%2F4");
  });

  it("names a proposal that does not exist instead of offering only a retry", async () => {
    const { source } = sourceOver(recordedResponses(), (request) =>
      request.url.startsWith("/api/v1/projects/xini/proposals/4") ? jsonResponse(404, { title: "Not Found", status: 404 }, "application/problem+json") : undefined,
    );
    render(<ProposalPage source={source} project="xini" number="4" viewerId="" onViewerChange={() => undefined} projectHref="/p/xini" />);
    expect((await screen.findByRole("alert")).textContent).toBe("There is no such proposal in this project.");
    expect(screen.getByRole("link", { name: "All proposals" }).getAttribute("href")).toBe("/p/xini");
  });
});
