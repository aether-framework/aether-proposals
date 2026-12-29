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
 * The sign-in: the password or an external provider first, then, for an account that has one, the code from an
 * authenticator app or a recovery code. Around it the ways in for somebody without a password at hand: resetting it,
 * creating an account where the instance allows it, and what the server said when a provider sign-in came back
 * refused.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import type { TFunction } from "i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { settingsOf } from "@/api/settings.ts";
import type { Account, Session, SignInStep } from "@/api/types.ts";
import { Link, navigate } from "@/app/router.tsx";
import type { RegistrationStatus, SignInOption } from "@/entry/entry-api.ts";
import { Field, FormError, PasswordField } from "@/entry/entry-ui.tsx";
import { Button } from "@/ui/button.tsx";
import { DisplayMenu } from "@/ui/display-choices.tsx";
import { FIELD, PlainPage, TEXT_LINK } from "@/ui/plain-page.tsx";

/** What {@link SignInPage} needs. */
export interface SignInPageProps {
  /** The client the page signs in with. */
  readonly api: ApiClient;
  /** The session as the application knows it, or `null` while it is still being read. */
  readonly session: Session | null;
  /** Where to go once signed in; the start page when `null`. */
  readonly next: string | null;
  /** The key of the external provider the server sent the browser back from, if any. */
  readonly provider?: string;
  /** Why the server refused the provider sign-in, as it names the reason, if it did. */
  readonly problem?: string;
  /**
   * Tells the application the session changed.
   *
   * @param session - the new session
   */
  readonly onSession: (session: Session) => void;
}

/**
 * Says in words why a sign-in step failed.
 *
 * @param error - what the client threw
 * @param t - the translation function
 * @returns the message, and whether the person must start again with the password
 */
function messageOf(error: unknown, t: TFunction): { readonly text: string; readonly restart: boolean } {
  if (!(error instanceof ApiError)) return { text: t("signIn.failed"), restart: false };
  if (error.kind === "too-many") return { text: t("signIn.tooMany", { seconds: error.retryAfter ?? 60 }), restart: false };
  if (error.problem === "passkeys-unavailable") return { text: t("signIn.passkeyOnly"), restart: false };
  if (error.status === 410 || error.problem === "sign-in-expired") return { text: t("signIn.expired"), restart: true };
  return { text: t("signIn.failed"), restart: false };
}

/**
 * The sign-in page. A person who is signed in already is offered to go on; one who is in the middle of a sign-in
 * (after a reload, say) continues with the second step.
 *
 * @example
 * ```tsx
 * <SignInPage api={api} session={session} next="/p/xini/4" onSession={setSession} />
 * ```
 *
 * @param props - the client, the session, where to go afterwards and how to report a change
 * @returns the page
 */
