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
 * Small pieces the project management pages share: a labeled field, a check box, the problem notice that lists what
 * the server refused, and the quiet notice that confirms a change.
 *
 * @packageDocumentation
 */

import { useId, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { ApiError } from "@/api/client.ts";
import { knownProblemText, problemLines, problemListOf, problemText } from "@/api/problem-text.ts";
import { cn } from "@/lib/cn.ts";

/** The class of a select box, matching the text fields. */
export const SELECT =
  "h-10 w-full rounded-[8px] border border-field-edge bg-card/85 px-2.5 text-post text-foreground aria-[invalid=true]:border-state-objection-text";

/** The class of a multi-line text field. */
export const AREA =
  "min-h-20 w-full rounded-[8px] border border-field-edge bg-card/85 px-3 py-2 text-post text-foreground placeholder:text-muted-foreground";

/** The props of {@link Labeled}. */
export interface LabeledProps {
  /** The label text. */
  readonly label: string;
  /** A hint below the control, or null. */
  readonly hint?: string | null;
  /** Renders the control with the id and the hint's id to wire up. */
  readonly children: (id: string, hintId: string | undefined) => ReactNode;
  /** Extra classes for the wrapper. */
  readonly className?: string;
}

/**
 * A control with its label above and an optional hint below, wired for screen readers.
 *
 * @param props - the label, the hint and the control
 * @returns the labeled control
 */
export function Labeled({ label, hint = null, children, className }: LabeledProps): ReactElement {
  const id = useId();
  const hintId = hint === null ? undefined : `${id}-hint`;
  return (
    <div className={cn("flex flex-col gap-1.5", className)}>
      <label htmlFor={id} className="text-ui font-semibold text-foreground">
        {label}
      </label>
      {children(id, hintId)}
      {hint === null ? null : (
        <p id={hintId} className="text-caption text-text-secondary">
          {hint}
        </p>
      )}
    </div>
  );
}

/** The props of {@link Check}. */
export interface CheckProps {
  /** The label. */
  readonly label: ReactNode;
  /** Whether it is checked. */
  readonly checked: boolean;
  /** Called with the new value. */
  readonly onChange: (checked: boolean) => void;
  /** Whether it is disabled. */
  readonly disabled?: boolean;
}

/**
 * A check box with its label to the right, at least 24 pixels to hit.
 *
 * @param props - the label and the value
 * @returns the check box
 */
export function Check({ label, checked, onChange, disabled = false }: CheckProps): ReactElement {
  return (
    <label className="inline-flex min-h-6 cursor-pointer items-center gap-2 text-ui text-foreground has-disabled:cursor-not-allowed has-disabled:opacity-55">
      <input
        type="checkbox"
        className="size-4 accent-[var(--accent-text)]"
        checked={checked}
        disabled={disabled}
        onChange={(event) => {
          onChange(event.target.checked);
        }}
      />
      {label}
    </label>
  );
}

/**
 * Lists what a refusal says: the server's problems in the person's language if it named them, else the sentence of
 * its problem type or rule, else a general sentence. The server's English shows only on an English page.
 *
 * @param props - the error, or null for nothing
 * @returns the notice, or null
 */
export function Problems({ error }: { readonly error: unknown }): ReactElement | null {
  const { t } = useTranslation();
  if (error === null || error === undefined) return null;
  const list = problemListOf(error);
  const problems = problemLines(list.problems, list.rules, t);
  let text = t("projectSettings.failed");
  if (error instanceof ApiError) {
    const said = problemText(error, t);
    if (error.kind === "network") text = t("projectSettings.offline");
    else if (problems.length > 0) text = t("projectSettings.refused");
    else if (error.kind === "forbidden" && knownProblemText(error, t) === null) text = t("projectSettings.forbidden");
    else if (said !== null) text = said;
  }
  return (
    <div role="alert" className="rounded-[10px] border border-state-objection-text/40 bg-card/70 px-3 py-2 text-ui text-foreground">
      <p className="font-semibold text-state-objection-text">{text}</p>
      {problems.length === 0 ? null : (
        <ul className="mt-1 list-disc pl-5 text-text-secondary">
          {problems.map((problem) => (
            <li key={problem}>{problem}</li>
          ))}
        </ul>
      )}
    </div>
  );
}

/**
 * A quiet confirmation that a change took effect, read out by screen readers.
 *
 * @param props - the text, or null for nothing
 * @returns the notice
 */
export function Saved({ text }: { readonly text: string | null }): ReactElement {
  return (
    <p role="status" className="min-h-5 text-ui text-text-secondary">
      {text}
    </p>
  );
}

/**
 * The heading and lead sentence of a settings section.
 *
 * @param props - the heading, the lead and the content
 * @returns the section
 */
export function SectionFrame({ title, lead, children }: { readonly title: string; readonly lead: string; readonly children: ReactNode }): ReactElement {
  return (
    <section aria-labelledby="settings-section-title" className="flex flex-col gap-5">
      <div className="flex flex-col gap-1">
        <h2 id="settings-section-title" className="text-heading font-semibold text-foreground">
          {title}
        </h2>
        <p className="max-w-[60ch] text-ui text-text-secondary">{lead}</p>
      </div>
      {children}
    </section>
  );
}
