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
 * The general settings: name, description, visibility and numbering, the archive, and the deletion with a typed
 * confirmation.
 *
 * @packageDocumentation
 */

import { useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ProjectSettings, SettingsChange, SettingsClient, Visibility } from "@/api/settings-client.ts";
import { navigate } from "@/app/router.tsx";
import { displayNumber } from "@/pages/project-settings/new-project-page.tsx";
import { AREA, Labeled, Problems, SELECT, Saved, SectionFrame } from "@/pages/project-settings/settings-ui.tsx";
import { Button } from "@/ui/button.tsx";
import { FIELD } from "@/ui/plain-page.tsx";

/** The props of {@link GeneralSection}. */
export interface GeneralSectionProps {
  /** The project management client. */
  readonly client: SettingsClient;
  /** The current settings. */
  readonly settings: ProjectSettings;
  /** Called with the settings after a change. */
  readonly onChange: (settings: ProjectSettings) => void;
}

/**
 * The general settings section.
 *
 * @param props - the client and the settings
 * @returns the section
 */
export function GeneralSection({ client, settings, onChange }: GeneralSectionProps): ReactElement {
  const { t } = useTranslation();
  const [name, setName] = useState(settings.name);
  const [description, setDescription] = useState(settings.description ?? "");
  const [visibility, setVisibility] = useState<Visibility>(settings.visibility);
  const [prefix, setPrefix] = useState(settings.numberPrefix);
  const [width, setWidth] = useState(settings.numberWidth);
  const [error, setError] = useState<unknown>(null);
  const [saved, setSaved] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirm, setConfirm] = useState("");
  const [deleteError, setDeleteError] = useState<unknown>(null);

  const change: SettingsChange = {
    ...(name !== settings.name ? { name } : {}),
    ...(description !== (settings.description ?? "") ? { description } : {}),
    ...(visibility !== settings.visibility ? { visibility } : {}),
    ...(prefix !== settings.numberPrefix ? { numberPrefix: prefix } : {}),
    ...(width !== settings.numberWidth ? { numberWidth: width } : {}),
  };
  const changed = Object.keys(change).length > 0;

  const run = (call: Promise<ProjectSettings>, done: string) => {
    setBusy(true);
    setError(null);
    setSaved(null);
    call.then(
      (result) => {
        setBusy(false);
        onChange(result);
        setSaved(done);
      },
      (failure: unknown) => {
        setBusy(false);
        setError(failure);
      },
    );
  };
  const save = (event: FormEvent) => {
    event.preventDefault();
    if (changed) run(client.change(settings.key, change), t("projectSettings.saved"));
  };
  const remove = (event: FormEvent) => {
    event.preventDefault();
    setDeleteError(null);
    client.remove(settings.key, confirm).then(
      () => {
        navigate("/", { replace: true });
      },
      (failure: unknown) => {
        setDeleteError(failure);
      },
    );
  };

  return (
    <SectionFrame title={t("projectSettings.section_general")} lead={t("general.lead")}>
      <form onSubmit={save} className="flex flex-col gap-5" noValidate>
        <Labeled label={t("newProject.name")}>
          {(id) => <input id={id} className={FIELD} value={name} maxLength={120} onChange={(event) => setName(event.target.value)} />}
        </Labeled>
        <Labeled label={t("newProject.description")} hint={t("general.descriptionHint")}>
          {(id, hint) => (
            <textarea id={id} aria-describedby={hint} className={AREA} value={description} maxLength={2000} onChange={(event) => setDescription(event.target.value)} />
          )}
        </Labeled>
        <div className="grid gap-5 sm:grid-cols-2">
          <Labeled label={t("newProject.visibility")} hint={visibility === "public" ? t("newProject.publicHint") : t("newProject.privateHint")}>
            {(id, hint) => (
              <select id={id} aria-describedby={hint} className={SELECT} value={visibility} onChange={(event) => setVisibility(event.target.value as Visibility)}>
                <option value="private">{t("newProject.private")}</option>
                <option value="public">{t("newProject.public")}</option>
              </select>
            )}
          </Labeled>
          <div className="grid grid-cols-[minmax(0,1fr)_6.5rem] gap-3">
            <Labeled label={t("newProject.prefix")} hint={t("general.numberPreview", { number: displayNumber(prefix, width, settings.nextNumber) })}>
              {(id, hint) => (
                <input
                  id={id}
                  aria-describedby={hint}
                  className={`${FIELD} font-mono uppercase`}
                  value={prefix}
                  maxLength={10}
                  spellCheck={false}
                  onChange={(event) => setPrefix(event.target.value.toUpperCase())}
                />
              )}
            </Labeled>
            <Labeled label={t("newProject.width")}>
              {(id) => (
                <select id={id} className={SELECT} value={width} onChange={(event) => setWidth(Number(event.target.value))}>
                  {[1, 2, 3, 4, 5, 6, 7, 8].map((digits) => (
                    <option key={digits} value={digits}>
                      {t("newProject.digits", { count: digits })}
                    </option>
                  ))}
                </select>
              )}
            </Labeled>
          </div>
        </div>
        {prefix !== settings.numberPrefix || width !== settings.numberWidth ? (
          <p className="text-caption text-text-secondary">
            {t("general.renumberNote", { before: displayNumber(settings.numberPrefix, settings.numberWidth, settings.nextNumber), after: displayNumber(prefix, width, settings.nextNumber) })}
          </p>
        ) : null}
        <Problems error={error} />
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" variant="primary" disabled={!changed || busy}>
            {t("projectSettings.save")}
          </Button>
          <Saved text={saved} />
        </div>
      </form>

      <div className="flex flex-col gap-2 border-t border-border pt-5">
        <h3 className="text-ui font-semibold">{settings.archived ? t("general.archivedTitle") : t("general.archiveTitle")}</h3>
        <p className="max-w-[60ch] text-ui text-text-secondary">{settings.archived ? t("general.archivedText") : t("general.archiveText")}</p>
        <div>
          <Button
            variant="secondary"
            disabled={busy}
            onClick={() => run(client.archive(settings.key, !settings.archived), settings.archived ? t("general.unarchivedDone") : t("general.archivedDone"))}
          >
            {settings.archived ? t("general.unarchive") : t("general.archive")}
          </Button>
        </div>
      </div>

      <form onSubmit={remove} className="flex flex-col gap-3 border-t border-border pt-5" noValidate>
        <h3 className="text-ui font-semibold text-state-objection-text">{t("general.deleteTitle")}</h3>
        <p className="max-w-[60ch] text-ui text-text-secondary">{t("general.deleteText", { key: settings.key })}</p>
        <Labeled label={t("general.deleteConfirm", { key: settings.key })} className="max-w-[24rem]">
          {(id) => (
            <input id={id} className={`${FIELD} font-mono`} value={confirm} autoComplete="off" spellCheck={false} onChange={(event) => setConfirm(event.target.value)} />
          )}
        </Labeled>
        <Problems error={deleteError} />
        <div>
          <Button type="submit" variant="secondary" disabled={confirm !== settings.key} className="text-state-objection-text">
            {t("general.delete", { name: settings.name })}
          </Button>
        </div>
      </form>
    </SectionFrame>
  );
}
