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
 * The instance's administration, for administrators only: the instance's settings and default project, accounts,
 * invitations, external sign-in providers, and the mail server with a test mail.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useMemo, useRef, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { problemField } from "@/api/problem-text.ts";
import {
  settingsOf,
  type AccountInfo,
  type DefaultProjectChoice,
  type InstanceSettings,
  type Invitation,
  type Provider,
  type ProviderPreset,
  type RegistrationMode,
  type SecondFactorPolicy,
  type SettingsApi,
  type SentInvitation,
  type SetUpLink,
} from "@/api/settings.ts";
import type { Account, ListedProject } from "@/api/types.ts";
import { ADMIN_SECTIONS, Link, pathOf, type AdminSection } from "@/app/router.tsx";
import { DEFAULT_RULES } from "@/entry/entry-api.ts";
import { usernameRulesOf } from "@/entry/entry-ui.tsx";
import { formatMoment } from "@/lib/time.ts";
import {
  ConfirmationDeclined,
  Field,
  failureText,
  type Loaded,
  LoadedView,
  SettingsGate,
  SettingsGroup,
  SettingsPage,
  SettingsSection,
  ShownOnce,
  useLoaded,
  useRecentConfirmation,
} from "@/pages/settings/settings-kit.tsx";
import { Button } from "@/ui/button.tsx";
import { ModalDialog } from "@/ui/modal-dialog.tsx";
import { FIELD, TEXT_LINK } from "@/ui/plain-page.tsx";

/** The parts of an {@link AdminPage}. */
export interface AdminPageProps {
  /** The server's API. */
  readonly api: ApiClient;
  /** The signed-in account, or `null`. */
  readonly account: Account | null;
  /** Whether the session is still being read. */
  readonly waiting: boolean;
  /** The sign-in's address, returning here. */
  readonly signInHref: string;
  /** The bar's end. */
  readonly end?: ReactNode;
  /** The section shown. */
  readonly section: AdminSection;
}

/** What a section of the administration gets. */
interface SectionProps {
  /** The server's API, for the project list. */
  readonly api: ApiClient;
  /** The settings calls. */
  readonly settings: SettingsApi;
  /** Wraps a sensitive change in the confirmation that it is the administrator. */
  readonly guard: <Result>(run: () => Promise<Result>) => Promise<Result>;
  /** The signed-in administrator's username. */
  readonly self: string;
}

/** The translation key of each section's name. */
const SECTION_LABELS: Readonly<Record<AdminSection, string>> = {
  instance: "admin.instance",
  accounts: "admin.accounts",
  invitations: "admin.invitations",
  providers: "admin.providers",
  mail: "admin.mail",
};

/**
 * Shows the administration at one section.
 *
 * @param props - the API, the session, the section and the bar's end
 * @returns the page
 */
export function AdminPage({ api, account, waiting, signInHref, end = null, section }: AdminPageProps): ReactElement {
  const { t } = useTranslation();
  const settings = useMemo(() => settingsOf(api), [api]);
  const { guard, dialog } = useRecentConfirmation(settings);
  const gate = SettingsGate({ waiting, signedIn: account !== null, refused: account?.role !== "ADMINISTRATOR", signInHref, end });
  if (gate !== null || account === null) return gate ?? <></>;
  const props: SectionProps = { api, settings, guard, self: account.username };
  return (
    <SettingsPage
      title={t("admin.pageTitle", { section: t(SECTION_LABELS[section]) })}
      heading={t("admin.heading")}
      navLabel={t("admin.nav")}
      nav={ADMIN_SECTIONS.map((id) => ({ href: pathOf({ page: "admin", section: id }), label: t(SECTION_LABELS[id]), active: id === section }))}
      end={end}
    >
      {section === "instance" ? <InstanceSection key="instance" {...props} /> : null}
      {section === "accounts" ? <AccountsSection key="accounts" {...props} /> : null}
      {section === "invitations" ? <InvitationsSection key="invitations" {...props} /> : null}
      {section === "providers" ? <ProvidersSection key="providers" {...props} /> : null}
      {section === "mail" ? <MailSection key="mail" {...props} /> : null}
      {dialog}
    </SettingsPage>
  );
}

/**
 * Runs a change and keeps its outcome, ignoring a confirmation the person declined.
 *
 * @returns the state of the last change, the raw failure for forms that mark the field it is about, and the runner
 */
function useChange(): {
  readonly busy: boolean;
  readonly error: string | null;
  readonly failure: unknown;
  readonly done: string | null;
  readonly run: <Result>(change: () => Promise<Result>, success: string | null, after?: (result: Result) => void) => void;
} {
  const { t } = useTranslation();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [done, setDone] = useState<string | null>(null);
  const run = <Result,>(change: () => Promise<Result>, success: string | null, after?: (result: Result) => void) => {
    setBusy(true);
    setError(null);
    setFailure(null);
    setDone(null);
    change().then(
      (result) => {
        setBusy(false);
        setDone(success);
        after?.(result);
      },
      (refused: unknown) => {
        setBusy(false);
        if (refused instanceof ConfirmationDeclined) return;
        setError(failureText(refused, t));
        setFailure(refused);
      },
    );
  };
  return { busy, error, failure, done, run };
}

/**
 * Says how a change went. A refusal that only the instance settings can fix (the public address is missing) also
 * carries a link to them, so the administrator does not have to look for the place.
 *
 * @param props - the outcome, and the raw failure for the link
 * @returns the lines
 */
