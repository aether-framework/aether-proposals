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
 * The switch between the two places of a project: its proposals and its discussions.
 *
 * @packageDocumentation
 */

import { FileText, MessagesSquare } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { Link, pathOf } from "@/app/router.tsx";
import { cn } from "@/lib/cn.ts";

/** The parts of {@link ProjectPlaces}. */
export interface ProjectPlacesProps {
  /** The project's key. */
  readonly project: string;
  /** The place the page shows. */
  readonly current: "proposals" | "discussions";
  /** Extra classes for the switch, such as its margin. */
  readonly className?: string;
}

/** The look of every place. */
const PLACE = "inline-flex h-8 items-center gap-1.5 rounded-[8px] px-3 text-ui whitespace-nowrap transition-colors";

/**
 * Shows the project's two places side by side, the current one pressed, so the discussions sit next to the proposals
 * in the same spot on both pages.
 *
 * @example
 * ```tsx
 * <ProjectPlaces project="xini" current="discussions" />
 * ```
 *
 * @param props - the project, the current place and extra classes
 * @returns the navigation
 */
export function ProjectPlaces({ project, current, className }: ProjectPlacesProps): ReactElement {
  const { t } = useTranslation();
  const places = [
    { id: "proposals", to: pathOf({ page: "project", project }), label: t("topics.proposals"), Icon: FileText },
    { id: "discussions", to: pathOf({ page: "topics", project }), label: t("topics.discussions"), Icon: MessagesSquare },
  ] as const;
  return (
    <nav aria-label={t("topics.places")} className={cn("inline-flex rounded-[10px] border border-border bg-card/55 p-0.5", className)}>
      {places.map(({ id, to, label, Icon }) => {
        const chosen = id === current;
        return (
          <Link
            key={id}
            to={to}
            aria-current={chosen ? "page" : undefined}
            className={cn(PLACE, chosen ? "bg-glass-solid font-[650] text-foreground shadow-[0_1px_2px_rgb(0_0_0/0.12)]" : "font-[550] text-text-secondary hover:bg-glass-hover hover:text-foreground")}
          >
            <Icon className={cn("size-4", chosen && "text-accent-text")} strokeWidth={1.75} aria-hidden="true" />
            {label}
          </Link>
        );
      })}
    </nav>
  );
}
