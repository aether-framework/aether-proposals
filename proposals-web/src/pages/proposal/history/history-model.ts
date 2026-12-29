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
 * The history of a proposal as people read it: its decision trail and its published versions in one list, newest
 * first, each line naming who did what, when, why, and where to look at it.
 *
 * @packageDocumentation
 */

import type { Actor, DecisionView, RevisionSummary, StateDefinition, TrailEntry } from "@/api/types.ts";
import { postId } from "@/pages/proposal/api-source.ts";
import type { State } from "@/pages/proposal/proposal-source.ts";

/** What the history is made of, as the server answered it. */
export interface HistoryInput {
  /** The proposal's trail, in any order. */
  readonly trail: readonly TrailEntry[];
  /** Its published versions, in any order. */
  readonly versions: readonly RevisionSummary[];
  /** Its decisions, each naming the trail entry of its state change. */
  readonly decisions: readonly DecisionView[];
  /** The names of the people, by account id. */
  readonly names: ReadonlyMap<string, string>;
  /** The states of each template version the trail names, by template version. */
  readonly states: ReadonlyMap<number, readonly StateDefinition[]>;
  /** The words for a person whose name is not known. */
  readonly someone: string;
}

/** Who did something: the person, and the agent that acted for them. */
export interface HistoryActor {
  /** The person's name. */
  readonly name: string;
  /** The agent's name when an agent acted for the person, otherwise `null`. */
  readonly agent: string | null;
}

/**
 * What a trail line records, in the words the history uses: `moved` and `decided` change the state (`decided` has a
 * decision post), `asked` and `declined` are requests for a change and their refusals, `imported` set the state from
 * a file, `renamed` is a state renamed by a new template, the review kinds open, extend and close a review round, and
 * `created` starts the proposal.
 */
export type TrailLineKind =
  "created" | "moved" | "decided" | "asked" | "declined" | "imported" | "renamed" | "review-opened" | "review-extended" | "review-closed";

/** A line of the history that comes from the trail. */
export interface TrailLine {
  /** The line's key, unique in the history. */
  readonly key: string;
  /** What it records. */
  readonly kind: TrailLineKind;
  /** The trail entry's number. */
  readonly seq: number;
  /** When, as an ISO moment. */
  readonly at: string;
  /** Who. */
  readonly actor: HistoryActor;
  /** The state before, or `null` for the creation. */
  readonly from: State | null;
  /** The state after, or the state asked for. */
  readonly to: State;
  /** The reason as written; empty when none was given or it is withheld. */
  readonly reason: string;
  /** Whether the reason is withheld from the reader because a moderator hid its decision. */
  readonly reasonHidden: boolean;
  /** The id of the decision post on the page, or `null` when the line is no decision. */
  readonly post: string | null;
  /** The newest published version at that moment, or `null`. */
  readonly version: number | null;
  /**
   * The decision that followed this one without a reason and put the proposal where it stands, such as a delivery
   * after an acceptance; set only on the newest move, so its reason is not lost to a later move without words.
   */
  readonly then?: { readonly to: State; readonly at: string; readonly actor: HistoryActor };
}

/** A line of the history for a published version. */
export interface VersionLine {
  /** The line's key, unique in the history. */
  readonly key: string;
  /** Always `published`. */
  readonly kind: "published";
  /** When, as an ISO moment. */
  readonly at: string;
  /** Who published it. */
  readonly actor: HistoryActor;
  /** The version number. */
  readonly version: number;
  /** What it changes, as its author wrote it; may be empty. */
  readonly message: string;
}

/** One line of the history. */
export type HistoryLine = TrailLine | VersionLine;

/** The trail kinds that put the proposal into its present state. */
const MOVES: ReadonlySet<string> = new Set(["transition", "imported"]);

/** The line kind of each trail kind the server writes. */
const KINDS: Readonly<Record<string, TrailLineKind>> = {
  created: "created",
  transition: "moved",
  renamed: "renamed",
  asked: "asked",
  "ask-declined": "declined",
  imported: "imported",
  "review-opened": "review-opened",
  "review-extended": "review-extended",
  "review-closed": "review-closed",
};

/**
 * Names who acted.
 *
 * @param actor - the actor as the server sent it
 * @param input - the names
 * @returns the person's name and the agent's
 */