function Outcome({ error, done, failure = null }: { readonly error: string | null; readonly done: string | null; readonly failure?: unknown }): ReactElement {
  const { t } = useTranslation();
  const toSettings = failure instanceof ApiError && failure.problem === "public-address-missing";
  return (
    <>
      <p role="alert" className={error === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {error ?? ""}
        {error !== null && toSettings ? (
          <>
            {" "}
            <Link to={pathOf({ page: "admin", section: "instance" })} className={TEXT_LINK}>
              {t("admin.openInstanceSettings")}
            </Link>
          </>
        ) : null}
      </p>
      <p role="status" className={done === null ? "sr-only" : "text-ui text-accent-text"}>
        {done ?? ""}
      </p>
    </>
  );
}

/**
 * One option of a {@link Choice}.
 */
interface ChoiceOption<Value extends string> {
  /** The value the option stands for. */
  readonly value: Value;
  /** What the option is called. */
  readonly label: string;
  /** Whether the option cannot be picked now; its hint says why. */
  readonly disabled?: boolean;
  /** A line under the option, such as why it cannot be picked; none when left out. */
  readonly hint?: ReactNode;
}

/**
 * A group of radio buttons.
 *
 * @param props - the legend, the options and the choice
 * @returns the group
 */
function Choice<Value extends string>({
  legend,
  name,
  options,
  value,
  onChange,
}: {
  readonly legend: string;
  readonly name: string;
  readonly options: readonly ChoiceOption<Value>[];
  readonly value: Value;
  readonly onChange: (value: Value) => void;
}): ReactElement {
  const ids = useId();
  return (
    <fieldset className="flex flex-col gap-1.5">
      <legend className="text-ui font-semibold">{legend}</legend>
      {options.map((option) => (
        <div key={option.value} className="flex flex-col gap-0.5">
          <label className={`flex items-start gap-2 text-post ${option.disabled === true ? "text-text-secondary" : ""}`}>
            <input
              type="radio"
              name={name}
              className="mt-1.5"
              checked={value === option.value}
              disabled={option.disabled === true}
              aria-describedby={option.hint === undefined ? undefined : `${ids}-${option.value}`}
              onChange={() => onChange(option.value)}
            />
            <span>{option.label}</span>
          </label>
          {option.hint === undefined ? null : (
            <p id={`${ids}-${option.value}`} className="pl-6 text-caption text-text-secondary">
              {option.hint}
            </p>
          )}
        </div>
      ))}
    </fieldset>
  );
}

/**
 * The instance's name, address, start page, registration, second-factor policy and token limit: one form, so every
 * setting on the page saves the same way, with the one button at its end.
 *
 * @param props - the section's tools
 * @returns the section
 */
function InstanceSection({ api, settings, guard }: SectionProps): ReactElement {
  const { t } = useTranslation();
  const loaded = useLoaded(() => settings.instanceSettings());
  const choice = useLoaded(() => settings.defaultProject());
  const projects = useLoaded(() => api.projects({ limit: 50 }).then((page) => page.items));
  const [draft, setDraft] = useState<InstanceSettings | null>(null);
  const [unbounded, setUnbounded] = useState<boolean | null>(null);
  const [start, setStart] = useState<string | null>(null);
  const save = useChange();
  return (
    <SettingsSection heading={t("admin.instance")} lead={t("admin.instanceLead")}>
      <SettingsGroup heading={t("admin.instanceGeneral")}>
        <LoadedView state={loaded.state} reload={loaded.reload}>
          {(saved) => {
            const shown = draft ?? saved;
            const noLimit = unbounded ?? saved.agentTokenMaxLifetimeDays === null;
            const savedStart = choice.state.status === "ready" ? (choice.state.value.project?.key ?? "") : null;
            const startChanged = start !== null && savedStart !== null && start !== savedStart;
            const changed = draft !== null || unbounded !== null || startChanged;
            return (
              <form
                className="flex flex-col gap-4"
                onSubmit={(event: FormEvent) => {
                  event.preventDefault();
                  save.run(
                    async () => {
                      const now =
                        draft !== null || unbounded !== null
                          ? await guard(() =>
                              settings.changeInstanceSettings({
                                name: shown.name ?? "",
                                publicAddress: shown.publicAddress ?? undefined,
                                registrationMode: shown.registrationMode,
                                secondFactorRequired: shown.secondFactorRequired,
                                showDemo: shown.showDemo,
                                ...(noLimit ? { agentTokenLifetimeUnbounded: true } : { agentTokenMaxLifetimeDays: shown.agentTokenMaxLifetimeDays ?? 90 }),
                              }),
                            )
                          : null;
                      if (startChanged) {
                        const chosen =
                          start === "" ? await settings.clearDefault().then(() => ({ project: null, suggestion: null })) : await settings.chooseDefault(start);
                        choice.set(chosen);
                      }
                      return now;
                    },
                    t("admin.saved"),
                    (now) => {
                      if (now !== null) loaded.set(now);
                      setDraft(null);
                      setUnbounded(null);
                      setStart(null);
                    },
                  );
                }}
              >
                <Field label={t("admin.name")} value={shown.name ?? ""} onChange={(name) => setDraft({ ...shown, name })} hint={t("admin.nameHint")} />
                <Field
                  label={t("admin.publicAddress")}
                  type="url"
                  value={shown.publicAddress ?? ""}
                  onChange={(publicAddress) => setDraft({ ...shown, publicAddress })}
                  hint={t("admin.publicAddressHint")}
                />
                <StartPageField choice={choice.state} projects={projects.state} value={start} onChange={setStart} reload={() => {
                  choice.reload();
                  projects.reload();
                }} />
                <label className="flex items-start gap-2 text-post">
                  <input type="checkbox" className="mt-1.5" checked={shown.showDemo} onChange={(event) => setDraft({ ...shown, showDemo: event.target.checked })} />
                  <span className="flex flex-col gap-0.5">
                    <span>{t("admin.showDemo")}</span>
                    <span className="text-caption text-text-secondary text-pretty">{t("admin.showDemoHint")}</span>
                  </span>
                </label>
                <Choice<RegistrationMode>
                  legend={t("admin.registration")}
                  name="registration"
                  value={shown.registrationMode}
                  onChange={(registrationMode) => setDraft({ ...shown, registrationMode })}
                  // The same names in the same order as at the first set-up, from the narrowest to the widest.
                  options={[
                    { value: "CLOSED", label: t("admin.registrationClosed") },
                    { value: "INVITATION", label: t("admin.registrationInvitation") },
                    {
                      value: "OPEN",
                      label: t("admin.registrationOpen"),
                      // The server refuses to open registration it cannot confirm by mail; one stored before stays.
                      disabled: !saved.mailAvailable && saved.registrationMode !== "OPEN",
                      hint: saved.mailAvailable ? undefined : (
                        <>
                          {t("admin.registrationOpenNeedsMail")}{" "}
                          <Link to={pathOf({ page: "admin", section: "mail" })} className={TEXT_LINK}>
                            {t("admin.openMailSettings")}
                          </Link>
                        </>
                      ),
                    },
                  ]}
                />
                <Choice<SecondFactorPolicy>
                  legend={t("admin.secondFactor")}
                  name="second-factor"
                  value={shown.secondFactorRequired}
                  onChange={(secondFactorRequired) => setDraft({ ...shown, secondFactorRequired })}
                  options={[
                    { value: "OFF", label: t("admin.secondFactorOff") },
                    { value: "ADMINISTRATORS", label: t("admin.secondFactorAdministrators") },
                    { value: "EVERYONE", label: t("admin.secondFactorEveryone") },
                  ]}
                />
                <fieldset className="flex flex-col gap-2">
                  <legend className="text-ui font-semibold">{t("admin.tokenLimit")}</legend>
                  <label className="flex items-start gap-2 text-post">
                    <input
                      type="checkbox"
                      className="mt-1.5"
                      checked={noLimit}
                      onChange={(event) => {
                        setUnbounded(event.target.checked);
                        setDraft({ ...shown });
                      }}
                    />
                    <span>{t("admin.tokenUnbounded")}</span>
                  </label>
                  {noLimit ? null : (
                    <Field
                      label={t("admin.tokenDays")}
                      type="number"
                      inputMode="numeric"
                      value={String(shown.agentTokenMaxLifetimeDays ?? 90)}
                      onChange={(days) => setDraft({ ...shown, agentTokenMaxLifetimeDays: Number(days) })}
                    />
                  )}
                </fieldset>
                <div>
                  <Button variant="primary" type="submit" disabled={save.busy || !changed}>
                    {t("admin.save")}
                  </Button>
                </div>
                <Outcome error={save.error} done={save.done} />
              </form>
            );
          }}
        </LoadedView>
      </SettingsGroup>
    </SettingsSection>
  );
}

/**
 * The project the start page opens, as one field of the instance form. It suggests the only project in words but
 * never chooses it on its own: the choice saves with the rest of the form.
 *
 * @param props - the saved choice, the projects to pick from, the picked key (`null` while unchanged, `""` for the
 *   list of projects), what a pick does, and how to load again after a failure
 * @returns the field
 */
function StartPageField({
  choice,
  projects,
  value,
  onChange,
  reload,
}: {
  readonly choice: Loaded<DefaultProjectChoice>;
  readonly projects: Loaded<readonly ListedProject[]>;
  readonly value: string | null;
  readonly onChange: (key: string) => void;
  readonly reload: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  if (choice.status === "failed" || projects.status === "failed") {
    return (
      <div className="flex flex-col gap-1.5">
        <span className="text-ui font-semibold">{t("admin.defaultPick")}</span>
        <p className="text-post text-state-objection-text">
          {t("settings.loadFailed")}{" "}
          <button type="button" className={TEXT_LINK} onClick={reload}>
            {t("page.retry")}
          </button>
        </p>
      </div>
    );
  }
  if (choice.status !== "ready" || projects.status !== "ready") {
    return <p className="text-post text-text-secondary">{t("settings.loading")}</p>;
  }
  const saved = choice.value.project?.key ?? "";
  const suggestion = choice.value.project === null ? choice.value.suggestion : null;
  return (
    <div className="flex max-w-[28rem] flex-col gap-1.5">
      <label htmlFor={id} className="text-ui font-semibold">
        {t("admin.defaultPick")}
      </label>
      <select id={id} className={FIELD} value={value ?? saved} aria-describedby={`${id}-hint`} onChange={(event) => onChange(event.target.value)}>
        <option value="">{t("admin.defaultListOption")}</option>
        {projects.value.map((project) => (
          <option key={project.key} value={project.key}>
            {project.name}
          </option>
        ))}
      </select>
      <span id={`${id}-hint`} className="text-caption text-text-secondary">
        {suggestion === null ? t("admin.defaultProjectHint") : t("admin.defaultSuggestion", { name: suggestion.name })}
      </span>
    </div>
  );
}

/** A step on an account that waits for its confirmation. */
type AccountStep = { readonly kind: "role" | "state" | "reset"; readonly account: AccountInfo };

/**
 * Tells which field of the new-account form a refusal is about, so the form marks that field and not only the whole
 * form.
 *
 * @param failure - what the server refused, or `null`
 * @returns the field, or `null` if the refusal is about the whole form
 */
export function accountFieldOf(failure: unknown): "username" | "email" | null {
  if (!(failure instanceof ApiError)) return null;
  if (failure.problem === "username-taken") return "username";
  if (failure.problem === "email-taken") return "email";
  if (failure.kind !== "invalid") return null;
  const field = problemField(failure);
  return field === "email" || field === "username" ? field : null;
}

/**
 * The current time, renewed every minute, so a shown link leaves once it expires without calling the clock during a
 * render.
 *
 * @returns the current time in milliseconds since the epoch, at most a minute old
 */
function useMinuteClock(): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 60_000);
    return () => window.clearInterval(timer);
  }, []);
  return now;
}

