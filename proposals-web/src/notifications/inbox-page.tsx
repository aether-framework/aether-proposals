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
 * The inbox page: what happened in the proposals and topics the person follows, grouped by proposal, each entry a
 * sentence of who did what that opens the exact post.
 *
 * @packageDocumentation
 */

import {
  ArrowRight,
  ArrowRightLeft,
  AtSign,
  Ban,
  Check,
  CheckCheck,
  CircleCheck,
  CircleSlash,
  FileDiff,
  Mail,
  MailOpen,
  MessageSquare,
  MessageSquareCheck,
  Quote,
  TriangleAlert,
  UserCheck,
  UserPlus,
  type LucideIcon,
} from "lucide-react";
import { Fragment, useCallback, useEffect, useMemo, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { ApiClient } from "@/api/client.ts";
import { Link } from "@/app/router.tsx";
import { cn } from "@/lib/cn.ts";
import { formatMoment } from "@/lib/time.ts";
import {
  actorsByProject,
  appendPage,
  groupEntries,
  markEntries,
  replaceEntry,
  sentenceOf,
  type InboxGroup,
} from "@/notifications/inbox-model.ts";
import type { InboxEntry, InboxReason, NotificationsClient } from "@/notifications/notifications-client.ts";
import { announceInboxChanged } from "@/notifications/use-unread-count.ts";
import { Button } from "@/ui/button.tsx";
import { PlainPage, TEXT_LINK } from "@/ui/plain-page.tsx";

/** How many entries one page of the inbox asks for. */
export const INBOX_PAGE_SIZE = 50;

/** The icon and color of each reason; every reason is told in words too. */
const REASONS: Readonly<Record<InboxReason, { readonly icon: LucideIcon; readonly tone: string }>> = {
  mention: { icon: AtSign, tone: "text-accent-text" },
  quote: { icon: Quote, tone: "text-accent-text" },
  concern: { icon: TriangleAlert, tone: "text-state-concern-text" },
  decision: { icon: CircleCheck, tone: "text-state-done-text" },
  request: { icon: ArrowRightLeft, tone: "text-accent-text" },
  declined: { icon: CircleSlash, tone: "text-state-concern-text" },
  moved: { icon: ArrowRight, tone: "text-accent-text" },
  granted: { icon: CheckCheck, tone: "text-state-done-text" },
  answered: { icon: MessageSquareCheck, tone: "text-state-done-text" },
  member: { icon: UserPlus, tone: "text-accent-text" },
  position: { icon: Check, tone: "text-state-done-text" },
  joined: { icon: UserCheck, tone: "text-state-done-text" },
  version: { icon: FileDiff, tone: "text-accent-text" },
  activity: { icon: MessageSquare, tone: "text-muted-foreground" },
};

/** The icon and color of a position by its stance, as the proposal page shows the stance. */
const STANCE_LOOKS: Readonly<Record<string, { readonly icon: LucideIcon; readonly tone: string }>> = {
  support: { icon: Check, tone: "text-state-done-text" },
  concern: { icon: TriangleAlert, tone: "text-state-concern-text" },
  objection: { icon: Ban, tone: "text-state-objection-text" },
};

/**
 * Tells how long ago an instant was, in the page's language.
 *
 * @param iso - the instant
 * @param now - the present, in milliseconds
 * @param language - the language
 * @returns such as "3 hours ago"
 */
export function agoOf(iso: string, now: number, language: string): string {
  const seconds = Math.round((Date.parse(iso) - now) / 1000);
  const format = new Intl.RelativeTimeFormat(language, { numeric: "auto" });
  const steps: readonly [Intl.RelativeTimeFormatUnit, number][] = [
    ["year", 31_536_000],
    ["month", 2_592_000],
    ["week", 604_800],
    ["day", 86_400],
    ["hour", 3_600],
    ["minute", 60],
  ];
  for (const [unit, size] of steps) {
    if (Math.abs(seconds) >= size) return format.format(Math.trunc(seconds / size), unit);
  }
  return format.format(0, "minute");
}

/**
 * Puts a name, set apart, into a sentence that holds it as a placeholder.
 *
 * @param text - the sentence, with the name written as the marker
 * @param marker - the marker
 * @param name - the name
 * @returns the sentence's parts
 */
function withName(text: string, marker: string, name: ReactNode): ReactNode {
  const parts = text.split(marker);
  return parts.map((part, index) => (
    <Fragment key={index}>
      {part}
      {index < parts.length - 1 ? name : null}
    </Fragment>
  ));
}

/**
 * Writes a word with a capital first letter, to build a translation key from a name.
 *
 * @param word - the word
 * @returns the word with a capital first letter
 */
function capital(word: string): string {
  return word.charAt(0).toUpperCase() + word.slice(1);
}

/** The marker a name stands as in a sentence until it is set apart. */
const NAME = "\u0000";

/** What the inbox page needs. */
export interface InboxPageProps {
  /** The notifications client. */
  readonly client: NotificationsClient;
  /** The API, to name the people in the entries. */
  readonly api: Pick<ApiClient, "people">;
  /** Whether somebody is signed in; `null` while that is not known yet. */
  readonly signedIn: boolean | null;
  /** Whether all entries show, read ones too, or only the unread. */
  readonly all: boolean;
  /** The address of the sign-in, returning here. */
  readonly signInHref: string;
  /** What stands at the right end of the bar. */
  readonly end?: ReactNode;
  /** The present in milliseconds, for tests; the clock by default. */
  readonly now?: () => number;
}

/** The inbox while it loads. */
type Load =
  | { readonly status: "loading" }
  | { readonly status: "failed"; readonly asked: string }
  | { readonly status: "ready"; readonly asked: string; readonly entries: readonly InboxEntry[]; readonly next: string | null };

/**
 * The inbox page.
 *
 * @param props - the clients, the session, the filter and the bar's end
 * @returns the page
 */
export function InboxPage({ client, api, signedIn, all, signInHref, end = null, now = Date.now }: InboxPageProps): ReactElement {
  const { t, i18n } = useTranslation();
  const [loaded, setLoad] = useState<Load>({ status: "loading" });
  const [names, setNames] = useState<ReadonlyMap<string, string>>(new Map());
  const [more, setMore] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  // What is shown answers the filter and attempt asked for; an answer to an earlier question counts as loading.
  const asked = `${String(all)}/${String(attempt)}`;
  const load: Load = loaded.status !== "loading" && loaded.asked === asked ? loaded : { status: "loading" };
  useEffect(() => {
    if (signedIn !== true) return;
    let live = true;
    client.inbox({ unread: !all, limit: INBOX_PAGE_SIZE }).then(
      (page) => {
        if (live) setLoad({ status: "ready", asked, entries: page.items, next: page.nextCursor });
      },
      () => {
        if (live) setLoad({ status: "failed", asked });
      },
    );
    return () => {
      live = false;
    };
  }, [client, all, signedIn, asked]);

  const entries = load.status === "ready" ? load.entries : null;
  useEffect(() => {
    if (entries === null) return;
    let live = true;
    // Entries name their actor; only an entry without a name (the account is gone) asks the project.
    const wanted = actorsByProject(entries.filter((entry) => entry.lastActorName === null && !names.has(entry.lastActor)));
    if (wanted.size === 0) return;
    Promise.all([...wanted.entries()].map(([project, ids]) => api.people(project, ids).catch(() => []))).then((pages) => {
      if (!live) return;
      setNames((known) => new Map([...known, ...pages.flat().map((person) => [person.id, person.displayName] as const)]));
    });
    return () => {
      live = false;
    };
  }, [api, entries, names]);

  const change = useCallback(
    (update: (entries: readonly InboxEntry[]) => readonly InboxEntry[]) =>
      setLoad((current) => (current.status === "ready" ? { ...current, entries: update(current.entries) } : current)),
    [],
  );

  const mark = useCallback(
    (entry: InboxEntry, unread: boolean) => {
      const before = entry;
      change((list) => markEntries(list, new Set([entry.id]), unread, new Date(now()).toISOString()));
      setNotice(null);
      (unread ? client.markUnread(entry.id) : client.markRead(entry.id)).then(
        (changed) => {
          change((list) => replaceEntry(list, changed));
          announceInboxChanged();
        },
        () => {
          change((list) => replaceEntry(list, before));
          setNotice(t("inbox.markFailed"));
        },
      );
    },
    [change, client, now, t],
  );

  const markAll = () => {
    if (load.status !== "ready") return;
    const before = load.entries;
    change((list) => markEntries(list, "all", false, new Date(now()).toISOString()));
    setNotice(null);
    client.markAllRead().then(
      (count) => {
        setNotice(t("inbox.markedAll", { count }));
        announceInboxChanged();
      },
      () => {
        change(() => before);
        setNotice(t("inbox.markFailed"));
      },
    );
  };

  const loadMore = () => {
    if (load.status !== "ready" || load.next === null || more) return;
    setMore(true);
    client.inbox({ unread: !all, cursor: load.next, limit: INBOX_PAGE_SIZE }).then(
      (page) => {
        setMore(false);
        setLoad((current) => (current.status === "ready" ? { ...current, entries: appendPage(current.entries, page.items), next: page.nextCursor } : current));
      },
      () => {
        setMore(false);
        setNotice(t("inbox.moreFailed"));
      },
    );
  };

  const open = (entry: InboxEntry) => {
    if (entry.unread) {
      // Opening the post is reading it; the inbox follows, and a failure here costs nothing but the mark.
      client.markRead(entry.id).then(announceInboxChanged, () => undefined);
    }
  };

  const groups = useMemo(() => (entries === null ? [] : groupEntries(entries)), [entries]);
  const unread = entries?.filter((entry) => entry.unread).length ?? 0;
  const present = now();

  const nameOf = (entry: InboxEntry): ReactNode => {
    const name = entry.lastActorName ?? names.get(entry.lastActor) ?? t("people.unknown", { id: entry.lastActor.slice(0, 8) });
    return (
      <b className="font-semibold text-foreground">
        {entry.lastAgent === null ? name : t("inbox.byAgent", { name, agent: entry.lastAgent })}
      </b>
    );
  };

  return (
    <PlainPage title={t("inbox.pageTitle")} end={end}>
      <div className="flex flex-wrap items-end justify-between gap-x-4 gap-y-3">
        <h1 className="text-title font-semibold">{t("inbox.title")}</h1>
        {signedIn === true ? (
          <div className="flex items-center gap-2">
            <nav aria-label={t("inbox.filter")} className="flex rounded-[10px] border border-border bg-glass-band p-0.5">
              {[
                { to: "/inbox", label: t("inbox.unread"), current: !all },
                { to: "/inbox?show=all", label: t("inbox.all"), current: all },
              ].map((tab) => (
                <Link
                  key={tab.to}
                  to={tab.to}
                  aria-current={tab.current ? "page" : undefined}
                  className={`inline-flex h-8 items-center rounded-[8px] px-3 text-ui ${
                    tab.current ? "bg-glass-selected font-semibold text-foreground shadow-[inset_0_1px_0_var(--glass-shine)]" : "text-text-secondary hover:text-foreground"
                  }`}
                >
                  {tab.label}
                </Link>
              ))}
            </nav>
            <Button variant="ghost" onClick={markAll} disabled={unread === 0} className="h-9 px-3">
              <MailOpen className="size-4" strokeWidth={1.75} aria-hidden="true" />
              {t("inbox.markAll")}
            </Button>
          </div>
        ) : null}
      </div>
      <p aria-live="polite" className={notice === null ? "sr-only" : "mt-3 text-ui text-text-secondary"}>
        {notice ?? ""}
      </p>

      {signedIn === false ? (
        <div className="glass-pane-strong mt-6 rounded-[16px] p-6">
          <p className="text-post">{t("inbox.signInFirst")}</p>
          <Link to={signInHref} className={`${TEXT_LINK} mt-3 inline-block`}>
            {t("account.signIn")}
          </Link>
        </div>
      ) : load.status === "failed" ? (
        <div className="glass-pane-strong mt-6 flex flex-wrap items-center gap-3 rounded-[16px] p-6">
          <p role="alert" className="text-post">
            {t("inbox.failed")}
          </p>
          <Button onClick={() => setAttempt((value) => value + 1)}>{t("page.retry")}</Button>
        </div>
      ) : signedIn === null || load.status === "loading" ? (
        <p className="mt-6 text-ui text-muted-foreground" aria-busy="true">
          {t("inbox.loading")}
        </p>
      ) : groups.length === 0 ? (
        <div className="glass-pane-strong mt-6 rounded-[16px] p-6">
          <p className="text-post">{all ? t("inbox.emptyAll") : t("inbox.emptyUnread")}</p>
          <p className="mt-1 text-ui text-text-secondary">{all ? t("inbox.emptyAllHint") : t("inbox.emptyUnreadHint")}</p>
          {all ? null : (
            <Link to="/inbox?show=all" className={`${TEXT_LINK} mt-3 inline-block`}>
              {t("inbox.showAll")}
            </Link>
          )}
        </div>
      ) : (
        <div className="glass-pane-strong mt-6 overflow-hidden rounded-[16px]">
          {groups.map((group) => (
            <GroupView key={group.key} group={group} present={present} language={i18n.language} nameOf={nameOf} onMark={mark} onOpen={open} />
          ))}
          {load.next !== null ? (
            <div className="border-t border-border p-3 text-center">
              <Button variant="ghost" onClick={loadMore} disabled={more}>
                {more ? t("inbox.loadingMore") : t("inbox.more")}
              </Button>
            </div>
          ) : null}
        </div>
      )}
    </PlainPage>
  );
}

/**
 * One proposal or topic with its entries.
 *
 * @param props - the group, the present, the language, how to name the actor, and what marking and opening do
 * @returns the group
 */
function GroupView({
  group,
  present,
  language,
  nameOf,
  onMark,
  onOpen,
}: {
  readonly group: InboxGroup;
  readonly present: number;
  readonly language: string;
  readonly nameOf: (entry: InboxEntry) => ReactNode;
  readonly onMark: (entry: InboxEntry, unread: boolean) => void;
  readonly onOpen: (entry: InboxEntry) => void;
}): ReactElement {
  const { t } = useTranslation();
  const first = group.entries[0] as InboxEntry;
  const page = first.link.split("#")[0] ?? first.link;
  const membership = group.entries.every((entry) => entry.reason === "member" || entry.reason === "joined");
  return (
    <section aria-labelledby={`inbox-${group.key}`} className="border-t border-border px-4 pt-3.5 pb-2 first:border-t-0 sm:px-5">
      <h2 id={`inbox-${group.key}`} className="flex min-w-0 items-baseline gap-2 text-ui">
        <Link to={page} onClick={() => group.entries.forEach(onOpen)} className="flex min-w-0 items-baseline gap-2 rounded-[4px] hover:underline hover:underline-offset-[3px]">
          {group.label !== null ? <span className="ident flex-none text-muted-foreground">{group.label}</span> : null}
          <span className="truncate font-semibold text-foreground">{membership ? group.projectName : group.title}</span>
        </Link>
        {membership ? null : (
          <span className="ml-auto flex-none text-caption text-muted-foreground">
            {group.label === null ? t("inbox.topicIn", { project: group.projectName }) : group.projectName}
          </span>
        )}
      </h2>
      <ul className="mt-1">
        {group.entries.map((entry) => {
          const reason = (entry.reason === "position" ? STANCE_LOOKS[entry.to ?? ""] : undefined) ?? REASONS[entry.reason];
          const Icon = reason.icon;
          const sentence = sentenceOf(entry);
          const text = t(`inbox.said${capital(sentence.key)}`, {
            name: NAME,
            count: sentence.count,
            to: entry.to ?? "",
            version: entry.version ?? 0,
            project: entry.projectName,
            role: entry.to === "reader" ? t("inbox.roleReader") : t("inbox.roleMember"),
          });
          const excerpt = entry.reason === "member" ? t("inbox.memberHint") : entry.excerpt;
          return (
            <li key={entry.id} className="group/entry -mx-2 flex items-center gap-1 rounded-[10px] hover:bg-glass-hover">
              <Link
                to={entry.link}
                onClick={() => onOpen(entry)}
                className="flex min-w-0 flex-1 items-start gap-2.5 rounded-[10px] px-2 py-2"
              >
                <Icon className={cn("mt-[3px] size-4 flex-none", reason.tone)} strokeWidth={1.75} aria-hidden="true" />
                <span className="min-w-0 flex-1">
                  <span className={`block text-ui ${entry.unread ? "text-foreground" : "text-text-secondary"}`}>
                    <span className="sr-only">{t(`inbox.reason${capital(entry.reason)}`)}: </span>
                    {withName(text, NAME, nameOf(entry))}
                  </span>
                  {excerpt !== null ? <span className="mt-0.5 block truncate text-caption text-text-secondary">{excerpt}</span> : null}
                  <span className="block text-caption text-muted-foreground">
                    <time dateTime={entry.updatedAt} title={formatMoment(entry.updatedAt, language)}>
                      {agoOf(entry.updatedAt, present, language)}
                    </time>
                    {entry.unread ? <span className="sr-only"> · {t("inbox.unreadMark")}</span> : null}
                  </span>
                </span>
                {entry.unread ? <span className="mt-[7px] size-2 flex-none rounded-full bg-primary" aria-hidden="true" /> : null}
              </Link>
              <button
                type="button"
                onClick={() => onMark(entry, !entry.unread)}
                aria-label={entry.unread ? t("inbox.markRead") : t("inbox.markUnread")}
                title={entry.unread ? t("inbox.markRead") : t("inbox.markUnread")}
                className="mr-1 inline-grid size-8 flex-none place-items-center rounded-[8px] text-muted-foreground opacity-70 transition-opacity duration-150 group-hover/entry:opacity-100 hover:bg-glass-selected hover:text-foreground focus-visible:opacity-100"
              >
                {entry.unread ? <MailOpen className="size-4" strokeWidth={1.75} aria-hidden="true" /> : <Mail className="size-4" strokeWidth={1.75} aria-hidden="true" />}
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

