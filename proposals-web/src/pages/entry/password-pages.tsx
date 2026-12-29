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
 * The ways to a password: asking for a reset link, setting a new password with it, and giving an account an
 * administrator created its first password from its set-up link.
 *
 * @packageDocumentation
 */

import { CircleCheck } from "lucide-react";
import { useId, useRef, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ApiError } from "@/api/client.ts";
import { problemField, problemText } from "@/api/problem-text.ts";
import { Link } from "@/app/router.tsx";
import { DEFAULT_RULES } from "@/entry/entry-api.ts";
import { Field, FormError, PasswordField, entryMessage, linkTroubleOf, type LinkTrouble } from "@/entry/entry-ui.tsx";
import { CheckMail, EntryFrame, settingUp, useLinkToken, useRegistrationStatus, type EntryPageProps } from "@/pages/entry/entry-page.tsx";
import { LinkProblem } from "@/pages/entry/link-problem.tsx";
import { Button } from "@/ui/button.tsx";
import { TEXT_LINK } from "@/ui/plain-page.tsx";

/**
 * Says why the server refused a new password: the rule it broke goes next to the field, anything else to the form.
 *
 * @param error - what the client threw
 * @param t - the translation function
 * @returns the field's message and the form's message; one of them is `null`
 */
function passwordRefusal(error: unknown, t: ReturnType<typeof useTranslation>["t"]): { readonly field: string | null; readonly form: string | null } {
  if (error instanceof ApiError && error.kind === "invalid" && problemField(error) === "password") return { field: problemText(error, t) ?? t("entry.invalid"), form: null };
  return { field: null, form: entryMessage(error, t) };
}

/**
 * The request for a reset link: one address, then the same calm answer whether an account uses it or not, so the
 * page tells nobody which addresses have accounts.
 *
 * @param props - the client and the bar's end
 * @returns the page
 */
export function ForgotPasswordPage({ api, end }: EntryPageProps): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const [working, setWorking] = useState(false);
  const [sentTo, setSentTo] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const email = String(new FormData(event.currentTarget).get("email") ?? "");
    setWorking(true);
    setError(null);
    api.entry.requestReset(email).then(
      () => {
        setWorking(false);
        setSentTo(email.trim());
      },
      (failure: unknown) => {
        setWorking(false);
        setError(entryMessage(failure, t));
      },
    );
  };

  return (
    <EntryFrame title={sentTo === null ? t("forgot.title") : t("register.checkTitle")} lead={sentTo === null ? t("forgot.lead") : undefined} end={end}>
      {sentTo !== null ? (
        <CheckMail email={sentTo} note={t("forgot.checkNote")} onAgain={() => setSentTo(null)} />
      ) : (
        <form onSubmit={submit} className="mt-5 flex flex-col gap-4" aria-describedby={error === null ? undefined : `${ids}-error`}>
          <Field label={t("entry.email")} name="email" type="email" required autoComplete="email" spellCheck={false} />
          <FormError id={`${ids}-error`} text={error} />
          <Button variant="primary" type="submit" disabled={working} className="h-10 w-full">
            {working ? t("forgot.working") : t("forgot.submit")}
          </Button>
        </form>
      )}
    </EntryFrame>
  );
}

/**
 * The success line after a password was set, with the way on.
 *
 * @param props - the text, the link's address and its label
 * @returns the line
 */
function Done({ text, to, label }: { readonly text: string; readonly to: string; readonly label: string }): ReactElement {
  return (
    <div className="mt-5 flex flex-col gap-4" role="status">
      <p className="flex items-start gap-3 text-post text-pretty">
        <CircleCheck className="mt-0.5 size-5 flex-none text-state-done-text" strokeWidth={1.75} aria-hidden="true" />
        <span>{text}</span>
      </p>
      <Link to={to} className={`${TEXT_LINK} self-start`}>
        {label}
      </Link>
    </div>
  );
}

/**
 * The new password from a reset link. Afterwards every other session of the account has ended and the person signs
 * in with the new password.
 *
 * @param props - the client and the bar's end
 * @returns the page
 */
