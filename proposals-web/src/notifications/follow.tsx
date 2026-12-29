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
 * Following a proposal or a project: the quiet watch button in a proposal's discussion, the watch menu beside a
 * project's name, and the Atom feed link.
 *
 * @packageDocumentation
 */

import { Bell, BellOff, BellRing, Copy, Rss } from "lucide-react";
import { useContext, useEffect, useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { AccountContext } from "@/account/account-menu.tsx";
import type { ApiClient } from "@/api/client.ts";
import { Link, pathOf } from "@/app/router.tsx";
import { cn } from "@/lib/cn.ts";
import { feedAddressOf, useRememberedFeed } from "@/notifications/feed-key.ts";
import { feedPath, type NotificationsClient, type WatchLevel, type WatchState, type WatchTarget } from "@/notifications/notifications-client.ts";
import { WATCH_CHANGED, type WatchChange } from "@/notifications/watch-events.ts";

/** The look of the small controls beside a title, without a text color. */
const QUIET_SHAPE =
  "inline-flex h-8 flex-none items-center gap-1.5 rounded-[8px] px-2 text-ui transition-colors duration-150 hover:bg-glass-hover hover:text-foreground disabled:cursor-not-allowed disabled:opacity-55";

/**
 * Returns the classes of a small control beside a title.
 *
 * @param active - whether the control shows a choice the person made, which stands out in the text color and its
 *     icon; the weight stays the same, so the control keeps the size of its neighbors
 * @returns the class list
 */
function quiet(active: boolean): string {
  return cn(QUIET_SHAPE, active ? "text-foreground" : "text-text-secondary");
}

/** The watch while it is read or changed. */
type Load = { readonly status: "loading" } | { readonly status: "ready"; readonly state: WatchState } | { readonly status: "failed" };

/**
 * Reads the watch on one item and changes it, keeping the shown state true to the server's answer. It reads again
 * when the page says the server may have changed the watch on the item, as writing a post does.
 *
 * @param client - the notifications client
 * @param project - the project key
 * @param target - project, proposal or discussion
 * @param number - the proposal or discussion number; 0 for the project
 * @returns the state, whether a change is under way, a failure note, and the change
 */
function useWatch(client: NotificationsClient, project: string, target: WatchTarget, number: number) {
  const [load, setLoad] = useState<Load>({ status: "loading" });
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let live = true;
    let asked = 0;
    const read = () => {
      const mine = ++asked;
      client.watch(project, target, number).then(
        (state) => {
          if (live && mine === asked) setLoad({ status: "ready", state });
        },
        () => {
          // A failed second reading keeps the state already shown.
          if (live && mine === asked) setLoad((before) => (before.status === "ready" ? before : { status: "failed" }));
        },
      );
    };
    const changed = (event: Event) => {
      const detail = (event as CustomEvent<WatchChange>).detail;
      if (target === "proposal" && detail.project === project && detail.number === number) read();
    };
    read();
    window.addEventListener(WATCH_CHANGED, changed);
    return () => {
      live = false;
      window.removeEventListener(WATCH_CHANGED, changed);
    };
  }, [client, project, target, number]);
  const change = (level: WatchLevel | null) => {
    if (busy) return;
    setBusy(true);
    setFailed(false);
    const sent =
      level === null
        ? client.unwatch(project, target, number).then(() => client.watch(project, target, number))
        : client.setWatch(project, target, number, level);
    sent.then(
      (state) => {
        setBusy(false);
        setLoad({ status: "ready", state });
      },
      () => {
        // The shown state stays the one the server last confirmed.
        setBusy(false);
        setFailed(true);
      },
    );
  };
  return { load, busy, failed, change };
}

/** What the proposal's watch button needs. */
export interface ProposalWatchProps {
  /** The notifications client. */
  readonly client: NotificationsClient;
  /** The project key. */
  readonly project: string;
  /** The proposal number. */
  readonly number: number;
}

/**
 * The watch button of a proposal: pressed, every post reaches the person; released, only mentions and the decision.
 * A proposal muted elsewhere (by an agent, say) shows as muted and is watched again by pressing.
 *
 * @param props - the client and the proposal
 * @returns the button, or nothing until the watch is known
 */
export function ProposalWatch({ client, project, number }: ProposalWatchProps): ReactElement | null {
  return <ThreadWatch client={client} project={project} target="proposal" number={number} />;
}

/** What the topic's watch button needs. */
export interface TopicWatchProps {
  /** The notifications client. */
  readonly client: NotificationsClient;
  /** The project key. */
  readonly project: string;
  /** The topic's discussion number. */
  readonly number: number;
}

/**
 * The watch button of a general topic: pressed, every post reaches the person; released, only mentions of them.
 *
 * @param props - the client and the topic
 * @returns the button, or nothing until the watch is known
 */
