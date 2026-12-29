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
 * Shows what changed between two texts: added words underlined on the accent wash, removed words struck through,
 * so the change reads without color too. Markdown parts are drawn as they read, plain parts as text.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ChangeStatus, DiffSegment } from "@/api/types.ts";
import { DELETED, INSERTED, Mark, MarkdownChange } from "@/pages/write/diff-markdown.tsx";

/**
 * Draws a run of segments as one passage.
 *
 * @param props - the segments
 * @returns the passage
 */
export function SegmentsView({ segments }: { readonly segments: readonly DiffSegment[] }): ReactElement {
  return (
    <p className="text-post break-words whitespace-pre-wrap">
      {segments.map((segment, index) =>
        segment.kind === "equal" ? (
          <span key={index}>{segment.text}</span>
        ) : (
          <Mark key={index} id={segment.kind === "insert" ? INSERTED : DELETED}>
            {segment.text}
          </Mark>
        ),
      )}
    </p>
  );
}

/**
 * Names what happened to a part, as a word.
 *
 * @param props - what happened
 * @returns the word, or nothing for an unchanged part
 */
export function ChangeWord({ status }: { readonly status: ChangeStatus }): ReactElement | null {
  const { t } = useTranslation();
  if (status === "unchanged") return null;
  const word = status === "added" ? t("write.statusAdded") : status === "removed" ? t("write.statusRemoved") : t("write.statusChanged");
  return <span className="rounded-[6px] border border-border px-1.5 text-caption font-semibold text-text-secondary">{word}</span>;
}

/** One part that changed: its name, what happened and the change. */
export interface ChangedPart {
  /** A key unique among the parts. */
  readonly key: string;
  /** The part's name, such as a section title. */
  readonly name: string;
  /** What happened. */
  readonly status: ChangeStatus;
  /** The change, as passages in order. */
  readonly passages: readonly (readonly DiffSegment[])[];
  /** Whether the part is Markdown, drawn as it reads with the change marked in it; plain text otherwise. */
  readonly markdown?: boolean;
}

/**
 * Lists the parts that changed, each with its name and the change.
 *
 * @param props - the parts that changed, how many parts stayed the same, and the words for no change at all
 * @returns the list
 */
export function ChangedParts({ parts, unchanged, nothing }: { readonly parts: readonly ChangedPart[]; readonly unchanged: number; readonly nothing: string }): ReactElement {
  const { t } = useTranslation();
  if (parts.length === 0) return <p className="text-ui text-text-secondary">{nothing}</p>;
  return (
    <div className="flex flex-col gap-5">
      {parts.map((part) => (
        <section key={part.key} className="flex flex-col gap-1.5">
          <h3 className="flex items-center gap-2 text-ui font-semibold">
            {part.name}
            <ChangeWord status={part.status} />
          </h3>
          {part.passages.map((passage, index) =>
            part.markdown === true ? <MarkdownChange key={index} segments={passage} /> : <SegmentsView key={index} segments={passage} />,
          )}
        </section>
      ))}
      {unchanged > 0 ? <p className="text-caption text-muted-foreground">{t("versions.unchanged", { count: unchanged })}</p> : null}
    </div>
  );
}
