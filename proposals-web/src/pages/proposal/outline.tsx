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
 * The outline of a proposal: its sections with their open threads and a mark on those the current version changed,
 * with the section in view as the current place.
 *
 * @packageDocumentation
 */

import { ChevronDown } from "lucide-react";
import type { MouseEvent, ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { BrandMark } from "@/brand/brand-mark.tsx";
import type { Section } from "@/pages/proposal/sections.ts";

/**
 * What the outline needs to know and do.
 */
export interface OutlineProps {
  /** The sections, in order. */
  readonly sections: readonly Section[];
  /** The id of the section in view. */
  readonly current: string | null;
  /** The version shown. */
  readonly version: number;
  /**
   * Shows a section.
   *
   * @param id - the section's id
   */
  readonly onSelect: (id: string) => void;
}

/**
 * The mark of a section the version shown changed: a dot in the concern hue, the same in the list and in its legend.
 *
 * @returns the dot
 */
function ChangedDot(): ReactElement {
  return <span className="inline-block size-2 flex-none rounded-full bg-[var(--state-concern)]" aria-hidden="true" data-mark="changed" />;
}

/**
 * The list of sections, as a navigation of the page, with a legend under it while a section carries the changed mark.
 *
 * @param props - the sections, the one in view, the version and what a click does
 * @returns the navigation
 */
export function OutlineList({ sections, current, version, onSelect }: OutlineProps): ReactElement {
  const { t } = useTranslation();
  const select = (event: MouseEvent<HTMLAnchorElement>, id: string) => {
    event.preventDefault();
    onSelect(id);
  };
  return (
    <nav aria-label={t("outline.label")}>
      <ol className="flex flex-col gap-px">
        {sections.map((section) => {
          const isCurrent = section.id === current;
          return (
            <li key={section.id}>
              <a
                href={`#${section.id}`}
                onClick={(event) => select(event, section.id)}
                aria-current={isCurrent ? "location" : undefined}
                className={`group flex h-7 items-center gap-2 rounded-[7px] px-2 text-ui transition-colors duration-150 outline-offset-[-2px] ${
                  isCurrent
                    ? "bg-glass-selected font-semibold text-foreground shadow-[inset_2px_0_0_var(--accent-text)]"
                    : "text-text-secondary hover:bg-glass-hover hover:text-foreground"
                }`}
              >
                <span className="figures w-4 flex-none text-caption text-muted-foreground">{section.number}</span>
                <span className="min-w-0 truncate">{section.title}</span>
                {section.changed ? (
                  <span className="inline-flex flex-none" title={t("outline.changed", { version })}>
                    <ChangedDot />
                    <span className="sr-only">{t("outline.changed", { version })}</span>
                  </span>
                ) : null}
                {section.openThreads > 0 ? (
                  <span className="figures ml-auto flex-none text-caption font-semibold text-accent-text">
                    <span aria-hidden="true">{section.openThreads}</span>
                    <span className="sr-only">{t("outline.open", { count: section.openThreads })}</span>
                  </span>
                ) : null}
              </a>
            </li>
          );
        })}
      </ol>
      {sections.some((section) => section.changed) ? (
        <p className="mt-2 flex items-center gap-2 px-2 text-caption text-text-secondary" aria-hidden="true">
          <ChangedDot />
          {t("outline.changed", { version })}
        </p>
      ) : null}
    </nav>
  );
}

/**
 * The left pane: the product, the project and the outline.
 *
 * @param props - the outline's props, the project's name and the proposal's number
 * @returns the pane's content
 */
export function OutlinePane({
  project,
  number,
  ...outline
}: OutlineProps & { readonly project: string; readonly number: string }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="flex h-full min-h-0 flex-col px-3 pt-4 pb-3">
      <div className="flex items-center gap-2 px-1 text-ui font-semibold">
        <BrandMark />
        {t("app.name")}
      </div>
      <label className="relative mt-4 mb-[18px] block">
        <span className="sr-only">{t("project.label")}</span>
        <select className="h-8 w-full appearance-none rounded-[8px] border border-border bg-glass-selected pr-8 pl-2.5 text-ui font-semibold text-foreground hover:bg-glass-hover">
          <option>{project}</option>
        </select>
        <ChevronDown className="pointer-events-none absolute top-2 right-2.5 size-4 text-muted-foreground" aria-hidden="true" />
      </label>
      <div className="flex justify-between px-2 pb-1.5 text-caption text-muted-foreground" aria-hidden="true">
        {/* Before its first version a draft has no version to name. */}
        <span className="figures">{outline.version > 0 ? t("outline.caption", { number, version: outline.version }) : number}</span>
        <span>{t("outline.openThreads")}</span>
      </div>
      <div className="-mx-1 min-h-0 flex-1 overflow-y-auto px-1">
        <OutlineList {...outline} />
      </div>
    </div>
  );
}
