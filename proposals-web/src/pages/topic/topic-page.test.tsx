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

import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError, type ApiClient } from "@/api/client.ts";
import type * as Api from "@/api/types.ts";
import { changeLanguage } from "@/i18n/i18n.ts";
import { TopicPage } from "@/pages/topic/topic-page.tsx";

const ADA = "00000000-0000-4000-8000-00000000000a";
const BEN = "00000000-0000-4000-8000-00000000000b";

/**
 * Makes a post of the topic.
 *
 * @param seq - its number
 * @param person - who wrote it
 * @param body - what it says
 * @returns the post
 */
function post(seq: number, person: string, body: string): Api.Post {
  return { seq, kind: "comment", author: { person, kind: "person" }, body, createdAt: "2026-12-20T10:00:00Z", replies: 0 } as Api.Post;
}

/**
 * Makes a client that serves one topic.
 *
 * @param discussion - what the discussion read answers, or the error it throws
 * @param posts - the posts
 * @returns the client and its spies
 */
function client(discussion: Partial<Api.Discussion> | Error, posts: Api.Post[]) {
  const writePost = vi.fn((_key: string, _number: number, written: Api.NewPost) => {
    posts.push(post(posts.length + 1, ADA, written.body));
    return Promise.resolve(posts.at(-1));
  });
  const markRead = vi.fn(() => Promise.resolve({}));
  const resolveTopic = vi.fn(() => Promise.resolve({}));
  const promoteTopic = vi.fn(() => Promise.resolve({ proposal: 12, topic: 7 }));
  const api = {
    session: () => Promise.resolve({ status: "signed-in", account: { id: ADA, displayName: "Ada Lovelace" } }),
    project: () => Promise.resolve({ key: "XINI", name: "XINI Format" }),
    discussion: () =>
      discussion instanceof Error
        ? Promise.reject(discussion)
        : Promise.resolve({ number: 7, kind: "topic", title: "Should arrays be typed?", proposal: null, phase: "open", lastSeq: posts.length, reviews: [], decisions: [], read: { lastReadSeq: 0 }, createdAt: "2026-12-20T10:00:00Z", ...discussion }),
    allPosts: () => Promise.resolve([...posts]),
    people: () => Promise.resolve([{ id: BEN, username: "ben", displayName: "Ben Hopper" }]),
    writePost,
    markRead,
    resolveTopic,
    promoteTopic,
    template: () => Promise.resolve({ definition: { groups: [{ id: "core", name: "Core" }] } }),
  } as unknown as ApiClient;
  return { api, writePost, markRead, resolveTopic, promoteTopic };
}

beforeEach(async () => {
  await changeLanguage("en");
});

afterEach(() => {
  cleanup();
});

