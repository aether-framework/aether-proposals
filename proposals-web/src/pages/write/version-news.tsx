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

import { FileDiff } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { RevisionSummary } from "@/api/types.ts";
import { versionMessageText } from "@/lib/version-message.ts";

/** What changed in a proposal's text since the person last looked at it. */
export interface VersionVisit {
  /** The newest version the person had seen before this visit, at least 1. */
  readonly since: number;
  /** The newest version when the visit began, greater than `since`. */
  readonly head: number;
}

/**
 * Finds what is new in a proposal's text for a person coming back: nothing on a first visit, when the person never saw
 * a version, and nothing when they already saw the newest one.
 *
 * @param seen - the newest version the person saw before, 0 for none
 * @param head - the newest version now
 * @returns the news, or `null` when there is none to tell
 */
export function visitOf(seen: number, head: number): VersionVisit | null {
  return seen >= 1 && seen < head ? { since: seen, head } : null;
}

/**
 * The line under the proposal's head that tells a person coming back that the text has a version they have not seen
 * yet, with its note, and leads to what changed since the version they last saw.
 *
 * @param props - the news, the versions with their notes, and what opening the changes does
 * @returns the line
 */
export function VersionNews({
  visit,
  versions,
  onChanges,
}: {
  readonly visit: VersionVisit;
  readonly versions: readonly RevisionSummary[];
  readonly onChanges: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const note = versionMessageText(t, versions.find((version) => version.number === visit.head)?.message.trim() ?? "");
  const values = { since: visit.since, head: visit.head, first: visit.since + 1 };
  return (
    <div role="note" data-version-news="" className="mt-3 grid grid-cols-[16px_minmax(0,1fr)] gap-x-2 rounded-[10px] border border-border bg-wash/70 px-3 py-2.5 text-ui">
      <FileDiff className="mt-[3px] size-4 text-accent-text" strokeWidth={1.75} aria-hidden="true" />
      <div className="min-w-0">
        <p className="text-foreground">
          <b className="font-semibold">{visit.head - visit.since === 1 ? t("versions.newSince", values) : t("versions.newSinceMany", values)}</b>{" "}
          <span className="text-text-secondary">{t("versions.lastSaw", values)}</span>
        </p>
        {note === "" ? null : <p className="mt-0.5 line-clamp-3 text-post whitespace-pre-line text-foreground">{t("history.quoted", { text: note })}</p>}
        <button type="button" onClick={onChanges} className="mt-1 rounded-[6px] font-semibold text-accent-text underline-offset-2 hover:underline">
          {t("versions.seeSince", values)}
        </button>
      </div>
    </div>
  );
}