export function SignInPage({ api, session, next, provider, problem, onSession }: SignInPageProps): ReactElement {
  const { t } = useTranslation();
  const target = next ?? "/";
  const [providers, setProviders] = useState<readonly SignInOption[]>([]);
  const [registration, setRegistration] = useState<RegistrationStatus | null>(null);
  const [showDemo, setShowDemo] = useState(false);
  useEffect(() => {
    let live = true;
    // The demo proposal is offered only where an administrator turned it on.
    settingsOf(api)
      .instance()
      .then(
        (instance) => {
          if (live) setShowDemo(instance.showDemo === true);
        },
        () => undefined,
      );
    // Both are optional extras of the page: without an answer the password form alone stays, which always works.
    api.entry.providers().then(
      (found) => {
        if (live) setProviders(found);
      },
      () => undefined,
    );
    api.entry.registrationStatus().then(
      (found) => {
        if (live) setRegistration(found);
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api]);
  const providerLabel = providers.find((option) => option.key === provider)?.label ?? provider ?? "";
  const done = (account: Account) => {
    onSession({ status: "signed-in", account });
    navigate(target, { replace: true });
  };
  return (
    <PlainPage title={t("signIn.pageTitle")} width="narrow" end={<DisplayMenu />}>
      <div className="glass-pane-strong rounded-[20px] px-6 pt-7 pb-8 sm:px-8">
        <h1 className="text-section font-semibold text-balance">
          {session?.status === "second-step" ? t("signIn.secondTitle") : t("signIn.title")}
        </h1>
        {session === null ? null : session.status === "signed-in" ? (
          <div className="mt-4 flex flex-col items-start gap-4">
            <p className="text-post text-text-secondary">{t("signIn.signedIn", { name: session.account.displayName })}</p>
            <Button variant="primary" onClick={() => navigate(target, { replace: true })}>
              {t("signIn.continue")}
            </Button>
          </div>
        ) : session.status === "second-step" ? (
          <SecondStep api={api} step={session.step} onDone={done} onRestart={() => onSession({ status: "signed-out" })} />
        ) : (
          <PasswordStep
            api={api}
            providers={providers}
            refusal={problem === undefined ? null : providerProblemText(problem, providerLabel, t)}
            onSession={(changed) => {
              if (changed.status === "signed-in") done(changed.account);
              else onSession(changed);
            }}
          />
        )}
      </div>
      {session === null || session.status === "signed-out" ? <RegistrationNote status={registration} /> : null}
      {showDemo ? (
        <p className="mt-3 text-center">
          <Link to="/demo" className={TEXT_LINK}>
            {t("signIn.demo")}
          </Link>
        </p>
      ) : null}
    </PlainPage>
  );
}

/**
 * Says in words why the server refused a sign-in through an external provider, from the reason it put in the address.
 *
 * @param problem - the reason's name
 * @param provider - the provider's label
 * @param t - the translation function
 * @returns the message
 */
export function providerProblemText(problem: string, provider: string, t: TFunction): string {
  const known = ["unknown", "link-existing", "disabled", "taken", "already", "failed", "canceled", "expired", "provider-off", "invitation", "passkeys-unavailable"];
  return known.includes(problem) ? t(`providerProblem.${problem}`, { provider }) : t("providerProblem.failed", { provider });
}

/**
 * Says under the card how a person without an account gets one: a link to create one while registration is open, a
 * note that it is by invitation, or nothing while it is closed or unknown.
 *
 * @param props - the registration status, or `null` while it is unread
 * @returns the note, or nothing
 */
function RegistrationNote({ status }: { readonly status: RegistrationStatus | null }): ReactElement | null {
  const { t } = useTranslation();
  if (status === null || status.mode === "CLOSED") return null;
  if (status.mode === "INVITATION") return <p className="mt-5 text-center text-ui text-text-secondary">{t("signIn.byInvitation")}</p>;
  return (
    <p className="mt-5 text-center text-ui text-text-secondary">
      {t("signIn.noAccount")}{" "}
      <Link to="/register" className={TEXT_LINK}>
        {t("signIn.createAccount")}
      </Link>
    </p>
  );
}

/**
 * The first step: login and password, and a button for each external provider, which leaves for the provider and
 * comes back through the server.
 *
 * @param props - the client, the providers, the refusal of a provider sign-in, and how to report the session the
 * step led to
 * @returns the form
 */
function PasswordStep({
  api,
  providers,
  refusal,
  onSession,
}: {
  readonly api: ApiClient;
  readonly providers: readonly SignInOption[];
  readonly refusal: string | null;
  readonly onSession: (session: Session) => void;
}): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const [working, setWorking] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(refusal);
  const [wrong, setWrong] = useState(false);

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setWorking("password");
    setError(null);
    api.signIn(String(form.get("login") ?? ""), String(form.get("password") ?? "")).then(
      (session) => {
        setWorking(null);
        onSession(session);
      },
      (failure: unknown) => {
        setWorking(null);
        const unauthorized = failure instanceof ApiError && failure.kind === "unauthorized";
        setWrong(unauthorized);
        setError(unauthorized ? t("signIn.wrong") : messageOf(failure, t).text);
      },
    );
  };

  const leave = (option: SignInOption) => {
    setWorking(option.key);
    setError(null);
    api.entry.startProvider(option.key).then(
      (location) => {
        // The provider is another site; the browser goes there and comes back through the server's callback.
        window.location.assign(location);
      },
      (failure: unknown) => {
        setWorking(null);
        setError(failure instanceof ApiError && failure.kind === "conflict" ? t("providerProblem.provider-off", { provider: option.label }) : messageOf(failure, t).text);
      },
    );
  };

  const errorId = `${ids}-error`;
  return (
    <>
      <form onSubmit={submit} className="mt-5 flex flex-col gap-4" aria-describedby={error !== null ? errorId : undefined}>
        <Field
          label={t("signIn.login")}
          name="login"
          required
          autoComplete="username"
          autoCapitalize="none"
          spellCheck={false}
          aria-invalid={wrong}
          aria-describedby={wrong ? errorId : undefined}
        />
        <PasswordField
          label={t("signIn.password")}
          name="password"
          required
          autoComplete="current-password"
          aria-invalid={wrong}
          aria-describedby={wrong ? errorId : undefined}
          aside={
            <Link to="/forgot-password" className="rounded-[4px] text-caption font-semibold text-accent-text underline-offset-[3px] hover:underline">
              {t("signIn.forgot")}
            </Link>
          }
        />
        <FormError id={errorId} text={error} />
        <Button variant="primary" type="submit" disabled={working !== null} className="h-10 w-full">
          {working === "password" ? t("signIn.working") : t("signIn.submit")}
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
                  {working === option.key ? t("signIn.leaving", { provider: option.label }) : t("signIn.withProvider", { provider: option.label })}
                </Button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </>
  );
}

