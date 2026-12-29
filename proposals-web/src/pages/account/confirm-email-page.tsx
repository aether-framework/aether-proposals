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
 * The page the link in the address-change mail opens: it confirms the new address for the signed-in account.
 *
 * @packageDocumentation
 */

import { useEffect, useMemo, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { ApiClient } from "@/api/client.ts";
import { settingsOf } from "@/api/settings.ts";
import type { Account } from "@/api/types.ts";
import { Link, pathOf } from "@/app/router.tsx";
import { failureText, SettingsGate } from "@/pages/settings/settings-kit.tsx";
import { PlainPage, TEXT_LINK } from "@/ui/plain-page.tsx";

/** The parts of a {@link ConfirmEmailPage}. */
export interface ConfirmEmailPageProps {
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
}

/** How the confirmation went. */
type Outcome = { readonly status: "working" } | { readonly status: "done"; readonly email: string } | { readonly status: "failed"; readonly message: string };

/**
 * Confirms the address once the session is known; the token comes from the part of the address after `#`, which
 * the browser never sends to the server on its own.
 *
 * @param props - the API, the session and the bar's end
 * @returns the page
 */
export function ConfirmEmailPage({ api, account, waiting, signInHref, end = null }: ConfirmEmailPageProps): ReactElement {
  const { t } = useTranslation();
  const settings = useMemo(() => settingsOf(api), [api]);
  const [token] = useState(() => window.location.hash.replace(/^#/u, ""));
  const [outcome, setOutcome] = useState<Outcome>(() =>
    token === "" ? { status: "failed", message: t("settings.linkUnknown") } : { status: "working" },
  );
  const signedIn = account !== null;

  useEffect(() => {
    if (!signedIn || token === "") return;
    let live = true;
    settings.confirmEmail(token).then(
      (confirmed) => {
        if (live) setOutcome({ status: "done", email: confirmed.email });
      },
      (failure: unknown) => {
        if (live) setOutcome({ status: "failed", message: failureText(failure, t) });
      },
    );
    return () => {
      live = false;
    };
  }, [settings, signedIn, token, t]);

  const gate = SettingsGate({ waiting, signedIn, signInHref: `${signInHref}${encodeURIComponent(`#${token}`)}`, end });
  if (gate !== null) return gate;
  return (
    <PlainPage title={t("me.confirmPageTitle")} end={end} width="narrow">
      <h1 className="text-section font-semibold text-balance">
        {outcome.status === "working" ? t("me.confirming") : outcome.status === "done" ? t("me.confirmed") : t("me.confirmFailed")}
      </h1>
      <p role={outcome.status === "failed" ? "alert" : "status"} className="mt-2 text-post text-text-secondary text-pretty">
        {outcome.status === "done" ? t("me.confirmedBody", { email: outcome.email }) : outcome.status === "failed" ? outcome.message : ""}
      </p>
      <p className="mt-4">
        <Link to={pathOf({ page: "account", section: "profile" })} className={TEXT_LINK}>
          {t("me.toProfile")}
        </Link>
      </p>
    </PlainPage>
  );
}
