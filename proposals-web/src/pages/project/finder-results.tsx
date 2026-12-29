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
 * The finder's results: one row per proposal, the exact number first, further pages as the reader reaches the end.
 *
 * @packageDocumentation
 */

import { useEffect, useRef, type MouseEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { MessageSquare, TriangleAlert } from "lucide-react";

import type { SearchHit, SearchTalk } from "@/api/types.ts";
import { Link, pathOf } from "@/app/router.tsx";
import { cn } from "@/lib/cn.ts";
import { formatAgo, formatDate } from "@/lib/time.ts";
import { Marked, stateTone } from "@/pages/project/finder-format.tsx";
import type { FinderSearch } from "@/pages/project/use-finder-search.ts";
import { StateIcon } from "@/pages/proposal/states.tsx";
import { Button } from "@/ui/button.tsx";

/** What {@link FinderResults} needs. */
export interface FinderResultsProps {
  /** The project's key. */
  readonly project: string;
  /** The search and its actions. */
  readonly search: FinderSearch;
  /** The index of the selected row. */
  readonly active: number;
  /** Whether a click selects a row first, because a preview shows it; otherwise a click opens it. */
  readonly selectFirst: boolean;
  /** Selects a row. */
  readonly onSelect: (index: number) => void;
  /** Runs another search, from the links of an empty result. */
  readonly onQuery: (query: string) => void;
  /** The moment times are counted from. */
  readonly now: Date;
  /** The first steps offered under an empty project, such as writing the first proposal; absent offers none. */
  readonly emptyActions?: ReactNode;
}

/**
 * The results of the finder's search, with what it says while searching, when nothing matches, when the search cannot
 * be read and when it fails. More rows are read once the end of the list comes into view or "Show more" is chosen.
 *
 * @param props - the project, the search, the selection and the moment
 * @returns the results
 */
export function FinderResults({ project, search, active, selectFirst, onSelect, onQuery, now, emptyActions }: FinderResultsProps): ReactElement {
  const { t, i18n } = useTranslation();
  const { state, more, retry } = search;
  const list = useRef<HTMLOListElement>(null);
  const end = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const row = list.current?.querySelector<HTMLElement>(`[data-index="${String(active)}"]`);
    row?.scrollIntoView?.({ block: "nearest" });
  }, [active, state]);

  const canLoad = state.status === "ready" && state.cursor !== null && state.more === "idle";
  useEffect(() => {
    const target = end.current;
    if (!canLoad || target === null || typeof IntersectionObserver === "undefined") return undefined;
    const watcher = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting)) more();
    });
    watcher.observe(target);
    return () => watcher.disconnect();
  }, [canLoad, more]);

  if (state.status === "loading") {
    return (
      <p role="status" className="px-2 py-4 text-ui text-text-secondary">
        {t("finder.searching")}
      </p>
    );
  }
  if (state.status === "failed") {
    return (
      <div className="flex flex-col items-start gap-3 px-2 py-4">
        <p role="alert" className="text-post">
          {t("finder.failed")}
        </p>
        <Button onClick={retry}>{t("page.retry")}</Button>
      </div>
    );
  }
  if (state.status === "refused") {
    return (
      <p className="px-2 py-4 text-post text-text-secondary">
        {t("finder.refusedHelp")}{" "}
        <button type="button" className="rounded-[4px] font-semibold text-accent-text underline underline-offset-[3px]" onClick={() => onQuery("")}>
          {t("finder.everything")}
        </button>
      </p>
    );
  }
  if (state.items.length === 0 && state.query.trim() === "" && emptyActions !== undefined) {
    return (
      <div className="flex flex-col items-start gap-3 px-2 py-4">
        <p className="text-post text-text-secondary">{t("finder.noProposals")}</p>
        <div className="flex flex-wrap items-center gap-2">{emptyActions}</div>
      </div>
    );
  }
  if (state.items.length === 0) {
    return (
      <p className="px-2 py-4 text-post text-text-secondary">
        {state.query.trim() === "" ? (
          t("finder.noProposals")
        ) : (
          <>
            {t("finder.noMatch", { query: state.query.trim() })}{" "}
            <button type="button" className="rounded-[4px] font-semibold text-accent-text underline underline-offset-[3px]" onClick={() => onQuery("")}>
              {t("finder.everything")}
            </button>
          </>
        )}
      </p>
    );
  }

  const prefix = /\d+/u.exec(state.query)?.[0] ?? "";
  const language = i18n.language;
  return (
    <>
      <ol ref={list} aria-label={t("finder.resultsLabel")} className="flex flex-col">
        {state.items.map((hit, index) => {
          const previous = index > 0 ? state.items[index - 1] : undefined;
          const heading =
            hit.match === "number-prefix" && previous?.match !== "number-prefix"
              ? t("finder.numbersStarting", { digits: prefix.replace(/^0+/u, "") || prefix })
              : hit.match !== "number-prefix" && previous?.match === "number-prefix"
                ? t("finder.otherMatches")
                : null;
          return (
            <li key={hit.number} className="contents">
              {heading === null ? null : (
                <span aria-hidden="true" className="px-2 pt-3 pb-1 text-caption font-semibold text-text-secondary">
                  {heading}
                </span>
              )}
              <Row
                project={project}
                hit={hit}
                index={index}
                active={index === active}
                jump={index === 0 && hit.match === "number"}
                divided={index > 0 && heading === null}
                selectFirst={selectFirst}
                onSelect={onSelect}
                now={now}
                language={language}
              />
            </li>
          );
        })}
      </ol>
      <div ref={end} className="flex flex-col items-start gap-2 px-2 pt-3 pb-1 text-caption text-text-secondary">
        {state.cursor !== null ? (
          <div className="flex flex-wrap items-center gap-3">
            <Button onClick={more} disabled={state.more === "loading"}>
              {state.more === "loading" ? t("finder.loadingMore") : t("finder.more")}
            </Button>
            <span className="tabular-nums">{t("finder.shownOf", { shown: state.items.length, total: state.total })}</span>
          </div>
        ) : (
          <span className="tabular-nums">{t("finder.all", { count: state.total })}</span>
        )}
        <p role="alert" className={state.more === "failed" ? "text-ui text-state-objection-text" : "sr-only"}>
          {state.more === "failed" ? t("finder.moreFailed") : ""}
        </p>
      </div>
    </>
  );
}

