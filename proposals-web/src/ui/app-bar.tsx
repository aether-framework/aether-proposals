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
 * The bar at the top of every page outside a single proposal.
 *
 * @packageDocumentation
 */

import type { ReactElement, ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { Link } from "@/app/router.tsx";
import { BrandMark } from "@/brand/brand-mark.tsx";
import { cn } from "@/lib/cn.ts";
import { PINNED_BAR } from "@/ui/page-frame.ts";

/** The parts of {@link AppBar}. */
export interface AppBarProps {
  /** The breadcrumb beside the brand, on the pages inside a project. */
  readonly crumbs?: ReactNode;
  /** The page's own actions, after the breadcrumb. */
  readonly actions?: ReactNode;
  /** What stands at the right end: the bell and the account menu, or the sign-in link. */
  readonly end?: ReactNode;
  /** Whether the bar is pinned to the window, for the pages whose panes scroll on their own. */
  readonly fixed?: boolean;
  /**
   * Whether the actions take a second row on a phone.
   *
   * @remarks
   * For a page whose actions would not fit beside the breadcrumb there. The bar is then 94 pixels high below the extra-large width (1280 pixels)
   * instead of 52, and a page that places its content below a pinned bar has to leave that much room.
   */
  readonly stacked?: boolean;
}

/**
 * The glass card at the top of a page: the brand, which leads to the start page, the breadcrumb, the page's actions and
 * the person's end.
 *
 * @remarks
 * On narrow screens the product's name is kept for screen readers only and the mark stands alone.
 *
 * @example
 * ```tsx
 * <AppBar crumbs={<ProjectCrumbs project="xini" name="XINI" current={t("bar.settingsCrumb")} />} end={end} />
 * ```
 *
 * @param props - the breadcrumb, the actions, the end, and whether the bar is pinned or stacked
 * @returns the bar
 */
export function AppBar({ crumbs = null, actions = null, end = null, fixed = false, stacked = false }: AppBarProps): ReactElement {
  const { t } = useTranslation();
  return (
    <header
      className={cn(
        "glass-pane z-10 flex h-[52px] items-center gap-3 rounded-[16px] px-3 md:px-4",
        stacked && "max-xl:h-auto max-xl:flex-wrap max-xl:gap-y-2 max-xl:py-2.5",
        fixed ? PINNED_BAR : "relative mx-2 mt-2 md:mx-4 md:mt-3",
      )}
    >
      <Link to="/" className="flex flex-none items-center gap-2 rounded-[6px] text-heading font-semibold text-foreground">
        <BrandMark />
        <span className="max-md:sr-only">{t("app.name")}</span>
      </Link>
      {crumbs}
      {actions === null ? null : <div className={cn("flex flex-none items-center gap-2", stacked && "max-xl:order-last max-xl:w-full max-xl:justify-end")}>{actions}</div>}
      <div className="ml-auto flex flex-none items-center gap-2">{end}</div>
    </header>
  );
}
