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
 * The parts the pages into an account share: the glass card, labeled fields whose hint and error are tied to them,
 * the password field with its rules shown before anything is sent, and the words for the server's refusals.
 *
 * @packageDocumentation
 */

import { Check, Eye, EyeOff } from "lucide-react";
import { useId, useState, type InputHTMLAttributes, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import type { TFunction } from "i18next";

import { ApiError } from "@/api/client.ts";
import { problemField, problemText } from "@/api/problem-text.ts";
import type { AccountRules } from "@/entry/entry-api.ts";
import { FIELD } from "@/ui/plain-page.tsx";

/**
 * The card a page into an account stands in, with its heading and an optional line under it.
 *
 * @param props - the heading, the line under it and the content
 * @returns the card
 */
export function EntryCard({ title, lead, children }: { readonly title: string; readonly lead?: ReactNode; readonly children: ReactNode }): ReactElement {
  return (
    <div className="glass-pane-strong rounded-[20px] px-6 pt-7 pb-8 sm:px-8">
      <h1 className="text-section font-semibold text-balance">{title}</h1>
      {lead === undefined ? null : <p className="mt-2 text-post text-pretty text-text-secondary">{lead}</p>}
      {children}
    </div>
  );
}

/** What {@link Field} shows beside the input's own attributes. */
export interface FieldProps extends Omit<InputHTMLAttributes<HTMLInputElement>, "className"> {
  /** The label above the input. */
  readonly label: string;
  /** A hint under the input, read with it; nothing when absent. */
  readonly hint?: ReactNode;
  /** What is wrong with the value, read with the input and marking it invalid; nothing when absent. */
  readonly error?: string | null;
  /** Whether a screen reader announces the error the moment it appears (`role="alert"`); for a refusal from the server. */
  readonly announce?: boolean;
  /** Something at the end of the label's line, such as a link. */
  readonly aside?: ReactNode;
  /** Something inside the input's right end, such as a button to show a password. */
  readonly trailing?: ReactNode;
}

/**
 * A labeled single-line field whose hint and error are tied to the input with `aria-describedby`; a given
 * `aria-describedby`, such as the id of a form's error line, is added to them.
 *
 * @example
 * ```tsx
 * <Field label={t("entry.email")} name="email" type="email" autoComplete="email" required error={emailError} />
 * ```
 *
 * @param props - the label, hint, error and every attribute of the input
 * @returns the field
 */
export function Field({ label, hint, error = null, announce = false, aside, trailing, id, "aria-describedby": extra, ...input }: FieldProps): ReactElement {
  const generated = useId();
  const inputId = id ?? `${generated}-input`;
  const hintId = `${generated}-hint`;
  const errorId = `${generated}-error`;
  const described = [error === null ? null : errorId, extra ?? null, hint === undefined ? null : hintId].filter((part) => part !== null).join(" ");
  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex items-baseline justify-between gap-3">
        <label htmlFor={inputId} className="text-ui font-semibold">
          {label}
        </label>
        {aside}
      </div>
      <div className="relative">
        <input
          id={inputId}
          aria-invalid={error !== null}
          aria-describedby={described === "" ? undefined : described}
          className={trailing === undefined ? FIELD : `${FIELD} pr-11`}
          {...input}
        />
        {trailing === undefined ? null : <div className="absolute inset-y-0 right-1 flex items-center">{trailing}</div>}
      </div>
      {error === null ? null : (
        <p id={errorId} role={announce ? "alert" : undefined} className="text-ui text-state-objection-text">
          {error}
        </p>
      )}
      {hint === undefined ? null : (
        <div id={hintId} className="text-caption text-text-secondary">
          {hint}
        </div>
      )}
    </div>
  );
}

/** What {@link UsernameField} needs beyond a field's attributes. */
export interface UsernameFieldProps extends Omit<FieldProps, "hint" | "minLength" | "maxLength"> {
  /** The rules the server checks a username against; their lengths go into the hint and the input's limits. */
  readonly rules: AccountRules;
}

/**
 * The rules of a username in the reader's language, with the lengths the server sent. Every place that asks for a
 * username shows this one sentence, and a refused username gets it back as its error.
 *
 * @param rules - the server's rules
 * @param t - the translation function
 * @returns the sentence
 */
export function usernameRulesOf(rules: AccountRules, t: TFunction): string {
  return t("entry.usernameRules", { min: rules.usernameMinLength, max: rules.usernameMaxLength });
}

/**
 * A field for a new username. Letters turn lower-case as they are typed or pasted, since the server takes lower-case
 * only, and the caret stays where it was; the server's rules stand under the field from the start.
 *
 * @example
 * ```tsx
 * <UsernameField label={t("entry.username")} name="username" required rules={rules} error={errors.username ?? null} />
 * ```
 *
 * @param props - the rules, plus everything a {@link Field} takes
 * @returns the field
 */
