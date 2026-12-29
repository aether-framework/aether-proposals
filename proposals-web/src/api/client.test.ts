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

import { describe, expect, it } from "vitest";

import { ApiError, cookieValue, createApiClient, kindOf } from "@/api/client.ts";

/** One request the fake server saw. */
interface Seen {
  readonly method: string;
  readonly url: string;
  readonly headers: Record<string, string>;
  readonly body: string | null;
}

/**
 * A fake server: answers each request with the next of the given answers and records what it saw.
 *
 * @param answers - makes the answer of each request in turn
 * @returns the fetch function and what it saw
 */
function fakeServer(...answers: ((seen: Seen) => Response)[]) {
  const seen: Seen[] = [];
  const fetch = (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const request: Seen = {
      method: init?.method ?? "GET",
      url: String(input),
      headers: { ...(init?.headers as Record<string, string>) },
      body: typeof init?.body === "string" ? init.body : null,
    };
    seen.push(request);
    const answer = answers.shift();
    if (answer === undefined) {
      return Promise.reject(new TypeError("no answer left"));
    }
    return Promise.resolve(answer(request));
  };
  return { fetch, seen };
}

/**
 * Makes a JSON answer.
 *
 * @param status - the status
 * @param body - the body
 * @param type - the media type
 * @param headers - more headers
 * @returns the answer
 */
function json(status: number, body: unknown, type = "application/json", headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": type, ...headers } });
}

describe("cookieValue", () => {
  it("finds a cookie among others and decodes it", () => {
    expect(cookieValue("a=1; XSRF-TOKEN=ab%2Fc; b=2", "XSRF-TOKEN")).toBe("ab/c");
    expect(cookieValue("XSRF-TOKEN-OLD=1", "XSRF-TOKEN")).toBeNull();
    expect(cookieValue("", "XSRF-TOKEN")).toBeNull();
  });
});

describe("CSRF", () => {
  it("sends the cookie's token on a changing request and none on a read", async () => {
    const server = fakeServer(
      () => json(200, { items: [] }),
      () => json(201, { seq: 3 }),
    );
    const api = createApiClient({ fetch: server.fetch, cookies: () => "SESSION=x; XSRF-TOKEN=token-1" });
    await api.posts("xini", 4);
    await api.writePost("xini", 4, { body: "Agreed." });
    expect(server.seen[0]?.headers["X-XSRF-TOKEN"]).toBeUndefined();
    expect(server.seen[1]?.headers["X-XSRF-TOKEN"]).toBe("token-1");
    expect(server.seen[1]?.headers["Content-Type"]).toBe("application/json");
    expect(JSON.parse(server.seen[1]?.body ?? "")).toEqual({ body: "Agreed." });
  });

  it("reads the session first when the cookie is missing, then sends the token it set", async () => {
    let cookie = "";
    const server = fakeServer(
      () => {
        cookie = "XSRF-TOKEN=fresh";
        return json(401, { status: 401 }, "application/problem+json");
      },
      () => json(200, { lastReadSeq: 2, unreadCount: 0, lastSeq: 2 }),
    );
    const api = createApiClient({ fetch: server.fetch, cookies: () => cookie });
    await api.markRead("xini", 4, 2);
    expect(server.seen.map((request) => `${request.method} ${request.url}`)).toEqual([
      "GET /api/v1/session",
      "PUT /api/v1/projects/xini/discussions/4/read",
    ]);
    expect(server.seen[1]?.headers["X-XSRF-TOKEN"]).toBe("fresh");
  });

  it("reads a fresh token for every request, so a token renewed by a sign-in is used", async () => {
    let cookie = "XSRF-TOKEN=before";
    const server = fakeServer(
      () => {
        cookie = "XSRF-TOKEN=after";
        return json(200, { id: "a", username: "dev", displayName: "Dev", role: "MEMBER" });
      },
    );
    const api = createApiClient({ fetch: server.fetch, cookies: () => cookie });
    await api.signIn("dev", "secret-secret");
    const signOut = fakeServer(() => new Response(null, { status: 204 }));
    await createApiClient({ fetch: signOut.fetch, cookies: () => cookie }).signOut();
    expect(server.seen[0]?.headers["X-XSRF-TOKEN"]).toBe("before");
    expect(signOut.seen[0]?.headers["X-XSRF-TOKEN"]).toBe("after");
  });
});

