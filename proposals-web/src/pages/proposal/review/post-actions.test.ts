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
 * Tests of which review actions a post offers: "I answered this" belongs under an open concern someone else raised,
 * while the proposal can still change, and only for a person who may answer it.
 *
 * @packageDocumentation
 */

import { describe, expect, it } from "vitest";

import { ERIK, JONAS } from "@/pages/proposal/demo/demo-source.ts";
import type { Person, Post, StateKind } from "@/pages/proposal/proposal-source.ts";
import { postActions } from "@/pages/proposal/review/post-actions.tsx";
import type { ReviewContextValue } from "@/pages/proposal/review/review-context.ts";

/**
 * A post by Jonas.
 *
 * @param fields - what differs from an open concern
 * @returns the post
 */
function post(fields: Partial<Post> = {}): Post {
  return { id: "post-1", author: JONAS, replyTo: null, at: "2026-12-23T09:00:00Z", quote: null, body: "Why?", concern: true, resolved: null, replies: 0, addressed: null, ...fields };
}

/**
 * The part of the review context the actions read.
 *
 * @param viewer - who looks
 * @param kind - the kind of the proposal's state
 * @param answers - whether the viewer may answer concerns
 * @returns the context
 */
function context(viewer: Person | null, kind: StateKind = "review", answers = true): Pick<ReviewContextValue, "data" | "review"> {
  const state = { key: kind, label: kind, kind };
  return {
    data: { viewer, workflow: { path: [state], closed: [], current: state, next: null, since: "2026-12-01" } },
    review: { answers, moderates: false },
  } as unknown as Pick<ReviewContextValue, "data" | "review">;
}

describe("I answered this", () => {
  it("shows under an open concern someone else raised, for a person who may answer it", () => {
    expect(postActions(post(), context(ERIK)).mark).toBe(true);
  });

  it("stays away from a question, a reply or any post that is no concern", () => {
    expect(postActions(post({ concern: false }), context(ERIK)).mark).toBe(false);
    expect(postActions(post({ concern: false, replyTo: "post-0" }), context(ERIK)).mark).toBe(false);
  });

  it("stays away from the answerer's own posts, concerns included", () => {
    expect(postActions(post({ author: ERIK }), context(ERIK)).mark).toBe(false);
  });

  it("stays away from a concern already answered, resolved or hidden", () => {
    expect(postActions(post({ addressed: { version: 2, note: "" } }), context(ERIK)).mark).toBe(false);
    expect(postActions(post({ resolved: { how: "resolved", version: 2, note: "" } }), context(ERIK)).mark).toBe(false);
    expect(postActions(post({ hidden: true }), context(ERIK)).mark).toBe(false);
  });

  it("stays away once the proposal is decided", () => {
    for (const kind of ["accepted", "delivered", "closed"] as const) expect(postActions(post(), context(ERIK, kind)).mark).toBe(false);
  });

  it("stays away from people who may not answer, and from readers without an account", () => {
    expect(postActions(post(), context(ERIK, "review", false)).mark).toBe(false);
    expect(postActions(post(), context(null, "review", false)).mark).toBe(false);
  });
});
