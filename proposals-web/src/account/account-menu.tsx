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
 * The signed-in person's place in every bar: a menu with their name, their account, the administration for
 * administrators, and signing out; and for a signed-out visitor the way to sign in.
 *
 * @packageDocumentation
 */

import { LogIn, LogOut, Shield, UserRound } from "lucide-react";
import { createContext, useContext, useId, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { Account } from "@/api/types.ts";
import { Link } from "@/app/router.tsx";
import { DisplayChoices } from "@/ui/display-choices.tsx";

/** The address of the person's own account page. */
export const ACCOUNT_PATH = "/account";

/** The address of the administration of the instance. */
export const ADMIN_PATH = "/admin";

/** The signed-in account, for menus deep in a page; `null` while nobody is signed in or the session is unread. */
export const AccountContext = createContext<Account | null>(null);

/**
 * Tells the initials of a name: the first letters of its first and last word.
 *
 * @param name - the name
 * @returns one or two upper-case letters, or `?` for an empty name
 */
export function initialsOf(name: string): string {
  const words = name
    .trim()
    .split(/\s+/u)
    .filter((word) => word !== "");
  const first = words[0];
  if (first === undefined) return "?";
  const last = words.length > 1 ? words[words.length - 1] : undefined;
  return `${Array.from(first)[0] ?? ""}${last === undefined ? "" : (Array.from(last)[0] ?? "")}`.toLocaleUpperCase();
}

/** The look of one entry of the menu. */
const ITEM = "flex h-9 w-full items-center gap-2.5 rounded-[7px] px-2.5 text-ui text-foreground hover:bg-glass-hover";

/**
 * The links to the own account and, for an administrator, to the administration; nothing while nobody is signed in.
 * Reads the account from {@link AccountContext}, so a menu anywhere in a page can show them.
 *
 * @returns the links
 */
export function AccountLinks(): ReactElement | null {
  const { t } = useTranslation();
  const account = useContext(AccountContext);
  if (account === null) return null;
  return (
    <ul className="flex flex-col py-1">
      <li>
        <Link to={ACCOUNT_PATH} className={ITEM}>
          <UserRound className="size-4 text-text-secondary" strokeWidth={1.75} aria-hidden="true" />
          {t("account.account")}
        </Link>
      </li>
      {account.role === "ADMINISTRATOR" ? (
        <li>
          <Link to={ADMIN_PATH} className={ITEM}>
            <Shield className="size-4 text-text-secondary" strokeWidth={1.75} aria-hidden="true" />
            {t("account.administration")}
          </Link>
        </li>
      ) : null}
    </ul>
  );
}

/** What {@link AccountMenu} needs. */
export interface AccountMenuProps {
  /** The signed-in account. */
  readonly account: Account;
  /** Signs the person out; the page stays and shows what a signed-out visitor sees. */
  readonly onSignOut: () => void;
}

/**
 * The menu of the signed-in person at the end of a bar: a button with their initials and name opens a popover with
 * the name, the links of {@link AccountLinks}, the language and the theme ({@link DisplayChoices}) and "Sign out".
 *
 * @example
 * ```tsx
 * <AccountMenu account={session.account} onSignOut={signOut} />
 * ```
 *
 * @param props - the account and how to sign out
 * @returns the menu
 */
export function AccountMenu({ account, onSignOut }: AccountMenuProps): ReactElement {
  const { t } = useTranslation();
  const id = `account-${useId().replace(/:/gu, "")}`;
  return (
    <AccountContext value={account}>
      <button
        type="button"
        popoverTarget={id}
        aria-label={`${t("account.yours")}: ${account.displayName}`}
        className="inline-flex h-9 items-center gap-2 rounded-full py-0.5 pr-0.5 pl-0.5 text-ui font-semibold text-foreground hover:bg-glass-hover sm:pr-3"
      >
        <span
          aria-hidden="true"
          className="figures inline-grid size-8 flex-none place-items-center rounded-full bg-primary text-caption font-semibold tracking-[-0.02em] text-primary-foreground"
        >
          {initialsOf(account.displayName)}
        </span>
        <span className="hidden max-w-[12rem] truncate sm:inline">{account.displayName}</span>
      </button>
      <div
        id={id}
        popover="auto"
        className="fixed inset-[60px_16px_auto_auto] m-0 max-h-[calc(100dvh-76px)] w-[248px] overflow-y-auto rounded-[12px] border border-border bg-card p-1.5 text-foreground shadow-[0_12px_32px_rgb(0_0_0/0.18)]"
      >
        <div className="border-b border-border px-2.5 pt-1.5 pb-2">
          <span className="block text-caption text-muted-foreground">{t("account.signedInAs")}</span>
          <span className="block truncate text-ui font-semibold">{account.displayName}</span>
          <span className="block truncate text-caption text-text-secondary">@{account.username}</span>
        </div>
        <AccountLinks />
        <div className="border-t border-border">
          <DisplayChoices />
        </div>
        <div className="border-t border-border pt-1">
          <button type="button" onClick={onSignOut} className={ITEM}>
            <LogOut className="size-4 text-text-secondary" strokeWidth={1.75} aria-hidden="true" />
            {t("account.signOut")}
          </button>
        </div>
      </div>
    </AccountContext>
  );
}

/**
 * The way in for a signed-out visitor: the sign-in, returning to the given address afterwards, and, while anyone may
 * register, the link to create an account right beside it, so a newcomer does not have to find it on the sign-in page.
 *
 * @param props - the sign-in's address, and whether registration is open
 * @returns the links
 */
export function SignInLink({ to, register = false }: { readonly to: string; readonly register?: boolean }): ReactElement {
  const { t } = useTranslation();
  const signIn = (
    <Link
      to={to}
      className="inline-flex h-9 items-center gap-1.5 rounded-[8px] border border-border bg-glass-selected px-3 text-ui font-semibold text-foreground shadow-[inset_0_1px_0_var(--glass-shine)] hover:bg-glass-hover"
    >
      <LogIn className="size-4" strokeWidth={1.75} aria-hidden="true" />
      {t("account.signIn")}
    </Link>
  );
  if (!register) return signIn;
  return (
    <span className="inline-flex items-center gap-1">
      <Link
        to="/register"
        aria-label={t("account.createAccount")}
        className="inline-flex h-9 items-center rounded-[8px] px-2.5 text-ui font-semibold text-text-secondary hover:bg-glass-hover hover:text-foreground"
      >
        <span className="max-sm:hidden">{t("account.createAccount")}</span>
        <span className="sm:hidden">{t("account.createAccountShort")}</span>
      </Link>
      {signIn}
    </span>
  );
}