/**
 * Finds, pages, creates and changes accounts.
 *
 * @param props - the section's tools
 * @returns the section
 */
function AccountsSection({ settings, guard, self }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const [query, setQuery] = useState("");
  const [searched, setSearched] = useState("");
  const [pages, setPages] = useState<{ readonly items: readonly AccountInfo[]; readonly nextCursor: string | null } | null>(null);
  const first = useLoaded(() => settings.accounts({ q: searched }));
  const [step, setStep] = useState<AccountStep | null>(null);
  const [editing, setEditing] = useState<string | null>(null);
  const instance = useLoaded(() => settings.instance());
  const mailAvailable = instance.state.status !== "ready" || instance.state.value.mailAvailable !== false;
  const [links, setLinks] = useState<readonly ShownLink[]>([]);
  const same = (one: ShownLink, username: string, purpose: ShownLink["purpose"]) => one.made.account.username === username && one.purpose === purpose;
  const keep = (made: SetUpLink, origin: ShownLink["origin"], purpose: ShownLink["purpose"] = "set-up") =>
    setLinks((kept) => [...kept.filter((other) => !same(other, made.account.username, purpose)), { made, origin, purpose }]);
  const drop = (username: string, purpose: ShownLink["purpose"]) => setLinks((kept) => kept.filter((other) => !same(other, username, purpose)));
  const [fresh, setFresh] = useState({ username: "", displayName: "", email: "", administrator: false });
  const change = useChange();
  const create = useChange();
  const refusedField = accountFieldOf(create.failure);
  const refusedInvalid = create.failure instanceof ApiError && create.failure.kind === "invalid";
  const fieldError = (field: "username" | "email"): string | null => {
    if (refusedField !== field) return null;
    if (!refusedInvalid) return create.error;
    return field === "email"
      ? t("admin.emailInvalid")
      : usernameRulesOf(DEFAULT_RULES, t);
  };

  const shown = pages ?? (first.state.status === "ready" ? first.state.value : null);
  const now = useMinuteClock();
  // A set-up link leaves once its account has a password, so it was used; every link leaves once it has expired.
  const used = new Set((shown?.items ?? []).filter((account) => account.hasPassword).map((account) => account.username));
  const open = links.filter((kept) => (kept.purpose === "reset" || !used.has(kept.made.account.username)) && Date.parse(kept.made.expiresAt) > now);
  const linksOf = (origin: ShownLink["origin"], username?: string) =>
    open
      .filter((kept) => kept.origin === origin && (username === undefined || kept.made.account.username === username))
      .map((kept) => (
        <SetUpLinkPanel
          key={`${kept.purpose}:${kept.made.account.username}`}
          made={kept.made}
          purpose={kept.purpose}
          onDone={() => drop(kept.made.account.username, kept.purpose)}
        />
      ));
  const replace = (changed: AccountInfo) => {
    if (shown === null) return;
    setPages({ ...shown, items: shown.items.map((account) => (account.username === changed.username ? changed : account)) });
  };
  const search = (event: FormEvent) => {
    event.preventDefault();
    setPages(null);
    setSearched(query);
    first.reload();
  };

  return (
    <SettingsSection heading={t("admin.accounts")} lead={t("admin.accountsLead")}>
      <SettingsGroup heading={t("admin.accountList")} hint={t("admin.accountSearchHint")}>
        {mailAvailable ? null : <p className="max-w-[60ch] text-post text-pretty">{t("admin.accountsNoMail")}</p>}
        <form role="search" className="flex flex-wrap items-end gap-2" onSubmit={search}>
          <Field label={t("admin.accountSearch")} type="search" value={query} onChange={setQuery} />
          <Button type="submit">{t("admin.accountSearchAction")}</Button>
        </form>
        <LoadedView state={first.state} reload={first.reload}>
          {() =>
            shown === null || shown.items.length === 0 ? (
              <p className="text-post text-text-secondary">{t("admin.accountNone")}</p>
            ) : (
              <>
                <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
                  {shown.items.map((account) => (
                    <li key={account.username} className="flex flex-col gap-2 px-3 py-2.5 sm:flex-row sm:flex-wrap sm:items-center sm:justify-between">
                      <span className="flex min-w-0 flex-col">
                        <span className="text-post font-semibold break-words">
                          {account.displayName} <span className="text-ui font-normal text-text-secondary">@{account.username}</span>
                        </span>
                        <span className="text-caption text-text-secondary break-words">
                          {[
                            account.email ?? t("admin.noEmail"),
                            account.role === "ADMINISTRATOR" ? t("admin.roleAdministrator") : t("admin.roleMember"),
                            account.state === "DISABLED" ? t("admin.disabled") : null,
                            account.lastSignInAt === null ? t("admin.neverSignedIn") : t("admin.lastSignIn", { at: formatMoment(account.lastSignInAt, i18n.language) }),
                          ]
                            .filter((part) => part !== null)
                            .join(" · ")}
                        </span>
                      </span>
                      {account.username === self ? (
                        <span className="flex flex-none flex-wrap items-center gap-1.5">
                          <span className="text-caption text-text-secondary">{t("admin.you")}</span>
                          <Button variant="ghost" aria-expanded={editing === account.username} onClick={() => setEditing(account.username)}>
                            {t("admin.changeEmail")}
                          </Button>
                        </span>
                      ) : (
                        <span className="flex flex-none flex-wrap gap-1.5">
                          <Button variant="ghost" aria-expanded={editing === account.username} onClick={() => setEditing(account.username)}>
                            {t("admin.changeEmail")}
                          </Button>
                          <Button variant="ghost" onClick={() => setStep({ kind: "role", account })}>
                            {account.role === "ADMINISTRATOR" ? t("admin.makeMember") : t("admin.makeAdministrator")}
                          </Button>
                          <Button variant="ghost" onClick={() => setStep({ kind: "reset", account })}>
                            {account.hasPassword ? t("admin.resetPassword") : t("admin.newSetUpLink")}
                          </Button>
                          <Button variant={account.state === "ACTIVE" ? "danger" : "secondary"} onClick={() => setStep({ kind: "state", account })}>
                            {account.state === "ACTIVE" ? t("admin.disable") : t("admin.enable")}
                          </Button>
                        </span>
                      )}
                      {editing === account.username ? (
                        <EmailEditor
                          account={account}
                          settings={settings}
                          guard={guard}
                          onDone={(changed) => {
                            setEditing(null);
                            if (changed !== null) replace(changed);
                          }}
                        />
                      ) : null}
                      {linksOf("renewed", account.username)}
                    </li>
                  ))}
                </ul>
                {shown.nextCursor === null ? null : (
                  <div>
                    <Button
                      disabled={change.busy}
                      onClick={() =>
                        change.run(() => settings.accounts({ q: searched, cursor: shown.nextCursor }), null, (page) =>
                          setPages({ items: [...shown.items, ...page.items], nextCursor: page.nextCursor }),
                        )
                      }
                    >
                      {t("admin.accountMore")}
                    </Button>
                  </div>
                )}
              </>
            )
          }
        </LoadedView>
        <Outcome error={change.error} done={change.done} failure={change.failure} />
      </SettingsGroup>
      <SettingsGroup heading={t("admin.accountNew")} hint={t("admin.accountNewHint")}>
        <form
          className="flex flex-col gap-3"
          onSubmit={(event: FormEvent) => {
            event.preventDefault();
            create.run(
              () =>
                guard(() =>
                  settings.createAccount({
                    username: fresh.username.trim(),
                    displayName: fresh.displayName.trim() === "" ? fresh.username.trim() : fresh.displayName.trim(),
                    email: fresh.email.trim() === "" ? null : fresh.email.trim(),
                    role: fresh.administrator ? "ADMINISTRATOR" : "MEMBER",
                  }),
                ),
              null,
              (made) => {
                keep(made, "created");
                setFresh({ username: "", displayName: "", email: "", administrator: false });
                setPages(null);
                first.reload();
              },
            );
          }}
        >
          <Field
            label={t("admin.username")}
            value={fresh.username}
            // The server takes lower-case usernames only.
            onChange={(username) => setFresh({ ...fresh, username: username.toLowerCase() })}
            autoComplete="off"
            required
            invalid={refusedField === "username"}
            hint={fieldError("username")}
          />
          <Field label={t("admin.displayName")} value={fresh.displayName} onChange={(displayName) => setFresh({ ...fresh, displayName })} autoComplete="off" />
          <Field
            label={t("admin.email")}
            type="email"
            value={fresh.email}
            onChange={(email) => setFresh({ ...fresh, email })}
            autoComplete="off"
            required
            invalid={refusedField === "email"}
            hint={fieldError("email") ?? t("admin.emailHint")}
          />
          <label className="flex items-start gap-2 text-post">
            <input type="checkbox" className="mt-1.5" checked={fresh.administrator} onChange={(event) => setFresh({ ...fresh, administrator: event.target.checked })} />
            <span>{t("admin.asAdministrator")}</span>
          </label>
          <div>
            <Button variant="primary" type="submit" disabled={create.busy || fresh.username.trim() === "" || fresh.email.trim() === ""}>
              {t("admin.accountCreate")}
            </Button>
          </div>
          <Outcome error={refusedField === null ? create.error : null} done={create.done} failure={create.failure} />
          {linksOf("created")}
        </form>
      </SettingsGroup>
      {step === null ? null : (
        <ModalDialog
          title={t(`admin.${step.kind}Title_${stepVariant(step, mailAvailable)}`, { name: step.account.displayName })}
          description={t(`admin.${step.kind}Body_${stepVariant(step, mailAvailable)}`, { name: step.account.displayName, email: step.account.email ?? "" })}
          confirmLabel={t(`admin.${step.kind}Confirm_${stepVariant(step, mailAvailable)}`)}
          cancelLabel={t("settings.cancel")}
          destructive={step.kind === "state" && step.account.state === "ACTIVE"}
          onClose={() => setStep(null)}
          onConfirm={() => {
            const { kind, account } = step;
            setStep(null);
            if (kind === "role") {
              change.run(
                () =>
                  guard(() =>
                    settings.changeAccount(account.username, { role: account.role === "ADMINISTRATOR" ? "MEMBER" : "ADMINISTRATOR", version: account.version }),
                  ),
                t("admin.changed"),
                replace,
              );
            } else if (kind === "state") {
              change.run(
                () =>
                  guard(() =>
                    settings.changeAccount(account.username, { state: account.state === "ACTIVE" ? "DISABLED" : "ACTIVE", version: account.version }),
                  ),
                t("admin.changed"),
                replace,
              );
            } else if (account.hasPassword) {
              change.run(
                () => guard(() => settings.makeResetLink(account.username)),
                stepVariant(step, mailAvailable) === "mail" ? t("admin.resetSent", { email: account.email ?? "" }) : null,
                (made) => {
                  if (!made.mailed) keep(made, "renewed", "reset");
                },
              );
            } else {
              change.run(
                () => guard(() => settings.renewSetUpLink(account.username)),
                null,
                (made) => keep(made, "renewed"),
              );
            }
          }}
        />
      )}
    </SettingsSection>
  );
}

