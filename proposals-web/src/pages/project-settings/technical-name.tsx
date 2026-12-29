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
 * The technical name of a template part, folded away: a person names a step, a section or a field in words, and the
 * name that links and tools use stays out of the way until someone opens it or a rename makes it matter.
 *
 * @packageDocumentation
 */

import { ChevronRight } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { Labeled } from "@/pages/project-settings/settings-ui.tsx";
import { FIELD } from "@/ui/plain-page.tsx";

/** The props of {@link TechnicalName}. */
export interface TechnicalNameProps {
  /** The name in the published version, or null for a part added here. */
  readonly origin: string | null;
  /** The name as edited. */
  readonly value: string;
  /** The note shown under the input once the name differs from the published one. */
  readonly renamedHint: string;
  /** Called with the cleaned name on every change. */
  readonly onChange: (key: string) => void;
}

/**
 * Cleans what a person types into a technical name: lower case letters, digits and dashes.
 *
 * @param typed - the typed text
 * @returns the cleaned name
 */
export function cleanTechnicalName(typed: string): string {
  return typed.toLowerCase().replace(/[^a-z0-9-]/gu, "-");
}

/**
 * A closed disclosure showing the technical name, opening onto its input. It starts open when the name was changed,
 * so a rename is never hidden.
 *
 * @param props - the published name, the edited name, the rename note and the change handler
 * @returns the disclosure
 */
export function TechnicalName({ origin, value, renamedHint, onChange }: TechnicalNameProps): ReactElement {
  const { t } = useTranslation();
  const renamed = origin !== null && origin !== value;
  return (
    <details className="group col-span-full" open={renamed}>
      <summary className="inline-flex cursor-pointer list-none items-center gap-1 rounded-[6px] text-caption text-text-secondary hover:text-foreground [&::-webkit-details-marker]:hidden">
        <ChevronRight className="size-3.5 transition-transform group-open:rotate-90" aria-hidden="true" />
        {t("template.keySummary", { key: value })}
      </summary>
      <Labeled className="mt-2 max-w-sm" label={t("template.key")} hint={renamed ? renamedHint : t("template.keyHint")}>
        {(id, hint) => (
          <input id={id} aria-describedby={hint} className={`${FIELD} font-mono`} value={value} spellCheck={false} autoComplete="off" onChange={(event) => onChange(cleanTechnicalName(event.target.value))} />
        )}
      </Labeled>
    </details>
  );
}