export function TopicWatch({ client, project, number }: TopicWatchProps): ReactElement | null {
  return <ThreadWatch client={client} project={project} target="discussion" number={number} />;
}

/**
 * The watch button of a proposal or a topic, with the hints that say what each level brings.
 *
 * @param props - the client, the project, whether a proposal or a topic, and its number
 * @returns the button, or nothing until the watch is known
 */
function ThreadWatch({ client, project, target, number }: { readonly client: NotificationsClient; readonly project: string; readonly target: "proposal" | "discussion"; readonly number: number }): ReactElement | null {
  const { t } = useTranslation();
  const { load, busy, failed, change } = useWatch(client, project, target, number);
  if (load.status !== "ready") return null;
  const level = load.state.level;
  const watching = level === "all";
  const muted = level === "none";
  const Icon = watching ? BellRing : muted ? BellOff : Bell;
  const hint =
    target === "proposal"
      ? watching
        ? t("watch.proposalOnHint")
        : muted
          ? t("watch.proposalMutedHint")
          : t("watch.proposalOffHint")
      : watching
        ? t("watch.topicOnHint")
        : muted
          ? t("watch.topicMutedHint")
          : t("watch.topicOffHint");
  return (
    <span className="inline-flex items-center">
      <button
        type="button"
        aria-pressed={watching}
        disabled={busy}
        title={hint}
        aria-description={hint}
        onClick={() => change(watching ? "important" : "all")}
        className={quiet(watching)}
      >
        <Icon className="size-4" strokeWidth={1.75} aria-hidden="true" />
        {/* The lower level is a watch of its own; read as plain "Watch" it looked like no watch at all. */}
        {watching ? t("watch.watching") : muted ? t("watch.muted") : level === "important" ? t("watch.mentionsOnly") : t("watch.watch")}
      </button>
      <span aria-live="polite" className={failed ? "text-caption text-state-objection-text" : "sr-only"}>
        {failed ? t("watch.failed") : ""}
      </span>
    </span>
  );
}

/** A choice of the project's watch menu, by what it does on the server. */
type ProjectChoice = "all" | "important" | "default" | "none";

/**
 * Says which choice a project's watch stands for.
 *
 * @param state - the watch on the project
 * @returns the choice
 */
export function projectChoiceOf(state: WatchState): ProjectChoice {
  return state.level === null ? "default" : state.level;
}

/** What the project's watch menu needs. */
export interface ProjectWatchProps {
  /** The notifications client. */
  readonly client: NotificationsClient;
  /** The project key. */
  readonly project: string;
}

/**
 * The watch menu of a project: everything, decisions, only what involves the person, or muted. Muting a project
 * never silences a mention by name; the menu says so.
 *
 * @param props - the client and the project
 * @returns the button and its menu, or nothing until the watch is known
 */
export function ProjectWatch({ client, project }: ProjectWatchProps): ReactElement | null {
  const { t } = useTranslation();
  const menu = useId();
  const { load, busy, failed, change } = useWatch(client, project, "project", 0);
  if (load.status !== "ready") return null;
  const chosen = projectChoiceOf(load.state);
  const Icon = chosen === "none" ? BellOff : chosen === "default" ? Bell : BellRing;
  const choices: readonly { readonly value: ProjectChoice; readonly label: string; readonly hint: string }[] = [
    { value: "all", label: t("watch.projectAll"), hint: t("watch.projectAllHint") },
    { value: "important", label: t("watch.projectImportant"), hint: t("watch.projectImportantHint") },
    { value: "default", label: t("watch.projectDefault"), hint: t("watch.projectDefaultHint") },
    { value: "none", label: t("watch.projectMuted"), hint: t("watch.projectMutedHint") },
  ];
  return (
    <>
      <button type="button" popoverTarget={menu} disabled={busy} className={quiet(chosen !== "default")}>
        <Icon className="size-4" strokeWidth={1.75} aria-hidden="true" />
        <span className="max-sm:sr-only">
          {chosen === "none" ? t("watch.muted") : chosen === "default" ? t("watch.watch") : t("watch.watching")}
        </span>
      </button>
      <div
        id={menu}
        popover="auto"
        className="fixed inset-[64px_auto_auto_50%] m-0 w-[min(320px,calc(100vw-24px))] -translate-x-1/2 rounded-[12px] border border-border bg-card p-1.5 text-foreground shadow-[0_12px_32px_rgb(0_0_0/0.18)]"
      >
        <fieldset>
          <legend className="mb-1 px-2 pt-1 text-caption font-semibold text-muted-foreground">{t("watch.projectLegend")}</legend>
          {choices.map((choice) => (
            <label
              key={choice.value}
              className="flex cursor-pointer items-start gap-2.5 rounded-[8px] px-2 py-2 hover:bg-glass-hover has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-ring"
            >
              <input
                type="radio"
                name={`${menu}-level`}
                value={choice.value}
                checked={choice.value === chosen}
                disabled={busy}
                onChange={() => change(choice.value === "default" ? null : choice.value)}
                className="mt-[3px] size-3.5 flex-none accent-[var(--accent-text)] focus-visible:outline-none"
              />
              <span className="min-w-0">
                <span className="block text-ui font-semibold">{choice.label}</span>
                <span className="block text-caption text-text-secondary">{choice.hint}</span>
              </span>
            </label>
          ))}
        </fieldset>
        <p aria-live="polite" className={failed ? "px-2 pt-1 pb-1.5 text-caption text-state-objection-text" : "sr-only"}>
          {failed ? t("watch.failed") : ""}
        </p>
      </div>
    </>
  );
}