function actorOf(actor: Actor | undefined, input: HistoryInput): HistoryActor {
  const name = actor === undefined ? undefined : input.names.get(actor.person);
  return {
    name: name ?? input.someone,
    agent: actor?.kind === "agent" ? (actor.agent ?? null) : null,
  };
}

/**
 * Finds a state in the template version an entry was written in, then in any other one, and keeps an unknown key
 * readable as itself.
 *
 * @param key - the state's key
 * @param version - the template version of the entry
 * @param input - the states
 * @returns the state
 */
function stateOf(key: string, version: number, input: HistoryInput): State {
  const found = input.states.get(version)?.find((state) => state.key === key) ?? [...input.states.values()].flat().find((state) => state.key === key);
  return found === undefined ? { key, name: key, kind: "review" } : { key: found.key, name: found.name, kind: found.kind };
}

/**
 * Turns one trail entry into a line.
 *
 * @param entry - the entry
 * @param input - the rest of the input
 * @returns the line
 */
function trailLineOf(entry: TrailEntry, input: HistoryInput): TrailLine {
  const version = entry.templateVersion ?? 0;
  const decision = input.decisions.find((candidate) => candidate.trailSeq === entry.seq);
  const kind = KINDS[entry.kind] ?? "moved";
  return {
    key: `trail-${String(entry.seq)}`,
    kind: decision !== undefined ? "decided" : kind,
    seq: entry.seq,
    at: entry.at,
    actor: actorOf(entry.actor, input),
    from: entry.from === null || entry.from === undefined ? null : stateOf(entry.from, version, input),
    to: stateOf(entry.to, version, input),
    reason: entry.reasonHidden === true ? "" : entry.reason,
    reasonHidden: entry.reasonHidden === true,
    post: decision === undefined ? null : postId(decision.post),
    version: entry.revision ?? null,
  };
}

/**
 * Builds the history: every trail entry and every published version exactly once, newest first. A move at the same
 * moment as a version stands above it, because a version is published before the move that goes with it.
 *
 * @example
 * ```ts
 * const lines = historyOf({ trail, versions, decisions, names, states, someone: "Someone" });
 * lines[0]; // the newest line
 * ```
 *
 * @param input - the trail, the versions, the decisions, the names and the states
 * @returns the lines, newest first
 */
export function historyOf(input: HistoryInput): HistoryLine[] {
  const lines: {
    readonly line: HistoryLine;
    readonly time: number;
    readonly order: number;
  }[] = [
    ...input.versions.map((version) => ({
      line: {
        key: `version-${String(version.number)}`,
        kind: "published" as const,
        at: version.createdAt,
        actor: actorOf(version.author, input),
        version: version.number,
        message: version.message,
      },
      time: Date.parse(version.createdAt),
      order: version.number,
    })),
    ...input.trail.map((entry) => ({
      line: trailLineOf(entry, input),
      time: Date.parse(entry.at),
      order: 1_000_000 + entry.seq,
    })),
  ];
  return lines.sort((a, b) => b.time - a.time || b.order - a.order).map((item) => item.line);
}

/**
 * Finds the move that put the proposal where it stands, when it came with a reason: what its authors look for first.
 * Requests, review rounds and renames after it do not count; a newest move without a reason gives nothing, so an older
 * reason never stands for a newer move. The one exception names the newer move: a decision without a reason right
 * after a decision with one, such as a delivery after an acceptance, gives the earlier decision with the newer one as
 * what came next.
 *
 * @param input - the trail and what names it
 * @returns the move, or `null` when the newest move gave no reason or there was none
 */
export function latestMoveOf(input: HistoryInput): TrailLine | null {
  const moves = input.trail.filter((entry) => MOVES.has(entry.kind)).toSorted((a, b) => b.seq - a.seq);
  const newest = moves[0];
  // An import names its file as the reason, which tells the author nothing about why it stands where it does.
  if (newest === undefined || newest.kind === "imported") return null;
  if (newest.reason.trim() === "" && newest.reasonHidden !== true) {
    const line = trailLineOf(newest, input);
    const before = moves[1];
    const earlier = before === undefined || before.kind === "imported" ? null : trailLineOf(before, input);
    if (
      line.kind !== "decided" ||
      earlier === null ||
      earlier.kind !== "decided" ||
      earlier.to.key !== line.from?.key ||
      (earlier.reason.trim() === "" && !earlier.reasonHidden)
    ) {
      return null;
    }
    return { ...earlier, then: { to: line.to, at: line.at, actor: line.actor } };
  }
  return trailLineOf(newest, input);
}
