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


import { ArrowRight, CornerDownLeft, MessagesSquare, Search, X } from "lucide-react";
import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ApiClient } from "@/api/client.ts";
import type { Discussion, SearchHit } from "@/api/types.ts";
import { navigate, pathOf } from "@/app/router.tsx";
import { useDebouncedCallback } from "@/pages/project/use-debounced.ts";

/** How long typing rests before the box asks the server, in milliseconds. */
export const SEARCH_DELAY = 160;

/** How many proposals the box lists at most; the finder shows the rest. */
export const SEARCH_LIMIT = 6;

/** How many topics the box lists at most, after the proposals; the discussions page shows the rest. */
export const TOPIC_LIMIT = 3;

/**
 * Reads a proposal number out of what was typed: `12`, `#12`, `0012`, `GLA-12` or `gla-0012` all mean 12.
 *
 * @example
 * ```ts
 * typedNumber("GLA-0012"); // 12
 * typedNumber("tilemap"); // null
 * ```
 *
 * @param text - what was typed
 * @returns the number, or `null` when the text is no number
 */
export function typedNumber(text: string): number | null {
  const match = /^\s*(?:[A-Za-z][A-Za-z0-9]*-)?#?(\d{1,9})\s*$/u.exec(text);
  if (match === null) return null;
  const number = Number(match[1]);
  return number >= 1 && Number.isSafeInteger(number) ? number : null;
}

/** One line of the box's list. */
export type SearchOption =
  | { readonly kind: "number"; readonly number: number }
  | { readonly kind: "hit"; readonly hit: SearchHit }
  | { readonly kind: "topic"; readonly topic: Discussion }
  | { readonly kind: "all"; readonly query: string }
  | { readonly kind: "topics"; readonly query: string };

/**
 * Builds the box's list: a jump to the typed number first, then the proposals found, the topics found, the finder
 * with every proposal and, when topics were found, the discussions with every topic. A found proposal with the typed
 * number takes the jump's place.
 *
 * @param query - what was typed, trimmed
 * @param hits - the proposals found so far
 * @param topics - the topics found so far
 * @returns the lines in order; empty for an empty query
 */
export function searchOptions(query: string, hits: readonly SearchHit[], topics: readonly Discussion[] = []): readonly SearchOption[] {
  if (query === "") return [];
  const number = typedNumber(query);
  const shown = hits.slice(0, SEARCH_LIMIT);
  const options: SearchOption[] = [];
  if (number !== null && !shown.some((hit) => hit.number === number)) options.push({ kind: "number", number });
  for (const hit of shown) options.push({ kind: "hit", hit });
  for (const topic of topics.slice(0, TOPIC_LIMIT)) options.push({ kind: "topic", topic });
  options.push({ kind: "all", query });
  if (topics.length > 0) options.push({ kind: "topics", query });
  return options;
}

/** What the box knows about the search it shows. */
type Results =
  | { readonly status: "idle" }
  | { readonly status: "loading"; readonly query: string; readonly hits: readonly SearchHit[]; readonly topics: readonly Discussion[] }
  | { readonly status: "done"; readonly query: string; readonly hits: readonly SearchHit[]; readonly total: number; readonly topics: readonly Discussion[] }
  | { readonly status: "refused"; readonly query: string };

/** The props of {@link HeaderSearch}. */
export interface HeaderSearchProps {
  /** Where the box searches. */
  readonly api: ApiClient;
  /** The key of the project it searches. */
  readonly project: string;
}

/**
 * The search box of the proposal page's bar. It searches the project as the person types, with the finder's
 * language (words, a number, `is:review`), lists the first proposals found, moves through them with the arrow keys
 * and opens one with Enter; a typed number jumps straight to that proposal, and the last line opens the finder with
 * every result. `/` focuses it from anywhere on the page. On narrow screens it folds into a button.
 *
 * @example
 * ```tsx
 * <HeaderSearch api={api} project="glazz2d" />
 * ```
 *
 * @param props - see {@link HeaderSearchProps}
 * @returns the box with its list
 */
