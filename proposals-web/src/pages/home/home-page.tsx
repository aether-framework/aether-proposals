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
 * The start page and the page for an address no page answers.
 *
 * @packageDocumentation
 */

import { Lock, Plus } from "lucide-react";
import { useEffect, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { type ApiClient } from "@/api/client.ts";
import type { ListedProject } from "@/api/types.ts";
import { Link, pathOf } from "@/app/router.tsx";
import { Button } from "@/ui/button.tsx";
import { PlainPage, TEXT_LINK } from "@/ui/plain-page.tsx";

/** What the start page and the not-found page show at the bar's end. */
export interface QuietPageProps {
  /** The sign-in link or the account. */
  readonly end?: ReactNode;
}

/** What the start page needs. */
export interface HomePageProps extends QuietPageProps {
  /** The server's client, to read the list of projects. */
  readonly api: ApiClient;
  /** Whether somebody is signed in; a signed-out reader is told that private projects show after signing in. */
  readonly signedIn?: boolean;
  /** The instance's name for the heading, or `null` for the application's. */
  readonly title?: string | null;
  /** Whether to offer the demo proposal; off unless an administrator turned it on for this instance. */
  readonly showDemo?: boolean;
}

/** How many projects one page of the list asks for. */
const PAGE_SIZE = 50;

/** What the list of projects shows. */
type ProjectsState =
  | { readonly status: "loading" }
  | { readonly status: "failed" }
  | {
      readonly status: "ready";
      readonly projects: readonly ListedProject[];
      readonly cursor: string | null;
      /** Whether the server would accept a new project from this person. */
      readonly mayCreateProject: boolean;
      readonly more: "idle" | "loading" | "failed";
    };

/**
 * The start page: the projects the reader may see, each with what waits in it, and the demo proposal where the
 * instance offers it.
 *
 * @example
 * ```tsx
 * <HomePage api={createApiClient()} end={<SignInLink />} />
 * ```
 *
 * @param props - the client, whether somebody is signed in, and the bar's end
 * @returns the page
 */
export function HomePage({ api, signedIn = false, end = null, title = null, showDemo = false }: HomePageProps): ReactElement {
  const { t } = useTranslation();
  const [state, setState] = useState<ProjectsState>({ status: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    api.projects({ limit: PAGE_SIZE }).then(
      (page) => {
        if (live) setState({ status: "ready", projects: page.items, cursor: page.nextCursor, mayCreateProject: page.mayCreateProject === true, more: "idle" });
      },
      () => {
        if (live) setState({ status: "failed" });
      },
    );
    return () => {
      live = false;
    };
  }, [api, attempt, signedIn]);

  const more = () => {
    if (state.status !== "ready" || state.cursor === null) return;
    const shown = state;
    setState({ ...shown, more: "loading" });
    api.projects({ limit: PAGE_SIZE, cursor: shown.cursor }).then(
      (page) => {
        const known = new Set(shown.projects.map((project) => project.key));
        setState({
          ...shown,
          projects: [...shown.projects, ...page.items.filter((project) => !known.has(project.key))],
          cursor: page.nextCursor,
          more: "idle",
        });
      },
      () => setState({ ...shown, more: "failed" }),
    );
  };

  return (
    <PlainPage title={t("home.pageTitle")} end={end} width="narrow">
      <h1 className="px-1 text-title font-semibold text-balance">{title ?? t("app.name")}</h1>
      <p className="mt-2 px-1 text-reading text-text-secondary text-pretty">{t("home.lead")}</p>
      <section aria-labelledby="projects-heading" className="mt-8">
        <div className="flex flex-wrap items-center justify-between gap-3 px-1">
          <h2 id="projects-heading" className="text-heading font-semibold">
            {t("home.projects")}
          </h2>
          {signedIn && state.status === "ready" && state.mayCreateProject && state.projects.length > 0 ? (
            <Link to={pathOf({ page: "new-project" })} className={TEXT_LINK}>
              <Plus className="mr-1 inline size-4 align-[-3px]" aria-hidden="true" />
              {t("home.newProject")}
            </Link>
          ) : null}
        </div>
        {state.status === "loading" ? (
          <p role="status" className="mt-3 px-1 text-ui text-text-secondary">
            {t("home.loading")}
          </p>
        ) : state.status === "failed" ? (
          <div className="mt-3 flex flex-col items-start gap-3 px-1">
            <p role="alert" className="text-post">
              {t("home.failed")}
            </p>
            <Button
              variant="primary"
              onClick={() => {
                setState({ status: "loading" });
                setAttempt((value) => value + 1);
              }}
            >
              {t("page.retry")}
            </Button>
          </div>
        ) : state.projects.length === 0 && signedIn && state.mayCreateProject ? (
          <div className="mt-3 flex flex-wrap items-center gap-x-4 gap-y-3 px-1">
            <p className="text-post text-pretty">{t("home.emptyStart")}</p>
            <Link
              to={pathOf({ page: "new-project" })}
              className="inline-flex h-9 items-center gap-1.5 rounded-[8px] bg-primary px-4 text-ui font-semibold text-primary-foreground hover:bg-primary-hover"
            >
              <Plus className="size-4" aria-hidden="true" />
              {t("home.startFirst")}
            </Link>
          </div>
        ) : state.projects.length === 0 ? (
          <p className="mt-3 px-1 text-post text-text-secondary text-pretty">{signedIn ? t("home.empty") : t("home.emptySignedOut")}</p>
        ) : (
          <>
            <ul className="glass-pane-strong mt-3 rounded-[16px] p-1.5">
              {state.projects.map((project) => (
                <ProjectRow key={project.key} project={project} />
              ))}
            </ul>
            {signedIn ? null : <p className="mt-3 px-1 text-caption text-text-secondary">{t("home.privateHint")}</p>}
          </>
        )}
        {state.status === "ready" && state.cursor !== null ? (
          <div className="mt-4 flex flex-col items-center gap-2">
            <Button onClick={more} disabled={state.more === "loading"}>
              {state.more === "loading" ? t("home.loadingMore") : t("home.more")}
            </Button>
            <p role="alert" className={state.more === "failed" ? "text-ui text-state-objection-text" : "sr-only"}>
              {state.more === "failed" ? t("home.moreFailed") : ""}
            </p>
          </div>
        ) : null}
      </section>
      {showDemo ? (
        <div className="mt-10 px-1">
          <Link to="/demo" className={TEXT_LINK}>
            {t("home.demo")}
          </Link>
          <p className="mt-1 text-caption text-text-secondary">{t("home.demoHint")}</p>
        </div>
      ) : null}
    </PlainPage>
  );
}

/**
 * One project in the list: its name and what it is about, and what waits in it.
 *
 * @param props - the project
 * @returns the row
 */
function ProjectRow({ project }: { readonly project: ListedProject }): ReactElement {
  const { t } = useTranslation();
  return (
    <li className="group">
      <Link
        to={pathOf({ page: "project", project: project.key })}
        className="grid grid-cols-[minmax(0,1fr)_auto] items-baseline gap-x-4 gap-y-0.5 rounded-[10px] border-t border-border px-3 py-3 group-first:border-t-0 hover:border-transparent hover:bg-glass-hover sm:px-3.5"
      >
        <span className="flex min-w-0 items-baseline gap-2">
          <span className="min-w-0 text-post font-semibold text-pretty text-foreground">{project.name}</span>
          {project.visibility === "private" ? (
            <span className="flex flex-none items-center gap-1 text-caption text-text-secondary">
              <Lock className="size-3 translate-y-[1px]" aria-hidden="true" />
              {t("home.private")}
            </span>
          ) : null}
        </span>
        <span className="text-ui text-text-secondary tabular-nums">
          {project.inReview > 0 ? t("home.inReview", { count: project.inReview }) : t("home.open", { count: project.openProposals })}
        </span>
        {project.description === null ? null : (
          <span className="col-span-2 line-clamp-2 text-caption text-text-secondary text-pretty">{project.description}</span>
        )}
      </Link>
    </li>
  );
}

/**
 * The page for an address no page answers.
 *
 * @param props - the bar's end
 * @returns the page
 */
export function NotFoundPage({ end = null }: QuietPageProps): ReactElement {
  const { t } = useTranslation();
  return (
    <PlainPage title={t("notFound.pageTitle")} end={end} width="narrow">
      <h1 className="text-section font-semibold text-balance">{t("notFound.title")}</h1>
      <p className="mt-4">
        <Link to="/" className={TEXT_LINK}>
          {t("notFound.home")}
        </Link>
      </p>
    </PlainPage>
  );
}
