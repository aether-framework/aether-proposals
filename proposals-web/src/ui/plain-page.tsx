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
 * The frame of the quiet pages around the proposals: the start page, a project's list, the sign-in and the page for an
 * unknown address.
 *
 * @packageDocumentation
 */

import { useEffect, type ReactElement, type ReactNode } from "react";

import { GlassBackground } from "@/glass/glass-background.tsx";
import { cn } from "@/lib/cn.ts";
import { AppBar } from "@/ui/app-bar.tsx";

/** What {@link PlainPage} shows. */
export interface PlainPageProps {
  /** The browser tab's title. */
  readonly title: string;
  /** What stands at the right end of the bar, such as the sign-in link; nothing by default. */
  readonly end?: ReactNode;
  /** The width of the column: `narrow` for a form, `wide` for a list, `settings` for a section nav beside forms. */
  readonly width?: "narrow" | "wide" | "settings";
  /** The page's content. */
  readonly children: ReactNode;
}

/**
 * Frames a quiet page: the animated glass behind, the {@link AppBar} and one centered column of the given width.
 *
 * @example
 * ```tsx
 * <PlainPage title={t("signIn.pageTitle")} width="narrow">
 *   <SignInForm />
 * </PlainPage>
 * ```
 *
 * @param props - the title, the bar's end, the width and the content
 * @returns the page
 */
export function PlainPage({ title, end = null, width = "wide", children }: PlainPageProps): ReactElement {
  useEffect(() => {
    document.title = title;
  }, [title]);
  return (
    <div className="relative min-h-dvh text-foreground">
      <div className="fixed inset-0">
        <GlassBackground />
      </div>
      <div className="relative flex min-h-dvh flex-col">
        <AppBar end={end} />
        <main className={cn("mx-auto w-full flex-1 px-3 pt-6 pb-12 sm:px-6 sm:pt-12", WIDTHS[width])}>
          {children}
        </main>
      </div>
    </div>
  );
}

/** The column's largest width, by {@link PlainPageProps.width}. */
const WIDTHS = { narrow: "max-w-[26rem]", wide: "max-w-[46rem]", settings: "max-w-[64rem]" } as const;

/** The look of a link that reads as an action inside running text or below a form. */
export const TEXT_LINK = "rounded-[4px] text-ui font-semibold text-accent-text underline underline-offset-[3px] hover:decoration-2";

/** The look of a single-line text field on the quiet pages. */
export const FIELD =
  "h-10 w-full rounded-[8px] border border-field-edge bg-card/85 px-3 text-post text-foreground placeholder:text-muted-foreground aria-[invalid=true]:border-state-objection-text";
