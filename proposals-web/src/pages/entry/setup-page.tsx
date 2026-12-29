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
 * The first run of a fresh instance: the person who installed it names the server, creates the administrator account,
 * says who may create accounts, and optionally starts the first project. Afterwards the page locks itself, since the
 * server refuses a second setup.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ApiError } from "@/api/client.ts";
import { problemField, problemText } from "@/api/problem-text.ts";
import type { SettingsClient, Visibility } from "@/api/settings-client.ts";
import { Link, navigate, pathOf } from "@/app/router.tsx";
import { DEFAULT_RULES, type AccountRules, type RegistrationMode, type SetupForm, type SetupStatus } from "@/entry/entry-api.ts";
import { Field, FormError, PasswordField, UsernameField, entryMessage, isUsernameRefusal, usernameRulesOf } from "@/entry/entry-ui.tsx";
import { EntryFrame, useRegistrationStatus, type EntryPageProps } from "@/pages/entry/entry-page.tsx";
import { Problems } from "@/pages/project-settings/settings-ui.tsx";
import { keyFor } from "@/pages/project-settings/template-model.ts";
import { prefixFor } from "@/pages/project-settings/new-project-page.tsx";
import { Button } from "@/ui/button.tsx";
import { TEXT_LINK } from "@/ui/plain-page.tsx";

/** What {@link SetupPage} needs beyond an entry page: the client that starts the first project. */
export interface SetupPageProps extends EntryPageProps {
  /** Starts the first project once the administrator is signed in. */
  readonly settings: SettingsClient;
}

/** The fields of the setup that the server may refuse one by one. */
interface SetupErrors {
  /** What is wrong with the instance's name. */
  readonly instanceName?: string;
  /** What is wrong with the username. */
  readonly username?: string;
  /** What is wrong with the e-mail address. */
  readonly email?: string;
  /** What is wrong with the password. */
  readonly password?: string;
  /** What is wrong with the setup token. */
  readonly token?: string;
  /** What is wrong with the public address. */
  readonly publicAddress?: string;
}

/** The registration modes in the order the page offers them, the most guarded first. */
const MODES: readonly RegistrationMode[] = ["CLOSED", "INVITATION", "OPEN"];

/** The fields of the setup form a refusal can name, as the server names them in the member `field`. */
const SETUP_FIELDS = ["instanceName", "password", "publicAddress", "email"] as const;

/**
 * Splits a refusal of the setup into the field it is about, if any, and the line for the whole form.
 *
 * @param error - what the client threw
 * @param t - the translation function
 * @param rules - the server's rules, for a refused username
 * @returns the field errors and the form's line
 */
export function setupRefusalOf(error: unknown, t: ReturnType<typeof useTranslation>["t"], rules: AccountRules = DEFAULT_RULES): { readonly fields: SetupErrors; readonly form: string | null } {
  if (error instanceof ApiError && error.problem === "username-taken") return { fields: { username: t("entry.usernameTaken") }, form: null };
  if (error instanceof ApiError && error.kind === "forbidden") return { fields: { token: t("firstRun.tokenWrong") }, form: null };
  if (isUsernameRefusal(error)) return { fields: { username: usernameRulesOf(rules, t) }, form: null };
  const field = problemField(error);
  if (error instanceof ApiError && error.kind === "invalid" && field !== null && (SETUP_FIELDS as readonly string[]).includes(field)) {
    return { fields: { [field]: problemText(error, t) ?? t("entry.invalid") }, form: null };
  }
  return { fields: {}, form: entryMessage(error, t) };
}

/**
 * Reads the setup from a submitted form.
 *
 * @param form - the form's data
 * @param mode - the chosen registration mode
 * @returns what the setup sends
 */
function setupOf(form: FormData, mode: RegistrationMode): SetupForm {
  const text = (name: string) => String(form.get(name) ?? "");
  return {
    instanceName: text("instanceName"),
    displayName: text("displayName"),
    username: text("username"),
    email: text("email"),
    password: text("password"),
    registrationMode: mode,
    token: text("token"),
    publicAddress: text("publicAddress"),
  };
}