describe("language", () => {
  it("names the language of the screens on reads and changes, so a template made from a preset is written in it", async () => {
    const server = fakeServer(
      () => json(200, { items: [] }),
      () => json(201, { seq: 3 }),
    );
    const api = createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=t", language: () => "de" });
    await api.posts("xini", 4);
    await api.writePost("xini", 4, { body: "Einverstanden." });
    expect(server.seen.map((seen) => seen.headers["Accept-Language"])).toEqual(["de", "de"]);
  });

  it("follows the page's language by default and sends none while the page has none", async () => {
    const before = document.documentElement.lang;
    try {
      const server = fakeServer(
        () => json(200, { items: [] }),
        () => json(200, { items: [] }),
      );
      const api = createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=t" });
      document.documentElement.lang = "de";
      await api.posts("xini", 4);
      document.documentElement.lang = "";
      await api.posts("xini", 4);
      expect(server.seen[0]?.headers["Accept-Language"]).toBe("de");
      expect(server.seen[1]?.headers).not.toHaveProperty("Accept-Language");
    } finally {
      document.documentElement.lang = before;
    }
  });
});

describe("problem documents", () => {
  it("map into a typed error with the problem's name, detail and extensions", async () => {
    const server = fakeServer(() =>
      json(
        409,
        {
          type: "urn:aether-proposals:problem:discussion-closed",
          title: "Discussion closed",
          status: 409,
          detail: "The discussion takes no posts",
          instance: "/api/v1/projects/xini/discussions/4/posts",
          phase: "closed",
        },
        "application/problem+json",
      ),
    );
    const api = createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=t" });
    const error = await api.writePost("xini", 4, { body: "Late." }).catch((caught: unknown) => caught);
    expect(error).toBeInstanceOf(ApiError);
    const problem = error as ApiError;
    expect(problem.kind).toBe("conflict");
    expect(problem.status).toBe(409);
    expect(problem.problem).toBe("discussion-closed");
    expect(problem.title).toBe("Discussion closed");
    expect(problem.detail).toBe("The discussion takes no posts");
    expect(problem.properties).toEqual({ phase: "closed" });
  });

  it("keep a problem of another type without a name, and read Retry-After", async () => {
    const server = fakeServer(() => json(429, { title: "Too Many Requests", status: 429 }, "application/problem+json", { "Retry-After": "30" }));
    const error = (await createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=t" })
      .signIn("dev", "wrong")
      .catch((caught: unknown) => caught)) as ApiError;
    expect(error.kind).toBe("too-many");
    expect(error.problem).toBeNull();
    expect(error.retryAfter).toBe(30);
  });

  it("survive an answer that is not JSON", async () => {
    const server = fakeServer(() => new Response("<html>bad gateway</html>", { status: 502, headers: { "Content-Type": "text/html" } }));
    const error = (await createApiClient({ fetch: server.fetch })
      .project("xini")
      .catch((caught: unknown) => caught)) as ApiError;
    expect(error.kind).toBe("server");
    expect(error.status).toBe(502);
    expect(error.detail).toBeNull();
  });

  it("survive a JSON body that does not parse", async () => {
    const server = fakeServer(() => new Response("{", { status: 404, headers: { "Content-Type": "application/problem+json" } }));
    const error = (await createApiClient({ fetch: server.fetch })
      .project("nope")
      .catch((caught: unknown) => caught)) as ApiError;
    expect(error.kind).toBe("not-found");
  });

  it("turn a server that does not answer into a network error", async () => {
    const server = fakeServer();
    const error = (await createApiClient({ fetch: server.fetch })
      .project("xini")
      .catch((caught: unknown) => caught)) as ApiError;
    expect(error).toBeInstanceOf(ApiError);
    expect(error.kind).toBe("network");
    expect(error.status).toBe(0);
  });

  it("name every status's kind", () => {
    expect([400, 401, 403, 404, 409, 412, 413, 422, 429, 500, 503].map(kindOf)).toEqual([
      "invalid",
      "unauthorized",
      "forbidden",
      "not-found",
      "conflict",
      "conflict",
      "invalid",
      "invalid",
      "too-many",
      "server",
      "server",
    ]);
  });
});

