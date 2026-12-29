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
 * The page that creates a project: its name, key, description and visibility, how its proposals are numbered, and
 * the template it starts from.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { NewProject, PresetName, PresetOffer, SettingsClient, Visibility } from "@/api/settings-client.ts";
import { navigate, pathOf } from "@/app/router.tsx";
import { Labeled, Problems, SELECT } from "@/pages/project-settings/settings-ui.tsx";
import { Button } from "@/ui/button.tsx";
import { FIELD, PlainPage } from "@/ui/plain-page.tsx";
import { FlowSummary } from "@/pages/project-settings/flow-summary.tsx";
import { keyFor } from "@/pages/project-settings/template-model.ts";

/** The props of {@link NewProjectPage}. */
export interface NewProjectPageProps {
  /** The project management client. */
  readonly client: SettingsClient;
  /** Whether someone is signed in; only then may a project be made. */
  readonly signedIn: boolean;
  /** Where to sign in, coming back here. */
  readonly signInHref: string;
  /** The end of the header bar. */
  readonly end?: ReactNode;
}

/**
 * Suggests number letters from a project name: its initials, or its first letters, in upper case.
 *
 * @param name - the project name
 * @returns up to four letters, or an empty string
 */
export function prefixFor(name: string): string {
  const words = name
    .normalize("NFKD")
    .replace(/[^A-Za-z0-9 ]+/gu, " ")
    .trim()
    .split(/\s+/u)
    .filter((word) => word !== "");
  const letters = words.length > 1 ? words.map((word) => word[0] ?? "").join("") : (words[0] ?? "").slice(0, 3);
  const upper = letters.toUpperCase().slice(0, 4);
  return /^[A-Z]/u.test(upper) ? upper : "";
}

/** The letters the prefix field shows greyed while it is empty, as an example of a prefix. */
const PREFIX_EXAMPLE = "XYZ";

/**
 * Writes a proposal number as the project will show it.
 *
 * @param prefix - the letters
 * @param width  - the digits
 * @param number - the number
 * @returns the display number, such as XIP-0004
 */
export function displayNumber(prefix: string, width: number, number: number): string {
  return `${prefix === "" ? "?" : prefix}-${String(number).padStart(width, "0")}`;
}

/**
 * The new project page. Signed-out visitors are sent to sign in first.
 *
 * @param props - the client and the session
 * @returns the page
 */