export function UsernameField({ rules, onChange, ...field }: UsernameFieldProps): ReactElement {
  const { t } = useTranslation();
  return (
    <Field
      autoComplete="username"
      autoCapitalize="none"
      spellCheck={false}
      {...field}
      minLength={rules.usernameMinLength}
      maxLength={rules.usernameMaxLength}
      hint={usernameRulesOf(rules, t)}
      onChange={(event) => {
        const input = event.currentTarget;
        const lower = input.value.toLowerCase();
        if (lower !== input.value) {
          const start = input.selectionStart;
          const end = input.selectionEnd;
          input.value = lower;
          if (start !== null && end !== null) input.setSelectionRange(start, end);
        }
        onChange?.(event);
      }}
    />
  );
}

/**
 * Tells whether a refusal is the server's answer to a username that breaks its rules or is missing: the refusal names
 * the field `username`. A password refused for being the username names the field `password`.
 *
 * @param error - what the client threw
 * @returns whether the refusal is about the username's form
 */
export function isUsernameRefusal(error: unknown): boolean {
  return error instanceof ApiError && error.kind === "invalid" && problemField(error) === "username";
}

/** What {@link PasswordField} needs beyond a field's attributes. */
export interface PasswordFieldProps extends Omit<FieldProps, "type" | "hint" | "trailing"> {
  /** The rules a new password meets; shown under the field from the start. Leave out for a password already chosen. */
  readonly rules?: AccountRules;
}

/**
 * A password field with a button that shows the password, so it never needs typing twice. A new password shows the
 * server's rules under it from the start and marks the length rule as met while typing. Paste is never blocked.
 *
 * @param props - the rules for a new password, plus everything a {@link Field} takes
 * @returns the field
 */
export function PasswordField({ rules, onChange, ...field }: PasswordFieldProps): ReactElement {
  const { t } = useTranslation();
  const [shown, setShown] = useState(false);
  const [length, setLength] = useState(0);
  const met = rules !== undefined && length >= rules.passwordMinLength;
  return (
    <Field
      {...field}
      type={shown ? "text" : "password"}
      autoCapitalize="none"
      spellCheck={false}
      minLength={rules?.passwordMinLength}
      maxLength={rules?.passwordMaxLength}
      onChange={(event) => {
        setLength(Array.from(event.currentTarget.value).length);
        onChange?.(event);
      }}
      trailing={
        <button
          type="button"
          onClick={() => setShown((value) => !value)}
          aria-pressed={shown}
          aria-label={t("entry.showPassword")}
          className="inline-grid size-8 place-items-center rounded-[6px] text-text-secondary hover:bg-glass-hover hover:text-foreground"
        >
          {shown ? <EyeOff className="size-4" strokeWidth={1.75} aria-hidden="true" /> : <Eye className="size-4" strokeWidth={1.75} aria-hidden="true" />}
        </button>
      }
      hint={
        rules === undefined ? undefined : (
          <span className="flex items-start gap-1.5">
            <Check
              className={`mt-0.5 size-3.5 flex-none transition-[color,opacity] duration-150 ${met ? "text-state-done-text" : "text-text-secondary opacity-40"}`}
              strokeWidth={2.25}
              aria-hidden="true"
            />
            <span>{t("entry.passwordRules", { min: rules.passwordMinLength })}</span>
          </span>
        )
      }
    />
  );
}

/** The look of the line that says why a form was refused. */
export const FORM_ERROR = "text-ui text-state-objection-text";

/**
 * The line that says why a form was refused, announced when it appears; an empty, hidden live region otherwise, so the
 * announcement is not lost.
 *
 * @param props - the id the form points to and the text
 * @returns the line
 */
export function FormError({ id, text }: { readonly id: string; readonly text: string | null }): ReactElement {
  return (
    <p id={id} role="alert" className={text === null ? "sr-only" : FORM_ERROR}>
      {text ?? ""}
    </p>
  );
}

/** What went wrong with a mailed link. */
export type LinkTrouble = "unknown" | "used" | "expired";

/**
 * Tells whether a refusal is about the mailed link itself, and how.
 *
 * @param error - what the client threw
 * @returns the trouble, or `null` when the link is not the problem
 */
export function linkTroubleOf(error: unknown): LinkTrouble | null {
  if (!(error instanceof ApiError)) return null;
  if (error.problem === "link-unknown" || (error.kind === "not-found" && error.problem === null)) return "unknown";
  if (error.problem === "link-used") return "used";
  if (error.problem === "link-expired" || error.status === 410) return "expired";
  return null;
}

/**
 * Says in words why the server refused a request on a page into an account, for the refusals every such page shares:
 * throttling, a closed registration, a missing mailer or public address, a broken rule and a failed connection.
 *
 * @param error - what the client threw
 * @param t - the translation function
 * @returns the message
 */
export function entryMessage(error: unknown, t: TFunction): string {
  if (!(error instanceof ApiError)) return t("entry.failed");
  if (error.kind === "too-many") return t("signIn.tooMany", { seconds: error.retryAfter ?? 60 });
  if (error.kind === "network") return t("entry.offline");
  switch (error.problem) {
    case "registration-closed":
      return t("entry.closedMeanwhile");
    case "mail-unavailable":
      return t("entry.mailUnavailable");
    case "public-address-missing":
      return t("entry.addressMissing");
    case "username-taken":
      return t("entry.usernameTaken");
    case "email-taken":
      return t("entry.emailTaken");
    default:
      break;
  }
  if (error.kind === "invalid") return problemText(error, t) ?? t("entry.invalid");
  return t("entry.failed");
}
