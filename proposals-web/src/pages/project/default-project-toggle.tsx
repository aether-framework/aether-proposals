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
 * The administrator's switch on a project that makes it the one the start page opens, with a note that offers to
 * take it back.
 *
 * @packageDocumentation
 */

import { House } from "lucide-react";
import { useEffect, useMemo, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ApiClient } from "@/api/client.ts";
import { settingsOf, type ProjectRef } from "@/api/settings.ts";
import { cn } from "@/lib/cn.ts";
import { Toast } from "@/ui/toast.tsx";

/** The parts of a {@link DefaultProjectToggle}. */
export interface DefaultProjectToggleProps {
  /** The server's API. */
  readonly api: ApiClient;
  /** The project's key. */
  readonly project: string;
  /** The project's name, for the note. */
  readonly name: string;
}

/** The note after a change, with the choice it replaced. */
interface Note {
  /** What the note says. */
  readonly message: string;
  /** The default before the change, for taking it back. */
  readonly before: ProjectRef | null;
}

/**
 * Shows whether the project is the default and makes it so, or stops it being so; a note offers to undo either.
 *
 * @param props - the API and the project
 * @returns the switch and its note
 */
export function DefaultProjectToggle({ api, project, name }: DefaultProjectToggleProps): ReactElement | null {
  const { t } = useTranslation();
  const settings = useMemo(() => settingsOf(api), [api]);
  const [current, setCurrent] = useState<ProjectRef | null | undefined>(undefined);
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState<Note | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let live = true;
    settings.defaultProject().then(
      (choice) => {
        if (live) setCurrent(choice.project);
      },
      () => {
        if (live) setCurrent(undefined);
      },
    );
    return () => {
      live = false;
    };
  }, [settings]);

  if (current === undefined) return null;
  const isDefault = current !== null && current.key.toLowerCase() === project.toLowerCase();

  const apply = (next: string | null, before: ProjectRef | null, message: string | null) => {
    setBusy(true);
    setFailed(false);
    (next === null ? settings.clearDefault().then(() => null) : settings.chooseDefault(next).then((choice) => choice.project)).then(
      (now) => {
        setBusy(false);
        setCurrent(now);
        setNote(message === null ? null : { message, before });
      },
      () => {
        setBusy(false);
        setFailed(true);
      },
    );
  };

  const toggle = () => {
    if (isDefault) {
      apply(null, current, t("defaultProject.cleared", { name }));
    } else {
      apply(project, current, t("defaultProject.chosen", { name }));
    }
  };

  return (
    <>
      <button
        type="button"
        aria-pressed={isDefault}
        disabled={busy}
        onClick={toggle}
        title={isDefault ? t("defaultProject.isDefault") : t("defaultProject.make")}
        className={cn(
          "inline-flex h-8 items-center gap-1.5 rounded-[8px] px-2.5 font-semibold disabled:opacity-60",
          isDefault ? "bg-glass-selected text-foreground" : "text-text-secondary hover:bg-glass-hover hover:text-foreground",
        )}
      >
        <House className="size-4" aria-hidden="true" />
        <span className="text-ui max-lg:sr-only">{isDefault ? t("defaultProject.isDefault") : t("defaultProject.make")}</span>
      </button>
      {failed ? (
        <Toast message={t("defaultProject.failed")} dismissLabel={t("settings.dismiss")} onDismiss={() => setFailed(false)} />
      ) : note === null ? null : (
        <Toast
          message={note.message}
          actionLabel={t("settings.undo")}
          onAction={() => apply(note.before?.key ?? null, null, null)}
          dismissLabel={t("settings.dismiss")}
          onDismiss={() => setNote(null)}
        />
      )}
    </>
  );
}