/** What the address editor of one account row needs. */
interface EmailEditorProps {
  /** The account whose address changes. */
  readonly account: AccountInfo;
  /** The client of the settings API. */
  readonly settings: SettingsApi;
  /** Asks for a recent confirmation before the change, as the other account changes do. */
  readonly guard: SectionProps["guard"];
  /** Closes the editor, with the changed account, or `null` when it was left unchanged. */
  readonly onDone: (changed: AccountInfo | null) => void;
}

/**
 * Lets an administrator change an account's e-mail address in its row, without a confirmation mail: the way to fix an
 * address on a server that sends no mail. A refusal (address taken, not an address, changed meanwhile) shows at the field.
 *
 * @param props - the account, the clients and the closing callback
 * @returns the editor
 */
function EmailEditor({ account, settings, guard, onDone }: EmailEditorProps): ReactElement {
  const { t } = useTranslation();
  const [email, setEmail] = useState(account.email ?? "");
  const save = useChange();
  const refused = accountFieldOf(save.failure) === "email";
  const submit = (event: FormEvent) => {
    event.preventDefault();
    save.run(() => guard(() => settings.changeAccountEmail(account.username, { email: email.trim(), version: account.version })), null, onDone);
  };
  return (
    <form className="flex w-full flex-col gap-2 sm:basis-full" onSubmit={submit}>
      <div className="flex flex-wrap items-end gap-2">
        <div className="w-full max-w-[24rem]">
          <Field
            label={t("admin.newEmailFor", { name: account.displayName })}
            type="email"
            autoComplete="off"
            value={email}
            onChange={setEmail}
            required
            invalid={refused}
            hint={refused ? save.error : t("admin.newEmailHint")}
          />
        </div>
        <Button type="submit" variant="primary" disabled={save.busy || email.trim() === "" || email.trim() === account.email}>
          {t("admin.saveEmail")}
        </Button>
        <Button type="button" variant="ghost" onClick={() => onDone(null)}>
          {t("settings.cancel")}
        </Button>
      </div>
      {refused ? null : <Outcome error={save.error} done={save.done} failure={save.failure} />}
    </form>
  );
}

