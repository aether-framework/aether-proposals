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
 * The list of what a person follows and mutes, grouped by project and named the way people know each item: the
 * proposal's label and title, why it is followed and how much the person is told.
 *
 * @packageDocumentation
 */

import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { Subscription } from "@/api/settings.ts";
import { Link, pathOf } from "@/app/router.tsx";
import { Button } from "@/ui/button.tsx";

/** How many rows of a project show before "Show all"; a longer group folds the rest away. */
export const WATCHES_SHOWN = 6;

/** The parts of a {@link WatchList}. */
export interface WatchListProps {
  /** The watches, as the server lists them. */
  readonly watches: readonly Subscription[];
  /** Whether a change is underway, which disables the buttons. */
  readonly busy: boolean;
  /**
   * Ends one watch: stops following it, or unmutes it.
   *
   * @param watch - the watch
   */
  readonly onEnd: (watch: Subscription) => void;
}

/** The watches of one project, the project's own first. */
interface ProjectWatches {
  /** The project's key. */
  readonly key: string;
  /** The project's name. */
  readonly name: string;
  /** The watches. */
  readonly watches: readonly Subscription[];
}

/**
 * Groups watches by project, projects by name, the project's own watch first, then proposals, then topics.
 *
 * @param watches - the watches
 * @returns the groups
 */
export function groupWatches(watches: readonly Subscription[]): readonly ProjectWatches[] {
  const groups = new Map<string, Subscription[]>();
  for (const watch of watches) {
    const group = groups.get(watch.project);
    if (group === undefined) groups.set(watch.project, [watch]);
    else group.push(watch);
  }
  const order = (watch: Subscription) => (watch.target === "project" ? 0 : watch.target === "proposal" ? 1 : 2);
  return [...groups.entries()]
    .map(([key, list]) => ({
      key,
      name: list[0]?.projectName ?? key,
      watches: [...list].sort((a, b) => order(a) - order(b) || a.number - b.number),
    }))
    .sort((a, b) => a.name.localeCompare(b.name) || a.key.localeCompare(b.key));
}

/**
 * Lists what a person follows and mutes, one block per project with a sentence that sums it up.
 *
 * @example
 * ```tsx
 * <WatchList watches={list} busy={change.busy} onEnd={(watch) => change.run(() => settings.unwatch(watch))} />
 * ```
 *
 * @param props - the watches and what ending one does
 * @returns the list
 */
export function WatchList({ watches, busy, onEnd }: WatchListProps): ReactElement {
  return (
    <div className="flex flex-col gap-6">
      {groupWatches(watches).map((group) => (
        <ProjectBlock key={group.key} group={group} busy={busy} onEnd={onEnd} />
      ))}
    </div>
  );
}

/**
 * One project's watches under its name and a summary; a long list shows its first rows and folds the rest.
 *
 * @param props - the group and what ending a watch does
 * @returns the block
 */
function ProjectBlock({ group, busy, onEnd }: { readonly group: ProjectWatches; readonly busy: boolean; readonly onEnd: (watch: Subscription) => void }): ReactElement {
  const { t } = useTranslation();
  const [all, setAll] = useState(false);
  const shown = all ? group.watches : group.watches.slice(0, WATCHES_SHOWN);
  return (
    <section className="flex flex-col gap-2" aria-labelledby={`watches-${group.key}`}>
      <div className="flex flex-col gap-0.5">
        <h4 id={`watches-${group.key}`} className="text-ui font-semibold">
          <Link to={pathOf({ page: "project", project: group.key })} className="rounded-[4px] underline-offset-[3px] hover:underline">
            {group.name}
          </Link>
        </h4>
        <p className="text-post text-text-secondary">{summary(group.watches, t)}</p>
      </div>
      <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
        {shown.map((watch) => (
          <WatchRow key={`${watch.target}/${String(watch.number)}`} watch={watch} busy={busy} onEnd={onEnd} />
        ))}
      </ul>
      {group.watches.length > WATCHES_SHOWN ? (
        <div>
          <Button variant="ghost" aria-expanded={all} onClick={() => setAll(!all)}>
            {all ? t("me.watchesFewer") : t("me.watchesAll", { count: group.watches.length })}
          </Button>
        </div>
      ) : null}
    </section>
  );
}

