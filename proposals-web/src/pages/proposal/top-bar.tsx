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
 * The bar above the decision band: where the page is, search, the demo label, and the person's menu with their account,
 * the demo's role switch, the language and the theme.
 *
 * @packageDocumentation
 */

import { Info, ListTree, LogIn, LogOut, Settings2 } from "lucide-react";
import type { ReactElement, ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { AccountLinks } from "@/account/account-menu.tsx";
import { Link, pathOf } from "@/app/router.tsx";
import { Avatar } from "@/pages/proposal/people.tsx";
import type { Person } from "@/pages/proposal/proposal-source.ts";
import { ChoiceGroup, DisplayChoices } from "@/ui/display-choices.tsx";

/**
 * What the bar needs.
 */
export interface TopBarProps {
  /** The project's name. */
  readonly project: string;
  /** The address of the project's list of proposals, or `null` where there is none, as in the demo. */
  readonly projectHref: string | null;
  /** The proposal's number. */
  readonly number: string;
  /** Whether the page shows demo data. */
  readonly demo: boolean;
  /** The person looking, or `null` when nobody is signed in. */
  readonly viewer: Person | null;
  /** The address of the sign-in, returning here; `null` in the demo. */
  readonly signInHref: string | null;
  /** Signs the person out; `null` in the demo. */
  readonly onSignOut: (() => void) | null;
  /** The people the demo can be viewed as; empty outside the demo. */
  readonly viewers: readonly Person[];
  /** The id of the decider, to mark them in the role switch. */
  readonly deciderId: string;
  /**
   * Views the page as another person of the demo.
   *
   * @param id - the person's id
   */
  readonly onViewerChange: (id: string) => void;
  /** The outline as a menu, for widths where the outline pane is not shown; `null` hides the button. */
  readonly outline: ReactNode;
  /** The inbox button beside the person's menu, shown while somebody is signed in. */
  readonly inbox?: ReactNode;
  /** The search box of the project; leave it out where nothing can be searched, as in the demo. */
  readonly search?: ReactNode;
}

/**
 * The bar: breadcrumb, demo label, search, the outline menu on medium widths, and the person's menu.
 *
 * @param props - the page's place, the demo's people and the outline menu
 * @returns the bar
 */
export function TopBar({
  project,
  projectHref,
  number,
  demo,
  viewer,
  signInHref,
  onSignOut,
  viewers,
  deciderId,
  onViewerChange,
  outline,
  inbox = null,
  search = null,
}: TopBarProps): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="relative flex h-12 items-center gap-3 border-b border-border pr-2.5 pl-4 lg:gap-3.5 lg:pl-[18px]">
      <nav aria-label={t("bar.breadcrumb")} className="min-w-0">
        <ol className="flex items-center gap-1.5 text-ui whitespace-nowrap text-muted-foreground">
          <li className="hidden sm:block">
            <Link to={pathOf({ page: "projects" })} className="rounded-[4px] underline-offset-2 hover:text-foreground hover:underline">
              {t("bar.allProjects")}
            </Link>
          </li>
          <li aria-hidden="true" className="hidden sm:block">
            /
          </li>
          <li className="min-w-0 max-w-[45vw] truncate sm:max-w-none">
            {projectHref === null ? (
              project
            ) : (
              <Link to={projectHref} className="rounded-[4px] underline-offset-2 hover:text-foreground hover:underline">
                {project}
              </Link>
            )}
          </li>
          <li aria-hidden="true" className="hidden sm:block">
            /
          </li>
          <li className="hidden sm:block">
            {projectHref === null ? (
              t("bar.proposals")
            ) : (
              <Link to={projectHref} className="rounded-[4px] underline-offset-2 hover:text-foreground hover:underline">
                {t("bar.proposals")}
              </Link>
            )}
          </li>
          <li aria-hidden="true" className="hidden sm:block">
            /
          </li>
          <li aria-hidden="true" className="sm:hidden">
            /
          </li>
          <li aria-current="page" className="ident font-medium text-foreground">
            {number}
          </li>
        </ol>
      </nav>
      {demo ? (
        <span className="flex min-w-0 items-center gap-1.5 text-caption text-muted-foreground" title={t("bar.demoNote")}>
          <Info className="size-3.5 flex-none" strokeWidth={1.75} aria-hidden="true" />
          <span className="truncate">{t("bar.demo")}</span>
          <span className="sr-only">: {t("bar.demoNote")}</span>
        </span>
      ) : null}
      <div className="ml-auto flex flex-none items-center">{search}</div>
      {outline === null ? null : (
        <>
          <button
            type="button"
            popoverTarget="outline-menu"
            className="hidden h-8 items-center gap-1.5 rounded-[8px] border border-border bg-glass-selected px-2.5 text-ui font-semibold text-foreground hover:bg-glass-hover lg:inline-flex xl:hidden"
          >
            <ListTree className="size-4" strokeWidth={1.75} aria-hidden="true" />
            {t("outline.label")}
          </button>
          <div
            id="outline-menu"
            popover="auto"
            className="fixed inset-[64px_auto_auto_16px] m-0 max-h-[calc(100dvh-96px)] w-[260px] overflow-y-auto rounded-[12px] border border-border bg-card p-2 text-foreground shadow-[0_12px_32px_rgb(0_0_0/0.18)]"
          >
            {outline}
          </div>
        </>
      )}
      {viewer === null && signInHref !== null ? (
        <Link
          to={signInHref}
          className="inline-flex h-8 flex-none items-center gap-1.5 rounded-[8px] border border-border bg-glass-selected px-2.5 text-ui font-semibold text-foreground hover:bg-glass-hover"
        >
          <LogIn className="size-4" strokeWidth={1.75} aria-hidden="true" />
          {t("account.signIn")}
        </Link>
      ) : null}
      {viewer !== null && inbox !== null ? <span className="flex flex-none">{inbox}</span> : null}
      <button
        type="button"
        popoverTarget="account-menu"
        aria-label={viewer === null ? t("account.display") : `${t("account.menu")}: ${viewer.name}`}
        className="rounded-full"
      >
        {viewer === null ? (
          <span className="inline-grid size-8 place-items-center rounded-full text-muted-foreground hover:bg-glass-hover hover:text-foreground">
            <Settings2 className="size-4" strokeWidth={1.75} aria-hidden="true" />
          </span>
        ) : (
          <Avatar person={viewer} decorative />
        )}
      </button>
      <div
        id="account-menu"
        popover="auto"
        className="fixed inset-[64px_16px_auto_auto] m-0 w-[248px] rounded-[12px] border border-border bg-card p-1.5 text-foreground shadow-[0_12px_32px_rgb(0_0_0/0.18)]"
      >
        {viewer !== null && onSignOut !== null ? (
          <div className="flex items-center gap-2 border-b border-border px-2 pt-1 pb-2">
            <span className="min-w-0 flex-1">
              <span className="block text-caption text-muted-foreground">{t("account.signedInAs")}</span>
              <span className="block truncate text-ui font-semibold">{viewer.name}</span>
            </span>
            <button
              type="button"
              onClick={onSignOut}
              className="inline-flex h-8 flex-none items-center gap-1.5 rounded-[7px] px-2 text-ui text-foreground hover:bg-glass-hover"
            >
              <LogOut className="size-4" strokeWidth={1.75} aria-hidden="true" />
              {t("account.signOut")}
            </button>
          </div>
        ) : null}
        {viewer !== null && onSignOut !== null ? (
          <div className="border-b border-border">
            <AccountLinks />
          </div>
        ) : null}
        {viewers.length > 0 && viewer !== null ? (
          <ChoiceGroup
            name="viewer"
            legend={t("account.viewAs")}
            value={viewer.id}
            onChange={onViewerChange}
            choices={viewers.map((person) => ({
              value: person.id,
              label: (
                <span className="flex min-w-0 items-baseline gap-1.5">
                  <span className="truncate">{person.name}</span>
                  {person.id === deciderId ? <span className="text-caption text-muted-foreground">{t("account.decides")}</span> : null}
                </span>
              ),
            }))}
          />
        ) : null}
        <DisplayChoices />
      </div>
    </div>
  );
}
