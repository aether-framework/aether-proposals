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
 * The ways to a new account: registering with a mail that confirms the address, confirming it from the mailed link,
 * and accepting an invitation with the invited address already filled in.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useState, type FormEvent, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { ApiError } from "@/api/client.ts";
import { problemField, problemText } from "@/api/problem-text.ts";
import type { Account } from "@/api/types.ts";
import { navigate } from "@/app/router.tsx";
import { DEFAULT_RULES, type AccountRules, type Invited, type NewAccountForm, type SignInOption } from "@/entry/entry-api.ts";
import { Field, FormError, PasswordField, UsernameField, entryMessage, isUsernameRefusal, linkTroubleOf, usernameRulesOf, type LinkTrouble } from "@/entry/entry-ui.tsx";
import { CheckMail, EntryFrame, useLinkToken, useRegistrationStatus, type EntryPageProps } from "@/pages/entry/entry-page.tsx";
import { LinkProblem } from "@/pages/entry/link-problem.tsx";
import { Button } from "@/ui/button.tsx";

/** The fields of a new account that may be refused one by one. */
interface FieldErrors {
  /** What is wrong with the username. */
  readonly username?: string;
  /** What is wrong with the password. */
  readonly password?: string;
}

/**
 * Reads the fields of a new account from a submitted form.
 *
 * @param form - the form's data
 * @returns the username, display name and password
 */
function accountOf(form: FormData): NewAccountForm {
  return {
    username: String(form.get("username") ?? ""),
    displayName: String(form.get("displayName") ?? ""),
    password: String(form.get("password") ?? ""),
  };
}

/**
 * Splits a refusal of a new account into the field it is about, if any, and the line for the whole form.
 *
 * @param error - what the client threw
 * @param t - the translation function
 * @param rules - the server's rules, for a refused username
 * @returns the field errors and the form's line
 */
function refusalOf(error: unknown, t: ReturnType<typeof useTranslation>["t"], rules: AccountRules): { readonly fields: FieldErrors; readonly form: string | null } {
  if (error instanceof ApiError && error.problem === "username-taken") return { fields: { username: t("entry.usernameTaken") }, form: null };
  if (isUsernameRefusal(error)) return { fields: { username: usernameRulesOf(rules, t) }, form: null };
  if (error instanceof ApiError && error.kind === "invalid" && problemField(error) === "password") {
    return { fields: { password: problemText(error, t) ?? t("entry.invalid") }, form: null };
  }
  return { fields: {}, form: entryMessage(error, t) };
}

/**
 * The fields of a new account: the name others see, the username with its rules, and the password with its rules,
 * each refusal next to its field.
 *
 * @param props - the rules and the refusals
 * @returns the fields
 */
function NewAccountFields({ rules, errors }: { readonly rules: AccountRules; readonly errors: FieldErrors }): ReactElement {
  const { t } = useTranslation();
  return (
    <>
      <Field label={t("entry.displayName")} name="displayName" autoComplete="name" maxLength={100} hint={t("entry.displayNameHint")} />
      <UsernameField label={t("entry.username")} name="username" required rules={rules} error={errors.username ?? null} />
      <PasswordField label={t("entry.password")} name="password" required autoComplete="new-password" rules={rules} error={errors.password ?? null} />
    </>
  );
}

/**
 * The registration: the instance's mode decides whether there is a form, a note that accounts come by invitation, or
 * a note that registration is closed. A sent form turns into the "check your mail" state.
 *
 * @param props - the client and the bar's end
 * @returns the page
 */
export function RegisterPage({ api, end }: EntryPageProps): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const status = useRegistrationStatus(api);
  const [closed, setClosed] = useState(false);
  const [working, setWorking] = useState(false);
  const [sentTo, setSentTo] = useState<string | null>(null);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [error, setError] = useState<string | null>(null);
  const mode = closed ? "CLOSED" : status?.mode;

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const email = String(form.get("email") ?? "");
    setWorking(true);
    setErrors({});
    setError(null);
    api.entry.register(email, accountOf(form)).then(
      () => {
        setWorking(false);
        setSentTo(email.trim());
      },
      (failure: unknown) => {
        setWorking(false);
        if (failure instanceof ApiError && failure.problem === "registration-closed") {
          setClosed(true);
          return;
        }
        const refusal = refusalOf(failure, t, status?.rules ?? DEFAULT_RULES);
        setErrors(refusal.fields);
        setError(refusal.form);
      },
    );
  };

  const title = sentTo === null ? t("register.title") : t("register.checkTitle");
  return (
    <EntryFrame title={title} lead={sentTo === null && mode === "OPEN" ? t("register.lead") : undefined} end={end}>
      {status === null ? (
        <p className="mt-5 text-post text-text-secondary">{t("entry.loading")}</p>
      ) : sentTo !== null ? (
        <CheckMail email={sentTo} note={t("register.checkNote")} onAgain={() => setSentTo(null)} />
      ) : mode === "CLOSED" ? (
        <p className="mt-5 text-post text-pretty">{t("register.closed")}</p>
      ) : mode === "INVITATION" ? (
        <p className="mt-5 text-post text-pretty">{t("register.byInvitation")}</p>
      ) : !status.mailAvailable ? (
        <p className="mt-5 text-post text-pretty">{t("entry.mailUnavailable")}</p>
      ) : (
        <form onSubmit={submit} className="mt-5 flex flex-col gap-4" aria-describedby={error === null ? undefined : `${ids}-error`}>
          <Field label={t("entry.email")} name="email" type="email" required autoComplete="email" spellCheck={false} />
          <NewAccountFields rules={status.rules} errors={errors} />
          <FormError id={`${ids}-error`} text={error} />
          <Button variant="primary" type="submit" disabled={working} className="h-10 w-full">
            {working ? t("register.working") : t("register.submit")}
          </Button>
        </form>
      )}
    </EntryFrame>
  );
}

