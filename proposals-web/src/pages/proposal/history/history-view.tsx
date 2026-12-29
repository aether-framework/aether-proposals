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
 * The history of a proposal on its page: the line under the head that says who moved it where and why, and the full
 * history that takes the place of the text while it is open.
 *
 * @packageDocumentation
 */

import { CalendarClock, CircleX, FilePlus, FileText, Hand, ScrollText, Tag, TimerOff, type LucideIcon } from "lucide-react";
import type { TFunction } from "i18next";
import { createElement, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { actingName } from "@/lib/acting.ts";
import { formatDay, formatMoment } from "@/lib/time.ts";
import { versionMessageText } from "@/lib/version-message.ts";
import type { HistoryActor, HistoryLine, TrailLine } from "@/pages/proposal/history/history-model.ts";
import { StateIcon, stateTone, useStateName } from "@/pages/proposal/states.tsx";
import { Button } from "@/ui/button.tsx";

/**
 * Names who acted, with the agent that acted for them.
 *
 * @param actor - who acted
 * @param t - the translation function
 * @returns the words
 */
function who(actor: HistoryActor, t: TFunction): string {
  return actingName(t, actor.name, actor.agent);
}

/**
 * The line under the proposal's head that says who moved it to where it stands, when and why, with the way into the
 * whole history. It is what an author coming back looks for first.
 *
 * @param props - the newest move, and what opening the history does
 * @returns the line
 */
export function StateNote({ move, onOpen }: { readonly move: TrailLine; readonly onOpen: () => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const stateName = useStateName();
  const values = {
    who: who(move.actor, t),
    state: stateName(move.to),
    date: formatDay(move.at, i18n.language),
  };
  return (
    <div
      role="note"
      data-state-note=""
      className="mt-3 grid grid-cols-[16px_minmax(0,1fr)] gap-x-2 rounded-[10px] border border-border bg-wash-quiet/70 px-3 py-2.5 text-ui"
    >
      <StateIcon state={move.to} className={`mt-[3px] size-4 ${stateTone(move.to)}`} strokeWidth={1.75} aria-hidden="true" />
      <div className="min-w-0">
        <p className="text-text-secondary">{move.kind === "decided" ? t("history.noteDecided", values) : t("history.note", values)}</p>
        {move.reasonHidden ? (
          <p className="mt-0.5 text-text-secondary italic">{t("history.reasonHidden")}</p>
        ) : (
          <p className="mt-0.5 line-clamp-4 text-post whitespace-pre-line text-foreground">{t("history.quoted", { text: move.reason })}</p>
        )}
        {move.then === undefined ? null : (
          <p className="mt-1 text-text-secondary">
            {t("history.then", { who: who(move.then.actor, t), state: stateName(move.then.to), date: formatDay(move.then.at, i18n.language) })}
          </p>
        )}
        <button
          type="button"
          onClick={onOpen}
          className="mt-1 inline-flex items-center gap-1 rounded-[6px] font-semibold text-accent-text underline-offset-2 hover:underline"
        >
          <ScrollText className="size-3.5" strokeWidth={1.75} aria-hidden="true" />
          {t("history.open")}
        </button>
      </div>
    </div>
  );
}

/** The icon of each line kind that has no state of its own to show. */
const ICONS: Readonly<Partial<Record<HistoryLine["kind"], LucideIcon>>> = {
  created: FilePlus,
  published: FileText,
  asked: Hand,
  declined: CircleX,
  renamed: Tag,
  "review-opened": CalendarClock,
  "review-extended": CalendarClock,
  "review-closed": TimerOff,
};

/**
 * Says in one sentence what a line records.
 *
 * @param line - the line
 * @param t - the translation function
 * @param stateName - names a state
 * @returns the sentence
 */
function sentenceOf(line: HistoryLine, t: TFunction, stateName: ReturnType<typeof useStateName>): string {
  const actor = who(line.actor, t);
  if (line.kind === "published") return t("history.published", { who: actor, version: line.version });
  const to = stateName(line.to);
  const from = line.from === null ? "" : stateName(line.from);
  switch (line.kind) {
    case "created":
      return t("history.created", { who: actor, state: to });
    case "moved":
      return line.from === null ? t("history.movedTo", { who: actor, to }) : t("history.moved", { who: actor, from, to });
    case "decided":
      return t("history.decided", { who: actor, to });
    case "asked":
      return t("history.asked", { who: actor, to });
    case "declined":
      return t("history.declined", { who: actor, to });
    case "imported":
      return t("history.imported", { who: actor, to });
    case "renamed":
      return t("history.renamed", { from, to });
    case "review-opened":
      return t("history.reviewOpened", { who: actor });
    case "review-extended":
      return t("history.reviewExtended", { who: actor });
    case "review-closed":
      return t("history.reviewClosed");
  }
}

/** The line kinds whose reason is a person's words, shown in quotes; the others carry a note the server wrote. */
const SPOKEN: ReadonlySet<HistoryLine["kind"]> = new Set(["moved", "decided", "asked", "declined", "review-extended"]);

/** What the history view shows: its lines, still loading, or a failure. */
export type HistoryState =
  { readonly status: "loading" } | { readonly status: "failed" } | { readonly status: "ready"; readonly lines: readonly HistoryLine[] };

/** What the history view needs. */
export interface HistoryViewProps {
  /** The proposal's number as readers see it, for example `XIP-0004`. */
  readonly display: string;
  /** The lines, or why there are none yet. */
  readonly history: HistoryState;
  /** Goes back to the current text. */
  readonly onBack: () => void;
  /** Tries to load the history again. */
  readonly onRetry: () => void;
  /**
   * Opens a version, with its changes against the one before.
   *
   * @param version - the version
   */
  readonly onVersion: (version: number) => void;
  /**
   * Goes to a post of the discussion.
   *
   * @param post - the post's id
   */
  readonly onPost: (post: string) => void;
}

/**
 * The whole history of a proposal, newest first: every move with who, when and why, every request and its refusal,
 * every version and every review round, each linked to what it concerns. It stands in place of the text while open.
 *
 * @param props - the lines and what the links do
 * @returns the view
 */
export function HistoryView({ display, history, onBack, onRetry, onVersion, onPost }: HistoryViewProps): ReactElement {
  const { t, i18n } = useTranslation();
  const stateName = useStateName();
  let body: ReactNode;
  if (history.status === "loading") {
    body = <p className="mt-4 text-ui text-text-secondary">{t("history.loading")}</p>;
  } else if (history.status === "failed") {
    body = (
      <div role="alert" className="mt-4 flex flex-wrap items-center gap-3 text-ui">
        {t("history.failed")}
        <Button variant="ghost" className="h-8 px-2.5" onClick={onRetry}>
          {t("history.retry")}
        </Button>
      </div>
    );
  } else {
    body = (
      <ol className="mt-2 flex flex-col" aria-label={t("history.title", { number: display })}>
        {history.lines.map((line) => {
          const icon =
            line.kind === "moved" || line.kind === "decided" || line.kind === "imported" ? (
              <StateIcon state={line.to} className={`size-4 ${stateTone(line.to)}`} strokeWidth={1.75} aria-hidden="true" />
            ) : (
              createElement(ICONS[line.kind] ?? FileText, {
                className: "size-4 text-muted-foreground",
                strokeWidth: 1.75,
                "aria-hidden": true,
              })
            );
          const reason = versionMessageText(t, line.kind === "published" ? line.message : line.reason);
          return (
            <li
              key={line.key}
              data-history-line={line.key}
              className="grid grid-cols-[16px_minmax(0,1fr)] gap-x-3 border-b border-border py-3.5 last:border-b-0"
            >
              <span className="mt-[3px]">{icon}</span>
              <div className="min-w-0">
                <p className="text-ui font-semibold text-foreground">{sentenceOf(line, t, stateName)}</p>
                <p className="figures text-caption text-muted-foreground">
                  <time dateTime={line.at}>{formatMoment(line.at, i18n.language)}</time>
                  {line.kind !== "published" && line.version !== null ? <span> · {t("history.onVersion", { version: line.version })}</span> : null}
                </p>
                {line.kind !== "published" && line.reasonHidden ? (
                  <p className="mt-1 text-ui text-text-secondary italic">{t("history.reasonHidden")}</p>
                ) : reason.trim() === "" ? null : SPOKEN.has(line.kind) ? (
                  <p className="mt-1 max-w-[65ch] text-post whitespace-pre-line text-foreground">{t("history.quoted", { text: reason })}</p>
                ) : (
                  <p className="mt-1 max-w-[65ch] text-ui whitespace-pre-line text-text-secondary">{reason}</p>
                )}
                {line.kind === "published" ? (
                  <button
                    type="button"
                    onClick={() => onVersion(line.version)}
                    className="mt-1 text-ui font-semibold text-accent-text underline-offset-2 hover:underline"
                  >
                    {line.version > 1 ? t("history.seeChanges", { version: line.version }) : t("history.readVersion", { version: line.version })}
                  </button>
                ) : line.post !== null ? (
                  <a
                    href={`#${line.post}`}
                    onClick={(event) => {
                      event.preventDefault();
                      onPost(line.post ?? "");
                    }}
                    className="mt-1 inline-block text-ui font-semibold text-accent-text underline-offset-2 hover:underline"
                  >
                    {t("history.seeDecision")}
                  </a>
                ) : null}
              </div>
            </li>
          );
        })}
      </ol>
    );
  }
  return (
    <section className="mt-[22px] border-t border-border pt-4" aria-labelledby="proposal-history-title">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <h2 id="proposal-history-title" className="min-w-0 flex-1 text-section font-[620]">
          {t("history.title", { number: display })}
        </h2>
        <Button variant="ghost" className="h-8 px-2.5" onClick={onBack}>
          {t("history.back")}
        </Button>
      </div>
      {body}
    </section>
  );
}
