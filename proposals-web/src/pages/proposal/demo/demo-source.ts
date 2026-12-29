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
 * The demo data of the demo proposal page: XINI's real proposal XIP-0004 "Attributes", with an
 * invented discussion, positions and state around it. The page labels all of it as demo data.
 *
 * @packageDocumentation
 */

import xip0004 from "@/pages/proposal/demo/xip-0004-attributes.md?raw";
import { readProposalFile } from "@/pages/proposal/proposal-file.ts";
import type { Person, Post, ProposalPageData, ProposalSource, State } from "@/pages/proposal/proposal-source.ts";
import { newSince } from "@/pages/proposal/sections.ts";

/** The decider of XINI's proposals. */
export const ERIK: Person = { id: "erik", name: "Erik Pförtner", initials: "EP", tint: "olive" };
/** A demo participant. */
export const MARA: Person = { id: "mara", name: "Mara Lind", initials: "ML", tint: "violet" };
/** A demo participant. */
export const JONAS: Person = { id: "jonas", name: "Jonas Ek", initials: "JE", tint: "sand" };
/** A demo participant. */
export const PRIYA: Person = { id: "priya", name: "Priya Raman", initials: "PR", tint: "teal" };
/** A demo participant. */
export const TOMAS: Person = { id: "tomas", name: "Tomás Ferreira", initials: "TF", tint: "rose" };

/**
 * Makes a state of the demo's template; its name comes from the translation files.
 *
 * @param key - the state's key
 * @param kind - what it means
 * @returns the state
 */
function state(key: string, kind: State["kind"]): State {
  return { key, kind, name: null };
}

/** The states of the demo's template. */
const DRAFT = state("draft", "draft");
/** A state of the demo's template. */
const REVIEW = state("review", "review");
/** A state of the demo's template. */
const ACCEPTED = state("accepted", "accepted");

/** The demo's posts, oldest first. */
const POSTS: readonly Post[] = [
  {
    id: "post-mara-order",
    author: MARA,
    replyTo: null,
    at: "2026-12-19T10:12:00Z",
    quote: { id: "passage-inner", section: "summary", version: 2, text: "#![name(args)] in the header for the whole file" , anchor: "unchanged", current: "#![name(args)] in the header for the whole file" },
    body: "Can a file carry several `#![...]` lines, and does their order matter? If `#![allow(...)]` comes before `#![deprecated]`, does the allow cover it?",
    concern: false,
    resolved: { version: 3, note: "order carries no meaning, each line stands alone", how: "resolved" },
    replies: 1,
  },
  {
    id: "post-tomas-line",
    author: TOMAS,
    replyTo: null,
    at: "2026-12-20T15:40:00Z",
    quote: { id: "passage-one-per-line", section: "design", version: 2, text: "One attribute per line." , anchor: "unchanged", current: "One attribute per line." },
    body: "Rust lets `#[a] #[b]` share a line. Is one per line about diff noise, or does the reader need it?",
    concern: false,
    resolved: null,
    replies: 0,
  },
  {
    id: "post-erik-line",
    author: ERIK,
    replyTo: null,
    at: "2026-12-21T09:05:00Z",
    quote: null,
    body: "The reader needs it: at INI level the whole line stays one comment, and a key after the `]` would vanish into it. Version 3 gives the reason under Syntax.",
    concern: false,
    resolved: null,
    replies: 0,
  },
  {
    id: "post-jonas-error",
    author: JONAS,
    replyTo: null,
    at: "2026-12-23T08:31:00Z",
    quote: { id: "passage-unknown-error", section: "summary", version: 3, text: "an attribute that is neither built in nor declared is an error" , anchor: "unchanged", current: "an attribute that is neither built in nor declared is an error" },
    body: "As an error, a file written against a newer library stops loading in an older reader that lacks the declaration. A warning by default, with `--strict` turning it into an error, would let 0.2.0 files open in 0.1.x tools.",
    concern: true,
    resolved: null,
    replies: 2,
  },
  {
    id: "post-priya-slot",
    author: PRIYA,
    replyTo: null,
    at: "2026-12-24T11:18:00Z",
    quote: { id: "passage-modifier-slot", section: "motivation", version: 3, text: "a quantity type, a data enum or a restricted type has no modifier slot" , anchor: "unchanged", current: "a quantity type, a data enum or a restricted type has no modifier slot" },
    body: "Once `#[deprecated]` sits on `unit Length`, do files that use `Length` keep loading unchanged? I read it as a warning only; Compatibility should say so.",
    concern: false,
    resolved: null,
    replies: 0,
  },
  {
    id: "post-tomas-habit",
    author: TOMAS,
    replyTo: null,
    at: "2026-12-25T17:02:00Z",
    quote: {
      id: "passage-comment-habit",
      section: "compatibility",
      version: 3,
      text: "the habit of commenting out a section as #[old] is an error at XINI level",
      anchor: "unchanged",
      current: "the habit of commenting out a section as #[old] is an error at XINI level",
    },
    body: "This one will bite people who comment out sections by hand. Could the formatter rewrite `#[old]` to `# [old]` on save, so the fix is one keystroke?",
    concern: false,
    resolved: null,
    replies: 0,
  },
];

