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
 * The line under the finder's search field: how the search was understood, or why it could not be read, and a few
 * filters to try.
 *
 * @packageDocumentation
 */

import type { ReactElement, ReactNode } from "react";
import { useTranslation } from "react-i18next";
import type { TFunction } from "i18next";

import type { TemplateDefinition, Understood } from "@/api/types.ts";
import type { SearchState } from "@/pages/project/use-finder-search.ts";

/** What {@link FinderUnderstood} needs. */
export interface FinderUnderstoodProps {
  /** The search's state. */
  readonly state: SearchState;
  /** The project's template, for the names of fields and the first group; `null` until it is read. */
  readonly template: TemplateDefinition | null;
  /** Whether someone is signed in, so `by:me` is worth suggesting. */
  readonly signedIn: boolean;
  /** Adds a filter to the search. */
  readonly onTry: (part: string) => void;
}

/**
 * Writes a group filter with the group's name, as lists and the editor show it, quoted when it holds a space; the
 * search accepts a name as well as a key.
 *
 * @param group - the group
 * @returns the filter, for example `group:Samurai` or `group:"Core team"`
 */
export function groupFilter(group: { readonly key: string; readonly name: string }): string {
  const name = group.name.trim();
  if (name === "" || name.includes('"')) return `group:${group.key}`;
  return /\s/u.test(name) ? `group:"${name}"` : `group:${name}`;
}

/**
 * Tells how the search was understood, part by part, as small chips, or why the server could not read it, and offers
 * filters to try.
 *
 * @param props - the search, the template and what a suggestion does
 * @returns the line
 */
export function FinderUnderstood({ state, template, signedIn, onTry }: FinderUnderstoodProps): ReactElement {
  const { t } = useTranslation();
  const tries = ["is:review"];
  const group = template?.groups[0];
  if (group) tries.push(groupFilter(group));
  const field = template?.fields?.[0];
  if (field) tries.push(`${field.key}:`);
  if (signedIn) tries.push("by:me");

  let told: ReactNode;
  if (state.status === "refused") {
    const { reason, key, part } = state.refusal;
    told = (
      <span role="alert" className="font-semibold text-state-objection-text">
        {reason === "unknown-key" && key !== null
          ? t("finder.unknownKey", { key })
          : reason === "bad-value" && part !== null
            ? t("finder.badValue", { part })
            : reason === "too-long"
              ? t("finder.tooLong")
              : reason === "too-many"
                ? t("finder.tooMany")
                : t("finder.unreadable")}
      </span>
    );
  } else if (state.status === "ready") {
    told = <Parts parts={state.understood} empty={state.query.trim() === ""} template={template} hasPrefix={state.items.some((hit) => hit.match === "number-prefix")} />;
  } else {
    told = null;
  }

  return (
    <div className="flex min-h-[30px] flex-wrap items-center gap-x-1.5 gap-y-1 px-0.5 pt-1.5 text-caption text-text-secondary" aria-live="polite">
      {told}
      <span className="ml-auto hidden items-center gap-2 md:flex">
        <span>{t("finder.try")}</span>
        {tries.map((part) => (
          <button
            key={part}
            type="button"
            onClick={() => onTry(part)}
            className="ident rounded-[4px] px-1 text-foreground/80 hover:bg-glass-hover hover:text-foreground"
          >
            {part}
          </button>
        ))}
      </span>
    </div>
  );
}

/**
 * The understood parts as chips.
 *
 * @param props - the parts, whether the search is empty, the template and whether numbers starting with the typed
 * digits follow the exact one
 * @returns the chips
 */
function Parts({
  parts,
  empty,
  template,
  hasPrefix,
}: {
  readonly parts: readonly Understood[];
  readonly empty: boolean;
  readonly template: TemplateDefinition | null;
  readonly hasPrefix: boolean;
}): ReactElement {
  const { t } = useTranslation();
  if (parts.length === 0) return <span>{empty ? t("finder.everythingRecent") : t("finder.nothingUnderstood")}</span>;
  const words = parts.filter((part) => part.kind === "word" || part.kind === "phrase");
  const chips: ReactElement[] = [];
  for (const [index, part] of parts.entries()) {
    if (part.kind === "word" || part.kind === "phrase") continue;
    chips.push(<Chip key={index} label={labelOf(part, template, t)} value={part.kind === "sort" ? t(`finder.sort-${part.value}`, { defaultValue: part.value }) : part.value} negated={part.negated} />);
    if (part.kind === "number" && hasPrefix) {
      chips.push(
        <span key={`${String(index)}-then`}>{t("finder.thenStarting", { digits: part.value.replace(/^\D*0*/u, "") || part.value })}</span>,
      );
    }
  }
  if (words.length > 0) {
    chips.push(
      <Chip
        key="words"
        label={t("finder.words")}
        value={words.map((part) => (part.kind === "phrase" ? `“${part.value}”` : part.negated ? `-${part.value}` : part.value)).join(" ")}
        negated={false}
      />,
      <span key="words-where">{t("finder.wordsWhere")}</span>,
    );
  }
  return (
    <>
      <span>{t("finder.showing")}</span>
      {chips}
    </>
  );
}

/**
 * Names what a part filters by.
 *
 * @param part - the part
 * @param template - the template, for field names
 * @param t - the translation
 * @returns the label
 */
function labelOf(part: Understood, template: TemplateDefinition | null, t: TFunction): string {
  if (part.kind !== "filter") return t(`finder.kind-${part.kind}`);
  const known = ["is", "group", "by", "decided", "number"];
  if (known.includes(part.key)) return t(`finder.key-${part.key}`);
  return template?.fields?.find((field) => field.key === part.key)?.name ?? part.key;
}

/**
 * One understood part.
 *
 * @param props - what it filters by, its value and whether it excludes
 * @returns the chip
 */
function Chip({ label, value, negated }: { readonly label: string; readonly value: string; readonly negated: boolean }): ReactElement {
  const { t } = useTranslation();
  return (
    <span className="inline-flex h-[22px] max-w-full items-center gap-1.5 rounded-[6px] border border-border bg-card/85 px-[7px] font-semibold text-foreground">
      <span className="font-normal text-text-secondary">{negated ? t("finder.not", { label }) : label}</span>
      <span className="truncate">{value}</span>
    </span>
  );
}
