#!/usr/bin/env node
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
 * Fills a fresh development instance with XINI's proposals: sets it up with a development administrator, creates the
 * project `xini` with XINI's template and file format, imports the copy of XINI's proposal files the server tests
 * keep, and starts a discussion on XIP-0004. Development only.
 *
 * @remarks
 * ```
 * node scripts/dev-seed.mjs                          # against http://127.0.0.1:8080
 * node scripts/dev-seed.mjs --server http://127.0.0.1:8091
 * ```
 *
 * The administrator is `dev` with the password `dev-password-1234`. The setup sends `PROPOSALS_SETUP_TOKEN` from the
 * environment, else the token `dev-server.mjs` starts the server with. The files come from
 * `proposals-server/src/test/resources/exchange/xini`; nothing outside this repository is read. Run it once on an
 * empty instance: a second run stops at the setup, which is already done.
 */

import { readdirSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { parseArgs } from "node:util";
import { crc32 } from "node:zlib";

/** The repository's root. */
const ROOT = resolve(import.meta.dirname, "..");

/** The copy of XINI's proposal folder. */
const FILES = join(ROOT, "proposals-server", "src", "test", "resources", "exchange", "xini");

/** The development administrator's username. */
export const DEV_USER = "dev";

/** The development administrator's password; public, for development only. */
export const DEV_PASSWORD = "dev-password-1234";

/** The development instance's setup token, which `dev-server.mjs` starts the server with; public, for development only. */
export const DEV_SETUP_TOKEN = "dev-setup-token";

const { values } = parseArgs({ options: { server: { type: "string", default: "http://127.0.0.1:8080" } } });

/** The cookies the server set, by name. */
const cookies = new Map();

/**
 * Sends a request with the session's cookies and the CSRF token, and keeps the cookies of the answer.
 *
 * @param method - the method
 * @param path - the path below the server's address
 * @param body - the JSON body, or raw bytes with their media type
 * @returns the answer's status and parsed body
 */
async function call(method, path, body) {
  const headers = { Accept: "application/json", Cookie: [...cookies].map(([name, value]) => `${name}=${value}`).join("; ") };
  if (cookies.has("XSRF-TOKEN")) {
    headers["X-XSRF-TOKEN"] = cookies.get("XSRF-TOKEN");
  }
  let payload;
  if (body instanceof Uint8Array) {
    headers["Content-Type"] = "application/zip";
    payload = body;
  } else if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payload = JSON.stringify(body);
  }
  const response = await fetch(values.server + path, { method, headers, body: payload });
  for (const line of response.headers.getSetCookie()) {
    const [pair] = line.split(";");
    const at = pair.indexOf("=");
    cookies.set(pair.slice(0, at), pair.slice(at + 1));
  }
  const text = await response.text();
  return { status: response.status, body: text === "" ? null : JSON.parse(text) };
}

/**
 * Sends a request and stops the script unless the answer has one of the expected statuses.
 *
 * @param what - what the request does, for the message
 * @param method - the method
 * @param path - the path
 * @param body - the body
 * @param expected - the statuses that count as success
 * @returns the answer's body
 */
async function must(what, method, path, body, expected = [200, 201, 204]) {
  const answer = await call(method, path, body);
  if (!expected.includes(answer.status)) {
    console.error(`${what} failed with ${answer.status}:`, JSON.stringify(answer.body, null, 2));
    process.exit(1);
  }
  console.log(`${what}: ${answer.status}`);
  return answer.body;
}

/**
 * Packs files into an uncompressed zip archive.
 *
 * @param files - the files' names and bytes
 * @returns the archive
 */
function zip(files) {
  const parts = [];
  const directory = [];
  let offset = 0;
  for (const { name, bytes } of files) {
    const nameBytes = Buffer.from(name, "utf8");
    const sum = crc32(bytes);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0x0800, 6);
    local.writeUInt32LE(sum, 14);
    local.writeUInt32LE(bytes.length, 18);
    local.writeUInt32LE(bytes.length, 22);
    local.writeUInt16LE(nameBytes.length, 26);
    parts.push(local, nameBytes, bytes);
    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0x0800, 8);
    central.writeUInt32LE(sum, 16);
    central.writeUInt32LE(bytes.length, 20);
    central.writeUInt32LE(bytes.length, 24);
    central.writeUInt16LE(nameBytes.length, 28);
    central.writeUInt32LE(offset, 42);
    directory.push(central, nameBytes);
    offset += local.length + nameBytes.length + bytes.length;
  }
  const size = directory.reduce((sum, part) => sum + part.length, 0);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(files.length, 8);
  end.writeUInt16LE(files.length, 10);
  end.writeUInt32LE(size, 12);
  end.writeUInt32LE(offset, 16);
  return new Uint8Array(Buffer.concat([...parts, ...directory, end]));
}

/** The owner role, the only one that changes a XINI proposal's state. */
const OWNER = ["owner"];

/** A change that needs a written note. */
const NOTE = { requiredFilled: false, decisionNote: true, noOpenObjections: false, minimumReviewDays: 0 };

/** XINI's sections, in order. */
const SECTIONS = [
  ["summary", "Summary"],
  ["motivation", "Motivation"],
  ["design", "Design"],
  ["versioning", "Versioning"],
  ["compatibility", "Compatibility"],
  ["security", "Security"],
  ["conformance", "Conformance"],
  ["alternatives", "Alternatives"],
  ["prior-art", "Prior art"],
  ["open-questions", "Open questions"],
];