/**
 * Lands a new account: tells the application about the session and goes to the start page, or to the project an
 * invitation brought the person into.
 *
 * @param account - the new account
 * @param onSession - reports the session
 * @param to - the page to land on; the start page unless an invitation named a project
 */
function welcome(account: Account, onSession: EntryPageProps["onSession"], to = "/"): void {
  onSession({ status: "signed-in", account });
  navigate(to);
}

/**
 * Names who invites whom to what, as the heading of the invitation page: the inviter, the server and the project,
 * each left out when the invitation does not know it.
 *
 * @example
 * ```ts
 * invitationTitle({ email: "lea@example.org", expiresAt: "…", invitedBy: "Dana Weber", server: "Splat Studio",
 *   project: { key: "glazz", name: "Glazz2D", role: "member" } }, t);
 * // "Dana Weber invites you to Splat Studio (Glazz2D)"
 * ```
 *
 * @param invited - what the link invites to, or null while it loads
 * @param t - the translation function
 * @returns the heading
 */
export function invitationTitle(invited: Invited | null, t: TFunction): string {
  if (invited === null) return t("invitation.title");
  // A server older than these fields leaves them out; that reads as not known.
  const server = invited.server ?? null;
  const project = invited.project?.name ?? null;
  const by = invited.invitedBy ?? null;
  const where = server !== null && project !== null ? t("invitation.serverAndProject", { server, project }) : (server ?? project);
  if (by === null) return where === null ? t("invitation.title") : t("invitation.invitedTo", { where });
  return where === null ? t("invitation.invites", { name: by }) : t("invitation.invitesTo", { name: by, where });
}

/**
 * The confirmation of a registration from its mailed link: the password chosen at the registration proves the same
 * person opened it. When the username was taken meanwhile, the page asks for another one and sends again.
 *
 * @param props - the client, the session report and the bar's end
 * @returns the page
 */
export function ConfirmRegistrationPage({ api, onSession, end }: EntryPageProps): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const token = useLinkToken();
  const status = useRegistrationStatus(api);
  const rules = status?.rules ?? DEFAULT_RULES;
  const [trouble, setTrouble] = useState<LinkTrouble | null>(null);
  const [needsUsername, setNeedsUsername] = useState(false);
  const [working, setWorking] = useState(false);
  const [passwordError, setPasswordError] = useState<string | null>(null);
  const [usernameError, setUsernameError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (token === null) return;
    const form = new FormData(event.currentTarget);
    const username = needsUsername ? String(form.get("username") ?? "") : undefined;
    setWorking(true);
    setPasswordError(null);
    setUsernameError(null);
    setError(null);
    api.entry.confirmRegistration(token, String(form.get("password") ?? ""), username).then(
      (account) => welcome(account, onSession),
      (failure: unknown) => {
        setWorking(false);
        const link = linkTroubleOf(failure);
        if (link !== null) {
          setTrouble(link);
        } else if (failure instanceof ApiError && failure.problem === "wrong-password") {
          setPasswordError(t("confirm.wrongPassword"));
        } else if (failure instanceof ApiError && failure.problem === "username-taken") {
          setNeedsUsername(true);
          setUsernameError(t("confirm.usernameTaken"));
        } else if (failure instanceof ApiError && failure.problem === "email-taken") {
          setError(t("confirm.emailTaken"));
        } else if (needsUsername && isUsernameRefusal(failure)) {
          setUsernameError(usernameRulesOf(rules, t));
        } else if (failure instanceof ApiError && failure.kind === "invalid" && needsUsername) {
          setUsernameError(problemText(failure, t) ?? t("entry.invalid"));
        } else {
          setError(entryMessage(failure, t));
        }
      },
    );
  };

  const problem = token === null ? "missing" : trouble;
  return (
    <EntryFrame title={t("confirm.title")} lead={problem === null ? t("confirm.lead") : undefined} end={end}>
      {problem !== null ? (
        <LinkProblem trouble={problem} flow="confirm" />
      ) : (
        <form onSubmit={submit} className="mt-5 flex flex-col gap-4" aria-describedby={error === null ? undefined : `${ids}-error`}>
          {needsUsername ? (
            <UsernameField label={t("confirm.newUsername")} name="username" required rules={rules} error={usernameError} />
          ) : null}
          <PasswordField label={t("confirm.password")} name="password" required autoComplete="current-password" error={passwordError} />
          <FormError id={`${ids}-error`} text={error} />
          <Button variant="primary" type="submit" disabled={working} className="h-10 w-full">
            {working ? t("confirm.working") : t("confirm.submit")}
          </Button>
        </form>
      )}
    </EntryFrame>
  );
}

