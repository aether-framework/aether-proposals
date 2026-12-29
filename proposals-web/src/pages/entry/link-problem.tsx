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
 * What a page opened from a mailed link says when the link is missing, unknown, used or expired: what happened, in
 * plain words, and the way to a new link.
 *
 * @packageDocumentation
 */

import { LinkIcon } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { Link } from "@/app/router.tsx";
import type { LinkTrouble } from "@/entry/entry-ui.tsx";
import { TEXT_LINK } from "@/ui/plain-page.tsx";

/** Which mailed link a page opens, which decides where a new one comes from. */
export type LinkFlow = "reset" | "set-up" | "confirm" | "invitation";

/**
 * Says what is wrong with a mailed link and how to get a working one: a new reset link or registration for the
 * flows a person starts alone, the person who sent it for invitations and set-up links.
 *
 * @param props - the trouble, `missing` for an address without a token, and the flow
 * @returns the message, to stand inside the page's card
 */
export function LinkProblem({ trouble, flow }: { readonly trouble: LinkTrouble | "missing"; readonly flow: LinkFlow }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="mt-5 flex flex-col gap-4">
      <p className="flex items-start gap-2.5 text-post text-pretty">
        <LinkIcon className="mt-1 size-4 flex-none text-text-secondary" strokeWidth={1.75} aria-hidden="true" />
        <span>{t(`link.${trouble}`)}</span>
      </p>
      {flow === "reset" ? (
        <Link to="/forgot-password" className={TEXT_LINK}>
          {t("link.newReset")}
        </Link>
      ) : flow === "confirm" ? (
        <Link to="/register" className={TEXT_LINK}>
          {t("link.newRegistration")}
        </Link>
      ) : (
        <p className="text-post text-text-secondary">{flow === "invitation" ? t("link.askInviter") : t("link.askAdministrator")}</p>
      )}
      <Link to="/sign-in" className={TEXT_LINK}>
        {t("link.toSignIn")}
      </Link>
    </div>
  );
}
