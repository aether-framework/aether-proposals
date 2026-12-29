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
 * The inbox button of the top bar: a link to the inbox with the number of unread entries.
 *
 * @packageDocumentation
 */

import { Inbox } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { Link } from "@/app/router.tsx";
import type { NotificationsClient } from "@/notifications/notifications-client.ts";
import { useUnreadCount } from "@/notifications/use-unread-count.ts";
import { cn } from "@/lib/cn.ts";

/** What the inbox button needs. */
export interface InboxBellProps {
  /** The notifications client. */
  readonly client: NotificationsClient;
  /** Whether the inbox page is the one shown, for `aria-current`. */
  readonly current?: boolean;
}

/**
 * Shows a count as the badge writes it.
 *
 * @param count - the count
 * @returns the count, or `99+` above 99
 */
export function badgeOf(count: number): string {
  return count > 99 ? "99+" : String(count);
}

/**
 * The inbox button. Its name tells the count; a rise of the count is announced politely once, never on each read.
 *
 * @param props - the client
 * @returns the link
 */
export function InboxBell({ client, current = false }: InboxBellProps): ReactElement {
  const { t } = useTranslation();
  const { count, risen } = useUnreadCount(client.unreadCount, true);
  const unread = count ?? 0;
  return (
    <>
      <Link
        to="/inbox"
        aria-current={current ? "page" : undefined}
        aria-label={unread > 0 ? t("inbox.bellUnread", { count: unread }) : t("inbox.bell")}
        title={unread > 0 ? t("inbox.bellUnread", { count: unread }) : t("inbox.bell")}
        className={cn(
          "relative inline-grid size-8 flex-none place-items-center rounded-[8px] text-text-secondary transition-colors duration-150 hover:bg-glass-hover hover:text-foreground",
          current ? "bg-glass-selected text-foreground" : "",
        )}
      >
        <Inbox className="size-[18px]" strokeWidth={1.75} aria-hidden="true" />
        {unread > 0 ? (
          <span
            aria-hidden="true"
            className="figures absolute -top-0.5 -right-1 min-w-[17px] rounded-full bg-primary px-1 text-center text-[11px] leading-[17px] font-semibold text-primary-foreground shadow-[0_0_0_2px_var(--card)]"
          >
            {badgeOf(unread)}
          </span>
        ) : null}
      </Link>
      <span aria-live="polite" className="sr-only">
        {risen === null ? "" : t("inbox.risen", { count: risen })}
      </span>
    </>
  );
}
