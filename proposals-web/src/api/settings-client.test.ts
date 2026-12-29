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

import { describe, expect, it, vi } from "vitest";

import { ApiError, createApiClient } from "@/api/client.ts";
import { settingsOf } from "@/api/settings.ts";
import { createSettingsClient } from "@/api/settings-client.ts";

const REPORT = { applied: false, files: [{ name: "0004-x.md", outcome: "conflict", number: 4, line: null, reason: "r", notes: [], differences: [{ part: "Summary", file: "a", server: "b" }], takeable: true }] };

/**
 * A response with a JSON body.
 *
 * @param status - the status
 * @param body - the body
 * @param type - the content type
 * @returns the response
 */
function json(status: number, body: unknown, type = "application/json"): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": type } });
}

describe("the project management client", () => {
  it("asks for a selection by number and names the download after the server", async () => {
    const send = vi.fn<typeof globalThis.fetch>(() =>
      Promise.resolve(new Response(new Blob(["zip"]), { status: 200, headers: { "Content-Disposition": 'attachment; filename="xini-selection.zip"' } })),
    );
    const archive = await createSettingsClient({ fetch: send, cookies: () => "" }).exportArchive("xini", [4, 7]);

    expect(String(send.mock.calls[0]?.[0])).toBe("/api/v1/projects/xini/exchange/export?number=4&number=7");
    expect(archive.name).toBe("xini-selection.zip");
  });

  it("gives back the report of a refused import with the refusal, and sends the token and the options", async () => {
    const send = vi.fn<typeof globalThis.fetch>(() =>
      Promise.resolve(json(409, { type: "about:blank", problem: "import-conflict", title: "Conflict", status: 409, report: REPORT }, "application/problem+json")),
    );
    const result = await createSettingsClient({ fetch: send, cookies: () => "XSRF-TOKEN=t1" }).importArchive("xini", new Blob(["zip"]), { dryRun: true, skipConflicts: true, message: " note " });

    expect(String(send.mock.calls[0]?.[0])).toBe("/api/v1/projects/xini/exchange/import?dryRun=true&skipConflicts=true&message=note");
    expect(new Headers(send.mock.calls[0]?.[1]?.headers).get("X-XSRF-TOKEN")).toBe("t1");
    expect(result.report.files[0]?.takeable).toBe(true);
    expect(result.report.files[0]?.differences[0]?.part).toBe("Summary");
    expect(result.refusal).toBeInstanceOf(ApiError);
  });

  it("names each file the person takes over the project's text", async () => {
    const send = vi.fn<typeof globalThis.fetch>(() => Promise.resolve(json(200, { applied: true, files: [] })));
    await createSettingsClient({ fetch: send, cookies: () => "XSRF-TOKEN=t1" }).importArchive("xini", new Blob(["zip"]), { dryRun: false, take: ["0002-b.md", "a b.md"] });

    expect(String(send.mock.calls[0]?.[0])).toBe("/api/v1/projects/xini/exchange/import?dryRun=false&take=0002-b.md&take=a+b.md");
  });

  it("rejects a failure without a report", async () => {
    const send = vi.fn(() => Promise.resolve(json(403, { title: "Forbidden", status: 403 }, "application/problem+json")));
    await expect(createSettingsClient({ fetch: send, cookies: () => "XSRF-TOKEN=t1" }).importArchive("xini", new Blob(["zip"]), { dryRun: true })).rejects.toMatchObject({ kind: "forbidden" });
  });
});

describe("the paged settings calls", () => {
  it("pass the cursor of a page as cursor and read the items of every page", async () => {
    const send = vi.fn<typeof globalThis.fetch>((input) =>
      Promise.resolve(
        String(input).includes("cursor=")
          ? json(200, { items: [{ key: "zeta" }], nextCursor: null, next: null })
          : json(200, { items: [{ key: "alpha" }], nextCursor: "alpha", next: "/api/v1/projects?limit=100&cursor=alpha" }),
      ),
    );
    const settings = settingsOf(createApiClient({ fetch: send, cookies: () => "" }));

    const projects = await settings.readableProjects();
    await settings.accounts({ q: "lea", cursor: "anna" });

    expect(projects.map((project) => project.key)).toEqual(["alpha", "zeta"]);
    expect(String(send.mock.calls[1]?.[0])).toBe("/api/v1/projects?limit=100&cursor=alpha");
    expect(String(send.mock.calls[2]?.[0])).toBe("/api/v1/accounts?limit=50&q=lea&cursor=anna");
  });
});
