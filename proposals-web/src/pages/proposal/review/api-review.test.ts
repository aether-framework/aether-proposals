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
 * Tests of the review over the server's API: the requests each action sends, the review the page data carries, and
 * how a selection in the rendered text is found in the section's Markdown.
 *
 * @packageDocumentation
 */

import { describe, expect, it } from "vitest";

import { createApiClient } from "@/api/client.ts";
import { jsonResponse, recordedResponses, recordedServer } from "@/api/recorded/recorded-server.ts";
import "@/i18n/i18n.ts";
import { createApiProposalSource, sourceOfSelection } from "@/pages/proposal/api-source.ts";
import { blockedMoves, maySeeDecide, stateMoves, type Review, type ReviewTransition } from "@/pages/proposal/review/review-model.ts";

const options = { unknownName: (id: string) => `Member ${id.slice(0, 4)}` };

/**
 * A source over the recorded responses that answers every write with an empty success.
 *
 * @returns the source and the requests the stand-in saw
 */
function writingSource() {
  const server = recordedServer(recordedResponses(), (request) =>
    request.method === "GET" ? undefined : request.method === "POST" && request.url.endsWith("/posts") ? jsonResponse(201, { seq: 9 }) : jsonResponse(200, {}),
  );
  const api = createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" });
  return { source: createApiProposalSource(api, options), seen: server.seen };
}

