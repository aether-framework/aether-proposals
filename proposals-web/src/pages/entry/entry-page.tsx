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
 * What every page into an account is given, the frame they share, and the hooks they read the instance's rules and
 * the mailed link's token with.
 *
 * @packageDocumentation
 */

import { MailCheck } from "lucide-react";
import { useEffect, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { ApiClient } from "@/api/client.ts";
import type { Account, Session } from "@/api/types.ts";
import { Link } from "@/app/router.tsx";
import { DEFAULT_RULES, tokenOf, type RegistrationStatus } from "@/entry/entry-api.ts";
import { EntryCard } from "@/entry/entry-ui.tsx";
import { PlainPage, TEXT_LINK } from "@/ui/plain-page.tsx";

/** What every page into an account is given. */
export interface EntryPageProps {
  /** The client to talk to the server with. */
  readonly api: ApiClient;
  /** The browser's session; `null` while it is unread. */
  readonly session: Session | null;
  /** Reports a session a page led to, such as the account a confirmed registration signed in. */
  readonly onSession: (session: Session) => void;
  /** What stands at the right end of the bar. */
  readonly end?: ReactNode;
}

/**
 * Frames a page into an account: the plain page in its narrow column, the card with its heading, and the way back to
 * the sign-in under it.
 *
 * @param props - the browser tab's and the card's title, the line under the title, the bar's end, whether to show the
 * way back to the sign-in, and the content
 * @returns the page
 */
export function EntryFrame({
  title,
  lead,
  end,
  back = true,
  children,
}: {
  readonly title: string;
  readonly lead?: ReactNode;
  readonly end?: ReactNode;
  readonly back?: boolean;
  readonly children: ReactNode;
}): ReactElement {
  const { t } = useTranslation();
  return (
    <PlainPage title={title} width="narrow" end={end}>
      <EntryCard title={title} lead={lead}>
        {children}
      </EntryCard>
      {back ? (
        <p className="mt-5 text-center text-ui text-text-secondary">
          {t("entry.haveAccount")}{" "}
          <Link to="/sign-in" className={TEXT_LINK}>
            {t("entry.toSignIn")}
          </Link>
        </p>
      ) : null}
    </PlainPage>
  );
}

/**
 * The calm state after a mail went out: where it went, what to do, and how to send it again.
 *
 * @param props - the address, the line under it, and what to do to change the address or send again
 * @returns the state
 */
export function CheckMail({ email, note, onAgain }: { readonly email: string; readonly note: string; readonly onAgain: () => void }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="mt-5 flex flex-col gap-4" role="status">
      <p className="flex items-start gap-3 text-post text-pretty">
        <MailCheck className="mt-0.5 size-5 flex-none text-accent-text" strokeWidth={1.75} aria-hidden="true" />
        <span>{t("entry.mailSent", { email })}</span>
      </p>
      <p className="text-post text-pretty text-text-secondary">{note}</p>
      <button type="button" onClick={onAgain} className={`${TEXT_LINK} self-start`}>
        {t("entry.wrongAddress")}
      </button>
    </div>
  );
}

/**
 * Reads the instance's registration status: its mode, whether it can send mail, and the rules of an account.
 *
 * @param api - the client
 * @returns the status, `null` while it is unread, or a status with the known rules and an `OPEN` mode when the server
 * could not be asked, so the form stays usable and the server's answer decides
 */
export function useRegistrationStatus(api: ApiClient): RegistrationStatus | null {
  const [status, setStatus] = useState<RegistrationStatus | null>(null);
  useEffect(() => {
    let live = true;
    api.entry.registrationStatus().then(
      (found) => {
        if (live) setStatus(found);
      },
      () => {
        if (live)
          setStatus({
            mode: "OPEN",
            mailAvailable: true,
            rules: DEFAULT_RULES,
          });
      },
    );
    return () => {
      live = false;
    };
  }, [api]);
  return status;
}

/**
 * Reads the mailed link's token from the address's fragment, where the server puts it so it never reaches a log.
 *
 * @returns the token, or `null` when the address has none or a malformed one
 */
export function useLinkToken(): string | null {
  const [token] = useState(() => tokenOf(window.location.hash));
  return token;
}

/**
 * Tells whether a session is the account an administrator created, signed in by its set-up link and still without a
 * password.
 *
 * @param session - the session
 * @returns the account, or `null`
 */
export function settingUp(session: Session | null): Account | null {
  if (session?.status !== "signed-in") return null;
  return session.account.required?.includes("sign-in-method") === true ? session.account : null;
}