/**
 * Asks the server once whether it still waits for its setup.
 *
 * @param api - the client
 * @returns the status, or `null` while it loads
 */
function useSetupStatus(api: EntryPageProps["api"]): SetupStatus | null {
  const [status, setStatus] = useState<SetupStatus | null>(null);
  useEffect(() => {
    let live = true;
    api.entry.setupStatus().then(
      (found) => {
        if (live) setStatus(found);
      },
      () => {
        if (live) setStatus({ required: false, tokenRequired: false, tokenInLog: false, publicAddress: null });
      },
    );
    return () => {
      live = false;
    };
  }, [api]);
  return status;
}

/**
 * One choice of a group of radio buttons, with its plain explanation beneath.
 *
 * @param props - the group's name, whether it is chosen, what choosing does, and its texts
 * @returns the choice
 */
function Choice({
  name,
  checked,
  disabled = false,
  onSelect,
  title,
  text,
}: {
  readonly name: string;
  readonly checked: boolean;
  readonly disabled?: boolean;
  readonly onSelect: () => void;
  readonly title: string;
  readonly text: string;
}): ReactElement {
  return (
    <label
      className={`flex items-start gap-3 rounded-[10px] border px-3 py-2.5 transition-colors ${
        disabled ? "cursor-not-allowed border-border opacity-60" : checked ? "cursor-pointer border-accent-text/60 bg-glass-selected" : "cursor-pointer border-border hover:bg-glass-hover"
      }`}
    >
      <input type="radio" name={name} checked={checked} disabled={disabled} onChange={onSelect} className="mt-1 size-4 accent-[var(--accent-text)]" />
      <span className="flex min-w-0 flex-col gap-0.5">
        <span className="text-ui font-semibold text-foreground">{title}</span>
        <span className="text-caption text-pretty text-text-secondary">{text}</span>
      </span>
    </label>
  );
}

/**
 * The first project, asked right after the administrator exists: a name and who may read it. The key and the number
 * prefix follow from the name; everything else keeps the defaults of a new project and can be changed in its settings.
 *
 * @param props - the client
 * @returns the step
 */
function FirstProject({ settings }: { readonly settings: SettingsClient }): ReactElement {
  const { t } = useTranslation();
  const [name, setName] = useState("");
  const [visibility, setVisibility] = useState<Visibility>("private");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const nameField = useId();
  const nameMissing = useId();
  const unnamed = name.trim() === "";

  const submit = (event: FormEvent) => {
    event.preventDefault();
    // The button stays in the Tab order while the name is empty; pressed then, it leads to the field it waits for.
    if (unnamed) {
      document.getElementById(nameField)?.focus();
      return;
    }
    if (busy) return;
    setBusy(true);
    setError(null);
    settings
      .createProject({
        key: keyFor(name, []),
        name: name.trim(),
        description: null,
        visibility,
        numberPrefix: prefixFor(name),
        numberWidth: 4,
        preset: "reviewed",
      })
      .then(
        (created) => navigate(pathOf({ page: "project", project: created.key }), { replace: true }),
        (failure: unknown) => {
          setBusy(false);
          setError(failure);
        },
      );
  };

  return (
    <form onSubmit={submit} className="mt-5 flex flex-col gap-4" noValidate>
      <Field
        label={t("firstRun.projectName")}
        id={nameField}
        name="projectName"
        value={name}
        maxLength={120}
        autoComplete="off"
        hint={t("firstRun.projectNameHint")}
        onChange={(event) => setName(event.target.value)}
      />
      <fieldset className="flex flex-col gap-2">
        <legend className="mb-1.5 text-ui font-semibold">{t("firstRun.projectVisibility")}</legend>
        <Choice name="visibility" checked={visibility === "private"} onSelect={() => setVisibility("private")} title={t("newProject.private")} text={t("newProject.privateHint")} />
        <Choice name="visibility" checked={visibility === "public"} onSelect={() => setVisibility("public")} title={t("newProject.public")} text={t("newProject.publicHint")} />
      </fieldset>
      <Problems error={error} />
      <Button
        variant="primary"
        type="submit"
        disabled={busy}
        aria-disabled={unnamed}
        aria-describedby={unnamed ? nameMissing : undefined}
        className="h-10 w-full"
      >
        {busy ? t("newProject.creating") : t("firstRun.startProject")}
      </Button>
      {unnamed ? (
        <span id={nameMissing} className="sr-only">
          {t("firstRun.nameFirst")}
        </span>
      ) : null}
      <div className="flex flex-wrap items-center justify-between gap-3 text-ui">
        <Link to={pathOf({ page: "projects" })} className={TEXT_LINK}>
          {t("firstRun.skipProject")}
        </Link>
        <Link to={pathOf({ page: "new-project" })} className={TEXT_LINK}>
          {t("firstRun.moreOptions")}
        </Link>
      </div>
    </form>
  );
}

