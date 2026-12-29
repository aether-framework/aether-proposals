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
 * The preview beside the results: what the selected proposal is, where it stands and, once decided, why.
 *
 * @packageDocumentation
 */

import { Fragment, useEffect, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ApiClient } from "@/api/client.ts";
import type { Decision, FieldDefinition, PersonName, SearchHit, TemplateDefinition } from "@/api/types.ts";
import { Link, pathOf } from "@/app/router.tsx";
import { formatAgo, formatDate } from "@/lib/time.ts";
import { stateTone } from "@/pages/project/finder-format.tsx";
import { initialsOf, tintOf } from "@/pages/proposal/api-source.ts";
import { Avatar } from "@/pages/proposal/people.tsx";
import { StateIcon } from "@/pages/proposal/states.tsx";
import { cn } from "@/lib/cn.ts";
import { InlineCode } from "@/markdown/markdown-view.tsx";

/** How long the selection must rest before the preview reads names and decisions, in milliseconds. */
const SETTLE = 150;

/** What {@link FinderPreview} needs. */
export interface FinderPreviewProps {
  /** The client the preview reads names and decisions with. */
  readonly api: ApiClient;
  /** The project's key. */
  readonly project: string;
  /** The selected proposal, or `null` when nothing is selected. */
  readonly hit: SearchHit | null;
  /** The project's template, for the names of its fields; `null` until it is read. */
  readonly template: TemplateDefinition | null;
  /** The signed-in person's id, written as "you", or `null`. */
  readonly viewerId: string | null;
  /** The moment dates are counted from. */
  readonly now: Date;
}

/** What the preview read about one proposal. */
interface Details {
  /** The proposal's number. */
  readonly number: number;
  /** The decision shown, the latest visible one; `undefined` while it is read, `null` when there is none. */
  readonly decision: Decision | null | undefined;
}

/**
 * The preview of the selected proposal: its number and state, its title, group, header fields, authors and dates, the
 * reason of its decision once decided, and the start of its first section, with a link that opens it.
 *
 * @param props - the client, the project, the proposal, the template, the viewer and the moment
 * @returns the preview
 */