/** What the feed link needs. */
export interface FeedLinkProps {
  /** The project key. */
  readonly project: string;
  /** The proposal number, or `null` for the project's feed. */
  readonly proposal?: number | null;
  /** Whether the project is public; a private project's feed needs the person's feed key from the account page. */
  readonly visibility: "public" | "private";
  /** Where the account page with the feed addresses is; its notifications section by default. */
  readonly accountHref?: string;
}

/**
 * The button for an Atom feed. A feed is meant for a feed reader, not for the browser, which shows it as raw XML; so
 * the button opens a short note with the feed's ready address and a button that copies it, and the raw feed stays one
 * link away. A private project's feed needs the person's feed key: once this browser made one, the note fills in the
 * project's or the proposal's own private address; before that it says why and leads to the account page that makes
 * the key.
 *
 * @param props - the project, the proposal and the visibility
 * @returns the link, or the button with its note
 */
export function FeedLink({ project, proposal = null, visibility, accountHref = pathOf({ page: "account", section: "notifications" }) }: FeedLinkProps): ReactElement {
  const { t } = useTranslation();
  const note = useId();
  const account = useContext(AccountContext);
  const remembered = useRememberedFeed(account?.id ?? null);
  const hint = proposal === null ? t("feed.projectHint") : t("feed.proposalHint");
  if (visibility === "private" && remembered !== null) {
    const address = feedAddressOf(remembered, project, proposal);
    return <FeedNote note={note} address={address} href={address} hint={hint} title={t("feed.privateReadyTitle")} text={t("feed.privateReadyText")} />;
  }
  if (visibility === "private") {
    return (
      <>
        <button type="button" popoverTarget={note} title={t("feed.privateHint")} className={quiet(false)}>
          <Rss className="size-4" strokeWidth={1.75} aria-hidden="true" />
          <span className="max-sm:sr-only">{t("feed.label")}</span>
        </button>
        <div
          id={note}
          popover="auto"
          role="dialog"
          aria-labelledby={`${note}-title`}
          className="fixed inset-[64px_auto_auto_50%] m-0 w-[min(340px,calc(100vw-24px))] -translate-x-1/2 rounded-[12px] border border-border bg-card p-4 text-foreground shadow-[0_12px_32px_rgb(0_0_0/0.18)]"
        >
          <p id={`${note}-title`} className="text-ui font-semibold">
            {t("feed.privateTitle")}
          </p>
          <p className="mt-1.5 text-caption text-text-secondary">{t("feed.privateText")}</p>
          <Link
            to={accountHref}
            className="mt-3 inline-flex h-9 items-center gap-1.5 rounded-[8px] bg-primary px-3 text-ui font-semibold text-primary-foreground hover:bg-primary-hover active:brightness-95"
          >
            <Rss className="size-4" strokeWidth={1.75} aria-hidden="true" />
            {t("feed.getKey")}
          </Link>
        </div>
      </>
    );
  }
  const path = feedPath(project, proposal);
  return <FeedNote note={note} address={new URL(path, window.location.origin).href} href={path} hint={hint} title={t("feed.publicTitle")} text={t("feed.publicText")} />;
}

/** What a feed note shows. */
interface FeedNoteProps {
  /** The note's id. */
  readonly note: string;
  /** The full address to paste into a feed reader. */
  readonly address: string;
  /** Where the link to the raw feed goes. */
  readonly href: string;
  /** What the feed holds. */
  readonly hint: string;
  /** The note's heading. */
  readonly title: string;
  /** What to do with the address. */
  readonly text: string;
}

/**
 * The feed button with its note: the ready address to paste into a feed reader and a button that copies it.
 *
 * @param props - the note's id, the address, the raw feed's link, the hint and the note's words
 * @returns the button and its note
 */