/**
 * Sums up a project's watches in one sentence: what is followed, why most of it, and what is muted.
 *
 * @param watches - the project's watches
 * @param t - the translation function
 * @returns the sentence
 */
function summary(watches: readonly Subscription[], t: ReturnType<typeof useTranslation>["t"]): string {
  const project = watches.find((watch) => watch.target === "project");
  const followed = watches.filter((watch) => watch.target !== "project" && watch.level !== "none");
  const muted = watches.filter((watch) => watch.target !== "project" && watch.level === "none").length;
  const proposals = followed.filter((watch) => watch.target === "proposal").length;
  const topics = followed.length - proposals;
  const own = followed.filter((watch) => watch.origin === "authored").length;
  const parts: string[] = [];
  if (project !== undefined) parts.push(t(`me.watchesProject_${levelOf(project)}`));
  if (proposals > 0 && topics > 0) {
    parts.push(t("me.watchesItems", { proposals: t("me.watchesProposals", { count: proposals }), topics: t("me.watchesTopics", { count: topics }) }));
  } else if (proposals > 0) {
    parts.push(t("me.watchesOnly", { items: t("me.watchesProposals", { count: proposals }) }));
  } else if (topics > 0) {
    parts.push(t("me.watchesOnly", { items: t("me.watchesTopics", { count: topics }) }));
  }
  if (followed.length > 0 && own * 2 > followed.length) parts.push(own === followed.length ? t("me.watchesAllOwn") : t("me.watchesMostlyOwn"));
  if (muted > 0) parts.push(t("me.watchesMuted", { count: muted }));
  return parts.join(" ");
}

/**
 * Reads a watch's level, an unknown one as following everything.
 *
 * @param watch - the watch
 * @returns the level
 */
function levelOf(watch: Subscription): "all" | "important" | "none" {
  return watch.level === "none" || watch.level === "important" ? watch.level : "all";
}

/**
 * One watch: the item by label and title, how much the person is told and why it is followed, and the button that
 * ends it.
 *
 * @param props - the watch and what ending it does
 * @returns the row
 */
function WatchRow({ watch, busy, onEnd }: { readonly watch: Subscription; readonly busy: boolean; readonly onEnd: (watch: Subscription) => void }): ReactElement {
  const { t } = useTranslation();
  const level = levelOf(watch);
  const why = watch.target === "project" || watch.origin === "chosen" || level === "none" ? null : t(`me.watchOrigin_${watch.origin}`, { defaultValue: "" });
  const to =
    watch.target === "proposal"
      ? pathOf({ page: "proposal", project: watch.project, number: watch.number })
      : watch.target === "discussion"
        ? pathOf({ page: "topic", project: watch.project, discussion: watch.number })
        : pathOf({ page: "project", project: watch.project });
  return (
    <li className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 px-3 py-2">
      <span className="min-w-0 text-post">
        <Link to={to} className="rounded-[4px] underline-offset-[3px] hover:underline">
          {watch.target === "project" ? (
            <span className="font-semibold">{t("me.watchWholeProject")}</span>
          ) : (
            <>
              {watch.label === null ? null : <span className="font-semibold tabular-nums">{watch.label}</span>}
              {watch.label === null ? null : " "}
              <span className={watch.label === null ? "font-semibold" : undefined}>{watch.title ?? t("me.watchTopic", { number: watch.number })}</span>
            </>
          )}
        </Link>
        <span className="text-ui text-text-secondary">
          {" · "}
          {t(`me.level_${level}`)}
          {why === null || why === "" ? null : ` · ${why}`}
        </span>
      </span>
      <Button variant="ghost" disabled={busy} onClick={() => onEnd(watch)}>
        {level === "none" ? t("me.unmute") : t("me.unwatch")}
      </Button>
    </li>
  );
}
