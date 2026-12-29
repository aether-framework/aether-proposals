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
import { changeLanguage } from "@/i18n/i18n.ts";
import { checkTopic, NewTopicPage } from "@/pages/topics/new-topic-page.tsx";
import { TOPIC_TITLE_LENGTH } from "@/pages/topics/topics-model.ts";

/**
 * Makes a client for the form.
 *
 * @param mayOpen - whether the reader may start a topic
 * @returns the client and its spy for starting a topic
 */
function client(mayOpen: boolean) {
  const openTopic = vi.fn(() => Promise.resolve({ number: 9 }));
  const api = {
    project: () => Promise.resolve({ key: "XINI", name: "XINI Format" }),
    topics: () => Promise.resolve({ items: [], nextCursor: null, mayOpen }),
    openTopic,
  } as unknown as ApiClient;
  return { api, openTopic };
}

beforeEach(async () => {
  await changeLanguage("en");
  window.history.replaceState(null, "", "/p/XINI/discussions/new");
});

afterEach(() => {
  cleanup();
  window.history.replaceState(null, "", "/");
});

describe("checking a new topic", () => {
  it("wants a title within the limit and a first post", () => {
    expect(checkTopic("  ", "")).toEqual({ title: "missing", body: "missing" });
    expect(checkTopic("x".repeat(TOPIC_TITLE_LENGTH + 1), "Why?")).toEqual({ title: "long", body: null });
    expect(checkTopic(` ${"x".repeat(TOPIC_TITLE_LENGTH)} `, " Why? ")).toEqual({ title: null, body: null });
  });
});

describe("the start-a-topic page", () => {
  it("starts the topic and goes to it", async () => {
    const { api, openTopic } = client(true);
    render(<NewTopicPage api={api} project="XINI" signedIn signInHref="/sign-in" />);
    fireEvent.change(await screen.findByLabelText(/^Title/), { target: { value: "  Should arrays be typed? " } });
    fireEvent.change(screen.getByLabelText("First post"), { target: { value: "I keep writing [1, \"a\"]." } });
    fireEvent.click(screen.getByRole("button", { name: "Start topic" }));
    await waitFor(() => expect(openTopic).toHaveBeenCalledWith("XINI", { title: "Should arrays be typed?", body: "I keep writing [1, \"a\"]." }));
    await waitFor(() => expect(window.location.pathname).toBe("/p/XINI/discussions/9"));
  });

  it("names what is missing and sends nothing", async () => {
    const { api, openTopic } = client(true);
    render(<NewTopicPage api={api} project="XINI" signedIn signInHref="/sign-in" />);
    fireEvent.click(await screen.findByRole("button", { name: "Start topic" }));
    expect(screen.getByText("Give the topic a title.")).toBeTruthy();
    expect(screen.getByText("Write the first post.")).toBeTruthy();
    expect(openTopic).not.toHaveBeenCalled();
  });

  it("keeps what was written when the server refuses", async () => {
    const { api, openTopic } = client(true);
    openTopic.mockImplementationOnce(() => Promise.reject(new ApiError({ kind: "network", status: 0 })));
    render(<NewTopicPage api={api} project="XINI" signedIn signInHref="/sign-in" />);
    fireEvent.change(await screen.findByLabelText(/^Title/), { target: { value: "Typed arrays" } });
    fireEvent.change(screen.getByLabelText("First post"), { target: { value: "Why not?" } });
    fireEvent.click(screen.getByRole("button", { name: "Start topic" }));
    expect(await screen.findByText("The topic could not be started. Try again.")).toBeTruthy();
    expect((screen.getByLabelText("First post") as HTMLTextAreaElement).value).toBe("Why not?");
    expect(window.location.pathname).toBe("/p/XINI/discussions/new");
  });

  it("sends a visitor to sign in and tells a reader they may not start topics", async () => {
    render(<NewTopicPage api={client(false).api} project="XINI" signedIn={false} signInHref="/sign-in" />);
    expect(screen.getByRole("link", { name: "Sign in" }).getAttribute("href")).toBe("/sign-in");
    cleanup();
    render(<NewTopicPage api={client(false).api} project="XINI" signedIn signInHref="/sign-in" />);
    expect(await screen.findByText("You can read this project, but not start topics in it.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Start topic" })).toBeNull();
  });
});