function FeedNote({ note, address, href, hint, title, text }: FeedNoteProps): ReactElement {
  const { t } = useTranslation();
  const [copied, setCopied] = useState<"no" | "yes" | "failed">("no");
  const copy = () => {
    const clipboard = navigator.clipboard as Clipboard | undefined;
    if (clipboard === undefined) {
      setCopied("failed");
      return;
    }
    clipboard.writeText(address).then(
      () => setCopied("yes"),
      () => setCopied("failed"),
    );
  };
  return (
    <>
      <button type="button" popoverTarget={note} title={hint} onClick={() => setCopied("no")} className={quiet(false)}>
        <Rss className="size-4" strokeWidth={1.75} aria-hidden="true" />
        <span className="max-sm:sr-only">{t("feed.label")}</span>
      </button>
      <div
        id={note}
        popover="auto"
        role="dialog"
        aria-labelledby={`${note}-title`}
        className="fixed inset-[64px_auto_auto_50%] m-0 w-[min(380px,calc(100vw-24px))] -translate-x-1/2 rounded-[12px] border border-border bg-card p-4 text-foreground shadow-[0_12px_32px_rgb(0_0_0/0.18)]"
      >
        <p id={`${note}-title`} className="text-ui font-semibold">
          {title}
        </p>
        <p className="mt-1.5 text-caption text-text-secondary">{hint} {text}</p>
        <label className="mt-3 block">
          <span className="sr-only">{t("feed.address")}</span>
          <input
            readOnly
            value={address}
            onFocus={(event) => event.currentTarget.select()}
            className="h-9 w-full rounded-[8px] border border-border bg-background px-2.5 font-mono text-caption text-foreground"
          />
        </label>
        <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-2">
          <button
            type="button"
            onClick={copy}
            className="inline-flex h-9 items-center gap-1.5 rounded-[8px] bg-primary px-3 text-ui font-semibold text-primary-foreground hover:bg-primary-hover active:brightness-95"
          >
            <Copy className="size-4" strokeWidth={1.75} aria-hidden="true" />
            {t("feed.copy")}
          </button>
          <a href={href} type="application/atom+xml" className="rounded-[4px] text-caption font-semibold text-accent-text underline underline-offset-[3px]">
            {t("feed.open")}
          </a>
        </div>
        <p aria-live="polite" className={copied === "no" ? "sr-only" : cn("mt-2 text-caption", copied === "failed" ? "text-state-objection-text" : "text-text-secondary")}>
          {copied === "yes" ? t("feed.copied") : copied === "failed" ? t("feed.copyFailed") : ""}
        </p>
      </div>
    </>
  );
}

/** What the follow controls of a proposal need. */
export interface ProposalFollowProps {
  /** The notifications client. */
  readonly client: NotificationsClient;
  /** The API, to learn whether the project is public. */
  readonly api: Pick<ApiClient, "project">;
  /** The project key. */
  readonly project: string;
  /** The proposal number. */
  readonly number: number;
  /** Whether somebody is signed in; only they can watch. */
  readonly signedIn: boolean;
}

/**
 * The follow controls of a proposal's discussion: the watch button for the signed-in person and the proposal's feed.
 *
 * @param props - the clients, the proposal and whether somebody is signed in
 * @returns the controls
 */
export function ProposalFollow({ client, api, project, number, signedIn }: ProposalFollowProps): ReactElement {
  const [visibility, setVisibility] = useState<"public" | "private" | null>(null);
  useEffect(() => {
    let live = true;
    api.project(project).then(
      (found) => {
        if (live) setVisibility(found.visibility);
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, project]);
  return (
    <span className="inline-flex items-center gap-0.5">
      {signedIn ? <ProposalWatch client={client} project={project} number={number} /> : null}
      {visibility === null ? null : <FeedLink project={project} proposal={number} visibility={visibility} />}
    </span>
  );
}

/** What the follow controls of a project need. */
export interface ProjectFollowProps {
  /** The notifications client. */
  readonly client: NotificationsClient;
  /** The project key. */
  readonly project: string;
  /** Whether the project is public. */
  readonly visibility: "public" | "private";
  /** Whether somebody is signed in; only they can watch. */
  readonly signedIn: boolean;
}

/**
 * The follow controls beside a project's name: the watch menu for the signed-in person and the project's feed.
 *
 * @param props - the client, the project and whether somebody is signed in
 * @returns the controls
 */
export function ProjectFollow({ client, project, visibility, signedIn }: ProjectFollowProps): ReactElement {
  return (
    <span className="inline-flex items-center gap-0.5">
      {signedIn ? <ProjectWatch client={client} project={project} /> : null}
      <FeedLink project={project} visibility={visibility} />
    </span>
  );
}