export function ResetPasswordPage({ api, end }: EntryPageProps): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const token = useLinkToken();
  const status = useRegistrationStatus(api);
  const [trouble, setTrouble] = useState<LinkTrouble | null>(null);
  const [working, setWorking] = useState(false);
  const [done, setDone] = useState(false);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (token === null) return;
    setWorking(true);
    setFieldError(null);
    setError(null);
    api.entry.resetPassword(token, String(new FormData(event.currentTarget).get("password") ?? "")).then(
      () => {
        setWorking(false);
        setDone(true);
      },
      (failure: unknown) => {
        setWorking(false);
        const link = linkTroubleOf(failure);
        if (link !== null) {
          setTrouble(link);
          return;
        }
        const refusal = passwordRefusal(failure, t);
        setFieldError(refusal.field);
        setError(refusal.form);
      },
    );
  };

  const problem = token === null ? "missing" : trouble;
  return (
    <EntryFrame title={t("reset.title")} lead={problem === null && !done ? t("reset.lead") : undefined} end={end} back={!done}>
      {problem !== null ? (
        <LinkProblem trouble={problem} flow="reset" />
      ) : done ? (
        <Done text={t("reset.done")} to="/sign-in" label={t("entry.toSignIn")} />
      ) : (
        <form onSubmit={submit} className="mt-5 flex flex-col gap-4" aria-describedby={error === null ? undefined : `${ids}-error`}>
          <PasswordField
            label={t("reset.password")}
            name="password"
            required
            autoComplete="new-password"
            rules={status?.rules ?? DEFAULT_RULES}
            error={fieldError}
          />
          <FormError id={`${ids}-error`} text={error} />
          <Button variant="primary" type="submit" disabled={working} className="h-10 w-full">
            {working ? t("reset.working") : t("reset.submit")}
          </Button>
        </form>
      )}
    </EntryFrame>
  );
}

/**
 * The set-up of an account an administrator created: the person chooses a password, and only then is the set-up
 * link spent and the password set, in that order. A browser already signed in by the link skips it, so a failed
 * password never costs the link twice; a set-up that waited too long asks the administrator for a new link.
 *
 * @param props - the client, the session, the session report and the bar's end
 * @returns the page
 */
export function SetUpAccountPage({ api, session, onSession, end }: EntryPageProps): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const token = useLinkToken();
  const status = useRegistrationStatus(api);
  const spent = useRef(false);
  const [trouble, setTrouble] = useState<LinkTrouble | null>(null);
  const [working, setWorking] = useState(false);
  const [done, setDone] = useState(false);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const already = settingUp(session);
  const [username, setUsername] = useState<string | null>(null);
  const shownUsername = already?.username ?? username;

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const password = String(new FormData(event.currentTarget).get("password") ?? "");
    setWorking(true);
    setFieldError(null);
    setError(null);
    const signIn =
      spent.current || already !== null || token === null
        ? Promise.resolve()
        : api.entry.signInWithSetUpLink(token).then((account) => {
            spent.current = true;
            setUsername(account.username);
            onSession({ status: "signed-in", account });
          });
    signIn
      .then(() => api.entry.setFirstPassword(password))
      .then(
        () => {
          setWorking(false);
          setDone(true);
          // The account may now do everything; the application reads the session again without the requirement.
          void api.session().then(onSession, () => undefined);
        },
        (failure: unknown) => {
          setWorking(false);
          const link = spent.current || already !== null ? null : linkTroubleOf(failure);
          if (link !== null) {
            setTrouble(link);
          } else if (failure instanceof ApiError && failure.problem === "confirmation-required") {
            setError(t("setUp.tooLate"));
          } else {
            const refusal = passwordRefusal(failure, t);
            setFieldError(refusal.field);
            setError(refusal.form);
          }
        },
      );
  };

  const problem = token === null && already === null ? "missing" : trouble;
  return (
    <EntryFrame title={t("setUp.title")} lead={problem === null && !done ? t("setUp.lead") : undefined} end={end} back={!done && problem !== null}>
      {problem !== null ? (
        <LinkProblem trouble={problem} flow="set-up" />
      ) : done ? (
        <Done text={shownUsername === null ? t("setUp.done") : t("setUp.doneWithUsername", { username: shownUsername })} to="/" label={t("setUp.start")} />
      ) : (
        <form onSubmit={submit} className="mt-5 flex flex-col gap-4" aria-describedby={error === null ? undefined : `${ids}-error`}>
          {already === null ? null : (
            <>
              <input type="text" name="username" autoComplete="username" value={already.username} readOnly hidden />
              <p className="text-post text-pretty">{t("setUp.yourUsername", { username: already.username })}</p>
            </>
          )}
          <PasswordField
            label={t("setUp.password")}
            name="password"
            required
            autoComplete="new-password"
            rules={status?.rules ?? DEFAULT_RULES}
            error={fieldError}
          />
          <FormError id={`${ids}-error`} text={error} />
          <Button variant="primary" type="submit" disabled={working} className="h-10 w-full">
            {working ? t("setUp.working") : t("setUp.submit")}
          </Button>
        </form>
      )}
    </EntryFrame>
  );
}
