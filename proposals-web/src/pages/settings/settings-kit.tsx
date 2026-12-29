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
 * The pieces the account and administration pages share: the page with its section nav, a section, a field, the
 * loading of what a section shows, the texts of failures, and the step that confirms it is really the owner before
 * a sensitive change.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { ApiError } from "@/api/client.ts";
import { knownProblemText } from "@/api/problem-text.ts";
import type { SettingsApi } from "@/api/settings.ts";
import { Link } from "@/app/router.tsx";
import { cn } from "@/lib/cn.ts";
import { Button } from "@/ui/button.tsx";
import { ModalDialog } from "@/ui/modal-dialog.tsx";
import { FIELD, PlainPage, TEXT_LINK } from "@/ui/plain-page.tsx";

/** One entry of the section nav. */
export interface SettingsNavEntry {
  /** The address the entry opens. */
  readonly href: string;
  /** Its label. */
  readonly label: string;
  /** Whether it is the section shown. */
  readonly active: boolean;
}

/** The parts of a {@link SettingsPage}. */
export interface SettingsPageProps {
  /** The browser tab's title. */
  readonly title: string;
  /** The page's heading. */
  readonly heading: string;
  /** The label of the section nav, for screen readers. */
  readonly navLabel: string;
  /** The sections. */
  readonly nav: readonly SettingsNavEntry[];
  /** The bar's end, such as the account menu. */
  readonly end?: ReactNode;
  /** The section shown. */
  readonly children: ReactNode;
}

/**
 * Lays out a settings page: the sections as a list on the left, the shown section beside it; on a narrow screen
 * the sections become a row that scrolls sideways above it.
 *
 * @param props - the page's parts
 * @returns the page
 */
