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
 * A project's proposals as a finder: one search field for numbers, words and filters, views as tabs, the results and a
 * preview of the selected one, all usable from the keyboard and readable at any size of project.
 *
 * @packageDocumentation
 */

import { Plus, Search, Settings, UserPlus } from "lucide-react";
import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import type { TemplateDefinition } from "@/api/types.ts";
import { Link, navigate, pathOf, proposalNumberOf } from "@/app/router.tsx";
import { GlassBackground } from "@/glass/glass-background.tsx";
import {
  builtInViews,
  finderQuery,
  queryOf,
  readFinderAddress,
  sameSearch,
  viewOf,
  type FinderView,
} from "@/pages/project/finder-address.ts";
import { finderAction, readKey, type FinderAction } from "@/pages/project/finder-keys.ts";
import { DefaultProjectToggle } from "@/pages/project/default-project-toggle.tsx";
import { FinderPreview } from "@/pages/project/finder-preview.tsx";
import { FinderResults } from "@/pages/project/finder-results.tsx";
import { FinderTabs } from "@/pages/project/finder-tabs.tsx";
import { FinderUnderstood } from "@/pages/project/finder-understood.tsx";
import { useDebouncedCallback } from "@/pages/project/use-debounced.ts";
import { useFinderSearch } from "@/pages/project/use-finder-search.ts";
import { useSavedViews } from "@/pages/project/use-saved-views.ts";
import { cn } from "@/lib/cn.ts";
import { AppBar } from "@/ui/app-bar.tsx";
import { Button } from "@/ui/button.tsx";
import { PINNED_PANE, WINDOW_FRAME } from "@/ui/page-frame.ts";
import { ProjectCrumbs } from "@/ui/project-crumbs.tsx";
import { ProjectPlaces } from "@/ui/project-places.tsx";

/** How long typing must pause before the address and the results follow, in milliseconds. */
export const TYPING_PAUSE = 200;

/** The width from which the preview stands beside the results. */
const WIDE = "(min-width: 64rem)";

/** What {@link ProjectPage} needs. */
export interface ProjectPageProps {
  /** The client the page reads with. */
  readonly api: ApiClient;
  /** The project's key. */
  readonly project: string;
  /** The address's query, which holds the search or the view. */
  readonly search?: string;
  /** The signed-in person's id, or `null` when nobody is signed in. */
  readonly viewerId?: string | null;
  /** What stands at the right end of the bar: the sign-in link or the account. */
  readonly end?: ReactNode;
  /** Whether the person administers the instance; they can make the project the one the start page opens. */
  readonly administrator?: boolean;
  /** The controls to follow the project, beside its name, once its visibility is known. */
  readonly follow?: (visibility: "public" | "private") => ReactNode;
}

/** What the page knows about the project. */
type ProjectState =
  | { readonly status: "loading" }
  | { readonly status: "failed"; readonly missing: boolean }
  | { readonly status: "ready"; readonly name: string; readonly owner: string; readonly visibility: "public" | "private"; readonly mayCreate: boolean };

/**
 * Follows whether the window is wide enough for the preview.
 *
 * @returns whether it is
 */
function useWide(): boolean {
  return useSyncExternalStore(
    (changed) => {
      if (typeof window.matchMedia !== "function") return () => undefined;
      const query = window.matchMedia(WIDE);
      query.addEventListener("change", changed);
      return () => query.removeEventListener("change", changed);
    },
    () => typeof window.matchMedia === "function" && window.matchMedia(WIDE).matches,
    () => false,
  );
}

/**
 * The finder of a project's proposals. The search field takes a number, words and filters such as `is:review`; a
 * number shows that proposal first, and Enter opens it. The tabs hold the built-in and the saved views; the address
 * holds the search or the view, so a finder can be shared and the back button returns to the last one. `/` focuses
 * the search, the arrows or `j` and `k` move through the results, Enter opens the selected one and Esc clears.
 *
 * @example
 * ```tsx
 * <ProjectPage api={api} project="xini" search="?q=is%3Areview" viewerId={null} />
 * ```
 *
 * @param props - the client, the project, the address's query, the viewer, the bar's end, the follow controls and whether the person
 *   administers the instance
 * @returns the page
 */