describe("the review's requests", () => {
  it("sets, changes and withdraws a position on the version; a position carries its reason, a withdrawal posts it", async () => {
    const { source, seen } = writingSource();
    await source.load("xini", "4", "");
    const review = source.review;
    if (review === undefined) throw new Error("the API source offers reviewing");
    await review.setPosition("xini", "4", 1, "concern", "");
    await review.setPosition("xini", "4", 1, "objection", "  Too broad  ");
    await review.setPosition("xini", "4", 1, null, "");
    await review.setPosition("xini", "4", 1, null, " Settled now ");
    const writes = seen.filter((request) => request.method !== "GET");
    expect(writes.map((request) => `${request.method} ${request.url}`)).toEqual([
      "PUT /api/v1/projects/xini/proposals/4/revisions/1/positions/mine",
      "PUT /api/v1/projects/xini/proposals/4/revisions/1/positions/mine",
      "DELETE /api/v1/projects/xini/proposals/4/revisions/1/positions/mine",
      "DELETE /api/v1/projects/xini/proposals/4/revisions/1/positions/mine",
      "POST /api/v1/projects/xini/discussions/4/posts",
    ]);
    expect(writes[0]?.body).toEqual({ stance: "concern" });
    expect(writes[1]?.body).toEqual({ stance: "objection", reason: "Too broad" });
    expect(writes[4]?.body).toEqual({ body: "Settled now" });
  });

  it("changes the state, asks for a change, and decides with answers by post and by person", async () => {
    const { source, seen } = writingSource();
    await source.load("xini", "4", "");
    const review = source.review;
    if (review === undefined) throw new Error("the API source offers reviewing");
    await review.changeState("xini", "4", { from: "review", to: "draft", reason: " Another pass ", ask: false });
    await review.changeState("xini", "4", { from: "review", to: "draft", reason: "", ask: true });
    await review.decide("xini", "4", {
      from: "review",
      to: "accepted",
      revision: 1,
      reason: "Clear.",
      answers: [{ post: "post-2", answer: " Warns now " }, { person: "p1", answer: "Noted" }],
    });
    const writes = seen.filter((request) => request.method !== "GET");
    expect(writes.map((request) => request.url)).toEqual([
      "/api/v1/projects/xini/proposals/4/state",
      "/api/v1/projects/xini/proposals/4/asks",
      "/api/v1/projects/xini/proposals/4/decisions",
    ]);
    expect(writes[0]?.body).toEqual({ from: "review", to: "draft", reason: "Another pass" });
    expect(writes[2]?.body).toEqual({
      from: "review",
      to: "accepted",
      revision: 1,
      reason: "Clear.",
      answers: [{ post: 2, answer: "Warns now" }, { person: "p1", answer: "Noted" }],
    });
  });

  it("resolves, reopens and marks a post answered by its number in the discussion", async () => {
    const { source, seen } = writingSource();
    await source.load("xini", "4", "");
    const review = source.review;
    if (review === undefined) throw new Error("the API source offers reviewing");
    await review.resolveConcern("xini", "4", "post-2", " Settled ", 1);
    await review.reopenConcern("xini", "4", "post-2");
    await review.address("xini", "4", "post-2", 1, "See the summary");
    const writes = seen.filter((request) => request.method !== "GET");
    expect(writes.map((request) => `${request.method} ${request.url}`)).toEqual([
      "POST /api/v1/projects/xini/discussions/4/posts/2/concern/resolution",
      "DELETE /api/v1/projects/xini/discussions/4/posts/2/concern/resolution",
      "POST /api/v1/projects/xini/discussions/4/posts/2/addressed",
    ]);
    expect(writes[0]?.body).toEqual({ note: "Settled", revision: 1 });
    expect(writes[2]?.body).toEqual({ revision: 1, note: "See the summary" });
  });

  it("edits a post from the wording it shows, reads its wordings, and hides and restores it", async () => {
    const server = recordedServer(recordedResponses(), (request) =>
      request.url.endsWith("/posts/2/history")
        ? jsonResponse(200, {
            post: {},
            versions: [{ version: 1, body: "First.", at: "2026-12-20T10:00:00Z", actor: {} }],
            moderation: [],
            addressed: [],
          })
        : request.method === "GET"
          ? undefined
          : jsonResponse(200, {}),
    );
    const source = createApiProposalSource(createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" }), options);
    const page = await source.load("xini", "4", "");
    expect(page.posts.find((post) => post.id === "post-2")).toMatchObject({ version: 1, edited: null, kind: "comment" });
    const review = source.review;
    if (review === undefined) throw new Error("the API source offers reviewing");
    await review.editPost("xini", "4", "post-2", " Better words. ", 1);
    expect(await review.postHistory("xini", "4", "post-2")).toEqual([{ version: 1, body: "First.", at: "2026-12-20T10:00:00Z" }]);
    await review.hidePost("xini", "4", "post-2", " Off topic ");
    await review.restorePost("xini", "4", "post-2");
    const writes = server.seen.filter((request) => request.method !== "GET");
    expect(writes.map((request) => `${request.method} ${request.url}`)).toEqual([
      "PUT /api/v1/projects/xini/discussions/4/posts/2",
      "POST /api/v1/projects/xini/discussions/4/posts/2/hide",
      "POST /api/v1/projects/xini/discussions/4/posts/2/restore",
    ]);
    expect(writes[0]?.body).toEqual({ body: "Better words.", version: 1 });
    expect(writes[1]?.body).toEqual({ reason: "Off topic" });
  });
});

describe("the review in the page's data", () => {
  it("carries open requests without the asker among those waited for, and declined requests with their reason", async () => {
    const data = recordedResponses();
    const author = data.proposal.authors[0] as string;
    const actor = { person: author, kind: "person" as const };
    const proposal = {
      ...data.proposal,
      asks: [{ seq: 4, at: "2026-12-27T10:00:00Z", actor, from: "draft", to: "review", reason: "Ready", revision: 2, waitingFor: [author, "d1"], mayDecline: false }],
      declined: [{ seq: 3, kind: "ask-declined", at: "2026-12-26T10:00:00Z", actor: { person: "d1", kind: "person" as const }, from: "draft", to: "accepted", reason: "Too early" }],
    };
    const server = recordedServer({ ...data, proposal } as typeof data, (request) =>
      request.method === "POST" ? jsonResponse(201, { seq: 5, kind: "ask-declined", at: "2026-12-27T11:00:00Z", actor, to: "review", reason: "No" }) : undefined,
    );
    const source = createApiProposalSource(createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" }), options);
    const review = (await source.load("xini", "4", "")).review;
    expect(review?.asks).toHaveLength(1);
    expect(review?.asks[0]?.to).toBe("review");
    expect(review?.asks[0]?.waitingFor.map((person) => person.id)).toEqual(["d1"]);
    expect(review?.asks[0]?.mayDecline).toBe(false);
    expect(review?.declined.map((entry) => [entry.by.id, entry.to, entry.reason])).toEqual([["d1", "accepted", "Too early"]]);
    await source.review?.declineAsk("xini", "4", { to: "review", reason: "No" });
    const write = server.seen.find((request) => request.method === "POST");
    expect(write?.url).toBe("/api/v1/projects/xini/proposals/4/asks/declines");
    expect(write?.body).toEqual({ to: "review", reason: "No" });
  });

  it("names the parts a move to review still misses by the template, and keeps why asking is closed", async () => {
    const data = recordedResponses();
    const closed = { to: "review", name: "Review", kind: "review", who: ["owner"], allowed: false, ask: [], askAllowed: false };
    const proposal = {
      ...data.proposal,
      transitions: [
        {
          ...data.proposal.transitions[0],
          ...closed,
          refusals: [{ reason: "required-missing", detail: "Fill in Motivation", missing: ["title", "group", "target", "motivation", "gone"] }],
          askRefusals: [{ reason: "review-period", detail: null }],
        },
      ],
    };
    const server = recordedServer({ ...data, proposal } as typeof data);
    const source = createApiProposalSource(createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" }), options);
    const review = (await source.load("xini", "4", "")).review;
    const move = review?.transitions[0];
    expect(move?.refusals[0]?.missing).toEqual([
      { key: "title", kind: "title", name: "title" },
      { key: "group", kind: "group", name: "group" },
      { key: "target", kind: "field", name: "Target" },
      { key: "motivation", kind: "section", name: "Motivation" },
      { key: "gone", kind: "section", name: "gone" },
    ]);
    expect(move?.askRefusals).toEqual([{ reason: "review-period", detail: null, missing: [] }]);
  });

  it("counts the required parts still empty before the next state, and never claims them filled", async () => {
    const data = recordedResponses();
    const guards = { ...data.proposal.transitions[0]?.guards, requiredFilled: true };
    const refusal = (missing: string[]) => ({ reason: "required-missing", detail: null, missing });
    const pageWith = async (refusals: readonly object[]) => {
      const proposal = { ...data.proposal, transitions: [{ ...data.proposal.transitions[0], guards, allowed: refusals.length === 0, refusals }] };
      const server = recordedServer({ ...data, proposal } as typeof data);
      return createApiProposalSource(createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" }), options).load("xini", "4", "");
    };
    const item = async (refusals: readonly object[]) => (await pageWith(refusals)).checklist.find((entry) => entry.key === "sectionsFilled");
    expect(await item([refusal(["target", "motivation", "design"])])).toMatchObject({ status: "pending", count: 3 });
    expect(await item([{ reason: "no-version", detail: null }])).toMatchObject({ status: "pending", count: 0 });
    expect(await item([])).toMatchObject({ status: "met", count: 0 });
  });

  it("keeps the version a carried position was set on, for its holder, the counts and the decider", async () => {
    const data = recordedResponses();
    const me = (data.session as { id: string }).id;
    const other = "5b9d2c41-0000-4000-8000-000000000001";
    const positions = [
      { revision: 1, carried: true, actor: { person: me, kind: "person" }, stance: "objection" },
      { revision: 1, carried: false, actor: { person: other, kind: "person" }, stance: "concern" },
    ];
    const server = recordedServer({ ...data, positions } as typeof data);
    const page = await createApiProposalSource(createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" }), options).load("xini", "4", "");
    expect(page.review?.mine).toEqual({ stance: "objection", carried: true, revision: 1 });
    expect(page.positions.carried).toEqual({ [me]: 1 });
    expect(page.review?.held.map((held) => [held.person.id, held.carriedFrom])).toEqual([
      [me, 1],
      [other, null],
    ]);
  });

  it("knows whether the newest version came after the proposal entered its state", async () => {
    const load = async (enteredAt: string) => {
      const data = recordedResponses();
      const proposal = { ...data.proposal, proposal: { ...data.proposal.proposal, stateEnteredAt: enteredAt } };
      const server = recordedServer({ ...data, proposal } as typeof data);
      return createApiProposalSource(createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" }), options).load("xini", "4", "");
    };
    const published = Date.parse(recordedResponses().revision.createdAt);
    expect((await load(new Date(published + 60_000).toISOString())).review?.revisedInState).toBe(false);
    expect((await load(new Date(published - 60_000).toISOString())).review?.revisedInState).toBe(true);
  });

  it("carries the version, the open concerns and what the person may do", async () => {
    const { source } = writingSource();
    const page = await source.load("xini", "4", "");
    const review = page.review;
    if (review === undefined) throw new Error("the page carries a review");
    expect(review.revision).toBe(page.proposal.version);
    expect(review.openConcerns.map((concern) => concern.post)).toEqual(
      page.posts.filter((post) => post.concern && post.resolved === null).map((post) => post.id),
    );
    expect(review.held.every((held) => held.stance !== ("support" as string))).toBe(true);
  });
});

describe("who sees what", () => {
  /**
   * Builds a review with the given transitions and nothing else.
   *
   * @param transitions - the moves out of the state
   * @returns the review
   */
  const reviewWith = (transitions: readonly ReviewTransition[]): Review => ({
    revision: 1,
    state: "review",
    mine: null,
    mayTakePosition: true,
    positions: [],
    transitions,
    openConcerns: [],
    held: [],
    decision: null,
    moderates: false,
    answers: false,
    authored: false,
    asks: [],
    declined: [],
  });
  const accept: ReviewTransition = { to: "accepted", name: "Accepted", kind: "accepted", decided: true, allowed: true, refusals: [], askAllowed: false };
  const back: ReviewTransition = { to: "draft", name: "Draft", kind: "draft", decided: false, allowed: false, refusals: [], askAllowed: false };

  it("offers Decide only where the role may reach a decided state", () => {
    expect(maySeeDecide(reviewWith([accept]))).toBe(true);
    expect(maySeeDecide(reviewWith([{ ...accept, allowed: false, refusals: [{ reason: "open-objections", detail: null }] }]))).toBe(true);
    expect(maySeeDecide(reviewWith([{ ...accept, allowed: false, refusals: [{ reason: "role", detail: null }] }]))).toBe(false);
    expect(maySeeDecide(reviewWith([back]))).toBe(false);
    expect(maySeeDecide(undefined)).toBe(false);
  });

  it("offers a change of state only for moves made or asked for that are no decision", () => {
    expect(stateMoves(reviewWith([accept, back]))).toEqual([]);
    expect(stateMoves(reviewWith([accept, { ...back, askAllowed: true }])).map((move) => move.to)).toEqual(["draft"]);
  });

  it("shows a closed move with what is in the way, but never one the role cannot reach or a decision", () => {
    const empty = { reason: "required-missing", detail: null, missing: [{ key: "motivation", kind: "section" as const, name: "Motivation" }] };
    const note = { reason: "decision-note", detail: null };
    const role = { reason: "role", detail: null };
    expect(blockedMoves(reviewWith([{ ...back, refusals: [empty, note] }]))).toEqual([{ transition: { ...back, refusals: [empty, note] }, ask: false, refusals: [empty] }]);
    const asking = { ...back, refusals: [role], askRefusals: [{ reason: "no-version", detail: null }] };
    expect(blockedMoves(reviewWith([asking]))).toEqual([{ transition: asking, ask: true, refusals: [{ reason: "no-version", detail: null }] }]);
    expect(blockedMoves(reviewWith([{ ...back, refusals: [role] }]))).toEqual([]);
    expect(blockedMoves(reviewWith([{ ...back, refusals: [role], askRefusals: [role] }]))).toEqual([]);
    expect(blockedMoves(reviewWith([{ ...back, refusals: [note] }]))).toEqual([]);
    expect(blockedMoves(reviewWith([{ ...accept, allowed: false, refusals: [empty] }]))).toEqual([]);
    expect(blockedMoves(reviewWith([{ ...back, allowed: true }, { ...back, askAllowed: true, refusals: [role] }]))).toEqual([]);
    expect(blockedMoves(undefined)).toEqual([]);
  });
});

describe("a selection in the rendered text", () => {
  it("is found as the Markdown writes it", () => {
    expect(sourceOfSelection("One attribute per line.", "attribute per")).toBe("attribute per");
    expect(sourceOfSelection("It is **an error** at XINI level.", "an error at XINI")).toBe("**an error** at XINI");
    expect(sourceOfSelection("Use `#[old]`\nfor it.", "#[old] for")).toBe("`#[old]`\nfor");
    expect(sourceOfSelection("Nothing here.", "missing words")).toBeNull();
  });
});