export function HeaderSearch({ api, project }: HeaderSearchProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const listId = `${id}-list`;
  const input = useRef<HTMLInputElement>(null);
  const [text, setText] = useState("");
  const [open, setOpen] = useState(false);
  const [unfolded, setUnfolded] = useState(false);
  const [active, setActive] = useState(0);
  const [results, setResults] = useState<Results>({ status: "idle" });
  const asked = useRef(0);

  const ask = useDebouncedCallback((query: string) => {
    const ticket = ++asked.current;
    // Topics only add to the proposals: a server or a page without them still finds proposals.
    const topics = Promise.resolve()
      .then(() => api.topics(project, { q: query }, { limit: TOPIC_LIMIT }))
      .then(
        (page) => page.items,
        (): readonly Discussion[] => [],
      );
    Promise.all([api.search(project, query, { limit: SEARCH_LIMIT }), topics]).then(
      ([page, found]) => {
        if (ticket === asked.current) setResults({ status: "done", query, hits: page.items, total: page.total, topics: found });
      },
      () => {
        if (ticket === asked.current) setResults({ status: "refused", query });
      },
    );
  }, SEARCH_DELAY);

  useEffect(() => {
    const onKey = (event: globalThis.KeyboardEvent) => {
      if (event.key !== "/" || event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey) return;
      const target = event.target;
      if (target instanceof HTMLElement && (target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/u.test(target.tagName))) return;
      event.preventDefault();
      setUnfolded(true);
      window.requestAnimationFrame(() => input.current?.focus());
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  const query = text.trim();
  const hits = results.status === "idle" || results.status === "refused" ? [] : results.hits;
  const topics = results.status === "idle" || results.status === "refused" ? [] : results.topics;
  const options = searchOptions(query, hits, topics);
  const current = Math.min(active, Math.max(options.length - 1, 0));

  const change = (value: string) => {
    setText(value);
    setActive(0);
    setOpen(true);
    const next = value.trim();
    if (next === "") {
      ask.cancel();
      asked.current++;
      setResults({ status: "idle" });
      return;
    }
    setResults((before) =>
      before.status === "idle" || before.status === "refused"
        ? { status: "loading", query: next, hits: [], topics: [] }
        : { status: "loading", query: next, hits: before.hits, topics: before.topics },
    );
    ask.schedule(next);
  };

  const close = () => {
    setOpen(false);
    setUnfolded(false);
  };

  const choose = (option: SearchOption) => {
    close();
    setText("");
    setResults({ status: "idle" });
    ask.cancel();
    asked.current++;
    if (option.kind === "number") navigate(pathOf({ page: "proposal", project, number: option.number }));
    else if (option.kind === "hit") navigate(pathOf({ page: "proposal", project, number: option.hit.number }));
    else if (option.kind === "topic") navigate(pathOf({ page: "topic", project, discussion: option.topic.number }));
    else if (option.kind === "topics") navigate(`${pathOf({ page: "topics", project })}?q=${encodeURIComponent(option.query)}`);
    else navigate(`${pathOf({ page: "project", project })}?q=${encodeURIComponent(option.query)}`);
  };

  const onKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      if (options.length === 0) return;
      event.preventDefault();
      setOpen(true);
      const step = event.key === "ArrowDown" ? 1 : -1;
      setActive((current + step + options.length) % options.length);
    } else if (event.key === "Enter") {
      const option = options[current];
      if (option === undefined) return;
      event.preventDefault();
      choose(option);
    } else if (event.key === "Escape") {
      event.preventDefault();
      if (open && options.length > 0) setOpen(false);
      else if (text !== "") change("");
      else {
        close();
        input.current?.blur();
      }
    }
  };

  const shown = open && options.length > 0;
  const optionId = (index: number) => `${id}-option-${String(index)}`;
  const status =
    results.status === "loading"
      ? t("bar.searching")
      : results.status === "refused"
        ? t("bar.searchRefused")
        : results.status === "done"
          ? t("bar.searchFound", { count: results.total })
          : "";

  return (
    <div className={`${unfolded ? "absolute inset-x-3 top-2 z-30 md:relative md:inset-auto md:top-auto" : "relative"} md:w-[260px]`}>
      <button
        type="button"
        onClick={() => {
          setUnfolded(true);
          window.requestAnimationFrame(() => input.current?.focus());
        }}
        aria-label={t("bar.search")}
        className={`${unfolded ? "hidden" : "inline-grid"} size-8 place-items-center rounded-[8px] text-muted-foreground hover:bg-glass-hover hover:text-foreground md:hidden`}
      >
        <Search className="size-4" strokeWidth={1.75} aria-hidden="true" />
      </button>
      <div className={`${unfolded ? "block rounded-[8px] bg-card md:bg-transparent" : "hidden"} relative md:block`}>
        <Search className="pointer-events-none absolute top-2 left-2.5 size-4 text-muted-foreground" strokeWidth={1.75} aria-hidden="true" />
        <input
          ref={input}
          type="text"
          role="combobox"
          aria-label={t("bar.searchLabel")}
          aria-expanded={shown}
          aria-controls={listId}
          aria-autocomplete="list"
          aria-activedescendant={shown ? optionId(current) : undefined}
          autoComplete="off"
          spellCheck={false}
          enterKeyHint="search"
          value={text}
          placeholder={t("bar.searchPlaceholder")}
          onChange={(event) => change(event.target.value)}
          onKeyDown={onKeyDown}
          onFocus={() => setOpen(true)}
          onBlur={(event) => {
            if (event.relatedTarget instanceof Node && event.currentTarget.parentElement?.parentElement?.contains(event.relatedTarget)) return;
            setOpen(false);
            if (text === "") setUnfolded(false);
          }}
          className="h-8 w-full rounded-[8px] border border-field-edge/60 bg-glass-selected pr-8 pl-8 text-ui text-foreground placeholder:text-muted-foreground focus-visible:outline-2 focus-visible:outline-ring"
        />
        {text === "" ? (
          <kbd className="pointer-events-none absolute top-1.5 right-2 hidden rounded-[4px] border border-border px-1.5 text-caption leading-[18px] text-muted-foreground md:block" aria-hidden="true">
            /
          </kbd>
        ) : (
          <button
            type="button"
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => {
              change("");
              input.current?.focus();
            }}
            aria-label={t("bar.searchClear")}
            className="absolute top-1 right-1 inline-grid size-6 place-items-center rounded-[6px] text-muted-foreground hover:bg-glass-hover hover:text-foreground"
          >
            <X className="size-3.5" strokeWidth={1.75} aria-hidden="true" />
          </button>
        )}
        <span className="sr-only" role="status" aria-live="polite">
          {open ? status : ""}
        </span>
        <ul
          id={listId}
          role="listbox"
          aria-label={t("bar.searchResults")}
          hidden={!shown}
          className="absolute top-[calc(100%+6px)] right-0 z-40 w-[min(420px,calc(100vw-24px))] overflow-hidden rounded-[12px] border border-border bg-card p-1.5 text-foreground shadow-[0_12px_32px_rgb(0_0_0/0.18)]"
        >
          {options.map((option, index) => (
            <li
              key={option.kind === "hit" ? `hit-${String(option.hit.number)}` : option.kind === "topic" ? `topic-${String(option.topic.number)}` : option.kind}
              id={optionId(index)}
              role="option"
              aria-selected={index === current}
              onMouseDown={(event) => event.preventDefault()}
              onMouseMove={() => setActive(index)}
              onClick={() => choose(option)}
              className={`flex min-h-9 cursor-pointer items-center gap-2.5 rounded-[8px] px-2.5 py-1.5 text-ui ${index === current ? "bg-glass-selected" : ""} ${option.kind === "all" ? "mt-1 border-t border-border pt-2 text-muted-foreground" : option.kind === "topics" ? "text-muted-foreground" : ""}`}
            >
              {option.kind === "number" ? (
                <>
                  <ArrowRight className="size-4 flex-none text-muted-foreground" strokeWidth={1.75} aria-hidden="true" />
                  <span>{t("bar.searchJump", { number: option.number })}</span>
                </>
              ) : option.kind === "hit" ? (
                <>
                  <span className="ident w-[76px] flex-none text-caption text-muted-foreground tabular-nums">{option.hit.displayNumber}</span>
                  <span className="min-w-0 flex-1 truncate font-medium">{option.hit.title}</span>
                  <span className="flex-none text-caption text-muted-foreground">{option.hit.stateName}</span>
                </>
              ) : option.kind === "topic" ? (
                <>
                  <span className="flex w-[76px] flex-none items-center gap-1 text-caption text-muted-foreground">
                    <MessagesSquare className="size-3.5" strokeWidth={1.75} aria-hidden="true" />
                    <span className="ident tabular-nums">#{option.topic.number}</span>
                  </span>
                  <span className="min-w-0 flex-1 truncate font-medium">{option.topic.title}</span>
                  <span className="flex-none text-caption text-muted-foreground">
                    {option.topic.resolution === null || option.topic.resolution === undefined ? t("bar.searchTopic") : t("topics.resolvedMark")}
                  </span>
                </>
              ) : option.kind === "topics" ? (
                <>
                  <MessagesSquare className="size-4 flex-none" strokeWidth={1.75} aria-hidden="true" />
                  <span className="min-w-0 flex-1 truncate">{t("bar.searchTopics", { query: option.query })}</span>
                </>
              ) : (
                <>
                  <Search className="size-4 flex-none" strokeWidth={1.75} aria-hidden="true" />
                  <span className="min-w-0 flex-1 truncate">
                    {results.status !== "done"
                      ? t("bar.searchInFinder", { query: option.query })
                      : results.total === 0
                        ? t("bar.searchNone", { query: option.query })
                        : t("bar.searchAll", { count: results.total, query: option.query })}
                  </span>
                </>
              )}
              {index === current ? <CornerDownLeft className="size-3.5 flex-none text-muted-foreground" strokeWidth={1.75} aria-hidden="true" /> : null}
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}