describe("session", () => {
  it("tells signed in, second step and signed out apart", async () => {
    const server = fakeServer(
      () => json(200, { id: "a", username: "dev", displayName: "Dev", role: "MEMBER" }),
      () => json(202, { methods: ["totp", "recovery-code"], username: "dev", displayName: "Dev", expiresAt: "2026-12-26T21:00:00Z" }),
      () => json(401, { status: 401 }, "application/problem+json"),
    );
    const api = createApiClient({ fetch: server.fetch });
    expect((await api.session()).status).toBe("signed-in");
    const step = await api.session();
    expect(step.status === "second-step" ? step.step.methods : []).toEqual(["totp", "recovery-code"]);
    expect(await api.session()).toEqual({ status: "signed-out" });
  });

  it("refuses a wrong password as an error, not as signed out", async () => {
    const server = fakeServer(() =>
      json(401, { title: "Unauthorized", status: 401, detail: "The login or the password is wrong" }, "application/problem+json"),
    );
    const error = (await createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=t" })
      .signIn("dev", "wrong")
      .catch((caught: unknown) => caught)) as ApiError;
    expect(error.kind).toBe("unauthorized");
  });

  it("sends the second step's code to the chosen method", async () => {
    const server = fakeServer(() => json(200, { id: "a", username: "dev", displayName: "Dev", role: "MEMBER" }));
    await createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=t" }).secondStep("recovery-code", "abcd-efgh");
    expect(server.seen[0]?.url).toBe("/api/v1/session/recovery-code");
    expect(JSON.parse(server.seen[0]?.body ?? "")).toEqual({ code: "abcd-efgh" });
  });
});

describe("paging", () => {
  it("passes the cursor and the limit, and leaves out what is not given", async () => {
    const server = fakeServer(
      () => json(200, { items: [], nextCursor: "41", next: "/api/v1/projects/xini/proposals?cursor=41" }),
      () => json(200, { items: [] }),
    );
    const api = createApiClient({ fetch: server.fetch });
    const first = await api.proposals("xini", { limit: 3 });
    await api.proposals("xini", { cursor: first.nextCursor });
    expect(server.seen.map((request) => request.url)).toEqual(["/api/v1/projects/xini/proposals?limit=3", "/api/v1/projects/xini/proposals?cursor=41"]);
  });

  it("escapes the project key", async () => {
    const server = fakeServer(() => json(200, { items: [] }));
    await createApiClient({ fetch: server.fetch }).proposals("a/b?c");
    expect(server.seen[0]?.url).toBe("/api/v1/projects/a%2Fb%3Fc/proposals");
  });

  it("reads every post across pages, in order, without repeating one", async () => {
    const post = (seq: number) => ({ seq, kind: "comment", author: { person: "a", kind: "person" }, body: `${seq}`, createdAt: "", replies: 0 });
    const server = fakeServer(
      () => json(200, { items: [post(1), post(2)], nextCursor: "2" }),
      () => json(200, { items: [post(3)], nextCursor: "3" }),
      () => json(200, { items: [], nextCursor: null }),
    );
    const posts = await createApiClient({ fetch: server.fetch }).allPosts("xini", 4);
    expect(posts.map((item) => item.seq)).toEqual([1, 2, 3]);
    expect(server.seen.map((request) => request.url)).toEqual([
      "/api/v1/projects/xini/discussions/4/posts?limit=200",
      "/api/v1/projects/xini/discussions/4/posts?cursor=2&limit=200",
      "/api/v1/projects/xini/discussions/4/posts?cursor=3&limit=200",
    ]);
  });

  it("stops when a cursor comes back instead of looping", async () => {
    const server = fakeServer(
      () => json(200, { items: [], nextCursor: "7" }),
      () => json(200, { items: [], nextCursor: "7" }),
    );
    await createApiClient({ fetch: server.fetch }).allPosts("xini", 4);
    expect(server.seen).toHaveLength(2);
  });

  it("fails as a whole when a later page fails, rather than returning part of the discussion", async () => {
    const server = fakeServer(
      () => json(200, { items: [], nextCursor: "2" }),
      () => json(500, { status: 500 }, "application/problem+json"),
    );
    await expect(createApiClient({ fetch: server.fetch }).allPosts("xini", 4)).rejects.toBeInstanceOf(ApiError);
  });
});

describe("entry", () => {
  it("takes an accepted answer without a body as done", async () => {
    const server = fakeServer(
      () => new Response(null, { status: 202 }),
      () => new Response(null, { status: 202 }),
    );
    const api = createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=t" });
    await expect(api.entry.register(" ada@example.org ", { username: " ada ", displayName: "  ", password: "a long enough phrase" })).resolves.toBeUndefined();
    await expect(api.entry.requestReset("ada@example.org")).resolves.toBeUndefined();
    expect(JSON.parse(server.seen[0]?.body ?? "")).toEqual({ email: "ada@example.org", username: "ada", displayName: null, password: "a long enough phrase" });
  });

  it("falls back to the known rules when the server tells none", async () => {
    const server = fakeServer(() => json(200, { mode: "INVITATION", mailAvailable: true }));
    const status = await createApiClient({ fetch: server.fetch }).entry.registrationStatus();
    expect(status).toEqual({ mode: "INVITATION", mailAvailable: true, rules: { usernameMinLength: 3, usernameMaxLength: 32, passwordMinLength: 12, passwordMaxLength: 256 } });
  });
});