export function SettingsPage({ title, heading, navLabel, nav, end = null, children }: SettingsPageProps): ReactElement {
  return (
    <PlainPage title={title} end={end} width="settings">
      <h1 className="px-1 text-title font-semibold text-balance">{heading}</h1>
      <div className="mt-6 grid gap-6 md:grid-cols-[13rem_minmax(0,1fr)] md:gap-8">
        <nav aria-label={navLabel} className="-mx-3 overflow-x-auto px-3 md:mx-0 md:overflow-visible md:px-0">
          <ul className="flex gap-1 md:sticky md:top-6 md:flex-col">
            {nav.map((entry) => (
              <li key={entry.href} className="flex-none">
                <Link
                  to={entry.href}
                  aria-current={entry.active ? "page" : undefined}
                  className={cn(
                    "block rounded-[8px] px-3 py-2 text-ui whitespace-nowrap",
                    entry.active ? "bg-glass-selected font-semibold text-foreground" : "text-text-secondary hover:bg-glass-hover hover:text-foreground",
                  )}
                >
                  {entry.label}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
        <div className="min-w-0">{children}</div>
      </div>
    </PlainPage>
  );
}

/** The parts of a {@link SettingsSection}. */
export interface SettingsSectionProps {
  /** The section's heading. */
  readonly heading: string;
  /** One sentence on what the section is for, or `null`. */
  readonly lead?: string | null;
  /** The section's content. */
  readonly children: ReactNode;
}

/**
 * Shows one section: its heading, a sentence, and its forms on one pane.
 *
 * @param props - the section's parts
 * @returns the section
 */
export function SettingsSection({ heading, lead = null, children }: SettingsSectionProps): ReactElement {
  return (
    <section aria-labelledby="section-heading" className="glass-pane-strong rounded-[16px] p-4 sm:p-6">
      <h2 id="section-heading" className="text-section font-semibold text-balance">
        {heading}
      </h2>
      {lead === null ? null : <p className="mt-1.5 max-w-[60ch] text-post text-text-secondary text-pretty">{lead}</p>}
      <div className="mt-5 flex flex-col gap-6">{children}</div>
    </section>
  );
}

/** A group inside a section, with a smaller heading. */
export interface SettingsGroupProps {
  /** The group's heading. */
  readonly heading: string;
  /** One sentence on it, or `null`. */
  readonly hint?: string | null;
  /** The group's content. */
  readonly children: ReactNode;
}

/**
 * Shows a group of fields or a list inside a section, divided from the one above by a hairline.
 *
 * @param props - the group's parts
 * @returns the group
 */
export function SettingsGroup({ heading, hint = null, children }: SettingsGroupProps): ReactElement {
  return (
    <div className="border-t border-border pt-5 first:border-t-0 first:pt-0">
      <h3 className="text-heading font-semibold">{heading}</h3>
      {hint === null ? null : <p className="mt-1 max-w-[60ch] text-ui text-text-secondary text-pretty">{hint}</p>}
      <div className="mt-3 flex flex-col gap-3">{children}</div>
    </div>
  );
}

/** The parts of a {@link Field}. */
export interface FieldProps {
  /** The label. */
  readonly label: string;
  /** The value. */
  readonly value: string;
  /** Called with each new value. */
  readonly onChange: (value: string) => void;
  /** The input's type. */
  readonly type?: "text" | "email" | "password" | "url" | "number" | "search";
  /** The autocomplete hint. */
  readonly autoComplete?: string;
  /** A sentence below the field, or `null`. */
  readonly hint?: string | null;
  /** Whether the field must be filled. */
  readonly required?: boolean;
  /** Whether the value is wrong; the hint then says why. */
  readonly invalid?: boolean;
  /** The input mode for on-screen keyboards. */
  readonly inputMode?: "numeric" | "email" | "url" | "text";
}

/**
 * Shows a labeled text field with its hint.
 *
 * @param props - the field's parts
 * @returns the field
 */
export function Field({ label, value, onChange, type = "text", autoComplete, hint = null, required = false, invalid = false, inputMode }: FieldProps): ReactElement {
  const id = useId();
  return (
    <div className="flex max-w-[28rem] flex-col gap-1.5">
      <label htmlFor={id} className="text-ui font-semibold">
        {label}
      </label>
      <input
        id={id}
        className={FIELD}
        type={type}
        value={value}
        required={required}
        autoComplete={autoComplete}
        inputMode={inputMode}
        aria-invalid={invalid}
        aria-describedby={hint === null ? undefined : `${id}-hint`}
        onChange={(event) => onChange(event.target.value)}
      />
      {hint === null ? null : (
        <span id={`${id}-hint`} className={invalid ? "text-caption text-state-objection-text" : "text-caption text-text-secondary"}>
          {hint}
        </span>
      )}
    </div>
  );
}

/** What a section has loaded. */
export type Loaded<Value> = { readonly status: "loading" } | { readonly status: "failed" } | { readonly status: "ready"; readonly value: Value };

/**
 * Loads what a section shows, again whenever `reload` is called.
 *
 * @param load - the call that loads it
 * @returns the state, a way to load again, and a way to set the value after a change
 */
export function useLoaded<Value>(load: () => Promise<Value>): {
  readonly state: Loaded<Value>;
  readonly reload: () => void;
  readonly set: (value: Value) => void;
} {
  const [state, setState] = useState<Loaded<Value>>({ status: "loading" });
  const [attempt, setAttempt] = useState(0);
  const loader = useRef(load);
  // The newest call is kept before the loading effect runs, so a reload after a changed search uses the new search.
  useLayoutEffect(() => {
    loader.current = load;
  });
  useEffect(() => {
    let live = true;
    loader.current().then(
      (value) => {
        if (live) setState({ status: "ready", value });
      },
      () => {
        if (live) setState({ status: "failed" });
      },
    );
    return () => {
      live = false;
    };
  }, [attempt]);
  const reload = useCallback(() => {
    setState({ status: "loading" });
    setAttempt((value) => value + 1);
  }, []);
  const set = useCallback((value: Value) => setState({ status: "ready", value }), []);
  return { state, reload, set };
}

/** The parts of a {@link LoadedView}. */
export interface LoadedViewProps<Value> {
  /** What was loaded. */
  readonly state: Loaded<Value>;
  /** Loads again. */
  readonly reload: () => void;
  /** Shows the value. */
  readonly children: (value: Value) => ReactNode;
}

/**
 * Shows a loading line, a failure with a way to try again, or the loaded value.
 *
 * @param props - the state and the view of the value
 * @returns the view
 */
export function LoadedView<Value>({ state, reload, children }: LoadedViewProps<Value>): ReactElement {
  const { t } = useTranslation();
  if (state.status === "loading") {
    return (
      <p role="status" className="text-ui text-text-secondary">
        {t("settings.loading")}
      </p>
    );
  }
  if (state.status === "failed") {
    return (
      <div className="flex flex-col items-start gap-3">
        <p role="alert" className="text-post">
          {t("settings.loadFailed")}
        </p>
        <Button onClick={reload}>{t("page.retry")}</Button>
      </div>
    );
  }
  return <>{children(state.value)}</>;
}

/**
 * Says in the person's language why a request failed and what helps.
 *
 * @param error - what the request threw
 * @param t - the translation function
 * @returns the sentence
 */
export function failureText(error: unknown, t: (key: string) => string): string {
  if (!(error instanceof ApiError)) return t("settings.failed");
  switch (error.problem) {
    case "email-taken":
      return t("settings.emailTaken");
    case "mail-unavailable":
      return t("settings.mailUnavailable");
    case "public-address-missing":
      return t("settings.publicAddressMissing");
    case "link-unknown":
      return t("settings.linkUnknown");
    case "link-expired":
      return t("settings.linkExpired");
    case "username-taken":
      return t("settings.usernameTaken");
    case "last-administrator":
      return t("settings.lastAdministrator");
    case "version-conflict":
      return t("settings.stale");
    case "wrong-password":
      return t("settings.wrongPassword");
    case "last-sign-in-method":
      return t("settings.lastSignInMethod");
    case "agent-token-name-taken":
      return t("settings.tokenNameTaken");
    case "link-used":
      return t("settings.linkUsed");
    default: {
      const known = knownProblemText(error, t);
      if (known !== null) return known;
      break;
    }
  }
  switch (error.kind) {
    case "network":
      return t("settings.network");
    case "invalid":
      return t("settings.invalid");
    case "too-many":
      return t("settings.tooMany");
    case "forbidden":
      return t("settings.forbidden");
    case "conflict":
      return t("settings.stale");
    default:
      return t("settings.failed");
  }
}

/** Thrown when the person closes the confirmation instead of confirming; callers ignore it. */
export class ConfirmationDeclined extends Error {
  /** Creates the error. */
  constructor() {
    super("the confirmation was declined");
    this.name = "ConfirmationDeclined";
  }
}

/**
 * Runs sensitive changes; when the server wants a fresh confirmation it asks for the password or a code, confirms,
 * and runs the change once more.
 *
 * @param settings - the settings calls
 * @returns the guard to wrap a change in, and the dialog to render
 */
export function useRecentConfirmation(settings: SettingsApi): {
  readonly guard: <Result>(run: () => Promise<Result>) => Promise<Result>;
  readonly dialog: ReactElement | null;
} {
  const { t } = useTranslation();
  const [pending, setPending] = useState<{ readonly resolve: () => void; readonly reject: (error: unknown) => void } | null>(null);
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [withCode, setWithCode] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const guard = useCallback(<Result,>(run: () => Promise<Result>): Promise<Result> => {
    return run().catch((failure: unknown) => {
      if (!(failure instanceof ApiError) || failure.problem !== "confirmation-required") throw failure;
      return new Promise<void>((resolve, reject) => {
        setPassword("");
        setCode("");
        setError(null);
        setPending({ resolve, reject });
      }).then(run);
    });
  }, []);

  const close = () => {
    pending?.reject(new ConfirmationDeclined());
    setPending(null);
  };
  const confirm = () => {
    if (pending === null) return;
    setBusy(true);
    setError(null);
    settings.confirmIdentity(withCode ? { code: code.trim() } : { password }).then(
      () => {
        setBusy(false);
        setPending(null);
        pending.resolve();
      },
      (failure: unknown) => {
        setBusy(false);
        setError(failure instanceof ApiError && (failure.kind === "invalid" || failure.kind === "unauthorized" || failure.kind === "forbidden") ? t("settings.confirmWrong") : failureText(failure, t));
      },
    );
  };

  const dialog =
    pending === null ? null : (
      <ModalDialog
        title={t("settings.confirmTitle")}
        description={t("settings.confirmBody")}
        confirmLabel={t("settings.confirmAction")}
        cancelLabel={t("settings.cancel")}
        busy={busy}
        error={error}
        onConfirm={confirm}
        onClose={close}
      >
        {withCode ? (
          <Field label={t("settings.confirmCode")} value={code} onChange={setCode} autoComplete="one-time-code" inputMode="numeric" required />
        ) : (
          <Field label={t("settings.confirmPassword")} type="password" value={password} onChange={setPassword} autoComplete="current-password" required />
        )}
        <button type="button" className="self-start rounded-[4px] text-ui font-semibold text-accent-text underline underline-offset-[3px]" onClick={() => setWithCode(!withCode)}>
          {withCode ? t("settings.confirmUsePassword") : t("settings.confirmUseCode")}
        </button>
      </ModalDialog>
    );
  return { guard, dialog };
}

/** The parts of a {@link SettingsGate}. */
export interface SettingsGateProps {
  /** Whether the session is still being read. */
  readonly waiting: boolean;
  /** Whether someone is signed in. */
  readonly signedIn: boolean;
  /** Whether the page is for administrators and the person is none. */
  readonly refused?: boolean;
  /** The sign-in's address, returning here. */
  readonly signInHref: string;
  /** The bar's end. */
  readonly end?: ReactNode;
}

/**
 * Stands in for a settings page until the session is read, for a signed-out visitor, and for a member at the
 * administration.
 *
 * @param props - the session's state and the sign-in's address
 * @returns the stand-in, or `null` when the page may show
 */
export function SettingsGate({ waiting, signedIn, refused = false, signInHref, end = null }: SettingsGateProps): ReactElement | null {
  const { t } = useTranslation();
  if (waiting) {
    return (
      <PlainPage title={t("settings.pageTitle")} end={end} width="narrow">
        <p role="status" className="text-ui text-text-secondary">
          {t("settings.loading")}
        </p>
      </PlainPage>
    );
  }
  if (!signedIn) {
    return (
      <PlainPage title={t("settings.pageTitle")} end={end} width="narrow">
        <h1 className="text-section font-semibold text-balance">{t("settings.signInNeeded")}</h1>
        <p className="mt-4">
          <Link
            to={signInHref}
            className="inline-flex h-9 items-center rounded-[8px] bg-primary px-4 text-ui font-semibold text-primary-foreground transition-[background-color] duration-150 hover:bg-primary-hover"
          >
            {t("account.signIn")}
          </Link>
        </p>
      </PlainPage>
    );
  }
  if (refused) {
    return (
      <PlainPage title={t("settings.pageTitle")} end={end} width="narrow">
        <h1 className="text-section font-semibold text-balance">{t("admin.refused")}</h1>
        <p className="mt-2 text-post text-text-secondary text-pretty">{t("admin.refusedHint")}</p>
        <p className="mt-4">
          <Link to="/" className={TEXT_LINK}>
            {t("notFound.home")}
          </Link>
        </p>
      </PlainPage>
    );
  }
  return null;
}

/** The parts of a {@link ShownOnce}. */
export interface ShownOnceProps {
  /** What the box holds, such as a token or a link. */
  readonly label: string;
  /** The values, one per line. */
  readonly values: readonly string[];
  /** The sentence that says it is shown only now. */
  readonly hint: string;
  /** Called when the person is done with it. */
  readonly onDone: () => void;
}

/**
 * Shows a secret or a link that the server never shows again, with a way to copy it and to close it.
 *
 * @param props - the values and what they are
 * @returns the box
 */
export function ShownOnce({ label, values, hint, onDone }: ShownOnceProps): ReactElement {
  const { t } = useTranslation();
  const [copied, setCopied] = useState(false);
  const copy = () => {
    void navigator.clipboard?.writeText(values.join("\n")).then(() => setCopied(true), () => setCopied(false));
  };
  return (
    <div className="flex flex-col gap-2 rounded-[12px] border border-border bg-card/70 p-3">
      <span className="text-ui font-semibold">{label}</span>
      <pre className="overflow-x-auto rounded-[8px] bg-glass-selected px-3 py-2 font-mono text-ui whitespace-pre-wrap break-all select-all">{values.join("\n")}</pre>
      <p className="text-caption text-text-secondary text-pretty">{hint}</p>
      <div className="flex flex-wrap gap-2">
        <Button onClick={copy}>{copied ? t("settings.copied") : t("settings.copy")}</Button>
        <Button variant="ghost" onClick={onDone}>
          {t("settings.done")}
        </Button>
      </div>
    </div>
  );
}

/** The parts of a {@link CopyText}. */
export interface CopyTextProps {
  /** What the text is, shown above it. */
  readonly label: string;
  /** The text, exactly as it is copied. */
  readonly value: string;
  /** What is shown instead of the value, such as the value in groups; the value itself is copied. */
  readonly shown?: string;
  /** A sentence below the text, or `null`. */
  readonly hint?: string | null;
}

/**
 * Shows a text to take elsewhere, such as an address or a command, with a button that copies it.
 *
 * The button says "Copied" for a moment after a copy; where the browser refuses the clipboard, the text stays
 * selectable with one click.
 *
 * @param props - the label and the text
 * @returns the block
 */
export function CopyText({ label, value, shown, hint = null }: CopyTextProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) return undefined;
    const timer = window.setTimeout(() => setCopied(false), 2000);
    return () => window.clearTimeout(timer);
  }, [copied]);
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <span id={id} className="text-ui font-semibold">
        {label}
      </span>
      <div className="flex min-w-0 flex-wrap items-start gap-2">
        <pre aria-labelledby={id} className="min-w-0 flex-1 overflow-x-auto rounded-[8px] bg-glass-selected px-3 py-2 font-mono text-ui whitespace-pre-wrap break-all select-all">
          {shown ?? value}
        </pre>
        <Button
          onClick={() => {
            void navigator.clipboard?.writeText(value).then(() => setCopied(true), () => setCopied(false));
          }}
        >
          <span aria-live="polite">{copied ? t("settings.copied") : t("settings.copy")}</span>
        </Button>
      </div>
      {hint === null ? null : <p className="text-caption text-text-secondary text-pretty">{hint}</p>}
    </div>
  );
}