/**
 * The acceptance of an invitation from its mailed link: the invited address stands filled in and fixed, the person
 * picks a username, a name and a password, or takes the account from an external provider instead.
 *
 * @param props - the client, the session report and the bar's end
 * @returns the page
 */
export function AcceptInvitationPage({ api, onSession, end }: EntryPageProps): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const token = useLinkToken();
  const status = useRegistrationStatus(api);
  const [invited, setInvited] = useState<Invited | null>(null);
  const [providers, setProviders] = useState<readonly SignInOption[]>([]);
  const [trouble, setTrouble] = useState<LinkTrouble | null>(null);
  const [working, setWorking] = useState<string | null>(null);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (token === null) return;
    let live = true;
    api.entry.invitation(token).then(
      (found) => {
        if (live) setInvited(found);
      },
      (failure: unknown) => {
        if (!live) return;
        const link = linkTroubleOf(failure);
        if (link === null) setError(entryMessage(failure, t));
        else setTrouble(link);
      },
    );
    api.entry.providers().then(
      (found) => {
        if (live) setProviders(found);
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, token, t]);

  const fail = (failure: unknown) => {
    setWorking(null);
    const link = linkTroubleOf(failure);
    if (link !== null) {
      setTrouble(link);
      return;
    }
    const refusal = refusalOf(failure, t, status?.rules ?? DEFAULT_RULES);
    setErrors(refusal.fields);
    setError(refusal.form);
  };

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (token === null) return;
    setWorking("form");
    setErrors({});
    setError(null);
    // Whoever accepts an invitation into a project lands in it; the account is a member of it by now.
    const to = invited?.project == null ? "/" : `/p/${encodeURIComponent(invited.project.key)}`;
    api.entry.acceptInvitation(token, accountOf(new FormData(event.currentTarget))).then((account) => welcome(account, onSession, to), fail);
  };

  const leave = (option: SignInOption) => {
    if (token === null) return;
    setWorking(option.key);
    setError(null);
    api.entry.startProviderInvitation(option.key, token).then((location) => {
      // The provider is another site; the browser comes back through the server, which accepts the invitation.
      window.location.assign(location);
    }, fail);
  };

  const problem = token === null ? "missing" : trouble;
  return (
    <EntryFrame
      title={problem === null ? invitationTitle(invited, t) : t("invitation.title")}
      lead={problem === null ? (invited?.project == null ? t("invitation.lead") : t(`invitation.leadInto_${invited.project.role}`, { project: invited.project.name })) : undefined}
      end={end}
    >
      {problem !== null ? (
        <LinkProblem trouble={problem} flow="invitation" />
      ) : invited === null ? (
        error === null ? (
          <p className="mt-5 text-post text-text-secondary">{t("entry.loading")}</p>
        ) : (
          <FormError id={`${ids}-error`} text={error} />
        )
      ) : (
        <>
          <form onSubmit={submit} className="mt-5 flex flex-col gap-4" aria-describedby={error === null ? undefined : `${ids}-error`}>
            <Field label={t("entry.email")} name="email" type="email" value={invited.email} readOnly autoComplete="email" hint={t("invitation.emailFixed")} />
            <NewAccountFields rules={status?.rules ?? DEFAULT_RULES} errors={errors} />
            <FormError id={`${ids}-error`} text={error} />
            <Button variant="primary" type="submit" disabled={working !== null} className="h-10 w-full">
              {working === "form" ? t("register.working") : t("invitation.submit")}
            </Button>
          </form>
          {providers.length === 0 ? null : (
            <div className="mt-5">
              <p className="flex items-center gap-3 text-caption text-text-secondary before:h-px before:flex-1 before:bg-border after:h-px after:flex-1 after:bg-border">
                {t("signIn.or")}
              </p>
              <ul className="mt-4 flex flex-col gap-2">
                {providers.map((option) => (
                  <li key={option.key}>
                    <Button type="button" onClick={() => leave(option)} disabled={working !== null} className="h-10 w-full">
                      {working === option.key
                        ? t("signIn.leaving", { provider: option.label })
                        : t("invitation.withProvider", {
                            provider: option.label,
                          })}
                    </Button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </>
      )}
    </EntryFrame>
  );
}
