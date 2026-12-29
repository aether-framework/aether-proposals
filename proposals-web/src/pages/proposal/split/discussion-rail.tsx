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
 * The slim rail the discussion folds to at the right edge of the proposal page.
 *
 * @packageDocumentation
 */

import { MessagesSquare, TriangleAlert } from "lucide-react";
import type { ReactElement, Ref } from "react";
import { useTranslation } from "react-i18next";

import { cn } from "@/lib/cn.ts";

/**
 * What the rail needs.
 */
export interface DiscussionRailProps {
  /** How many concerns are open. */
  readonly openConcerns: number;
  /** How many posts are new since the person's last visit. */
  readonly unread: number;
  /** The id of the folded pane the rail opens. */
  readonly controls: string;
  /** Opens the discussion. */
  readonly onOpen: () => void;
  /** Whether the rail eases in, as it does when the person folds the discussion, and not when the page opens. */
  readonly animated: boolean;
  /** Receives the rail's button, so the focus can move to it when the discussion folds. */
  readonly ref?: Ref<HTMLButtonElement>;
  /** Classes that place the rail in the page's grid. */
  readonly className?: string;
}

/**
 * The folded discussion: one tall button with the discussion's icon, the open concerns, the new posts and the
 * pane's name set upright, which opens the discussion again.
 *
 * @remarks
 * A count of zero is left out, so the rail only speaks when something waits. The button names the whole content for
 * screen readers, and its title says it for the mouse.
 *
 * @example
 * ```tsx
 * <DiscussionRail openConcerns={2} unread={3} controls="pane-discussion" onOpen={split.expand} animated={false} />
 * ```
 *
 * @param props - the counts and what opening does
 * @returns the rail
 */
export function DiscussionRail({ openConcerns, unread, controls, onOpen, animated, ref, className }: DiscussionRailProps): ReactElement {
  const { t } = useTranslation();
  const parts = [
    t("split.open"),
    ...(openConcerns > 0 ? [t("discussion.openConcerns", { count: openConcerns })] : []),
    ...(unread > 0 ? [t("discussion.newSince", { count: unread })] : []),
  ];
  return (
    <div className={cn("glass-pane-strong hidden min-h-0 w-14 flex-col overflow-clip rounded-[20px] lg:flex", animated && "motion-safe:animate-split-rail", className)}>
      <button
        ref={ref}
        type="button"
        aria-expanded={false}
        aria-controls={controls}
        aria-label={parts.join(" · ")}
        title={parts.join(" · ")}
        onClick={onOpen}
        className="flex h-full flex-col items-center gap-3 rounded-[20px] pt-4 text-muted-foreground transition-colors duration-150 hover:bg-glass-hover hover:text-foreground"
      >
        <MessagesSquare className="size-5 text-foreground" strokeWidth={1.75} aria-hidden="true" />
        {openConcerns > 0 ? (
          <span data-count="concerns" className="flex flex-col items-center gap-1 text-ui font-semibold text-state-concern-text">
            <TriangleAlert className="size-[15px] text-state-concern" strokeWidth={1.75} aria-hidden="true" />
            <span className="figures">{openConcerns}</span>
          </span>
        ) : null}
        {unread > 0 ? (
          <span data-count="unread" className="flex flex-col items-center gap-1 text-ui font-semibold text-accent-text">
            <span className="mt-1 size-2 rounded-full bg-accent-text" aria-hidden="true" />
            <span className="figures">{unread}</span>
          </span>
        ) : null}
        <span aria-hidden="true" className="mt-1 text-ui font-semibold text-text-secondary [writing-mode:vertical-rl]">
          {t("discussion.title")}
        </span>
      </button>
    </div>
  );
}