export function NewProjectPage({ client, signedIn, signInHref, end = null }: NewProjectPageProps): ReactElement {
  const { t } = useTranslation();
  const [presets, setPresets] = useState<readonly PresetOffer[] | null>(null);
  const [name, setName] = useState("");
  const [key, setKey] = useState<string | null>(null);
  const [prefix, setPrefix] = useState<string | null>(null);
  const [width, setWidth] = useState(4);
  const [description, setDescription] = useState("");
  const [visibility, setVisibility] = useState<Visibility>("private");
  const [preset, setPreset] = useState<PresetName>("reviewed");
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const nameField = useRef<HTMLInputElement | null>(null);
  const reasonId = useId();

  useEffect(() => {
    let live = true;
    client.presets().then(
      (found) => {
        if (live) setPresets(found);
      },
      () => {
        if (live) setPresets([]);
      },
    );
    return () => {
      live = false;
    };
  }, [client]);

  const shownKey = key ?? (name.trim() === "" ? "" : keyFor(name, []));
  const shownPrefix = prefix ?? prefixFor(name);
  const unnamed = name.trim() === "";
  const submit = (event: FormEvent) => {
    event.preventDefault();
    // The button stays reachable while the name is missing, so it can say why it waits; pressing it leads there.
    if (busy) return;
    if (unnamed) {
      nameField.current?.focus();
      return;
    }
    const project: NewProject = {
      key: shownKey,
      name: name.trim(),
      description: description.trim() === "" ? null : description.trim(),
      visibility,
      numberPrefix: shownPrefix,
      numberWidth: width,
      preset,
    };
    setBusy(true);
    setError(null);
    client.createProject(project).then(
      (created) => {
        navigate(pathOf({ page: "project", project: created.key }));
      },
      (failure: unknown) => {
        setBusy(false);
        setError(failure);
      },
    );
  };

  if (!signedIn) {
    return (
      <PlainPage title={t("newProject.pageTitle")} end={end}>
        <h1 className="text-title font-semibold">{t("newProject.title")}</h1>
        <p className="mt-3 text-reading text-text-secondary">{t("newProject.signInFirst")}</p>
        <a href={signInHref} className="mt-5 inline-flex h-9 items-center rounded-[8px] bg-primary px-4 text-ui font-semibold text-primary-foreground hover:bg-primary-hover">
          {t("account.signIn")}
        </a>
      </PlainPage>
    );
  }

  return (
    <PlainPage title={t("newProject.pageTitle")} end={end}>
      <h1 className="text-title font-semibold">{t("newProject.title")}</h1>
      <p className="mt-2 max-w-[60ch] text-reading text-text-secondary">{t("newProject.lead")}</p>
      <form onSubmit={submit} className="glass-pane-strong mt-6 flex flex-col gap-5 rounded-[16px] p-5 sm:p-6" noValidate>
        <Labeled label={t("newProject.name")} hint={t("newProject.nameHint")}>
          {(id, hint) => (
            <input
              ref={nameField}
              id={id}
              aria-describedby={hint}
              className={FIELD}
              value={name}
              maxLength={120}
              required
              autoComplete="off"
              onChange={(event) => {
                setName(event.target.value);
              }}
            />
          )}
        </Labeled>
        <div className="grid gap-5 sm:grid-cols-2">
          <Labeled label={t("newProject.key")} hint={t("newProject.keyHint", { path: `/p/${shownKey === "" ? "…" : shownKey}` })}>
            {(id, hint) => (
              <input
                id={id}
                aria-describedby={hint}
                className={`${FIELD} font-mono`}
                value={shownKey}
                maxLength={40}
                autoComplete="off"
                spellCheck={false}
                onChange={(event) => {
                  setKey(event.target.value.toLowerCase());
                }}
              />
            )}
          </Labeled>
          <div className="grid grid-cols-[minmax(0,1fr)_6.5rem] gap-3">
            <Labeled
              label={t("newProject.prefix")}
              hint={
                shownPrefix === ""
                  ? t("newProject.numberPreviewEmpty", {
                      number: displayNumber(PREFIX_EXAMPLE, width, 1),
                    })
                  : t("newProject.numberPreview", {
                      number: displayNumber(shownPrefix, width, 1),
                    })
              }
            >
              {(id, hint) => (
                <input
                  id={id}
                  aria-describedby={hint}
                  className={`${FIELD} font-mono uppercase`}
                  value={shownPrefix}
                  placeholder={PREFIX_EXAMPLE}
                  maxLength={10}
                  autoComplete="off"
                  spellCheck={false}
                  onChange={(event) => {
                    setPrefix(event.target.value.toUpperCase());
                  }}
                />
              )}
            </Labeled>
            <Labeled label={t("newProject.width")}>
              {(id) => (
                <select
                  id={id}
                  className={SELECT}
                  value={width}
                  onChange={(event) => {
                    setWidth(Number(event.target.value));
                  }}
                >
                  {[2, 3, 4, 5, 6].map((digits) => (
                    <option key={digits} value={digits}>
                      {t("newProject.digits", { count: digits })}
                    </option>
                  ))}
                </select>
              )}
            </Labeled>
          </div>
        </div>
        <Labeled label={t("newProject.description")} hint={t("newProject.descriptionHint")}>
          {(id, hint) => (
            <textarea
              id={id}
              aria-describedby={hint}
              className="min-h-20 w-full rounded-[8px] border border-field-edge bg-card/85 px-3 py-2 text-post text-foreground"
              value={description}
              maxLength={2000}
              onChange={(event) => {
                setDescription(event.target.value);
              }}
            />
          )}
        </Labeled>
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1.5 text-ui font-semibold">{t("newProject.visibility")}</legend>
          <Choice name="visibility" checked={visibility === "private"} onSelect={() => setVisibility("private")} title={t("newProject.private")} text={t("newProject.privateHint")} />
          <Choice name="visibility" checked={visibility === "public"} onSelect={() => setVisibility("public")} title={t("newProject.public")} text={t("newProject.publicHint")} />
        </fieldset>
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1.5 text-ui font-semibold">{t("newProject.template")}</legend>
          <p className="-mt-1 mb-1 text-caption text-text-secondary">{t("newProject.templateHint")}</p>
          {presets === null ? (
            <p className="text-ui text-text-secondary">{t("newProject.presetsLoading")}</p>
          ) : (
            presets.map((offer) => (
              <Choice
                key={offer.preset}
                name="preset"
                checked={preset === offer.preset}
                onSelect={() => setPreset(offer.preset)}
                title={t(`newProject.preset_${offer.preset}`)}
                text={t(`newProject.presetHint_${offer.preset}`)}
                detail={<FlowSummary states={offer.definition.states} className="mt-1" />}
              />
            ))
          )}
        </fieldset>
        <Problems error={error} />
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" variant="primary" aria-disabled={busy || unnamed} aria-describedby={unnamed ? reasonId : undefined}>
            {busy ? t("newProject.creating") : t("newProject.create")}
          </Button>
          <p id={reasonId} className="text-caption text-text-secondary">
            {unnamed ? t("newProject.nameFirst") : t("newProject.ownerNote")}
          </p>
        </div>
      </form>
    </PlainPage>
  );
}

/**
 * One option of a choice between a few: a radio button with a title, a sentence and an optional detail line.
 *
 * @param props - the option
 * @returns the option
 */
function Choice({
  name,
  checked,
  onSelect,
  title,
  text,
  detail,
}: {
  readonly name: string;
  readonly checked: boolean;
  readonly onSelect: () => void;
  readonly title: string;
  readonly text: string;
  readonly detail?: ReactNode;
}): ReactElement {
  return (
    <div
      onClick={onSelect}
      className={`flex cursor-pointer flex-col gap-0.5 rounded-[10px] border px-3 py-2.5 transition-colors ${checked ? "border-accent-text/60 bg-glass-selected" : "border-border hover:bg-glass-hover"}`}
    >
      <label className="flex cursor-pointer items-start gap-3">
        <input type="radio" name={name} checked={checked} onChange={onSelect} className="mt-1 size-4 accent-[var(--accent-text)]" />
        <span className="flex min-w-0 flex-col gap-0.5">
          <span className="text-ui font-semibold text-foreground">{title}</span>
          <span className="text-caption text-text-secondary">{text}</span>
        </span>
      </label>
      {detail === undefined ? null : <div className="pl-7">{detail}</div>}
    </div>
  );
}