/** A set-up or reset link shown in this visit, and where it came from: the form for a new account, or the account's row. */
interface ShownLink {
  /** The link, its account and its expiry. */
  readonly made: SetUpLink;
  /** Where the link was made, which is where it is shown. */
  readonly origin: "created" | "renewed";
  /** What the link does: set up the first way to sign in, or choose a new password. */
  readonly purpose: "set-up" | "reset";
}

/**
 * One set-up link, named after its person, with its expiry, and brought into view when it appears.
 *
 * @param props - the link and what closing it does
 * @returns the panel
 */
function SetUpLinkPanel({ made, purpose, onDone }: { readonly made: SetUpLink; readonly purpose: ShownLink["purpose"]; readonly onDone: () => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const place = useRef<HTMLDivElement>(null);
  useEffect(() => {
    place.current?.scrollIntoView?.({ block: "nearest" });
  }, []);
  const until = formatMoment(made.expiresAt, i18n.language);
  return (
    <div ref={place} className="sm:basis-full">
      <ShownOnce
        label={purpose === "reset" ? t("admin.resetLinkFor", { name: made.account.displayName }) : t("admin.setUpLinkFor", { name: made.account.displayName })}
        values={[made.link]}
        hint={
          purpose === "reset"
            ? t("admin.resetLinkNotMailed", { until, name: made.account.displayName })
            : made.mailed
              ? t("admin.linkMailed", { until })
              : t("admin.linkNotMailed", { until })
        }
        onDone={onDone}
      />
    </div>
  );
}

/**
 * Names the variant of a confirmation's texts for an account step.
 *
 * @param step - the step
 * @param mailAvailable - whether the instance sends mail, which decides whether a reset link is mailed or handed over
 * @returns the variant's name
 */
function stepVariant(step: AccountStep, mailAvailable: boolean): string {
  if (step.kind === "role") return step.account.role === "ADMINISTRATOR" ? "demote" : "promote";
  if (step.kind === "state") return step.account.state === "ACTIVE" ? "disable" : "enable";
  if (!step.account.hasPassword) return "link";
  return mailAvailable && step.account.email !== null ? "mail" : "handover";
}

/**
 * Sends and withdraws invitations to register.
 *
 * @param props - the section's tools
 * @returns the section
 */
function InvitationsSection({ settings, guard }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const list = useLoaded(() => settings.invitations());
  // A project's members section sends an administrator here with the address of the person to add.
  const [email, setEmail] = useState(() => new URLSearchParams(window.location.search).get("email") ?? "");
  const [links, setLinks] = useState<readonly SentInvitation[]>([]);
  const [withdrawing, setWithdrawing] = useState<Invitation | null>(null);
  const change = useChange();
  const drop = (id: string) => setLinks((kept) => kept.filter((other) => other.invitation.id !== id));
  const now = useMinuteClock();
  // A link leaves once its invitation is no longer open: accepted, withdrawn or expired.
  const openIds = list.state.status === "ready" ? new Set(list.state.value.map((invitation) => invitation.id)) : null;
  // A mailed invitation brings no link: the mail holds the only copy.
  const shownLinks = links.filter((sent) => sent.link !== null && (openIds === null || openIds.has(sent.invitation.id)) && Date.parse(sent.invitation.expiresAt) > now);
  return (
    <SettingsSection heading={t("admin.invitations")} lead={t("admin.invitationsLead")}>
      <form
        className="flex flex-col gap-3"
        onSubmit={(event: FormEvent) => {
          event.preventDefault();
          change.run(
            () => guard(() => settings.invite(email.trim())),
            null,
            (sent) => {
              setLinks((kept) => [...kept.filter((other) => other.invitation.email !== sent.invitation.email), sent]);
              setEmail("");
              list.reload();
            },
          );
        }}
      >
        <Field label={t("admin.email")} type="email" value={email} onChange={setEmail} autoComplete="off" required />
        <div>
          <Button variant="primary" type="submit" disabled={change.busy || email.trim() === ""}>
            {t("admin.invite")}
          </Button>
        </div>
        <Outcome error={change.error} done={change.done} failure={change.failure} />
        {shownLinks.map((sent) => (
          <InvitationLinkPanel key={sent.invitation.id} sent={sent} onDone={() => drop(sent.invitation.id)} />
        ))}
      </form>
      <SettingsGroup heading={t("admin.invitationList")}>
        <LoadedView state={list.state} reload={list.reload}>
          {(invitations) =>
            invitations.length === 0 ? (
              <p className="text-post text-text-secondary">{t("admin.invitationNone")}</p>
            ) : (
              <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
                {invitations.map((invitation) => (
                  <li key={invitation.id} className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 px-3 py-2.5">
                    <span className="flex min-w-0 flex-col">
                      <span className="text-post font-semibold break-words">{invitation.email}</span>
                      {invitation.project == null ? null : (
                        <span className="text-caption text-text-secondary">
                          {t(`admin.invitationInto_${invitation.project.role}`, { project: invitation.project.name })}
                        </span>
                      )}
                      <span className="text-caption text-text-secondary">{t("admin.invitationUntil", { until: formatMoment(invitation.expiresAt, i18n.language) })}</span>
                    </span>
                    <Button variant="ghost" onClick={() => setWithdrawing(invitation)}>
                      {t("admin.withdraw")}
                    </Button>
                  </li>
                ))}
              </ul>
            )
          }
        </LoadedView>
      </SettingsGroup>
      {withdrawing === null ? null : (
        <ModalDialog
          title={t("admin.withdrawTitle", { email: withdrawing.email })}
          description={t("admin.withdrawBody")}
          confirmLabel={t("admin.withdraw")}
          cancelLabel={t("settings.cancel")}
          destructive
          onClose={() => setWithdrawing(null)}
          onConfirm={() => {
            const id = withdrawing.id;
            setWithdrawing(null);
            change.run(
              () => guard(() => settings.withdrawInvitation(id)),
              t("admin.withdrawn"),
              () => list.reload(),
            );
          }}
        />
      )}
    </SettingsSection>
  );
}

/**
 * One invitation link, named after the address it was sent to, with its expiry, and brought into view when it appears.
 *
 * @param props - the invitation and what closing it does
 * @returns the panel
 */
function InvitationLinkPanel({ sent, onDone }: { readonly sent: SentInvitation; readonly onDone: () => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const place = useRef<HTMLDivElement>(null);
  useEffect(() => {
    place.current?.scrollIntoView?.({ block: "nearest" });
  }, []);
  const until = formatMoment(sent.invitation.expiresAt, i18n.language);
  return (
    <div ref={place}>
      <ShownOnce
        label={t("admin.invitationLinkFor", { email: sent.invitation.email })}
        values={sent.link === null ? [] : [sent.link]}
        hint={sent.mailed ? t("admin.invitationMailed", { until }) : t("admin.invitationNotMailed", { until })}
        onDone={onDone}
      />
    </div>
  );
}

/** The kinds of provider, in the order of the form. */
const PRESETS: readonly ProviderPreset[] = ["GENERIC_OIDC", "GITLAB", "GITEA", "FORGEJO", "CODEBERG", "GITHUB"];

/**
 * Adds, switches and removes external sign-in providers.
 *
 * @param props - the section's tools
 * @returns the section
 */
function ProvidersSection({ settings, guard }: SectionProps): ReactElement {
  const { t } = useTranslation();
  const list = useLoaded(() => settings.providers());
  const empty = { key: "", preset: "GENERIC_OIDC" as ProviderPreset, label: "", issuer: "", clientId: "", clientSecret: "", allowNewAccounts: false };
  const [draft, setDraft] = useState(empty);
  const [removing, setRemoving] = useState<Provider | null>(null);
  const change = useChange();
  const create = useChange();
  return (
    <SettingsSection heading={t("admin.providers")} lead={t("admin.providersLead")}>
      <SettingsGroup heading={t("admin.providerList")}>
        <LoadedView state={list.state} reload={list.reload}>
          {(providers) =>
            providers.length === 0 ? (
              <p className="text-post text-text-secondary">{t("admin.providerNone")}</p>
            ) : (
              <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
                {providers.map((provider) => (
                  <li key={provider.key} className="flex flex-col gap-2 px-3 py-3">
                    <span className="flex flex-wrap items-baseline justify-between gap-2">
                      <span className="text-post font-semibold">
                        {provider.label} <span className="text-ui font-normal text-text-secondary">{t(`admin.preset_${provider.preset}`)}</span>
                      </span>
                      <span className="text-caption text-text-secondary">{t("admin.providerIdentities", { count: provider.identities })}</span>
                    </span>
                    <span className="text-caption text-text-secondary break-all">{t("admin.providerRedirect", { uri: provider.redirectUri })}</span>
                    <span className="flex flex-wrap gap-x-5 gap-y-2">
                      <label className="flex items-center gap-2 text-ui">
                        <input
                          type="checkbox"
                          checked={provider.enabled}
                          onChange={(event) =>
                            change.run(() => guard(() => settings.changeProvider(provider.key, { enabled: event.target.checked, version: provider.version })), null, () => list.reload())
                          }
                        />
                        {t("admin.providerEnabled")}
                      </label>
                      <label className="flex items-center gap-2 text-ui">
                        <input
                          type="checkbox"
                          checked={provider.allowNewAccounts}
                          onChange={(event) =>
                            change.run(() => guard(() => settings.changeProvider(provider.key, { allowNewAccounts: event.target.checked, version: provider.version })), null, () => list.reload())
                          }
                        />
                        {t("admin.providerNewAccounts")}
                      </label>
                      <Button variant="ghost" onClick={() => setRemoving(provider)}>
                        {t("admin.providerRemove")}
                      </Button>
                    </span>
                  </li>
                ))}
              </ul>
            )
          }
        </LoadedView>
        <Outcome error={change.error} done={change.done} failure={change.failure} />
      </SettingsGroup>
      <SettingsGroup heading={t("admin.providerNew")}>
        <form
          className="flex flex-col gap-3"
          onSubmit={(event: FormEvent) => {
            event.preventDefault();
            create.run(
              () =>
                guard(() =>
                  settings.createProvider({
                    key: draft.key.trim(),
                    preset: draft.preset,
                    label: draft.label.trim(),
                    ...(draft.preset === "GITHUB" ? {} : { issuer: draft.issuer.trim() }),
                    clientId: draft.clientId.trim(),
                    clientSecret: draft.clientSecret,
                    enabled: true,
                    allowNewAccounts: draft.allowNewAccounts,
                  }),
                ),
              t("admin.providerAdded"),
              () => {
                setDraft(empty);
                list.reload();
              },
            );
          }}
        >
          <label className="flex max-w-[28rem] flex-col gap-1.5">
            <span className="text-ui font-semibold">{t("admin.providerKind")}</span>
            <select className={FIELD} value={draft.preset} onChange={(event) => setDraft({ ...draft, preset: event.target.value as ProviderPreset })}>
              {PRESETS.map((preset) => (
                <option key={preset} value={preset}>
                  {t(`admin.preset_${preset}`)}
                </option>
              ))}
            </select>
          </label>
          <Field label={t("admin.providerKey")} value={draft.key} onChange={(key) => setDraft({ ...draft, key })} required hint={t("admin.providerKeyHint")} />
          <Field label={t("admin.providerLabel")} value={draft.label} onChange={(label) => setDraft({ ...draft, label })} required hint={t("admin.providerLabelHint")} />
          {draft.preset === "GITHUB" ? null : (
            <Field label={t("admin.providerIssuer")} type="url" value={draft.issuer} onChange={(issuer) => setDraft({ ...draft, issuer })} required hint={t("admin.providerIssuerHint")} />
          )}
          <Field label={t("admin.providerClientId")} value={draft.clientId} onChange={(clientId) => setDraft({ ...draft, clientId })} autoComplete="off" required />
          <Field label={t("admin.providerClientSecret")} type="password" value={draft.clientSecret} onChange={(clientSecret) => setDraft({ ...draft, clientSecret })} autoComplete="new-password" required />
          <label className="flex items-start gap-2 text-post">
            <input type="checkbox" className="mt-1.5" checked={draft.allowNewAccounts} onChange={(event) => setDraft({ ...draft, allowNewAccounts: event.target.checked })} />
            <span>{t("admin.providerNewAccounts")}</span>
          </label>
          <div>
            <Button variant="primary" type="submit" disabled={create.busy || draft.key.trim() === "" || draft.clientId.trim() === ""}>
              {t("admin.providerAdd")}
            </Button>
          </div>
          <Outcome error={create.error} done={create.done} failure={create.failure} />
        </form>
      </SettingsGroup>
      {removing === null ? null : (
        <ModalDialog
          title={t("admin.providerRemoveTitle", { label: removing.label })}
          description={t("admin.providerRemoveBody", { count: removing.identities })}
          confirmLabel={t("admin.providerRemove")}
          cancelLabel={t("settings.cancel")}
          destructive
          onClose={() => setRemoving(null)}
          onConfirm={() => {
            const key = removing.key;
            setRemoving(null);
            change.run(() => guard(() => settings.deleteProvider(key)), t("admin.providerRemoved"), () => list.reload());
          }}
        />
      )}
    </SettingsSection>
  );
}

/** The environment variables that set up the mail server, each with the key of what it sets. */
const MAIL_VARIABLES: readonly (readonly [name: string, meaning: string])[] = [
  ["SPRING_MAIL_HOST", "admin.mailVariableHost"],
  ["SPRING_MAIL_PORT", "admin.mailVariablePort"],
  ["SPRING_MAIL_USERNAME", "admin.mailVariableUser"],
  ["SPRING_MAIL_PASSWORD", "admin.mailVariablePassword"],
  ["PROPOSALS_MAIL_FROM", "admin.mailVariableFrom"],
];

/**
 * Names the environment variables that set up the mail server and says that the server reads them when it starts.
 *
 * @param props - the sentence that leads into the list
 * @returns the list
 */
export function MailVariables({ lead }: { readonly lead: string }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="flex flex-col gap-2">
      <p className="max-w-[60ch] text-post text-pretty">{lead}</p>
      <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-5 gap-y-1 text-ui">
        {MAIL_VARIABLES.map(([name, meaning]) => (
          <div key={name} className="contents">
            <dt>
              <code className="text-caption text-foreground">{name}</code>
            </dt>
            <dd className="text-text-secondary">{t(meaning)}</dd>
          </div>
        ))}
      </dl>
      <p className="max-w-[60ch] text-caption text-text-secondary">{t("admin.mailRestart")}</p>
    </div>
  );
}

/**
 * Shows the mail server the instance sends through and sends a test mail to the administrator.
 *
 * @param props - the section's tools
 * @returns the section
 */
function MailSection({ settings }: SectionProps): ReactElement {
  const { t } = useTranslation();
  const server = useLoaded(() => settings.mailServer());
  const [sentTo, setSent] = useState<string | null>(null);
  const change = useChange();
  return (
    <SettingsSection heading={t("admin.mail")} lead={t("admin.mailLead")}>
      <LoadedView state={server.state} reload={server.reload}>
        {(mail) =>
          !mail.available ? (
            <MailVariables lead={t("admin.mailNone")} />
          ) : (
            <>
              <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-6 gap-y-1.5 text-post">
                <dt className="text-text-secondary">{t("admin.mailHost")}</dt>
                <dd className="break-all">
                  {mail.host}:{mail.port}
                </dd>
                <dt className="text-text-secondary">{t("admin.mailFrom")}</dt>
                <dd className="break-all">{mail.from ?? "–"}</dd>
                <dt className="text-text-secondary">{t("admin.mailUser")}</dt>
                <dd className="break-all">{mail.username ?? "–"}</dd>
                <dt className="text-text-secondary">{t("admin.mailTls")}</dt>
                <dd>{mail.startTls ? t("admin.yes") : t("admin.no")}</dd>
              </dl>
              <MailVariables lead={t("admin.mailFromEnvironment")} />
              <div>
                <Button variant="primary" disabled={change.busy} onClick={() => change.run(() => settings.testMail(), null, (sent) => setSent(sent.recipient))}>
                  {t("admin.mailTest")}
                </Button>
              </div>
            </>
          )
        }
      </LoadedView>
      <Outcome error={change.error} done={sentTo === null ? null : t("admin.mailSent", { email: sentTo })} failure={change.failure} />
    </SettingsSection>
  );
}