describe("the topic page", () => {
  it("shows the topic, its posts by name and the way back to the discussions, and marks it read", async () => {
    const { api, markRead } = client({}, [post(1, BEN, "Opening the question."), post(2, ADA, "I think so.")]);
    render(<TopicPage api={api} project="XINI" discussion={7} signInHref="/sign-in" />);
    expect(await screen.findByRole("heading", { level: 1, name: "Should arrays be typed?" })).toBeTruthy();
    expect(screen.getByText("Opening the question.")).toBeTruthy();
    expect(screen.getAllByText("Ben Hopper").length).toBeGreaterThan(0);
    expect(screen.getByRole("link", { name: "All projects" }).getAttribute("href")).toBe("/projects");
    expect(screen.getByRole("link", { name: "All discussions" }).getAttribute("href")).toBe("/p/XINI/discussions");
    expect(screen.queryByText(/Version \d/)).toBeNull();
    await waitFor(() => expect(markRead).toHaveBeenCalledWith("XINI", 7, 2));
  });

  it("sends a reply and shows it", async () => {
    const { api, writePost } = client({}, [post(1, BEN, "Opening the question.")]);
    render(<TopicPage api={api} project="XINI" discussion={7} signInHref="/sign-in" />);
    const field = await screen.findByRole("textbox");
    fireEvent.change(field, { target: { value: "Yes, typed." } });
    fireEvent.submit(field.closest("form") as HTMLFormElement);
    await waitFor(() => expect(writePost).toHaveBeenCalledWith("XINI", 7, { body: "Yes, typed." }));
    expect(await screen.findByText("Yes, typed.")).toBeTruthy();
  });

  it("says plainly when the topic does not exist", async () => {
    const { api } = client(new ApiError({ kind: "not-found", status: 404 }), []);
    render(<TopicPage api={api} project="XINI" discussion={99} signInHref="/sign-in" />);
    expect(await screen.findByText("This topic does not exist, or you may not read it.")).toBeTruthy();
  });

  it("reads in German", async () => {
    await changeLanguage("de");
    const { api } = client({ phase: "closed" }, [post(1, BEN, "Erledigt.")]);
    render(<TopicPage api={api} project="XINI" discussion={7} signInHref="/sign-in" />);
    expect(await screen.findByText("Thema in XINI Format", { exact: false })).toBeTruthy();
    expect(screen.getByRole("link", { name: "Alle Projekte" })).toBeTruthy();
  });

  it("offers neither resolving nor promoting when the server does not allow it", async () => {
    const { api } = client({ createdBy: { person: BEN, kind: "person" } }, [post(1, BEN, "Opening the question.")]);
    render(<TopicPage api={api} project="XINI" discussion={7} signInHref="/sign-in" />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.getByText("started by Ben Hopper", { exact: false })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Resolve" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Turn into a proposal" })).toBeNull();
  });

  it("resolves the topic with a closing note and reopens it", async () => {
    const answers: Partial<Api.Discussion>[] = [
      { mayResolve: true },
      { mayResolve: true, resolution: { at: "2026-12-21T10:00:00Z", by: { person: ADA, kind: "person" }, note: "Typed it is." } },
    ];
    const { api, resolveTopic } = client(answers[0] ?? {}, [post(1, BEN, "Opening the question.")]);
    (api as { discussion: unknown }).discussion = vi.fn(() =>
      Promise.resolve({ number: 7, kind: "topic", title: "Should arrays be typed?", proposal: null, phase: "open", lastSeq: 1, reviews: [], decisions: [], read: { lastReadSeq: 1 }, createdAt: "2026-12-20T10:00:00Z", ...(answers.length > 1 ? answers.shift() : answers[0]) }),
    );
    render(<TopicPage api={api} project="XINI" discussion={7} signInHref="/sign-in" />);
    fireEvent.click(await screen.findByRole("button", { name: "Resolve" }));
    fireEvent.change(screen.getByLabelText(/Closing note/), { target: { value: "Typed it is." } });
    fireEvent.click(screen.getByRole("button", { name: "Resolve topic" }));
    await waitFor(() => expect(resolveTopic).toHaveBeenCalledWith("XINI", 7, true, "Typed it is."));
    expect(await screen.findByText("Typed it is.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Reopen" })).toBeTruthy();
  });

  it("turns the topic into a proposal with its title and keeps the dialog on a refusal", async () => {
    const { api, promoteTopic } = client({ mayPromote: true }, [post(1, BEN, "Opening the question.")]);
    promoteTopic.mockImplementationOnce(() => Promise.reject(new ApiError({ kind: "conflict", status: 409, problem: "already-promoted" })));
    render(<TopicPage api={api} project="XINI" discussion={7} signInHref="/sign-in" />);
    fireEvent.click(await screen.findByRole("button", { name: "Turn into a proposal" }));
    const title = screen.getByLabelText("Proposal title");
    expect((title as HTMLInputElement).value).toBe("Should arrays be typed?");
    fireEvent.click(screen.getByRole("button", { name: "Create the proposal" }));
    expect(await screen.findByText("Someone turned this topic into a proposal in the meantime.")).toBeTruthy();
    expect(promoteTopic).toHaveBeenCalledWith("XINI", 7, { title: "Should arrays be typed?", group: null });
  });

  it("says where a promoted topic went and takes no new posts", async () => {
    const { api } = client({ phase: "open", promotedTo: 12 } as Partial<Api.Discussion>, [post(1, BEN, "Opening the question.")]);
    (api as { project: unknown }).project = () => Promise.resolve({ key: "XINI", name: "XINI Format", numberPrefix: "XIP", numberWidth: 4 });
    render(<TopicPage api={api} project="XINI" discussion={7} signInHref="/sign-in" />);
    const link = await screen.findByRole("link", { name: "Open the proposal" });
    expect(link.getAttribute("href")).toBe("/p/XINI/12");
    expect(screen.getByText(/This topic became XIP-0012\. It takes no new posts/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Post" })).toBeNull();
  });
});
