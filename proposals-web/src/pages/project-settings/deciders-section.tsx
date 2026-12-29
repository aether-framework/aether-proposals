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
 * The deciders of a project: the people who take decisions where the template's moves name the decider.
 *
 * @packageDocumentation
 */

import { X } from "lucide-react";
import { useCallback, useEffect, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ApiClient } from "@/api/client.ts";
import type { ProjectSettings, SettingsClient } from "@/api/settings-client.ts";
import { Labeled, Problems, Saved, SectionFrame } from "@/pages/project-settings/settings-ui.tsx";
import { Button } from "@/ui/button.tsx";
import { FIELD } from "@/ui/plain-page.tsx";
import { Toast } from "@/ui/toast.tsx";

/** The props of {@link DecidersSection}. */
export interface DecidersSectionProps {
  /** The project management client. */
  readonly client: SettingsClient;
  /** The reading client, for names. */
  readonly api: ApiClient;
  /** The current settings. */
  readonly settings: ProjectSettings;
  /** Called with the settings after the deciders changed. */
  readonly onChange: (settings: ProjectSettings) => void;
}

/**
 * The deciders section. Adding and removing save at once, as on the members section, so nothing waits for a
 * separate save that leaving the page would drop; a removal can be undone from the note it leaves.
 *
 * @param props - the clients and the settings
 * @returns the section
 */
export function DecidersSection({ client, api, settings, onChange }: DecidersSectionProps): ReactElement {
  const { t } = useTranslation();
  const [deciders, setDeciders] = useState<readonly string[]>(settings.deciders);
  const [names, setNames] = useState<Readonly<Record<string, string>>>({});
  const [login, setLogin] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [saved, setSaved] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let live = true;
    Promise.all([client.members(settings.key).catch(() => []), settings.deciders.length === 0 ? [] : api.people(settings.key, [...settings.deciders]).catch(() => [])]).then(
      ([members, people]) => {
        if (!live) return;
        const found: Record<string, string> = {};
        for (const member of members) if (member.displayName !== null) found[member.person] = member.displayName;
        for (const person of people) found[person.id] = person.displayName;
        setNames((known) => ({ ...found, ...known }));
      },
    );
    return () => {
      live = false;
    };
  }, [api, client, settings.key, settings.deciders]);

  const [undo, setUndo] = useState<{ readonly message: string; readonly restored: string; readonly before: readonly string[] } | null>(null);
  const forget = useCallback(() => setUndo(null), []);
  const nameOf = (id: string) => names[id] ?? t("deciders.unknown", { id: id.slice(0, 8) });
  /**
   * Saves a new list of deciders and shows it only once the server has it.
   *
   * @param next - the list to save
   * @param done - what the status line says afterwards, or `null` for nothing
   * @param before - the list a removal can be undone to, or `null` when no undo is offered
   * @param restored - what the status line says once the removal is undone
   */
  const commit = (next: readonly string[], done: string | null, before: readonly string[] | null, restored = "") => {
    setBusy(true);
    setError(null);
    setSaved(null);
    setUndo(null);
    client.setDeciders(settings.key, next).then(
      () => {
        setBusy(false);
        setDeciders(next);
        onChange({ ...settings, deciders: next });
        if (before === null) setSaved(done);
        else if (done !== null) setUndo({ message: done, restored, before });
      },
      (failure: unknown) => {
        setBusy(false);
        setError(failure);
      },
    );
  };
  const add = (event: FormEvent) => {
    event.preventDefault();
    if (login.trim() === "") return;
    setError(null);
    client.lookup(settings.key, login.trim()).then(
      (person) => {
        setNames((known) => ({ ...known, [person.person]: person.displayName }));
        setLogin("");
        if (deciders.includes(person.person)) {
          setSaved(t("deciders.added", { name: person.displayName }));
          return;
        }
        commit([...deciders, person.person], t("deciders.added", { name: person.displayName }), null);
      },
      (failure: unknown) => setError(failure),
    );
  };

  return (
    <SectionFrame title={t("projectSettings.section_deciders")} lead={t("deciders.lead")}>
      <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
        {deciders.length === 0 ? (
          <li className="px-3 py-3 text-ui text-text-secondary">{t("deciders.empty")}</li>
        ) : (
          deciders.map((id) => (
            <li key={id} className="flex min-h-12 items-center gap-3 px-3 py-1.5">
              <span className="min-w-0 flex-1 truncate text-ui font-semibold">
                {nameOf(id)}
                {id === settings.owner ? <span className="ml-2 font-normal text-text-secondary">{t("members.owner")}</span> : null}
              </span>
              <Button variant="ghost" aria-label={t("deciders.removeNamed", { name: nameOf(id) })} disabled={busy} onClick={() => commit(deciders.filter((item) => item !== id), t("deciders.removed", { name: nameOf(id) }), deciders, t("deciders.restored", { name: nameOf(id) }))}>
                <X className="size-4" aria-hidden="true" />
              </Button>
            </li>
          ))
        )}
      </ul>
      <form onSubmit={add} className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_auto] sm:items-end" noValidate>
        <Labeled label={t("deciders.login")} hint={t("deciders.loginHint")}>
          {(id, hint) => (
            <input id={id} aria-describedby={hint} className={FIELD} value={login} autoComplete="off" spellCheck={false} onChange={(event) => setLogin(event.target.value)} />
          )}
        </Labeled>
        <Button type="submit" variant="primary" className="h-10 sm:mb-[22px]" disabled={busy || login.trim() === ""}>
          {t("deciders.add")}
        </Button>
      </form>
      <Problems error={error} />
      <Saved text={saved} />
      {undo === null ? null : (
        <Toast
          message={undo.message}
          actionLabel={t("settings.undo")}
          onAction={() => commit(undo.before, undo.restored, null)}
          dismissLabel={t("settings.dismiss")}
          onDismiss={forget}
        />
      )}
    </SectionFrame>
  );
}