export function ProjectPage({ api, project, search = "", viewerId = null, end = null, administrator = false, follow }: ProjectPageProps): ReactElement {
  const { t } = useTranslation();
  const signedIn = viewerId !== null;
  const [now] = useState(() => new Date());
  const year = now.getFullYear();
  const base = pathOf({ page: "project", project });
  const wide = useWide();
  const input = useRef<HTMLInputElement>(null);

  const [projectState, setProjectState] = useState<ProjectState>({ status: "loading" });
  const [attempt, setAttempt] = useState(0);
  const [template, setTemplate] = useState<TemplateDefinition | null>(null);
  useEffect(() => {
    let live = true;
    api.project(project).then(
      (found) => {
        if (live) setProjectState({ status: "ready", name: found.name, owner: found.owner, visibility: found.visibility, mayCreate: found.mayCreateProposal === true });
      },
      (error: unknown) => {
        if (live) setProjectState({ status: "failed", missing: error instanceof ApiError && (error.kind === "not-found" || error.kind === "unauthorized") });
      },
    );
    api.template(project).then(
      (found) => {
        if (live) setTemplate(found.definition);
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, project, attempt]);

  const saved = useSavedViews(api, project, signedIn);
  const views = useMemo<readonly FinderView[]>(
    () => [...builtInViews(year, signedIn), ...saved.views.map((view) => ({ id: String(view.number), query: view.query, saved: view.number }))],
    [year, signedIn, saved.views],
  );

  const address = readFinderAddress(search);
  const known = queryOf(address, views);
  const gone = known === null && saved.status !== "loading";
  const runQuery = known ?? (gone ? "" : null);
  const selected = runQuery === null ? address.view : (viewOf(runQuery, views, address.view)?.id ?? null);

  const [typed, setTyped] = useState(runQuery ?? "");
  const [followed, setFollowed] = useState(runQuery);
  if (runQuery !== followed) {
    setFollowed(runQuery);
    if (runQuery !== null && !sameSearch(runQuery, typed)) setTyped(runQuery);
  }

  const write = useDebouncedCallback(
    useCallback(
      (query: string) => {
        const target = `${base}${finderQuery(query, views, address.view)}`;
        if (target !== `${window.location.pathname}${window.location.search}`) navigate(target, { replace: true });
      },
      [base, views, address.view],
    ),
    TYPING_PAUSE,
  );
  useEffect(() => write.cancel, [search, write]);

  const finder = useFinderSearch(api, project, projectState.status === "failed" ? null : runQuery);
  const { state, more } = finder;
  const shownQuery = state.status === "loading" ? null : state.query;
  const items = state.status === "ready" ? state.items : [];

  const [choice, setChoice] = useState<{ readonly query: string | null; readonly index: number }>({ query: null, index: 0 });
  const active = choice.query === shownQuery ? Math.min(choice.index, Math.max(0, items.length - 1)) : 0;
  const [keyed, setKeyed] = useState(false);
  const select = useCallback((index: number) => setChoice({ query: shownQuery, index }), [shownQuery]);

  const queries = views.map((view) => view.query);
  const countKey = JSON.stringify(queries);
  const [counts, setCounts] = useState<{ readonly key: string; readonly values: Readonly<Record<string, number | null>> }>({ key: "", values: {} });
  useEffect(() => {
    if (projectState.status !== "ready") return undefined;
    let live = true;
    const asked = JSON.parse(countKey) as string[];
    api.searchCounts(project, asked).then(
      (answers) => {
        if (!live) return;
        const values: Record<string, number | null> = {};
        views.forEach((view, index) => {
          values[view.id] = answers[index]?.count ?? null;
        });
        setCounts({ key: countKey, values });
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
    // The views are read through the key, which changes exactly when their searches do.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [api, project, countKey, projectState.status]);

  const act = (action: FinderAction, event: KeyboardEvent) => {
    switch (action) {
      case "focus":
        event.preventDefault();
        input.current?.focus();
        input.current?.select();
        return;
      case "next":
      case "previous": {
        if (items.length === 0) return;
        event.preventDefault();
        const next = Math.max(0, Math.min(items.length - 1, active + (action === "next" ? 1 : -1)));
        if (action === "next" && next >= items.length - 3) more();
        setKeyed(true);
        select(next);
        return;
      }
      case "open": {
        if (write.planned() || shownQuery === null || !sameSearch(typed, shownQuery)) {
          const number = proposalNumberOf(typed.trim());
          event.preventDefault();
          if (number !== null) navigate(pathOf({ page: "proposal", project, number }));
          else write.flush();
          return;
        }
        const hit = items[active];
        if (hit === undefined) return;
        event.preventDefault();
        navigate(pathOf({ page: "proposal", project, number: hit.number }));
        return;
      }
      case "clear":
        if (typed === "" && runQuery === "") return;
        event.preventDefault();
        write.cancel();
        setTyped("");
        navigate(`${base}${finderQuery("", views)}`, { replace: true });
        return;
    }
  };
  const acting = useRef(act);
  useEffect(() => {
    acting.current = act;
  });
  useEffect(() => {
    const listen = (event: KeyboardEvent) => {
      const action = finderAction(readKey(event, input.current));
      if (action !== null) acting.current(action, event);
    };
    document.addEventListener("keydown", listen);
    return () => document.removeEventListener("keydown", listen);
  }, []);

  const name = projectState.status === "ready" ? projectState.name : project;
  useEffect(() => {
    document.title = t("finder.pageTitle", { project: name });
  }, [t, name]);

  const change = (value: string) => {
    setTyped(value);
    write.schedule(value);
  };
  const tryPart = (part: string) => {
    const value = typed.trim() === "" ? part : `${typed.trim()} ${part}`;
    change(part.endsWith(":") ? value : `${value} `);
    input.current?.focus();
  };
  const runNow = (query: string) => {
    write.cancel();
    setTyped(query);
    navigate(`${base}${finderQuery(query, views)}`);
  };

  const total = state.status === "ready" && !finder.pending ? state.total : null;
  const owns = projectState.status === "ready" && viewerId !== null && projectState.owner === viewerId;
  const firstSteps =
    projectState.status === "ready" && (projectState.mayCreate || owns) ? (
      <>
        {projectState.mayCreate ? (
          <Link
            to={pathOf({ page: "new-proposal", project })}
            className="inline-flex h-9 items-center gap-1.5 rounded-[8px] bg-primary px-3 text-ui font-semibold text-primary-foreground hover:bg-primary-hover active:brightness-95"
          >
            <Plus className="size-4" aria-hidden="true" />
            {t("finder.writeFirst")}
          </Link>
        ) : null}
        {owns ? (
          <Link
            to={pathOf({ page: "settings", project, section: "members" })}
            className="inline-flex h-9 items-center gap-1.5 rounded-[8px] border border-border px-3 text-ui font-semibold text-foreground hover:bg-glass-hover"
          >
            <UserPlus className="size-4" aria-hidden="true" />
            {t("finder.addMembers")}
          </Link>
        ) : null}
      </>
    ) : undefined;
  const hit = items[active] ?? null;
  const hasActions = projectState.status === "ready" && (follow !== undefined || administrator || projectState.mayCreate || (viewerId !== null && projectState.owner === viewerId));
  // Signed in, watching, the feed and the rest do not fit beside the breadcrumb below the extra-large width.
  const stacked = hasActions && viewerId !== null;
  return (
    <div className={WINDOW_FRAME}>
      <GlassBackground />
      <AppBar
        fixed
        crumbs={<ProjectCrumbs project={project} name={name} current={t("bar.proposals")} projectPage />}
        actions={
          projectState.status === "ready" && hasActions ? (
            <>
            {follow === undefined ? null : follow(projectState.visibility)}
            {administrator ? <DefaultProjectToggle api={api} project={project} name={projectState.name} /> : null}
            {viewerId !== null && projectState.owner === viewerId ? (
              <Link
                to={pathOf({ page: "settings", project, section: "general" })}
                aria-label={t("bar.settings")}
                title={t("bar.settings")}
                className="flex size-8 items-center justify-center rounded-[8px] text-text-secondary transition-colors hover:bg-glass-hover hover:text-foreground"
              >
                <Settings className="size-[18px]" aria-hidden="true" />
              </Link>
            ) : null}
            {projectState.mayCreate ? (
              <Link
                to={pathOf({ page: "new-proposal", project })}
                className="inline-flex h-8 items-center gap-1.5 rounded-[8px] bg-primary px-2.5 text-ui font-semibold text-primary-foreground hover:bg-primary-hover active:brightness-95"
              >
                <Plus className="size-4" aria-hidden="true" />
                <span className="max-sm:sr-only">{t("write.newProposal")}</span>
              </Link>
            ) : null}
            </>
          ) : null
        }
        stacked={stacked}
        end={end}
      />
      <main className={cn("glass-pane-strong grid grid-cols-[minmax(0,1fr)] grid-rows-[auto_auto_minmax(0,1fr)] overflow-hidden rounded-[16px] md:rounded-[20px]", PINNED_PANE, "short:grid-rows-none", stacked && "max-xl:[--pinned-top:110px] md:max-xl:[--pinned-top-md:118px]")}>
        {projectState.status === "failed" ? (
          <div className="row-span-3 flex flex-col items-start gap-3 p-6">
            <p role="alert" className="text-post">
              {projectState.missing ? t("finder.notFound", { project }) : t("finder.projectFailed")}
            </p>
            {projectState.missing ? null : (
              <Button
                variant="primary"
                onClick={() => {
                  setProjectState({ status: "loading" });
                  setAttempt((value) => value + 1);
                }}
              >
                {t("page.retry")}
              </Button>
            )}
          </div>
        ) : (
          <>
            <div className="px-3 pt-3 md:px-[22px] md:pt-[18px]">
              <ProjectPlaces project={project} current="proposals" className="mb-2.5" />
              <label className="flex h-[46px] items-center gap-2.5 rounded-[12px] border border-field-edge bg-card/85 px-3.5 focus-within:outline-2 focus-within:outline-ring md:h-[52px]">
                <Search className="size-[19px] flex-none text-text-secondary" aria-hidden="true" />
                <input
                  ref={input}
                  type="search"
                  aria-label={t("finder.searchLabel")}
                  value={typed}
                  onChange={(event) => change(event.target.value)}
                  placeholder={t("finder.placeholder")}
                  autoComplete="off"
                  spellCheck={false}
                  aria-describedby="finder-understood"
                  className="h-full min-w-0 flex-1 bg-transparent text-[15px] text-foreground outline-none placeholder:text-muted-foreground md:text-base [&::-webkit-search-cancel-button]:hidden"
                />
                <span className="text-caption whitespace-nowrap text-text-secondary tabular-nums max-md:hidden" aria-live="polite">
                  {total === null ? t("finder.searchingShort") : t("finder.count", { count: total, formatted: total.toLocaleString() })}
                </span>
                <kbd className="rounded-[4px] border border-border px-1.5 font-sans text-caption text-text-secondary max-md:hidden">/</kbd>
              </label>
              <div id="finder-understood">
                <FinderUnderstood state={state} template={template} signedIn={signedIn} onTry={tryPart} />
              </div>
            </div>
            <FinderTabs project={project} views={views} counts={counts.values} selected={selected} query={runQuery ?? ""} total={total} year={year} saved={saved} />
            <div className="grid min-h-0 lg:grid-cols-[minmax(0,1fr)_360px] min-[1360px]:grid-cols-[minmax(0,1fr)_420px]">
              <div className="min-h-0 overflow-auto px-2 pt-1 pb-4 md:pt-1.5 md:pr-3.5 md:pb-5 md:pl-[22px]" aria-busy={finder.pending}>
                {gone && address.view !== null ? <p className="px-2 pt-3 text-ui text-text-secondary">{t("finder.viewGone")}</p> : null}
                <FinderResults project={project} search={finder} active={wide || keyed ? active : -1} selectFirst={wide} onSelect={select} onQuery={runNow} now={now} emptyActions={firstSteps} />
              </div>
              {wide ? (
                <aside aria-label={t("finder.preview")} className="min-h-0 overflow-auto border-l border-border bg-card/50 px-6 py-[22px]">
                  <FinderPreview api={api} project={project} hit={hit} template={template} viewerId={viewerId} now={now} />
                </aside>
              ) : null}
            </div>
          </>
        )}
      </main>
    </div>
  );
}