/** What one row needs. */
interface RowProps {
  /** The project's key. */
  readonly project: string;
  /** The proposal. */
  readonly hit: SearchHit;
  /** Its place in the results. */
  readonly index: number;
  /** Whether it is selected. */
  readonly active: boolean;
  /** Whether it is the exact number typed, shown as "Go to". */
  readonly jump: boolean;
  /** Whether a line parts it from the row above. */
  readonly divided: boolean;
  /** Whether a click selects before it opens. */
  readonly selectFirst: boolean;
  /** Selects a row. */
  readonly onSelect: (index: number) => void;
  /** The moment times are counted from. */
  readonly now: Date;
  /** The language times are written in. */
  readonly language: string;
}

/**
 * One proposal among the results: number, title with the found words marked, state, where its discussion stands and its
 * time, with the stretch of text that matched below when words matched the text.
 *
 * @param props - the proposal, its place and how clicks behave
 * @returns the row
 */
function Row({ project, hit, index, active, jump, divided, selectFirst, onSelect, now, language }: RowProps): ReactElement {
  const { t } = useTranslation();
  const follow = (event: MouseEvent<HTMLAnchorElement>) => {
    if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    if (selectFirst && !active) {
      event.preventDefault();
      onSelect(index);
    }
  };
  const when = hit.decidedAt ? formatDate(hit.decidedAt, now, language) : formatAgo(hit.activityAt, now, language);
  return (
    <Link
      to={pathOf({ page: "proposal", project, number: hit.number })}
      data-finder-row=""
      data-index={index}
      aria-current={active ? "true" : undefined}
      onClick={follow}
      className={cn(
        "grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-0.5 rounded-[8px] px-2 py-2 text-foreground md:grid-cols-[5.5rem_minmax(0,1fr)_8rem_7.5rem_6.5rem]",
        "border-t hover:bg-glass-hover",
        divided ? "border-border" : "border-transparent",
        jump && "bg-wash-quiet",
        active && "border-transparent bg-glass-solid shadow-[inset_0_0_0_2px_var(--accent-text)] hover:bg-glass-solid",
      )}
    >
      <span className="col-span-2 min-w-0 truncate text-post font-[550] md:col-span-1 md:col-start-2 md:row-start-1">
        {jump ? <span className="font-normal text-text-secondary">{t("finder.goTo")} </span> : null}
        <Marked text={hit.title} marks={hit.titleMarks} />
      </span>
      <span className="flex min-w-0 items-center gap-3 text-ui md:contents">
        <span className="ident text-text-secondary tabular-nums md:col-start-1 md:row-start-1">{hit.displayNumber}</span>
        <span className={cn("flex min-w-0 items-center gap-1.5 font-semibold md:col-start-3 md:row-start-1", stateTone(hit.stateKind))}>
          <StateIcon state={{ key: hit.state, kind: hit.stateKind, name: hit.stateName }} className="size-3.5 flex-none" aria-hidden="true" />
          <span className="truncate">{hit.stateName}</span>
        </span>
        <Talk talk={hit.talk} />
      </span>
      <span className="text-right text-ui whitespace-nowrap text-text-secondary tabular-nums md:col-start-5 md:row-start-1">{when}</span>
      {hit.snippet ? (
        <span className="col-span-2 line-clamp-2 text-caption text-text-secondary md:col-span-4 md:col-start-2">
          <Marked text={hit.snippet.text} marks={hit.snippet.marks} />
        </span>
      ) : null}
    </Link>
  );
}

