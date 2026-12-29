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
 * The settings of a project, for its owner: a section list on the left, the chosen section on the right. The template
 * edits are kept while the owner moves between the template's sections and published together.
 *
 * @packageDocumentation
 */

import { ArrowLeft } from "lucide-react";
import { useCallback, useEffect, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { ApiClient } from "@/api/client.ts";
import { ApiError } from "@/api/client.ts";
import type { FullTemplateVersion, ProjectSettings, SettingsClient } from "@/api/settings-client.ts";
import { Link, pathOf, type SettingsSection } from "@/app/router.tsx";
import { GlassBackground } from "@/glass/glass-background.tsx";
import { cn } from "@/lib/cn.ts";
import { DecidersSection } from "@/pages/project-settings/deciders-section.tsx";
import { ExchangeSection } from "@/pages/project-settings/exchange-section.tsx";
import { GeneralSection } from "@/pages/project-settings/general-section.tsx";
import { displayNumber } from "@/pages/project-settings/new-project-page.tsx";
import { MembersSection } from "@/pages/project-settings/members-section.tsx";
import { TemplateSection } from "@/pages/project-settings/template-section.tsx";
import { draftOf, type TemplateDraft } from "@/pages/project-settings/template-model.ts";
import { AppBar } from "@/ui/app-bar.tsx";
import { Button } from "@/ui/button.tsx";
import { ProjectCrumbs } from "@/ui/project-crumbs.tsx";

/** The props of {@link SettingsPage}. */
export interface SettingsPageProps {
  /** The project management client. */
  readonly client: SettingsClient;
  /** The reading client, for people's names. */
  readonly api: ApiClient;
  /** The project key. */
  readonly project: string;
  /** The section to show. */
  readonly section: SettingsSection;
  /** The signed-in person and whether they administer the instance, or null. */
  readonly viewer: { readonly id: string; readonly displayName: string; readonly administrator?: boolean } | null;
  /** Where to sign in, coming back here. */
  readonly signInHref: string;
  /** The end of the header bar. */
  readonly end?: ReactNode;
}

/** The template being edited: the version it started from and the working copy. */
export interface TemplateWork {
  /** The published version the edits start from. */
  readonly published: FullTemplateVersion;
  /** The working copy. */
  readonly draft: TemplateDraft;
}

/** The sections of the left list, in groups. */
const GROUPS: readonly { readonly label: string; readonly sections: readonly SettingsSection[] }[] = [
  { label: "projectSettings.groupProject", sections: ["general", "members", "deciders"] },
  { label: "projectSettings.groupTemplate", sections: ["sections", "fields", "flow", "decisions", "groups"] },
  { label: "projectSettings.groupFiles", sections: ["exchange"] },
];

type Loaded =
  | { readonly status: "loading" }
  | { readonly status: "failed"; readonly error: unknown }
  | { readonly status: "ready"; readonly settings: ProjectSettings };

/**
 * Scrolls the section bar sideways so that the current section shows, on narrow screens where the bar scrolls. Only
 * the bar moves, never the page.
 *
 * @param node - the entry of the current section, or `null` when it unmounts
 */
function revealInBar(node: HTMLElement | null): void {
  const bar = node?.closest<HTMLElement>("[data-section-bar]");
  if (node === null || bar === null || bar === undefined || bar.scrollWidth <= bar.clientWidth) return;
  const start = node.offsetLeft - bar.offsetLeft;
  if (start < bar.scrollLeft || start + node.offsetWidth > bar.scrollLeft + bar.clientWidth) {
    bar.scrollLeft = Math.max(0, start - 8);
  }
}

/**
 * The settings page.
 *
 * @param props - the clients, the project and the section
 * @returns the page
 */
export function SettingsPage({ client, api, project, section, viewer, signInHref, end = null }: SettingsPageProps): ReactElement {
  const { t } = useTranslation();
  const [loaded, setLoaded] = useState<Loaded>({ status: "loading" });
  const [work, setWork] = useState<TemplateWork | null>(null);
  const [templateError, setTemplateError] = useState<unknown>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    Promise.all([client.settings(project), client.template(project)]).then(
      ([settings, template]) => {
        if (!live) return;
        setLoaded({ status: "ready", settings });
        setWork({ published: template, draft: draftOf(template.definition) });
      },
      (error: unknown) => {
        if (live) setLoaded({ status: "failed", error });
      },
    );
    return () => {
      live = false;
    };
  }, [client, project, attempt]);

  // Settings the person may not open still name the project the way its pages do, when the project is readable.
  const [readName, setReadName] = useState<string | null>(null);
  const refusedKind = loaded.status === "failed" && loaded.error instanceof ApiError ? loaded.error.kind : null;
  const refused = refusedKind === "forbidden" || refusedKind === "not-found" || refusedKind === "unauthorized";
  useEffect(() => {
    if (!refused) return;
    let live = true;
    api.project(project).then(
      (found) => {
        if (live) setReadName(found.name);
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, project, refused]);
  const name = loaded.status === "ready" ? loaded.settings.name : (readName ?? project);
  useEffect(() => {
    document.title = t("projectSettings.pageTitle", { project: name });
  }, [name, t]);

  const reloadTemplate = useCallback(() => {
    setTemplateError(null);
    client.template(project).then(
      (template) => {
        setWork({ published: template, draft: draftOf(template.definition) });
      },
      (error: unknown) => {
        setTemplateError(error);
      },
    );
  }, [client, project]);

  const sectionHref = (target: SettingsSection) => pathOf({ page: "settings", project, section: target });
  const content = (): ReactNode => {
    if (loaded.status === "loading") return <p className="text-ui text-text-secondary">{t("projectSettings.loading")}</p>;
    if (loaded.status === "failed") {
      const error = loaded.error;
      const kind = error instanceof ApiError ? error.kind : "server";
      return (
        <div className="flex flex-col items-start gap-3">
          <p role="alert" className="text-post">
            {kind === "forbidden"
              ? t("projectSettings.ownerOnly", { project: name })
              : kind === "not-found"
                ? t("projectSettings.notFound", { project: name })
                : kind === "unauthorized"
                  ? t("projectSettings.signInNeeded")
                  : t("projectSettings.loadFailed")}
          </p>
          {kind === "unauthorized" ? (
            <a href={signInHref} className="inline-flex h-9 items-center rounded-[8px] bg-primary px-4 text-ui font-semibold text-primary-foreground hover:bg-primary-hover">
              {t("account.signIn")}
            </a>
          ) : kind === "forbidden" || kind === "not-found" ? null : (
            <Button variant="primary" onClick={() => setAttempt((value) => value + 1)}>
              {t("page.retry")}
            </Button>
          )}
        </div>
      );
    }
    const settings = loaded.settings;
    const update = (changed: ProjectSettings) => setLoaded({ status: "ready", settings: changed });
    switch (section) {
      case "general":
        return <GeneralSection client={client} settings={settings} onChange={update} />;
      case "members":
        return <MembersSection client={client} project={project} owner={viewer} visibility={settings.visibility} instance={viewer?.administrator === true ? api : undefined} />;
      case "deciders":
        return <DecidersSection client={client} api={api} settings={settings} onChange={update} />;
      case "exchange":
        return <ExchangeSection client={client} project={project} />;
      default:
        return work === null ? null : (
          <TemplateSection
            client={client}
            project={project}
            part={section}
            work={work}
            numbering={displayNumber(settings.numberPrefix, settings.numberWidth, settings.nextNumber)}
            error={templateError}
            onDraft={(draft) => setWork({ ...work, draft })}
            onPublished={(published) => setWork({ published, draft: draftOf(published.definition) })}
            onReload={reloadTemplate}
          />
        );
    }
  };

  return (
    <div className="relative min-h-dvh text-foreground">
      <div className="fixed inset-0">
        <GlassBackground />
      </div>
      <div className="relative flex min-h-dvh flex-col">
        <AppBar crumbs={<ProjectCrumbs project={project} name={name} current={t("bar.settingsCrumb")} />} end={end} />
        <main className="mx-auto w-full max-w-[72rem] flex-1 px-3 pt-4 pb-12 sm:px-6 sm:pt-8">
          <Link to={pathOf({ page: "project", project })} className="inline-flex items-center gap-1.5 rounded-[6px] text-ui font-semibold text-text-secondary hover:text-foreground">
            <ArrowLeft className="size-4" aria-hidden="true" />
            {t("projectSettings.back", { project: name })}
          </Link>
          <h1 className="mt-2 text-title font-semibold">{t("projectSettings.title", { project: name })}</h1>
          {loaded.status === "ready" && loaded.settings.archived ? <p className="mt-1 text-ui text-text-secondary">{t("projectSettings.archivedNote")}</p> : null}
          {refused ? (
            <div className="glass-pane-strong mt-5 max-w-[42rem] min-w-0 rounded-[16px] p-4 sm:p-6">{content()}</div>
          ) : (
          <div className="mt-5 grid grid-cols-[minmax(0,1fr)] gap-4 md:grid-cols-[13.5rem_minmax(0,1fr)] md:items-start">
            <nav aria-label={t("projectSettings.sections")} className="glass-pane-strong rounded-[16px] p-1.5 md:sticky md:top-4">
              <ul data-section-bar className="flex gap-1 overflow-x-auto md:flex-col md:gap-3 md:overflow-visible">
                {GROUPS.map((group) => (
                  <li key={group.label} className="flex flex-none md:flex-col">
                    <span className="hidden px-2.5 pt-1.5 pb-1 text-caption font-semibold text-text-secondary md:block">{t(group.label)}</span>
                    <ul className="flex gap-1 md:flex-col md:gap-0.5">
                      {group.sections.map((target) => (
                        <li key={target} ref={target === section ? revealInBar : undefined}>
                          <Link
                            to={sectionHref(target)}
                            aria-current={target === section ? "page" : undefined}
                            className={cn(
                              "flex h-9 items-center rounded-[8px] px-2.5 text-ui whitespace-nowrap text-text-secondary hover:bg-glass-hover hover:text-foreground",
                              target === section && "bg-glass-selected font-semibold text-foreground",
                            )}
                          >
                            {t(`projectSettings.section_${target}`)}
                          </Link>
                        </li>
                      ))}
                    </ul>
                  </li>
                ))}
              </ul>
            </nav>
            <div className="glass-pane-strong min-w-0 rounded-[16px] p-4 sm:p-6">{content()}</div>
          </div>
          )}
        </main>
      </div>
    </div>
  );
}