export function FinderPreview({ api, project, hit, template, viewerId, now }: FinderPreviewProps): ReactElement {
  const { t, i18n } = useTranslation();
  const asked = useRef(new Set<string>());
  const [names, setNames] = useState<ReadonlyMap<string, PersonName>>(new Map());
  const [details, setDetails] = useState<Details | null>(null);

  const number = hit?.number ?? null;
  const decided = hit?.decidedAt !== null && hit?.decidedAt !== undefined;
  const authors = hit?.authors ?? [];
  const authorKey = authors.join(",");

  useEffect(() => {
    if (number === null) return undefined;
    let live = true;
    const timer = window.setTimeout(() => {
      const unknown = authorKey.split(",").filter((id) => id !== "" && !asked.current.has(id));
      if (unknown.length > 0) {
        for (const id of unknown) asked.current.add(id);
        api.people(project, unknown).then(
          (people) => setNames((known) => new Map([...known, ...people.map((person) => [person.id, person] as const)])),
          () => {
            for (const id of unknown) asked.current.delete(id);
          },
        );
      }
      if (decided) {
        setDetails({ number, decision: undefined });
        api.proposalDiscussion(project, number).then(
          (discussion) => {
            const visible = discussion.decisions.filter((decision) => !decision.hidden);
            if (live) setDetails({ number, decision: visible.at(-1) ?? null });
          },
          () => {
            if (live) setDetails({ number, decision: null });
          },
        );
      }
    }, SETTLE);
    return () => {
      live = false;
      window.clearTimeout(timer);
    };
  }, [api, project, number, decided, authorKey]);

  if (hit === null) {
    return <p className="text-ui text-text-secondary">{t("finder.nothingSelected")}</p>;
  }

  const fields = (template?.fields ?? []).filter((field) => (hit.fields[field.key] ?? "").trim() !== "");
  const decision = details !== null && details.number === hit.number ? details.decision : undefined;
  const language = i18n.language;
  return (
    <article aria-labelledby="finder-preview-title" className="flex flex-col">
      <p className="flex items-center gap-2.5 text-ui">
        <span className="ident text-text-secondary tabular-nums">{hit.displayNumber}</span>
        <span className={cn("flex items-center gap-1.5 font-semibold", stateTone(hit.stateKind))}>
          <StateIcon state={{ key: hit.state, kind: hit.stateKind, name: hit.stateName }} className="size-3.5" aria-hidden="true" />
          {hit.stateName}
        </span>
      </p>
      <h2 id="finder-preview-title" className="mt-1.5 mb-3 text-title font-[650] tracking-[-0.01em] text-balance">
        {hit.title}
      </h2>
      <dl className="grid grid-cols-[minmax(0,6.5rem)_minmax(0,1fr)] gap-x-3 gap-y-1.5 text-ui">
        {hit.groupName ? (
          <>
            <dt className="text-text-secondary">{t("finder.group")}</dt>
            <dd>{hit.groupName}</dd>
          </>
        ) : null}
        {fields.map((field) => (
          <FieldRow key={field.key} field={field} value={hit.fields[field.key] ?? ""} now={now} language={language} />
        ))}
        {authors.length > 0 && !fields.some((field) => field.key === "author" || field.key === "authors") ? (
          <>
            <dt className="text-text-secondary">{t("finder.createdBy")}</dt>
            <dd className="flex flex-col gap-1">
              {authors.map((id) => {
                const known = names.get(id);
                const name = known?.displayName ?? t("people.unknown", { id: id.slice(0, 8) });
                return (
                  <span key={id} className="flex min-w-0 items-center gap-2">
                    <Avatar person={{ id, name, initials: known ? initialsOf(name) : id.slice(0, 2).toUpperCase(), tint: tintOf(id) }} size="sm" decorative />
                    <span className="truncate">{id === viewerId ? t("finder.you") : name}</span>
                  </span>
                );
              })}
            </dd>
          </>
        ) : null}
        <dt className="text-text-secondary">{decided ? t("finder.decided") : t("finder.lastActivity")}</dt>
        <dd className="tabular-nums">{decided && hit.decidedAt ? formatDate(hit.decidedAt, now, language) : formatAgo(hit.activityAt, now, language)}</dd>
      </dl>
      {decided ? (
        <>
          <h3 className="mt-4 mb-1 text-caption font-semibold text-text-secondary">{t("finder.decision")}</h3>
          <p className="rounded-[8px] border border-border bg-glass-selected px-3 py-2.5 text-ui text-pretty" aria-busy={decision === undefined}>
            {decision === undefined ? t("finder.decisionLoading") : decision?.reason ? decision.reason : t("finder.noDecisionNote")}
          </p>
        </>
      ) : null}
      {hit.lead.trim() !== "" ? (
        <>
          <h3 className="mt-4 mb-1 text-caption font-semibold text-text-secondary">{t("finder.summary")}</h3>
          <p className="max-w-[62ch] text-post text-pretty">{hit.lead}</p>
        </>
      ) : null}
      <p className="mt-5 flex items-center gap-2.5 text-caption text-text-secondary">
        <Link
          to={pathOf({ page: "proposal", project, number: hit.number })}
          className="inline-flex h-8 items-center rounded-[8px] border border-border bg-glass-selected px-3 text-ui font-semibold text-foreground hover:bg-glass-hover"
        >
          {t("finder.open", { number: hit.displayNumber })}
        </Link>
        <kbd className="rounded-[4px] border border-border px-1.5 font-sans text-caption">{t("finder.enterKey")}</kbd>
      </p>
    </article>
  );
}

/**
 * One header field of the preview: a day of a date field written like the pane's other dates, and text between
 * backticks as code.
 *
 * @param props - the field, its value, the moment dates are counted from and the reader's language
 * @returns the term and its value
 */
function FieldRow({ field, value, now, language }: { readonly field: FieldDefinition; readonly value: string; readonly now: Date; readonly language: string }): ReactElement {
  const day = field.type === "date" && /^\d{4}-\d{2}-\d{2}$/u.test(value.trim());
  return (
    <>
      <dt className="truncate text-text-secondary">{field.name}</dt>
      <dd className="min-w-0 break-words">
        {day
          ? formatDate(value.trim(), now, language)
          : value.split(/`([^`]+)`/u).map((part, index) =>
              index % 2 === 1 ? <InlineCode key={index} className="text-caption" text={part} /> : <Fragment key={index}>{part}</Fragment>,
            )}
      </dd>
    </>
  );
}