/**
 * The second step: the code from the authenticator app, or a recovery code instead.
 *
 * @param props - the client, the waiting step, and what to do when it succeeds or must start over
 * @returns the form
 */
function SecondStep({
  api,
  step,
  onDone,
  onRestart,
}: {
  readonly api: ApiClient;
  readonly step: SignInStep;
  readonly onDone: (account: Account) => void;
  readonly onRestart: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  // Recovery codes come with an authenticator app, so the way out is offered even when the step names only the app.
  const offered: readonly ("totp" | "recovery-code")[] = step.methods.includes("totp")
    ? ["totp", "recovery-code"]
    : step.methods.includes("recovery-code")
      ? ["recovery-code"]
      : [];
  const [method, setMethod] = useState<"totp" | "recovery-code">(offered[0] ?? "recovery-code");
  const [working, setWorking] = useState(false);
  const [error, setError] = useState<{ readonly text: string; readonly restart: boolean; readonly wrong: boolean } | null>(null);
  const totp = method === "totp";

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const code = String(new FormData(event.currentTarget).get("code") ?? "").replace(/\s+/gu, "");
    setWorking(true);
    setError(null);
    api.secondStep(method, code).then(
      (account) => {
        setWorking(false);
        onDone(account);
      },
      (failure: unknown) => {
        setWorking(false);
        const wrong = failure instanceof ApiError && failure.kind === "unauthorized";
        setError(wrong ? { text: t("signIn.wrongCode"), restart: false, wrong } : { ...messageOf(failure, t), wrong });
      },
    );
  };

  return (
    <>
      <p className="mt-2 text-post text-text-secondary">{t("signIn.secondFor", { name: step.displayName })}</p>
      <form key={method} onSubmit={submit} className="mt-5 flex flex-col gap-4">
        <label className="flex flex-col gap-1.5">
          <span className="text-ui font-semibold">{totp ? t("signIn.totp") : t("signIn.recovery")}</span>
          <input
            name="code"
            required
            autoFocus
            autoComplete="one-time-code"
            inputMode={totp ? "numeric" : "text"}
            autoCapitalize="none"
            spellCheck={false}
            aria-invalid={error?.wrong ?? false}
            aria-describedby={error === null ? `${ids}-hint` : `${ids}-error ${ids}-hint`}
            className={`${FIELD} tabular-nums tracking-[0.08em]`}
          />
        </label>
        <p id={`${ids}-hint`} className="-mt-2.5 text-caption text-text-secondary">
          {totp ? t("signIn.totpHint") : t("signIn.recoveryHint")}
        </p>
        <FormError id={`${ids}-error`} text={error?.text ?? null} />
        {error?.restart === true ? (
          <Button variant="primary" type="button" onClick={onRestart} className="h-10 w-full">
            {t("signIn.restart")}
          </Button>
        ) : (
          <Button variant="primary" type="submit" disabled={working} className="h-10 w-full">
            {working ? t("signIn.working") : t("signIn.confirm")}
          </Button>
        )}
      </form>
      {offered.length > 1 ? (
        <p className="mt-4 text-center">
          <button type="button" className={TEXT_LINK} onClick={() => setMethod(totp ? "recovery-code" : "totp")}>
            {totp ? t("signIn.useRecovery") : t("signIn.useTotp")}
          </button>
        </p>
      ) : null}
    </>
  );
}