/** What {@link Talk} needs. */
interface TalkProps {
  /** How the proposal's discussion stands; absent from older servers. */
  readonly talk: SearchTalk | undefined;
}

/**
 * Where a proposal's discussion stands, in the row: the posts, the open concerns in the concern color, and what is new
 * for the reader as an accent pill. Screen readers hear it as one sentence. A discussion without posts stays empty.
 *
 * @param props - the discussion's state
 * @returns the cell
 */
function Talk({ talk }: TalkProps): ReactElement {
  const { t } = useTranslation();
  if (talk === undefined || talk.posts === 0) return <span aria-hidden="true" className="max-md:hidden md:col-start-4 md:row-start-1" />;
  const unread = talk.unread ?? 0;
  const spoken = [
    t("discussion.posts", { count: talk.posts }),
    talk.openConcerns > 0 ? t("discussion.openConcerns", { count: talk.openConcerns }) : null,
    unread > 0 ? t("finder.talkNewFull", { count: unread }) : null,
  ]
    .filter((part) => part !== null)
    .join(", ");
  return (
    <span data-finder-talk="" className="flex min-w-0 items-center gap-2 text-ui text-text-secondary tabular-nums md:col-start-4 md:row-start-1">
      <span className="sr-only">{spoken}</span>
      <span aria-hidden="true" title={t("discussion.posts", { count: talk.posts })} className="inline-flex items-center gap-1">
        <MessageSquare className="size-3.5" strokeWidth={1.75} />
        {talk.posts}
      </span>
      {talk.openConcerns > 0 ? (
        <span aria-hidden="true" title={t("discussion.openConcerns", { count: talk.openConcerns })} className="inline-flex items-center gap-1 font-semibold text-state-concern-text">
          <TriangleAlert className="size-3.5" strokeWidth={1.75} />
          {talk.openConcerns}
        </span>
      ) : null}
      {unread > 0 ? (
        <span aria-hidden="true" title={t("finder.talkNewFull", { count: unread })} className="rounded-full bg-primary px-1.5 text-caption font-semibold whitespace-nowrap text-primary-foreground">
          {t("finder.talkNew", { count: unread })}
        </span>
      ) : null}
    </span>
  );
}