/**
 * The first-run setup. While the server waits for its first administrator, the page asks who runs it and who may join,
 * creates the account, signs it in, and then asks for the first project. Once the server is set up, the page says so
 * and leads to the sign-in, or to the start page for someone who is signed in already.
 *
 * @example
 * ```tsx
 * <SetupPage api={api} settings={settings} session={session} onSession={changeSession} />
 * ```
 *
 * @param props - the clients, the session report and the bar's end
 * @returns the page
 */
export function SetupPage({ api, settings, session, onSession, end }: SetupPageProps): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const status = useSetupStatus(api);
  const registration = useRegistrationStatus(api);
  const rules = registration?.rules ?? DEFAULT_RULES;
  const mailAvailable = registration?.mailAvailable === true;
  const [mode, setMode] = useState<RegistrationMode>("CLOSED");
  const [working, setWorking] = useState(false);
  const [admin, setAdmin] = useState<string | null>(null);
  const [lockedMeanwhile, setLockedMeanwhile] = useState(false);
  const [errors, setErrors] = useState<SetupErrors>({});
  const [error, setError] = useState<string | null>(null);
  const formRef = useRef<HTMLFormElement>(null);
  // A refusal names a field that may be far above the button that sent the form: bring it into view and focus it.
  useEffect(() => {
    if (Object.keys(errors).length === 0) return;
    const invalid = formRef.current?.querySelector<HTMLInputElement>('[aria-invalid="true"]');
    if (invalid === null || invalid === undefined) return;
    invalid.scrollIntoView?.({ block: "center" });
    invalid.focus({ preventScroll: true });
  }, [errors]);
  // An administrator who comes back before starting a project still gets the first project's step, also after a reload.
  const administrator = session?.status === "signed-in" && session.account.role === "ADMINISTRATOR" ? session.account.username : null;
  const [noProjectYet, setNoProjectYet] = useState(false);
  const finished = status !== null && (!status.required || lockedMeanwhile);
  useEffect(() => {
    if (!finished || administrator === null) return;
    let live = true;
    api.projects({ limit: 1 }).then(
      (page) => {
        if (live) setNoProjectYet(page.items.length === 0 && page.mayCreateProject === true);
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, finished, administrator]);

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = setupOf(new FormData(event.currentTarget), mode);
    setWorking(true);
    setErrors({});
    setError(null);
    api.entry.setUp(form).then(
      (account) => {
        setWorking(false);
        setAdmin(account.username);
        onSession({ status: "signed-in", account });
      },
      (failure: unknown) => {
        setWorking(false);
        if (failure instanceof ApiError && failure.problem === "setup-done") {
          setLockedMeanwhile(true);
          return;
        }
        const refusal = setupRefusalOf(failure, t, rules);
        setErrors(refusal.fields);
        setError(refusal.form);
      },
    );
  };

  const firstProjectFor = admin ?? (finished && noProjectYet ? administrator : null);
  if (firstProjectFor !== null) {
    return (
      <EntryFrame title={t("firstRun.projectTitle")} lead={t("firstRun.projectLead", { username: firstProjectFor })} end={end} back={false}>
        <FirstProject settings={settings} />
      </EntryFrame>
    );
  }

  if (status === null) {
    return (
      <EntryFrame title={t("firstRun.title")} end={end} back={false}>
        <p className="mt-5 text-post text-text-secondary">{t("entry.loading")}</p>
      </EntryFrame>
    );
  }

  if (!status.required || lockedMeanwhile) {
    return (
      <EntryFrame title={t("firstRun.doneTitle")} end={end} back={false}>
        {session?.status === "signed-in" ? (
          <>
            <p className="mt-5 text-post text-pretty">{t("firstRun.doneSignedIn")}</p>
            <Link to="/" className={`${TEXT_LINK} mt-4 inline-block`}>
              {t("notFound.home")}
            </Link>
          </>
        ) : (
          <>
            <p className="mt-5 text-post text-pretty">{t("firstRun.done")}</p>
            <Link to="/sign-in" className={`${TEXT_LINK} mt-4 inline-block`}>
              {t("entry.toSignIn")}
            </Link>
          </>
        )}
      </EntryFrame>
    );
  }

  return (
    <EntryFrame title={t("firstRun.title")} lead={t("firstRun.lead")} end={end} back={false}>
      <form ref={formRef} onSubmit={submit} className="mt-5 flex flex-col gap-6" aria-describedby={error === null ? undefined : `${ids}-error`}>
        {status.tokenRequired ? (
          <Field
            label={t("firstRun.token")}
            name="token"
            required
            autoComplete="off"
            spellCheck={false}
            hint={t(status.tokenInLog ? "firstRun.tokenInLogHint" : "firstRun.tokenHint")}
            error={errors.token ?? null}
            announce
          />
        ) : null}
        <Field
          label={t("firstRun.instanceName")}
          name="instanceName"
          maxLength={80}
          autoComplete="organization"
          hint={t("firstRun.instanceNameHint")}
          error={errors.instanceName ?? null}
        />
        {status.publicAddress === null ? (
          <Field
            label={t("firstRun.publicAddress")}
            name="publicAddress"
            type="url"
            required
            defaultValue={window.location.origin}
            autoComplete="url"
            spellCheck={false}
            hint={t("firstRun.publicAddressHint")}
            error={errors.publicAddress ?? null}
          />
        ) : null}
        <fieldset className="flex flex-col gap-4">
          <legend className="mb-1 text-post font-semibold">{t("firstRun.you")}</legend>
          <Field label={t("entry.displayName")} name="displayName" autoComplete="name" maxLength={100} hint={t("entry.displayNameHint")} />
          <UsernameField label={t("entry.username")} name="username" required rules={rules} error={errors.username ?? null} />
          <Field
            label={t("firstRun.email")}
            name="email"
            type="email"
            autoComplete="email"
            spellCheck={false}
            hint={t("firstRun.emailHint")}
            error={errors.email ?? null}
          />
          <PasswordField label={t("entry.password")} name="password" required autoComplete="new-password" rules={rules} error={errors.password ?? null} />
        </fieldset>
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1.5 text-post font-semibold">{t("firstRun.modeTitle")}</legend>
          {MODES.map((choice) => (
            <Choice
              key={choice}
              name="registrationMode"
              checked={mode === choice}
              disabled={choice === "OPEN" && !mailAvailable}
              onSelect={() => setMode(choice)}
              title={t(`firstRun.mode_${choice}`)}
              text={choice === "OPEN" && !mailAvailable ? t("firstRun.modeNeedsMail") : t(`firstRun.modeHint_${choice}`)}
            />
          ))}
          <p className="text-caption text-text-secondary">{t("firstRun.modeLater")}</p>
        </fieldset>
        <FormError id={`${ids}-error`} text={error} />
        <Button variant="primary" type="submit" disabled={working} className="h-10 w-full">
          {working ? t("firstRun.working") : t("firstRun.submit")}
        </Button>
      </form>
    </EntryFrame>
  );
}