/** XINI's template: six states only the owner changes, ten sections, seven groups, and the fields of its files. */
const TEMPLATE = {
  name: "XINI",
  states: [
    { key: "draft", name: "Draft", kind: "draft", text: "editable", description: "Being written." },
    { key: "review", name: "Review", kind: "review", text: "editable", description: "Complete, under discussion." },
    { key: "accepted", name: "Accepted", kind: "accepted", text: "amendment", description: "Decided." },
    { key: "implemented", name: "Implemented", kind: "delivered", text: "amendment", description: "Shipped." },
    { key: "rejected", name: "Rejected", kind: "closed", text: "frozen", description: "Declined." },
    { key: "withdrawn", name: "Withdrawn", kind: "closed", text: "frozen", description: "Dropped." },
  ],
  transitions: [
    { from: "draft", to: "review", who: OWNER, guards: { ...NOTE, requiredFilled: true, decisionNote: false }, ask: ["author"] },
    { from: "review", to: "draft", who: OWNER, guards: NOTE, ask: [] },
    { from: "review", to: "accepted", who: OWNER, guards: { ...NOTE, requiredFilled: true }, ask: [] },
    { from: "review", to: "rejected", who: OWNER, guards: NOTE, ask: [] },
    { from: "accepted", to: "implemented", who: OWNER, guards: { ...NOTE, decisionNote: false }, ask: [] },
    ...["draft", "review", "accepted"].map((from) => ({ from, to: "withdrawn", who: OWNER, guards: NOTE, ask: [] })),
  ],
  fields: [
    { key: "target", name: "Target", type: "text", requiredFrom: "draft" },
    { key: "language-level", name: "Language level", type: "text" },
    { key: "issues", name: "Issues", type: "text" },
    { key: "author", name: "Author", type: "text" },
    { key: "created", name: "Created", type: "date" },
  ],
  sections: SECTIONS.map(([key, title]) => ({ key, title, requiredFrom: "review" })),
  groups: ["Bonsai", "Origami", "Samurai", "Kanji", "Kabuki", "Kanna", "Kaizen"].map((name) => ({ key: name.toLowerCase(), name })),
};

/** How XINI's files are named and laid out. */
const FORMAT = {
  fileName: "{prefix}-{number}-{slug}.md",
  titleLine: "# {prefix}-{number}: {title}",
  header: [
    { label: "XIP", source: "number" },
    { label: "Title", source: "title" },
    { label: "Project", source: "group" },
    { label: "Author", source: "field", field: "author", empty: "" },
    { label: "Status", source: "state" },
    { label: "Target", source: "field", field: "target", empty: "unscheduled" },
    { label: "Language level", source: "field", field: "language-level", empty: "none" },
    { label: "Created", source: "field", field: "created", empty: "" },
    { label: "Issues", source: "field", field: "issues", empty: "none yet" },
  ],
  index: {
    file: "README.md",
    columns: [
      { label: "XIP", source: "link" },
      { label: "Title", source: "title" },
      { label: "Project", source: "group" },
      { label: "Status", source: "state" },
      { label: "Target", source: "field", field: "target", empty: "unscheduled" },
    ],
    order: "group-then-number",
  },
  companions: ["TEMPLATE.md"],
};

await must("Reading the session", "GET", "/api/v1/session", undefined, [200, 401]);
const status = await must("Reading the setup", "GET", "/api/v1/setup");
if (!status.required) {
  console.error("This instance is set up already; the seed runs only on a fresh one.");
  process.exit(1);
}
await must("Setting up", "POST", "/api/v1/setup", {
  username: DEV_USER,
  displayName: "Dev Admin",
  password: DEV_PASSWORD,
  token: process.env.PROPOSALS_SETUP_TOKEN ?? DEV_SETUP_TOKEN,
});
const me = await must("Signing in", "POST", "/api/v1/session", { login: DEV_USER, password: DEV_PASSWORD });
await must("Creating XINI", "POST", "/api/v1/projects", {
  key: "xini",
  name: "XINI",
  visibility: "public",
  numberPrefix: "XIP",
  numberWidth: 4,
  deciders: [me.id],
  template: TEMPLATE,
});
await must("Storing the file format", "PUT", "/api/v1/projects/xini/exchange/format", FORMAT);
const files = readdirSync(FILES)
  .filter((name) => name.endsWith(".md"))
  .sort()
  .map((name) => ({ name, bytes: readFileSync(join(FILES, name)) }));
const report = await must("Importing the proposals", "POST", "/api/v1/projects/xini/exchange/import", zip(files));
console.log(`  ${report.files?.length ?? 0} files reported, applied: ${report.applied}`);

const proposal = await must("Reading XIP-0004", "GET", "/api/v1/projects/xini/proposals/4/revisions/1");
const summary = proposal.sections.find((section) => section.key === "summary")?.markdown ?? "";
const quoted = summary.match(/an attribute that is neither built in nor declared is an error/u)?.[0];
const discussion = await must("Reading its discussion", "GET", "/api/v1/projects/xini/proposals/4/discussion");
const path = `/api/v1/projects/xini/discussions/${discussion.number}/posts`;
await must("Posting a question", "POST", path, {
  body: "Can a file carry several `#![...]` lines, and does their order matter?",
});
if (quoted !== undefined) {
  await must("Posting a concern on a passage", "POST", path, {
    body: "As an error, a file written against a newer library stops loading in an older reader. Would a warning by default, with `--strict` turning it into an error, be enough?",
    quote: { section: "summary", revision: 1, text: quoted },
    concern: true,
  });
}
console.log(`Done. Sign in as ${DEV_USER} / ${DEV_PASSWORD}, then open /p/xini/4.`);