/** The people of the demo, for the role switch. */
const PEOPLE: readonly Person[] = [ERIK, MARA, JONAS, PRIYA, TOMAS];

/**
 * Builds the demo page for a viewer.
 *
 * @param viewer - the id of the person looking
 * @returns the page's data
 */
function demoPage(viewer: string): ProposalPageData {
  const file = readProposalFile(xip0004);
  return {
    project: { key: "XINI", name: "XINI" },
    proposal: {
      number: `XIP-${file.fields.get("XIP") ?? "0004"}`,
      title: file.title,
      group: file.fields.get("Project") ?? "",
      author: file.fields.get("Author") ?? "",
      target: file.fields.get("Target") ?? "",
      languageLevel: file.fields.get("Language level") ?? null,
      version: 3,
      markdown: file.body,
      changedSections: ["design", "compatibility", "conformance"],
    },
    workflow: {
      path: [DRAFT, REVIEW, ACCEPTED, state("implemented", "delivered")],
      closed: [state("rejected", "closed"), state("withdrawn", "closed")],
      current: REVIEW,
      next: ACCEPTED,
      since: "2026-12-19",
    },
    decider: ERIK,
    checklist: [
      { key: "sectionsFilled", status: "met", people: [], count: 0 },
      { key: "openConcern", status: "open", people: [JONAS], count: 1 },
      { key: "decisionNote", status: "pending", people: [ERIK], count: 0 },
    ],
    positions: { support: [MARA, PRIYA, TOMAS], concern: [JONAS], objection: [], carried: {} },
    reviewRound: {
      round: 2,
      opener: ERIK,
      agent: null,
      ends: "2027-01-02",
      endsAt: "2027-01-02T09:00:00Z",
      revision: 3,
      body: "",
    },
    posts: POSTS,
    fresh: newSince(POSTS, viewer === ERIK.id ? "2026-12-22T20:00:00Z" : "2026-12-24T09:00:00Z"),
    readUpTo: null,
    viewer: PEOPLE.find((person) => person.id === viewer) ?? ERIK,
    replying: "demo",
    viewers: PEOPLE,
    demo: true,
  };
}

/**
 * The demo's source: answers at once, from the bundled data. It stores nothing: the page shows the demo's notice
 * instead of sending a post, and reading leaves no trace.
 */
export const demoProposalSource: ProposalSource = {
  load: (_project, _number, viewer) => Promise.resolve(demoPage(viewer)),
  reply: () => Promise.reject(new Error("the demo stores no posts")),
  markRead: () => Promise.resolve(),
};
