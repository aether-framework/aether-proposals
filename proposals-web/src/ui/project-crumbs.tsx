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
 * The breadcrumb of the pages inside a project.
 *
 * @packageDocumentation
 */

import type { ReactElement, ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { Link, pathOf } from "@/app/router.tsx";

/** The parts of {@link ProjectCrumbs}. */
export interface ProjectCrumbsProps {
  /** The project's key, which the project's crumb links to. */
  readonly project: string;
  /** The project's name as the crumb shows it. */
  readonly name: string;
  /**
   * The crumb of the page itself, after the project.
   *
   * @remarks
   * On the project's own page the project's name is the page's heading and not a link.
   */
  readonly current: ReactNode;
  /** Whether this is the project's own page, where the name is the page's level-one heading. */
  readonly projectPage?: boolean;
}

/**
 * Shows where a page sits: all projects, the project, the page.
 *
 * @remarks
 * Every page inside a project shows the same trail beside the brand, so the way back to the list of projects and to
 * the project is always in the same place. On narrow screens the page's own crumb hides first.
 *
 * @example
 * ```tsx
 * <ProjectCrumbs project="xini" name="XINI" current={t("bar.settingsCrumb")} />
 * ```
 *
 * @param props - the project and the page's own crumb
 * @returns the breadcrumb navigation
 */
export function ProjectCrumbs({ project, name, current, projectPage = false }: ProjectCrumbsProps): ReactElement {
  const { t } = useTranslation();
  return (
    <nav aria-label={t("bar.breadcrumb")} className="flex min-w-0 items-center gap-1.5 text-ui text-text-secondary">
      <span aria-hidden="true" className="max-md:hidden">
        /
      </span>
      <Link to={pathOf({ page: "projects" })} className="flex-none rounded-[4px] hover:text-foreground">
        {t("bar.allProjects")}
      </Link>
      <span aria-hidden="true">/</span>
      {projectPage ? (
        <h1 className="max-w-[16rem] flex-none truncate text-ui font-semibold text-foreground">{name}</h1>
      ) : (
        <Link to={pathOf({ page: "project", project })} className="max-w-[7rem] flex-none truncate rounded-[4px] hover:text-foreground sm:max-w-[16rem]">
          {name}
        </Link>
      )}
      <span aria-hidden="true" className={projectPage ? "max-xl:hidden" : undefined}>
        /
      </span>
      <span aria-current={projectPage ? undefined : "page"} className={projectPage ? "truncate max-xl:hidden" : "truncate font-semibold text-foreground"}>
        {current}
      </span>
    </nav>
  );
}
