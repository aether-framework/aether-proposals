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
 * The signed-in person's own settings: profile and address, password, second factor, sessions, agent tokens and
 * notifications, one section at a time beside a section nav.
 *
 * @packageDocumentation
 */

import type { TFunction } from "i18next";
import { useId, useMemo, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { settingsOf, type AgentToken, type NewFeedKey, type NotificationSettings, type SettingsApi } from "@/api/settings.ts";
import type { Account } from "@/api/types.ts";
import { ACCOUNT_SECTIONS, Link, pathOf, type AccountSection } from "@/app/router.tsx";
import { formatMoment } from "@/lib/time.ts";
import { checkFeed, feedAddressOf, forgetFeed, rememberFeed, useRememberedFeed, type RememberedFeed } from "@/notifications/feed-key.ts";
import { WatchList } from "@/pages/account/watch-list.tsx";
import {
  ConfirmationDeclined,
  CopyText,
  Field,
  failureText,
  LoadedView,
  SettingsGate,
  SettingsGroup,
  SettingsPage,
  SettingsSection,
  ShownOnce,
  useLoaded,
  useRecentConfirmation,
} from "@/pages/settings/settings-kit.tsx";
import { deviceOf } from "@/pages/account/user-agent.ts";
import { Button } from "@/ui/button.tsx";
import { ModalDialog } from "@/ui/modal-dialog.tsx";
import { FIELD, TEXT_LINK } from "@/ui/plain-page.tsx";
import { qrModules } from "@/ui/qr.ts";

/** The parts of an {@link AccountPage}. */
export interface AccountPageProps {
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
  readonly section: AccountSection;
  /** Called after a change the rest of the application shows, such as the display name. */
  readonly onAccountChange?: () => void;
}

/** What a section of the account page gets. */
interface SectionProps {
  /** The settings calls. */
  readonly settings: SettingsApi;
  /** Wraps a sensitive change in the confirmation that it is the owner. */
  readonly guard: <Result>(run: () => Promise<Result>) => Promise<Result>;
  /** Called after a change the rest of the application shows. */
  readonly onAccountChange: () => void;
  /** The signed-in account. */
  readonly account: Account;
}

/** The translation key of each section's name. */
const SECTION_LABELS: Readonly<Record<AccountSection, string>> = {
  profile: "me.profile",
  password: "me.password",
  "second-factor": "me.secondFactor",
  sessions: "me.sessions",
  "agent-tokens": "me.agentTokens",
  notifications: "me.notifications",
};

/**
 * Shows the account page at one section.
 *
 * @param props - the API, the session, the section and the bar's end
 * @returns the page
 */
export function AccountPage({ api, account, waiting, signInHref, end = null, section, onAccountChange = () => undefined }: AccountPageProps): ReactElement {
  const { t } = useTranslation();
  const settings = useMemo(() => settingsOf(api), [api]);
  const { guard, dialog } = useRecentConfirmation(settings);
  const gate = SettingsGate({ waiting, signedIn: account !== null, signInHref, end });
  if (gate !== null) return gate;
  // The gate stands in for the page while nobody is signed in, so an account is here; the check only tells the types.
  if (account === null) return <></>;
  const props: SectionProps = { settings, guard, onAccountChange, account };
  return (
    <SettingsPage
      title={t("me.pageTitle", { section: t(SECTION_LABELS[section]) })}
      heading={t("me.heading")}
      navLabel={t("me.nav")}
      nav={ACCOUNT_SECTIONS.map((id) => ({ href: pathOf({ page: "account", section: id }), label: t(SECTION_LABELS[id]), active: id === section }))}
      end={end}
    >
      {section === "profile" ? <ProfileSection key="profile" {...props} /> : null}
      {section === "password" ? <PasswordSection key="password" {...props} /> : null}
      {section === "second-factor" ? <SecondFactorSection key="second-factor" {...props} /> : null}
      {section === "sessions" ? <SessionsSection key="sessions" {...props} /> : null}
      {section === "agent-tokens" ? <AgentTokensSection key="agent-tokens" {...props} /> : null}
      {section === "notifications" ? <NotificationsSection key="notifications" {...props} /> : null}
      {dialog}
    </SettingsPage>
  );
}

/**
 * Runs a change and reports its outcome, ignoring a confirmation the person declined.
 *
 * @returns the state of the last change and the runner
 */
function useChange(): {
  readonly busy: boolean;
  readonly error: string | null;
  readonly done: string | null;
  readonly run: <Result>(change: () => Promise<Result>, success: string | null, after?: (result: Result) => void) => void;
  readonly clear: () => void;
} {
  const { t } = useTranslation();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState<string | null>(null);
  const run = <Result,>(change: () => Promise<Result>, success: string | null, after?: (result: Result) => void) => {
    setBusy(true);
    setError(null);
    setDone(null);
    change().then(
      (result) => {
        setBusy(false);
        setDone(success);
        after?.(result);
      },
      (failure: unknown) => {
        setBusy(false);
        if (!(failure instanceof ConfirmationDeclined)) setError(failureText(failure, t));
      },
    );
  };
  return { busy, error, done, run, clear: () => setDone(null) };
}

/**
 * Says how a change went: a polite note on success, an alert on failure.
 *
 * @param props - the outcome
 * @returns the line
 */
function Outcome({ error, done }: { readonly error: string | null; readonly done: string | null }): ReactElement {
  return (
    <>
      <p role="alert" className={error === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {error ?? ""}
      </p>
      <p role="status" className={done === null ? "sr-only" : "text-ui text-accent-text"}>
        {done ?? ""}
      </p>
    </>
  );
}

/**
 * The name shown to others and the e-mail address, which changes only after the new address confirms it.
 *
 * @param props - the section's tools
 * @returns the section
 */
function ProfileSection({ settings, guard, onAccountChange }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const own = useLoaded(() => settings.ownAccount());
  const pending = useLoaded(() => settings.pendingEmail());
  const instance = useLoaded(() => settings.instance());
  const noMail = instance.state.status === "ready" && instance.state.value.mailAvailable === false;
  const [name, setName] = useState<string | null>(null);
  const [email, setEmail] = useState("");
  const profile = useChange();
  const address = useChange();
  return (
    <SettingsSection heading={t("me.profile")} lead={t("me.profileLead")}>
      <LoadedView state={own.state} reload={own.reload}>
        {(account) => (
          <>
            <SettingsGroup heading={t("me.shownAs")}>
              <form
                className="flex flex-col gap-3"
                onSubmit={(event: FormEvent) => {
                  event.preventDefault();
                  profile.run(() => settings.changeProfile((name ?? account.displayName).trim()), t("me.saved"), (changed) => {
                    own.set(changed);
                    setName(null);
                    onAccountChange();
                  });
                }}
              >
                <Field label={t("me.displayName")} value={name ?? account.displayName} onChange={setName} autoComplete="name" required hint={t("me.displayNameHint")} />
                <p className="text-caption text-text-secondary">{t("me.username", { username: account.username })}</p>
                <div>
                  <Button variant="primary" type="submit" disabled={profile.busy || name === null || name.trim() === "" || name.trim() === account.displayName}>
                    {t("me.saveName")}
                  </Button>
                </div>
                <Outcome error={profile.error} done={profile.done} />
              </form>
            </SettingsGroup>
            <SettingsGroup heading={t("me.email")} hint={account.email === null ? t("me.noEmail") : t("me.emailNow", { email: account.email })}>
              <LoadedView state={pending.state} reload={pending.reload}>
                {(waiting) =>
                  noMail && waiting.email === null ? (
                    <p className="max-w-[60ch] text-post text-pretty">
                      {account.role === "ADMINISTRATOR" ? (
                        <>
                          {t("me.emailNoMailAdministrator")}{" "}
                          <Link to={pathOf({ page: "admin", section: "accounts" })} className={TEXT_LINK}>
                            {t("me.emailNoMailWhere")}
                          </Link>
                          {t("me.emailNoMailEnd")}
                        </>
                      ) : (
                        t("me.emailNoMail")
                      )}
                    </p>
                  ) : waiting.email !== null ? (
                    <div className="flex flex-col items-start gap-2">
                      <p className="text-post text-pretty">
                        {t("me.emailPending", { email: waiting.email, until: waiting.expiresAt === null ? "" : formatMoment(waiting.expiresAt, i18n.language) })}
                      </p>
                      <Button
                        disabled={address.busy}
                        onClick={() => address.run(() => settings.cancelEmail(), t("me.emailCanceled"), () => pending.set({ email: null, expiresAt: null }))}
                      >
                        {t("me.emailCancel")}
                      </Button>
                    </div>
                  ) : (
                    <form
                      className="flex flex-col gap-3"
                      onSubmit={(event: FormEvent) => {
                        event.preventDefault();
                        address.run(() => guard(() => settings.requestEmail(email.trim())), t("me.emailSent"), (now) => {
                          pending.set(now);
                          setEmail("");
                        });
                      }}
                    >
                      <Field label={t("me.newEmail")} type="email" value={email} onChange={setEmail} autoComplete="email" required hint={t("me.newEmailHint")} />
                      <div>
                        <Button type="submit" disabled={address.busy || email.trim() === ""}>
                          {t("me.emailSend")}
                        </Button>
                      </div>
                    </form>
                  )
                }
              </LoadedView>
              <Outcome error={address.error} done={address.done} />
            </SettingsGroup>
          </>
        )}
      </LoadedView>
    </SettingsSection>
  );
}

/**
 * Changes the password; the current one proves it is the owner.
 *
 * @param props - the section's tools
 * @returns the section
 */
function PasswordSection({ settings, guard }: SectionProps): ReactElement {
  const { t } = useTranslation();
  const own = useLoaded(() => settings.ownAccount());
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [repeat, setRepeat] = useState("");
  const change = useChange();
  const mismatch = repeat !== "" && repeat !== next;
  return (
    <SettingsSection heading={t("me.password")} lead={t("me.passwordLead")}>
      <LoadedView state={own.state} reload={own.reload}>
        {(account) => (
          <form
            className="flex flex-col gap-3"
            onSubmit={(event: FormEvent) => {
              event.preventDefault();
              if (mismatch) return;
              change.run(() => guard(() => settings.changePassword(current, next)), t("me.passwordChanged"), () => {
                setCurrent("");
                setNext("");
                setRepeat("");
                own.set({ ...account, hasPassword: true });
              });
            }}
          >
            {account.hasPassword ? <Field label={t("me.currentPassword")} type="password" value={current} onChange={setCurrent} autoComplete="current-password" required /> : null}
            <Field label={t("me.newPassword")} type="password" value={next} onChange={setNext} autoComplete="new-password" required hint={t("me.newPasswordHint")} />
            <Field
              label={t("me.repeatPassword")}
              type="password"
              value={repeat}
              onChange={setRepeat}
              autoComplete="new-password"
              required
              invalid={mismatch}
              hint={mismatch ? t("me.passwordMismatch") : null}
            />
            <div>
              <Button variant="primary" type="submit" disabled={change.busy || next === "" || mismatch || (account.hasPassword && current === "")}>
                {t("me.changePassword")}
              </Button>
            </div>
            <Outcome error={change.error} done={change.done} />
          </form>
        )}
      </LoadedView>
    </SettingsSection>
  );
}

/**
 * Draws a QR code of a text.
 *
 * @param props - the text and its accessible name
 * @returns the code, or `null` when the text is too long for it
 */
function QrCode({ text, label }: { readonly text: string; readonly label: string }): ReactElement | null {
  const modules = useMemo(() => qrModules(text), [text]);
  if (modules === null) return null;
  const size = modules.length + 8;
  const path = modules.flatMap((row, y) => row.map((dark, x) => (dark ? `M${String(x + 4)} ${String(y + 4)}h1v1h-1z` : ""))).join("");
  return (
    <svg role="img" aria-label={label} viewBox={`0 0 ${String(size)} ${String(size)}`} className="size-44 rounded-[8px] bg-white" shapeRendering="crispEdges">
      <path d={path} fill="#000" />
    </svg>
  );
}

/**
 * Sets up, renews and turns off the authenticator app and its recovery codes.
 *
 * @param props - the section's tools
 * @returns the section
 */
function SecondFactorSection({ settings, guard }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const overview = useLoaded(() => settings.secondFactors());
  const [setup, setSetup] = useState<{ readonly secret: string; readonly uri: string } | null>(null);
  const [code, setCode] = useState("");
  const [codes, setCodes] = useState<readonly string[] | null>(null);
  const [asking, setAsking] = useState<"remove" | "renew" | null>(null);
  const change = useChange();
  return (
    <SettingsSection heading={t("me.secondFactor")} lead={t("me.secondFactorLead")}>
      {codes !== null ? (
        <ShownOnce label={t("me.recoveryCodes")} values={codes} hint={t("me.recoveryCodesHint")} onDone={() => setCodes(null)} />
      ) : null}
      <LoadedView state={overview.state} reload={overview.reload}>
        {(factors) =>
          factors.totpSince === null ? (
            setup === null ? (
              <div className="flex flex-col items-start gap-3">
                <p className="text-post text-pretty">{t("me.totpOff")}</p>
                <Button variant="primary" disabled={change.busy} onClick={() => change.run(() => guard(() => settings.startTotp()), null, setSetup)}>
                  {t("me.totpStart")}
                </Button>
                <Outcome error={change.error} done={null} />
              </div>
            ) : (
              <form
                className="flex flex-col gap-3"
                onSubmit={(event: FormEvent) => {
                  event.preventDefault();
                  change.run(() => guard(() => settings.enableTotp(code.trim())), t("me.totpOn"), (result) => {
                    setCodes(result.codes);
                    setSetup(null);
                    setCode("");
                    overview.reload();
                  });
                }}
              >
                <p className="max-w-[60ch] text-post text-pretty">{t("me.totpScan")}</p>
                <QrCode text={setup.uri} label={t("me.totpQr")} />
                <div className="max-w-[28rem]">
                  <CopyText label={t("me.totpSecret")} value={setup.secret} shown={inFours(setup.secret)} />
                </div>
                <Field label={t("me.totpCode")} value={code} onChange={setCode} autoComplete="one-time-code" inputMode="numeric" required />
                <div className="flex flex-wrap gap-2">
                  <Button variant="primary" type="submit" disabled={change.busy || code.trim() === ""}>
                    {t("me.totpConfirm")}
                  </Button>
                  <Button variant="ghost" onClick={() => setSetup(null)}>
                    {t("settings.cancel")}
                  </Button>
                </div>
                <Outcome error={change.error} done={null} />
              </form>
            )
          ) : (
            <div className="flex flex-col items-start gap-3">
              <p className="text-post text-pretty">{t("me.totpSince", { since: formatMoment(factors.totpSince, i18n.language) })}</p>
              <p className="text-ui text-text-secondary">{t("me.recoveryLeft", { count: factors.recoveryCodesLeft })}</p>
              <div className="flex flex-wrap gap-2">
                <Button onClick={() => setAsking("renew")}>{t("me.recoveryRenew")}</Button>
                <Button variant="danger" onClick={() => setAsking("remove")}>
                  {t("me.totpRemove")}
                </Button>
              </div>
              <Outcome error={change.error} done={change.done} />
            </div>
          )
        }
      </LoadedView>
      {asking === null ? null : (
        <ModalDialog
          title={asking === "remove" ? t("me.totpRemoveTitle") : t("me.recoveryRenewTitle")}
          description={asking === "remove" ? t("me.totpRemoveBody") : t("me.recoveryRenewBody")}
          confirmLabel={asking === "remove" ? t("me.totpRemove") : t("me.recoveryRenew")}
          cancelLabel={t("settings.cancel")}
          destructive={asking === "remove"}
          busy={change.busy}
          onClose={() => setAsking(null)}
          onConfirm={() => {
            const removing = asking === "remove";
            setAsking(null);
            if (removing) {
              change.run(() => guard(() => settings.removeTotp()), t("me.totpRemoved"), () => overview.reload());
            } else {
              change.run(() => guard(() => settings.renewRecoveryCodes()), null, (result) => {
                setCodes(result.codes);
                overview.reload();
              });
            }
          }}
        />
      )}
    </SettingsSection>
  );
}

/**
 * Lists the account's sessions and ends every one but this browser's.
 *
 * @param props - the section's tools
 * @returns the section
 */
function SessionsSection({ settings, guard }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const list = useLoaded(() => settings.sessions());
  const [asking, setAsking] = useState(false);
  const change = useChange();
  return (
    <SettingsSection heading={t("me.sessions")} lead={t("me.sessionsLead")}>
      <LoadedView state={list.state} reload={list.reload}>
        {({ sessions }) => (
          <>
            <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
              {sessions.map((session) => {
                const name = deviceName(session.userAgent, t) ?? (session.current ? t("me.sessionThis") : t("me.sessionOther"));
                return (
                  <li key={session.id} className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 px-3 py-2.5">
                    <span className="flex min-w-0 flex-col">
                      <span className="text-post font-semibold break-words">{name}</span>
                      <span className="text-ui text-text-secondary tabular-nums">
                        {session.current && name !== t("me.sessionThis") ? `${t("me.sessionThis")} · ` : ""}
                        {t("me.sessionTimes", { since: formatMoment(session.createdAt, i18n.language), last: formatMoment(session.lastActiveAt, i18n.language) })}
                      </span>
                    </span>
                    {session.current ? null : (
                      <Button
                        variant="ghost"
                        aria-label={t("me.sessionEndOneLabel", { name })}
                        disabled={change.busy}
                        onClick={() => change.run(() => settings.endSession(session.id), t("me.sessionEndedOne", { name }), () => list.reload())}
                      >
                        {t("me.sessionEndOne")}
                      </Button>
                    )}
                  </li>
                );
              })}
            </ul>
            <div>
              <Button variant="danger" disabled={change.busy || sessions.every((session) => session.current)} onClick={() => setAsking(true)}>
                {t("me.sessionsEnd")}
              </Button>
            </div>
            <Outcome error={change.error} done={change.done} />
          </>
        )}
      </LoadedView>
      {asking ? (
        <ModalDialog
          title={t("me.sessionsEndTitle")}
          description={t("me.sessionsEndBody")}
          confirmLabel={t("me.sessionsEnd")}
          cancelLabel={t("settings.cancel")}
          destructive
          onClose={() => setAsking(false)}
          onConfirm={() => {
            setAsking(false);
            change.run(() => guard(() => settings.endOtherSessions()), t("me.sessionsEnded"), () => list.reload());
          }}
        />
      ) : null}
    </SettingsSection>
  );
}

/**
 * Names a session's browser for its row, such as "Firefox on Linux", from the user agent it was signed in with.
 *
 * @param agent - the session's user agent, or `null`/`undefined` when none was kept
 * @param t - the translation function, for the words between the names
 * @returns the name, or `null` when the agent names neither a known browser nor a known system
 */
export function deviceName(agent: string | null | undefined, t: TFunction): string | null {
  const { browser, system } = deviceOf(agent);
  if (browser !== null && system !== null) return t("me.sessionDevice", { browser, system });
  return browser ?? system;
}

/**
 * Writes a key in groups of four characters, as authenticator apps show it, so it can be typed by hand.
 *
 * @param key - the key without spaces
 * @returns the key with a space after every fourth character
 */
export function inFours(key: string): string {
  return key.replace(/(.{4})(?=.)/gu, "$1 ");
}

/** The lifetimes a new token can get, in days; 0 is never. */
const LIFETIMES = [7, 30, 90, 365, 0] as const;

/** The scopes a token can get, in the words the server takes. */
const SCOPES = ["read", "write"] as const satisfies readonly AgentToken["scope"][];

/** The fields of the token form the server can refuse. */
type TokenField = "name" | "scope" | "lifetime";

/** A refusal of the token form, at one of its fields. */
interface TokenFieldError {
  /** The refused field. */
  readonly field: TokenField;
  /** What to change, in the person's language. */
  readonly message: string;
}

/**
 * Finds the field of the token form a refusal names, with what to change there.
 *
 * The server names the refused field in the problem document's `field` member, and the longest lifetime in
 * `maxLifetimeDays`.
 *
 * @param failure - what the request threw
 * @param t - the translation function
 * @returns the field and the sentence, or `null` when the refusal names no field of the form
 */
export function tokenFieldError(failure: unknown, t: TFunction): TokenFieldError | null {
  if (!(failure instanceof ApiError)) return null;
  const field = failure.properties["field"];
  if (failure.problem === "agent-token-name-taken") return { field: "name", message: t("settings.tokenNameTaken") };
  switch (field) {
    case "name":
      return { field: "name", message: t("me.tokenNameInvalid") };
    case "scope":
      return { field: "scope", message: t("me.tokenScopeInvalid") };
    case "expiresAt":
    case "neverExpires": {
      const days = failure.properties["maxLifetimeDays"];
      return { field: "lifetime", message: typeof days === "number" ? t("me.tokenLifetimeTooLong", { count: days }) : t("me.tokenLifetimeInvalid") };
    }
    default:
      return null;
  }
}

/**
 * Builds the command that connects Claude Code to this server with a token.
 *
 * @param address - the agents' address
 * @param secret - the token
 * @returns the command line
 */
export function claudeCodeCommand(address: string, secret: string): string {
  return `claude mcp add --transport http aether-proposals ${address} --header "Authorization: Bearer ${secret}"`;
}

/**
 * Builds the server entry most MCP clients take in their settings file.
 *
 * @param address - the agents' address
 * @param secret - the token
 * @returns the entry as formatted JSON
 */
export function mcpClientConfig(address: string, secret: string): string {
  return JSON.stringify({ mcpServers: { "aether-proposals": { type: "http", url: address, headers: { Authorization: `Bearer ${secret}` } } } }, null, 2);
}

/**
 * Creates and revokes the tokens that let an agent act for the account, and says where an agent connects.
 *
 * @param props - the section's tools
 * @returns the section
 */
function AgentTokensSection({ settings, guard }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const list = useLoaded(() => settings.agentTokens());
  const instance = useLoaded(() => settings.instance());
  const [name, setName] = useState("");
  const [scope, setScope] = useState<AgentToken["scope"]>("read");
  const [days, setDays] = useState<number>(30);
  const [secret, setSecret] = useState<string | null>(null);
  const [revoking, setRevoking] = useState<AgentToken | null>(null);
  const [fieldError, setFieldError] = useState<TokenFieldError | null>(null);
  const change = useChange();
  const scopeLegend = useId();
  const info = instance.state.status === "ready" ? instance.state.value : null;
  const address = info?.agentAddress ?? `${window.location.origin}/mcp`;
  const longest = info?.agentTokenMaxLifetimeDays;
  const lifetimes = LIFETIMES.filter((value) => longest === undefined || (value === 0 ? longest === null : longest === null || value <= longest));
  const offered = longest !== undefined && longest !== null && !lifetimes.includes(longest as (typeof LIFETIMES)[number]) ? [...lifetimes, longest] : lifetimes;
  const chosen = offered.includes(days) ? days : (offered.filter((value) => value !== 0).at(-1) ?? days);
  const formError = change.error !== null && fieldError === null ? change.error : null;
  return (
    <SettingsSection heading={t("me.agentTokens")} lead={t("me.agentTokensLead")}>
      {secret === null ? null : (
        <div className="flex flex-col gap-4">
          <ShownOnce label={t("me.tokenSecret")} values={[secret]} hint={t("me.tokenSecretHint")} onDone={() => setSecret(null)} />
          <SettingsGroup heading={t("me.agentSetUp")}>
            <CopyText label={t("me.agentClaudeCode")} value={claudeCodeCommand(address, secret)} />
            <CopyText label={t("me.agentOtherClients")} value={mcpClientConfig(address, secret)} hint={t("me.agentOtherClientsHint")} />
          </SettingsGroup>
        </div>
      )}
      <SettingsGroup heading={t("me.agentAddressHeading")}>
        <CopyText label={t("me.agentAddress")} value={address} hint={t("me.agentAddressHint")} />
      </SettingsGroup>
      <SettingsGroup heading={t("me.tokenNew")}>
        <form
          className="flex flex-col gap-3"
          noValidate
          onSubmit={(event: FormEvent) => {
            event.preventDefault();
            setFieldError(null);
            const expiresAt = chosen === 0 ? null : new Date(Date.now() + chosen * 86_400_000).toISOString();
            change.run(
              () =>
                guard(() => settings.createAgentToken({ name: name.trim(), scope, expiresAt, neverExpires: chosen === 0 })).catch((failure: unknown) => {
                  setFieldError(tokenFieldError(failure, t));
                  throw failure;
                }),
              null,
              (created) => {
                setSecret(created.secret);
                setName("");
                list.reload();
              },
            );
          }}
        >
          <Field
            label={t("me.tokenName")}
            value={name}
            onChange={setName}
            required
            invalid={fieldError?.field === "name"}
            hint={fieldError?.field === "name" ? fieldError.message : t("me.tokenNameHint")}
          />
          <fieldset role="radiogroup" aria-labelledby={scopeLegend}
            aria-invalid={fieldError?.field === "scope"}
            aria-describedby={fieldError?.field === "scope" ? `${scopeLegend}-error` : undefined} className="flex flex-col gap-1.5">
            <legend id={scopeLegend} className="text-ui font-semibold">
              {t("me.tokenScope")}
            </legend>
            {SCOPES.map((value) => (
              <label key={value} className="flex items-start gap-2 text-post">
                <input type="radio" name="scope" className="mt-1.5" checked={scope === value} onChange={() => setScope(value)} />
                <span>{value === "read" ? t("me.tokenRead") : t("me.tokenWrite")}</span>
              </label>
            ))}
            {fieldError?.field === "scope" ? (
              <span id={`${scopeLegend}-error`} className="text-caption text-state-objection-text">
                {fieldError.message}
              </span>
            ) : null}
          </fieldset>
          <div className="flex max-w-[28rem] flex-col gap-1.5">
            <label htmlFor={`${scopeLegend}-lifetime`} className="text-ui font-semibold">
              {t("me.tokenLifetime")}
            </label>
            <select
              id={`${scopeLegend}-lifetime`}
              className={FIELD}
              value={chosen}
              aria-invalid={fieldError?.field === "lifetime"}
              aria-describedby={fieldError?.field === "lifetime" ? `${scopeLegend}-lifetime-error` : undefined}
              onChange={(event) => setDays(Number(event.target.value))}
            >
              {offered.map((value) => (
                <option key={value} value={value}>
                  {value === 0 ? t("me.tokenNever") : t("me.tokenDays", { count: value })}
                </option>
              ))}
            </select>
            {fieldError?.field === "lifetime" ? (
              <span id={`${scopeLegend}-lifetime-error`} className="text-caption text-state-objection-text">
                {fieldError.message}
              </span>
            ) : null}
          </div>
          <div>
            <Button variant="primary" type="submit" disabled={change.busy || name.trim() === ""}>
              {t("me.tokenCreate")}
            </Button>
          </div>
          <Outcome error={formError} done={change.done} />
        </form>
      </SettingsGroup>
      <SettingsGroup heading={t("me.tokenList")}>
        <LoadedView state={list.state} reload={list.reload}>
          {(tokens) =>
            tokens.length === 0 ? (
              <p className="text-post text-text-secondary">{t("me.tokenNone")}</p>
            ) : (
              <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
                {tokens.map((token) => (
                  <li key={token.id} className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 px-3 py-2.5">
                    <span className="flex min-w-0 flex-col">
                      <span className="text-post font-semibold break-words">
                        {token.name} <span className="font-mono text-caption text-text-secondary">{token.hint}…</span>
                      </span>
                      <span className="text-caption text-text-secondary">
                        {[
                          token.scope === "read" ? t("me.tokenReadShort") : t("me.tokenWriteShort"),
                          token.revokedAt !== null
                            ? t("me.tokenRevoked")
                            : !token.live
                              ? t("me.tokenExpired")
                              : token.expiresAt === null
                                ? t("me.tokenNoEnd")
                                : t("me.tokenUntil", { until: formatMoment(token.expiresAt, i18n.language) }),
                          token.lastUsedAt === null ? t("me.tokenUnused") : t("me.tokenUsed", { at: formatMoment(token.lastUsedAt, i18n.language) }),
                        ].join(" · ")}
                      </span>
                    </span>
                    {token.live ? (
                      <Button variant="danger" onClick={() => setRevoking(token)}>
                        {t("me.tokenRevoke")}
                      </Button>
                    ) : null}
                  </li>
                ))}
              </ul>
            )
          }
        </LoadedView>
      </SettingsGroup>
      {revoking === null ? null : (
        <ModalDialog
          title={t("me.tokenRevokeTitle", { name: revoking.name })}
          description={t("me.tokenRevokeBody")}
          confirmLabel={t("me.tokenRevoke")}
          cancelLabel={t("settings.cancel")}
          destructive
          onClose={() => setRevoking(null)}
          onConfirm={() => {
            const id = revoking.id;
            setRevoking(null);
            change.run(() => settings.revokeAgentToken(id), t("me.tokenRevokedDone"), () => list.reload());
          }}
        />
      )}
    </SettingsSection>
  );
}

/**
 * Chooses how notifications arrive, lists the watches and mutes, and manages the Atom feed key.
 *
 * @param props - the section's tools
 * @returns the section
 */
function NotificationsSection({ settings, account }: SectionProps): ReactElement {
  const { t } = useTranslation();
  const instance = useLoaded(() => settings.instance());
  const noMail = instance.state.status === "ready" && instance.state.value.mailAvailable === false;
  const current = useLoaded(() => settings.notificationSettings());
  const watches = useLoaded(() => settings.subscriptions());
  const feed = useLoaded(() =>
    settings.feedKey().then((key) => {
      checkFeed(account.id, key);
      return key;
    }),
  );
  const remembered = useRememberedFeed(account.id);
  const [draft, setDraft] = useState<NotificationSettings | null>(null);
  const [asking, setAsking] = useState<"renew" | "revoke" | null>(null);
  const save = useChange();
  const change = useChange();
  const remember = (made: NewFeedKey) =>
    rememberFeed(account.id, { projects: made.projects, proposals: made.proposals, createdAt: made.createdAt ?? null });
  return (
    <SettingsSection heading={t("me.notifications")} lead={t("me.notificationsLead")}>
      <SettingsGroup heading={t("me.mail")} hint={noMail ? t("me.mailNoMail") : null}>
        <LoadedView state={current.state} reload={current.reload}>
          {(saved) => {
            const shown = draft ?? saved;
            return (
              <form
                className="flex flex-col gap-3"
                onSubmit={(event: FormEvent) => {
                  event.preventDefault();
                  save.run(() => settings.changeNotificationSettings(shown), t("me.saved"), (now) => {
                    current.set(now);
                    setDraft(null);
                  });
                }}
              >
                <fieldset className="flex flex-col gap-1.5">
                  <legend className="text-ui font-semibold">{t("me.mailWhen")}</legend>
                  {(["immediate", "daily", "off"] as const).map((value) => (
                    <label key={value} className="flex items-start gap-2 text-post">
                      <input type="radio" name="email" className="mt-1.5" checked={shown.email === value} onChange={() => setDraft({ ...shown, email: value })} />
                      <span>{t(`me.mail_${value}`)}</span>
                    </label>
                  ))}
                </fieldset>
                <label className="flex items-start gap-2 text-post">
                  <input
                    type="checkbox"
                    className="mt-1.5"
                    checked={shown.importantImmediately}
                    disabled={shown.email !== "daily"}
                    onChange={(event) => setDraft({ ...shown, importantImmediately: event.target.checked })}
                  />
                  <span>{t("me.importantImmediately")}</span>
                </label>
                <div>
                  <Button variant="primary" type="submit" disabled={save.busy || draft === null}>
                    {t("me.saveNotifications")}
                  </Button>
                </div>
                <Outcome error={save.error} done={save.done} />
              </form>
            );
          }}
        </LoadedView>
      </SettingsGroup>
      <SettingsGroup heading={t("me.watches")} hint={t("me.watchesHint")}>
        <LoadedView state={watches.state} reload={watches.reload}>
          {(list) =>
            list.length === 0 ? (
              <p className="text-post text-text-secondary">{t("me.watchesNone")}</p>
            ) : (
              <WatchList watches={list} busy={change.busy} onEnd={(watch) => change.run(() => settings.unwatch(watch), null, () => watches.reload())} />
            )
          }
        </LoadedView>
      </SettingsGroup>
      <SettingsGroup heading={t("me.feed")} hint={t("me.feedHint")}>
        <LoadedView state={feed.state} reload={feed.reload}>
          {(key) => (
            <div className="flex flex-col gap-3">
              {key.active && remembered !== null ? <FeedAddresses settings={settings} feed={remembered} /> : null}
              {key.active && remembered === null ? <p className="text-post text-text-secondary text-pretty">{t("me.feedElsewhere")}</p> : null}
            <div className="flex flex-wrap gap-2">
              <Button onClick={() => (key.active ? setAsking("renew") : change.run(() => settings.newFeedKey(), null, (made) => {
                remember(made);
                feed.reload();
              }))}>
                {key.active ? t("me.feedRenew") : t("me.feedCreate")}
              </Button>
              {key.active ? (
                <Button variant="danger" onClick={() => setAsking("revoke")}>
                  {t("me.feedRevoke")}
                </Button>
              ) : null}
            </div>
            </div>
          )}
        </LoadedView>
        <Outcome error={change.error} done={change.done} />
      </SettingsGroup>
      {asking === null ? null : (
        <ModalDialog
          title={asking === "renew" ? t("me.feedRenewTitle") : t("me.feedRevokeTitle")}
          description={t("me.feedStopsBody")}
          confirmLabel={asking === "renew" ? t("me.feedRenew") : t("me.feedRevoke")}
          cancelLabel={t("settings.cancel")}
          destructive
          onClose={() => setAsking(null)}
          onConfirm={() => {
            const renewing = asking === "renew";
            setAsking(null);
            if (renewing) {
              change.run(() => settings.newFeedKey(), null, (made) => {
                remember(made);
                feed.reload();
              });
            } else {
              change.run(() => settings.revokeFeedKey(), t("me.feedRevoked"), () => {
                forgetFeed(account.id);
                feed.reload();
              });
            }
          }}
        />
      )}
    </SettingsSection>
  );
}

/**
 * Lists the projects the person can read, each with the ready address of its private feed and a button that copies
 * it, so nobody has to fill a key or a project into an address pattern.
 *
 * @param props - the settings calls and the remembered addresses
 * @returns the list
 */
function FeedAddresses({ settings, feed }: { readonly settings: SettingsApi; readonly feed: RememberedFeed }): ReactElement {
  const { t } = useTranslation();
  const projects = useLoaded(() => settings.readableProjects());
  return (
    <div className="flex flex-col gap-3">
      <p className="text-post text-text-secondary text-pretty">{t("me.feedAddressesHint")}</p>
      <LoadedView state={projects.state} reload={projects.reload}>
        {(list) =>
          list.length === 0 ? (
            <p className="text-post text-text-secondary">{t("me.feedNoProjects")}</p>
          ) : (
            <ul aria-label={t("me.feedAddresses")} className="flex flex-col gap-3">
              {list.map((project) => (
                <li key={project.key}>
                  <CopyText label={project.name} value={feedAddressOf(feed, project.key)} />
                </li>
              ))}
            </ul>
          )
        }
      </LoadedView>
    </div>
  );
}
