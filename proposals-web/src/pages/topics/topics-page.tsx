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
 * The discussions of a project: its general topics, the questions and ideas that belong to no proposal yet. Search
 * comes first, as on the proposals page, with the open and the resolved topics apart.
 *
 * @packageDocumentation
 */

import { ArrowRight, CircleCheck, MessageSquare, MessagesSquare, Plus, Search } from "lucide-react";
import { useEffect, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { Link, navigate, pathOf } from "@/app/router.tsx";
import { GlassBackground } from "@/glass/glass-background.tsx";
import { cn } from "@/lib/cn.ts";
import { formatAgo } from "@/lib/time.ts";
import { displayNumber } from "@/pages/project-settings/new-project-page.tsx";
import { useDebouncedCallback } from "@/pages/project/use-debounced.ts";
import { addressOf, emptyOf, resolvedOf, rowOf, searchOf, TOPIC_TITLE_LENGTH, type TopicAddress, type TopicRow, type TopicShow } from "@/pages/topics/topics-model.ts";
import { AppBar } from "@/ui/app-bar.tsx";
import { Button, buttonClass } from "@/ui/button.tsx";
import { PINNED_PANE, WINDOW_FRAME } from "@/ui/page-frame.ts";
import { ProjectCrumbs } from "@/ui/project-crumbs.tsx";
import { ProjectPlaces } from "@/ui/project-places.tsx";

/** How many topics a page of the list holds. */
const PAGE = 40;

/** What the discussions page needs. */
export interface TopicsPageProps {
  /** The server's client. */
  readonly api: ApiClient;
  /** The project's key. */
  readonly project: string;
  /** The address's query part: the words and the filter. */
  readonly search: string;
  /** Whether somebody is signed in; `null` while the session is not known yet. */
  readonly signedIn: boolean | null;
  /** The address of the sign-in, returning here. */
  readonly signInHref: string;
  /** What stands at the end of the top bar: the inbox and the person's menu, or the sign-in. */
  readonly end?: ReactNode;
}

/** The project as the page shows it. */
interface Shown {
  /** The project's name. */
  readonly name: string;
  /** What proposal numbers start with. */
  readonly prefix: string;
  /** How many digits proposal numbers show at least. */
  readonly width: number;
}

/** A loaded list. */
interface Listed {
  /** The rows, highest number first. */
  readonly rows: readonly TopicRow[];
  /** The starters' names, by account id. */
  readonly names: ReadonlyMap<string, string>;
  /** The cursor of the next page, or `null` on the last. */
  readonly next: string | null;
  /** Whether the reader may start a topic. */
  readonly mayOpen: boolean;
}

/** Where the list stands. */
type State =
  | { readonly status: "loading" }
  | { readonly status: "missing" }
  | { readonly status: "failed" }
  | { readonly status: "ready"; readonly list: Listed; readonly more: "idle" | "loading" | "failed" };

/**
 * Reads one page of topics with the names of the people who started them.
 *
 * @param api - the server's client
 * @param project - the project's key
 * @param address - the words and the filter
 * @param cursor - where the page starts, or `null` for the first
 * @param known - the names already known, by account id
 * @returns the page as the list adds it
 */
async function loadPage(api: ApiClient, project: string, address: TopicAddress, cursor: string | null, known: ReadonlyMap<string, string>): Promise<Listed> {
  const page = await api.topics(project, { q: address.q.slice(0, TOPIC_TITLE_LENGTH), resolved: resolvedOf(address.show) }, { cursor, limit: PAGE });
  const rows = page.items.map(rowOf);
  const missing = [...new Set(rows.map((row) => row.starter).filter((id): id is string => id !== null && !known.has(id)))];
  const named = missing.length === 0 ? [] : await api.people(project, missing).catch(() => []);
  const names = new Map(known);
  for (const entry of named) names.set(entry.id, entry.displayName);
  return { rows, names, next: page.nextCursor ?? null, mayOpen: page.mayOpen === true };
}

/**
 * Shows a project's topics, lets the reader search and filter them, and invites the first one.
 *
 * @param props - the client, the project, the address's query, the session and the top bar's end
 * @returns the page
 */
export function TopicsPage({ api, project, search, signedIn, signInHref, end = null }: TopicsPageProps): ReactElement {
  const { t, i18n } = useTranslation();
  const address = addressOf(search);
  const [typed, setTyped] = useState(address.q);
  const [shown, setShown] = useState<Shown | null>(null);
  const [state, setState] = useState<State>({ status: "loading" });
  const [attempt, setAttempt] = useState(0);
  const [now] = useState(() => new Date());
  const base = pathOf({ page: "topics", project });
  const write = useDebouncedCallback((q: string) => navigate(`${base}${searchOf({ q, show: addressOf(window.location.search).show })}`, { replace: true }), 250);

  useEffect(() => {
    let live = true;
    api.project(project).then(
      (found) => {
        if (live) setShown({ name: found.name, prefix: found.numberPrefix, width: found.numberWidth ?? 4 });
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, project]);

  useEffect(() => {
    let live = true;
    loadPage(api, project, { q: address.q, show: address.show }, null, new Map()).then(
      (list) => {
        if (live) setState({ status: "ready", list, more: "idle" });
      },
      (error: unknown) => {
        if (live) setState({ status: error instanceof ApiError && error.kind === "not-found" ? "missing" : "failed" });
      },
    );
    return () => {
      live = false;
    };
  }, [api, project, address.q, address.show, attempt]);

  const name = shown?.name ?? project;
  useEffect(() => {
    document.title = t("topics.pageTitle", { project: name });
  }, [t, name]);

  const change = (value: string) => {
    setTyped(value);
    write.schedule(value);
  };
  const clear = () => {
    write.cancel();
    setTyped("");
    navigate(`${base}${searchOf({ q: "", show: address.show })}`, { replace: true });
  };
  const more = () => {
    if (state.status !== "ready" || state.list.next === null) return;
    const list = state.list;
    setState({ status: "ready", list, more: "loading" });
    loadPage(api, project, address, list.next, list.names).then(
      (page) => setState({ status: "ready", list: { ...page, rows: [...list.rows, ...page.rows] }, more: "idle" }),
      () => setState({ status: "ready", list, more: "failed" }),
    );
  };

  const mayOpen = state.status === "ready" && state.list.mayOpen;
  const startLink = (label: string) => (
    <Link to={pathOf({ page: "new-topic", project })} className={buttonClass("primary")}>
      <Plus className="size-4" aria-hidden="true" />
      {label}
    </Link>
  );
  const filters: readonly { readonly id: TopicShow; readonly label: string }[] = [
    { id: "all", label: t("topics.all") },
    { id: "open", label: t("topics.open") },
    { id: "resolved", label: t("topics.resolved") },
  ];

  const empty = (): ReactElement => {
    const why = emptyOf(address);
    if (why === "none") {
      return (
        <div className="flex max-w-[34rem] flex-col items-start gap-3 px-2 py-8 md:py-12">
          <MessagesSquare className="size-8 text-accent-text" strokeWidth={1.5} aria-hidden="true" />
          <h2 className="text-title font-semibold text-pretty">{t("topics.emptyTitle")}</h2>
          <p className="text-post text-text-secondary text-pretty">{t("topics.emptyText")}</p>
          <div className="mt-1">
            {mayOpen ? (
              startLink(t("topics.start"))
            ) : signedIn === false ? (
              <Link to={signInHref} className={buttonClass("secondary")}>
                {t("topics.emptySignIn")}
              </Link>
            ) : signedIn === true ? (
              <p className="text-ui text-text-secondary">{t("topics.emptyReader")}</p>
            ) : null}
          </div>
        </div>
      );
    }
    const text =
      why === "no-match"
        ? address.show === "all"
          ? t("topics.noMatch", { query: address.q.trim() })
          : t("topics.noMatchFilter", { query: address.q.trim(), filter: (address.show === "open" ? t("topics.open") : t("topics.resolved")).toLowerCase() })
        : why === "no-open"
          ? t("topics.noOpen")
          : t("topics.noResolved");
    return (
      <div className="flex flex-col items-start gap-3 px-2 py-6">
        <p className="text-post text-text-secondary">{text}</p>
        <div className="flex flex-wrap gap-2">
          {why === "no-match" ? <Button onClick={clear}>{t("topics.clear")}</Button> : null}
          {why !== "no-match" ? <Link to={base} className={buttonClass("secondary")}>{t("topics.showAll")}</Link> : null}
        </div>
      </div>
    );
  };

  const list = (): ReactNode => {
    switch (state.status) {
      case "loading":
        return <p className="px-2 py-4 text-ui text-text-secondary">{t("topics.loading")}</p>;
      case "missing":
        return <p className="px-2 py-4 text-post">{t("finder.notFound", { project })}</p>;
      case "failed":
        return (
          <div role="alert" className="flex flex-wrap items-center gap-3 px-2 py-4 text-ui">
            <span>{t("topics.failed")}</span>
            <Button
              onClick={() => {
                setState({ status: "loading" });
                setAttempt((value) => value + 1);
              }}
            >{t("topics.retry")}</Button>
          </div>
        );
      case "ready":
        if (state.list.rows.length === 0) return empty();
        return (
          <>
            <ul className="flex flex-col">
              {state.list.rows.map((row, index) => (
                <li key={row.number}>
                  <TopicLine
                    project={project}
                    row={row}
                    divided={index > 0}
                    starter={row.starter === null ? null : (state.list.names.get(row.starter) ?? t("people.unknown", { id: row.starter.slice(0, 8) }))}
                    when={row.openedAt === null ? null : formatAgo(row.openedAt, now, i18n.language)}
                    proposal={row.proposal === null ? null : displayNumber(shown?.prefix ?? "", shown?.width ?? 4, row.proposal)}
                  />
                </li>
              ))}
            </ul>
            {state.list.next === null ? null : (
              <div className="flex items-center gap-3 px-2 pt-3">
                <Button onClick={more} disabled={state.more === "loading"}>
                  {state.more === "loading" ? t("topics.loadingMore") : t("topics.more")}
                </Button>
                {state.more === "failed" ? <span role="alert" className="text-ui text-state-objection-text">{t("topics.failed")}</span> : null}
              </div>
            )}
          </>
        );
    }
  };

  const count = state.status === "ready" ? state.list.rows.length : null;
  return (
    <div className={WINDOW_FRAME}>
      <GlassBackground />
      <AppBar
        fixed
        crumbs={<ProjectCrumbs project={project} name={name} current={t("topics.discussions")} />}
        actions={
          mayOpen ? (
            <Link
              to={pathOf({ page: "new-topic", project })}
              className="inline-flex h-8 items-center gap-1.5 rounded-[8px] bg-primary px-2.5 text-ui font-semibold text-primary-foreground hover:bg-primary-hover active:brightness-95"
            >
              <Plus className="size-4" aria-hidden="true" />
              <span className="max-sm:sr-only">{t("topics.start")}</span>
            </Link>
          ) : null
        }
        end={end}
      />
      <main className={cn("glass-pane-strong grid grid-cols-[minmax(0,1fr)] grid-rows-[auto_auto_minmax(0,1fr)] overflow-hidden rounded-[16px] md:rounded-[20px]", PINNED_PANE, "short:grid-rows-none")}>
        <div className="px-3 pt-3 pb-2.5 md:px-[22px] md:pt-[18px]">
          <ProjectPlaces project={project} current="discussions" className="mb-2.5" />
          <label className="flex h-[46px] items-center gap-2.5 rounded-[12px] border border-field-edge bg-card/85 px-3.5 focus-within:outline-2 focus-within:outline-ring md:h-[52px]">
            <Search className="size-[19px] flex-none text-text-secondary" aria-hidden="true" />
            <input
              type="search"
              aria-label={t("topics.searchLabel")}
              value={typed}
              maxLength={TOPIC_TITLE_LENGTH}
              onChange={(event) => change(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === "Escape" && typed !== "") {
                  event.preventDefault();
                  clear();
                }
              }}
              placeholder={t("topics.placeholder")}
              autoComplete="off"
              spellCheck={false}
              className="h-full min-w-0 flex-1 bg-transparent text-[15px] text-foreground outline-none placeholder:text-muted-foreground md:text-base [&::-webkit-search-cancel-button]:hidden"
            />
            <span className="text-caption whitespace-nowrap text-text-secondary tabular-nums max-md:hidden" aria-live="polite">
              {count === null ? null : t("topics.count", { count, formatted: `${count.toLocaleString(i18n.language)}${state.status === "ready" && state.list.next !== null ? "+" : ""}` })}
            </span>
          </label>
        </div>
        <nav aria-label={t("topics.filterLabel")} className="flex items-end gap-0.5 overflow-x-auto border-b border-border px-2 [scrollbar-width:none] md:px-[22px]">
          {filters.map((filter) => {
            const chosen = filter.id === address.show;
            return (
              <Link
                key={filter.id}
                to={`${base}${searchOf({ q: address.q, show: filter.id })}`}
                aria-current={chosen ? "page" : undefined}
                className={cn(
                  "relative inline-flex h-[38px] flex-none items-center rounded-t-[8px] px-3 text-ui whitespace-nowrap hover:bg-glass-hover",
                  chosen
                    ? "bg-card/75 font-[650] text-foreground after:absolute after:inset-x-2 after:-bottom-px after:h-0.5 after:rounded-[2px] after:bg-accent-text"
                    : "font-[550] text-text-secondary",
                )}
              >
                {filter.label}
              </Link>
            );
          })}
        </nav>
        <div className="min-h-0 overflow-auto px-2 pt-1 pb-4 short:h-auto short:overflow-visible md:px-[22px] md:pb-5" aria-busy={state.status === "loading"}>
          {list()}
        </div>
      </main>
    </div>
  );
}

/** What {@link TopicLine} needs. */
interface TopicLineProps {
  /** The project's key. */
  readonly project: string;
  /** The topic. */
  readonly row: TopicRow;
  /** Whether a line above it divides it from the one before. */
  readonly divided: boolean;
  /** The starter's name, or `null` if the server did not say who. */
  readonly starter: string | null;
  /** When it was opened, as the reader reads it, or `null`. */
  readonly when: string | null;
  /** The display number of the proposal it became, or `null`. */
  readonly proposal: string | null;
}

/**
 * One topic in the list: the title, who started it and when, where it stands, and its posts.
 *
 * @param props - the topic and how its parts read
 * @returns the line, a link to the topic
 */
function TopicLine({ project, row, divided, starter, when, proposal }: TopicLineProps): ReactElement {
  const { t } = useTranslation();
  const byline = starter !== null && when !== null ? t("topics.started", { name: starter, when }) : (starter ?? when);
  return (
    <Link
      to={pathOf({ page: "topic", project, discussion: row.number })}
      className={cn(
        "grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-1 rounded-[8px] border-t px-2 py-2.5 text-foreground hover:bg-glass-hover",
        divided ? "border-border" : "border-transparent",
      )}
    >
      <span className="min-w-0 truncate text-post font-[550]">{row.title}</span>
      <span className="flex items-center gap-2 text-ui text-text-secondary tabular-nums">
        {row.unread > 0 ? (
          <span className="rounded-full bg-primary px-1.5 text-caption font-semibold whitespace-nowrap text-primary-foreground" title={t("topics.unreadFull", { count: row.unread })}>
            <span aria-hidden="true">{t("topics.unread", { count: row.unread })}</span>
            <span className="sr-only">{t("topics.unreadFull", { count: row.unread })}</span>
          </span>
        ) : null}
        <span className="inline-flex items-center gap-1" title={t("topics.posts", { count: row.posts })}>
          <MessageSquare className="size-3.5" strokeWidth={1.75} aria-hidden="true" />
          <span aria-hidden="true">{row.posts}</span>
          <span className="sr-only">{t("topics.posts", { count: row.posts })}</span>
        </span>
      </span>
      <span className="col-span-2 flex min-w-0 flex-wrap items-center gap-x-3 gap-y-0.5 text-ui text-text-secondary">
        <span className="ident tabular-nums">#{row.number}</span>
        {byline === null ? null : <span className="min-w-0 truncate">{byline}</span>}
        {row.status === "resolved" ? (
          <span className="inline-flex items-center gap-1 font-semibold text-state-done-text">
            <CircleCheck className="size-3.5" strokeWidth={2} aria-hidden="true" />
            {t("topics.resolvedMark")}
          </span>
        ) : null}
        {row.status === "became" && proposal !== null ? (
          <span className="inline-flex items-center gap-1 font-semibold text-accent-text">
            <ArrowRight className="size-3.5" strokeWidth={2} aria-hidden="true" />
            {t("topics.becameMark", { proposal })}
          </span>
        ) : null}
      </span>
    </Link>
  );
}
