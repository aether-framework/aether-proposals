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

import { afterEach, describe, expect, it } from "vitest";

import { checkFeed, feedAddressOf, forgetFeed, rememberedFeed, rememberFeed, type RememberedFeed } from "@/notifications/feed-key.ts";

/** The addresses a key made at noon hands out. */
const FEED: RememberedFeed = {
  projects: "https://proposals.example/api/v1/feeds/k3y/projects/{project}.atom",
  proposals: "https://proposals.example/api/v1/feeds/k3y/projects/{project}/proposals/{number}.atom",
  createdAt: "2026-12-28T12:00:00Z",
};

afterEach(() => window.localStorage.clear());

describe("the remembered feed addresses", () => {
  it("fill in each project's and each proposal's own address, never a pattern", () => {
    expect(feedAddressOf(FEED, "xini")).toBe("https://proposals.example/api/v1/feeds/k3y/projects/xini.atom");
    expect(feedAddressOf(FEED, "xini", 4)).toBe("https://proposals.example/api/v1/feeds/k3y/projects/xini/proposals/4.atom");
    expect(feedAddressOf(FEED, "a b")).toBe("https://proposals.example/api/v1/feeds/k3y/projects/a%20b.atom");
    expect(feedAddressOf(FEED, "xini", 4)).not.toMatch(/[{}]/u);
  });

  it("complete a path alone from an instance without a public address with this page's address, and only that", () => {
    const relative: RememberedFeed = {
      projects: "/api/v1/feeds/k3y/projects/{project}.atom",
      proposals: "/api/v1/feeds/k3y/projects/{project}/proposals/{number}.atom",
      createdAt: "2026-12-28T12:00:00Z",
    };
    expect(feedAddressOf(relative, "xini", null, "https://here.example")).toBe("https://here.example/api/v1/feeds/k3y/projects/xini.atom");
    expect(feedAddressOf(relative, "xini", 4)).toBe(`${window.location.origin}/api/v1/feeds/k3y/projects/xini/proposals/4.atom`);
    expect(feedAddressOf(FEED, "xini", null, "https://here.example")).toBe("https://proposals.example/api/v1/feeds/k3y/projects/xini.atom");
  });

  it("belong to the account that made them, so another person in this browser never sees them", () => {
    rememberFeed("ada", FEED);
    expect(rememberedFeed("ada")).toEqual(FEED);
    expect(rememberedFeed("erik")).toBeNull();
  });

  it("go when the server turned the feed off or made another key, and stay while it names the same key", () => {
    rememberFeed("ada", FEED);
    checkFeed("ada", { active: true, createdAt: "2026-12-28T12:00:00.000Z" });
    expect(rememberedFeed("ada")).toEqual(FEED);
    checkFeed("ada", { active: true, createdAt: "2026-12-28T13:00:00Z" });
    expect(rememberedFeed("ada")).toBeNull();
    rememberFeed("ada", FEED);
    checkFeed("ada", { active: false, createdAt: null });
    expect(rememberedFeed("ada")).toBeNull();
  });

  it("all go at sign-out and leave the rest of the browser's storage alone", () => {
    rememberFeed("ada", FEED);
    rememberFeed("erik", FEED);
    window.localStorage.setItem("aether-proposals:theme", "dark");
    forgetFeed(null);
    expect(rememberedFeed("ada")).toBeNull();
    expect(rememberedFeed("erik")).toBeNull();
    expect(window.localStorage.getItem("aether-proposals:theme")).toBe("dark");
  });

  it("read as none when the stored copy is damaged", () => {
    window.localStorage.setItem("aether-proposals:feed:ada", "{not json");
    expect(rememberedFeed("ada")).toBeNull();
    window.localStorage.setItem("aether-proposals:feed:ada", JSON.stringify({ projects: 3 }));
    expect(rememberedFeed("ada")).toBeNull();
  });
});
