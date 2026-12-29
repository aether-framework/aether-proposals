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
 * The page of a general topic: a discussion of a project that belongs to no proposal, such as a question or an idea
 * before it becomes a proposal. It shows the same discussion pane as a proposal page, without the text beside it.
 *
 * @packageDocumentation
 */

import { ArrowLeft, ArrowRight, CircleCheck, CircleDot } from "lucide-react";
import { useMemo, useEffect, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import type * as Api from "@/api/types.ts";
import { Link, navigate, pathOf } from "@/app/router.tsx";
import { GlassBackground } from "@/glass/glass-background.tsx";
import type { SuggestPeople } from "@/mentions/use-mention-completion.tsx";
import { announceInboxChanged } from "@/notifications/use-unread-count.ts";
import { initialsOf, postOf, quotedPostOf, replyingOf, seqOf, tintOf } from "@/pages/proposal/api-source.ts";
import { formatDay } from "@/lib/time.ts";
import { DiscussionPane, type DiscussionData } from "@/pages/proposal/discussion-pane.tsx";
import type { Person, ReplyDraft } from "@/pages/proposal/proposal-source.ts";
import { PostManageContext, type PostManageValue } from "@/pages/proposal/review/post-manage.tsx";
import { displayNumber } from "@/pages/project-settings/new-project-page.tsx";
import { PromoteDialog, ResolveDialog } from "@/pages/topic/topic-actions.tsx";
import { AppBar } from "@/ui/app-bar.tsx";
import { Button } from "@/ui/button.tsx";
import { ProjectCrumbs } from "@/ui/project-crumbs.tsx";

/**
 * What the topic page needs.
 */
export interface TopicPageProps {
  /** The server's client. */
  readonly api: ApiClient;
  /** The project's key. */
  readonly project: string;
  /** The topic's discussion number. */
  readonly discussion: number;
  /** The address of the sign-in, returning here. */
  readonly signInHref: string;
  /** Finds the people to mention while a post is written; `null` to write mentions without completion. */
  readonly suggestPeople?: SuggestPeople | null;
  /** What stands at the end of the top bar: the inbox and the person's menu, or the sign-in. */
  readonly end?: ReactNode;
  /** The follow controls of the topic, such as its watch button; absent for none. */
  readonly follow?: ReactNode;
}

/** How a topic was resolved, as the page shows it. */
interface Resolved {
  /** Who resolved it. */
  readonly name: string;
  /** When. */
  readonly at: string;
  /** The closing line; may be empty. */
  readonly note: string;
}

/** A loaded topic: what the page shows of it. */
interface Topic {
  /** The project's name. */
  readonly projectName: string;
  /** The topic's title. */
  readonly title: string;
  /** When it was opened, or `null` if the server did not say. */
  readonly openedAt: string | null;
  /** Who started it, or `null` if the server did not say. */
  readonly starter: string | null;
  /** How it was resolved, or `null` while it is open. */
  readonly resolved: Resolved | null;
  /** The proposal it became, or `null`. */
  readonly promotedTo: number | null;
  /** The display number of the proposal it became, or `null`. */
  readonly promotedName: string | null;
  /** Whether the person may resolve it or open it again. */
  readonly mayResolve: boolean;
  /** Whether the person may turn it into a proposal now. */
  readonly mayPromote: boolean;
  /** Whether the person moderates its posts. */
  readonly moderates: boolean;
  /** What the discussion pane reads. */
  readonly data: DiscussionData;
  /** The person looking, or `null` when nobody is signed in. */
  readonly viewer: Person | null;
  /** The number of the newest post. */
  readonly lastSeq: number;
  /** The number of the newest post the person has read, or 0. */
  readonly readSeq: number;
}

/** Where the page stands. */
type State = { readonly status: "loading" } | { readonly status: "missing" } | { readonly status: "failed" } | { readonly status: "ready"; readonly topic: Topic };

/**
 * Loads a topic with its posts and the names of the people who wrote them.
 *
 * @param api - the server's client
 * @param project - the project's key
 * @param number - the discussion number
 * @param unknownName - the name of a person whose name is not readable, by id
 * @returns the topic, or the number of the proposal whose discussion this is
 */
async function loadTopic(api: ApiClient, project: string, number: number, unknownName: (id: string) => string): Promise<Topic | { readonly proposal: number }> {
  const [session, found, discussion, posts] = await Promise.all([api.session(), api.project(project), api.discussion(project, number), api.allPosts(project, number)]);
  if (discussion.proposal !== null && discussion.proposal !== undefined) return { proposal: discussion.proposal };
  const me = session.status === "signed-in" ? session.account : null;
  const others = [discussion.createdBy?.person, discussion.resolution?.by.person].filter((id): id is string => id !== undefined);
  const ids = [...new Set([...posts.map((post) => post.author.person), ...others])];
  const named: readonly Api.PersonName[] = ids.length === 0 ? [] : await api.people(project, ids).catch(() => []);
  const names = new Map(named.map((entry) => [entry.id, entry.displayName]));
  if (me !== null) names.set(me.id, me.displayName);
  const people = new Map<string, Person>();
  const person = (id: string): Person => {
    let known = people.get(id);
    if (known === undefined) {
      const name = names.get(id) ?? unknownName(id);
      known = { id, name, initials: names.has(id) ? initialsOf(name) : id.slice(0, 2).toUpperCase(), tint: tintOf(id) };
      people.set(id, known);
    }
    return known;
  };
  const shown = posts.filter((post) => post.body !== null).map((post) => postOf(post, person, (key) => key, 0));
  return {
    projectName: found.name,
    title: discussion.title ?? "",
    openedAt: discussion.createdAt ?? null,
    starter: discussion.createdBy === undefined ? null : person(discussion.createdBy.person).name,
    resolved:
      discussion.resolution === null || discussion.resolution === undefined
        ? null
        : { name: person(discussion.resolution.by.person).name, at: discussion.resolution.at, note: discussion.resolution.note },
    promotedTo: discussion.promotedTo ?? null,
    promotedName: discussion.promotedTo === null || discussion.promotedTo === undefined ? null : displayNumber(found.numberPrefix, found.numberWidth ?? 4, discussion.promotedTo),
    mayResolve: discussion.mayResolve === true,
    mayPromote: discussion.mayPromote === true,
    moderates: discussion.mayModerate === true,
    data: { posts: shown, reviewRound: null, replying: replyingOf(me !== null, discussion), proposal: null },
    viewer: me === null ? null : person(me.id),
    lastSeq: discussion.lastSeq,
    readSeq: discussion.read?.lastReadSeq ?? 0,
  };
}

/**
 * Shows a general topic of a project with its discussion, and lets the person reply.
 *
 * A discussion that belongs to a proposal is shown on the proposal's page, so its address leads there. What the
 * person sees is marked as read, so the inbox entry that led here counts as read.
 *
 * @param props - the client, the project and the topic's number, the sign-in address and the top bar's end
 * @returns the page
 */
export function TopicPage({ api, project, discussion, signInHref, suggestPeople = null, end = null, follow = null }: TopicPageProps): ReactElement {
  const { t, i18n } = useTranslation();
  const [state, setState] = useState<State>({ status: "loading" });
  const [attempt, setAttempt] = useState(0);
  const [dialog, setDialog] = useState<"resolve" | "reopen" | "promote" | null>(null);

  useEffect(() => {
    let live = true;
    loadTopic(api, project, discussion, (id) => t("people.unknown", { id: id.slice(0, 8) })).then(
      (loaded) => {
        if (!live) return;
        if ("proposal" in loaded) {
          navigate(pathOf({ page: "proposal", project, number: loaded.proposal }), { replace: true });
          return;
        }
        setState({ status: "ready", topic: loaded });
        if (loaded.viewer !== null && loaded.lastSeq > loaded.readSeq) api.markRead(project, discussion, loaded.lastSeq).then(announceInboxChanged, () => undefined);
      },
      (error: unknown) => {
        if (live) setState({ status: error instanceof ApiError && error.kind === "not-found" ? "missing" : "failed" });
      },
    );
    return () => {
      live = false;
    };
  }, [api, project, discussion, t, attempt]);

  const topic = state.status === "ready" ? state.topic : null;
  const projectName = topic?.projectName ?? project;
  useEffect(() => {
    document.title = topic === null ? t("topic.loading") : t("topic.pageTitle", { topic: topic.title, project: projectName });
  }, [topic, projectName, t]);

  const reply = async (draft: ReplyDraft): Promise<void> => {
    const replyTo = draft.replyTo === null ? null : seqOf(draft.replyTo);
    const posts = state.status === "ready" ? state.topic.data.posts : [];
    const quotedPost = quotedPostOf(draft.quoting, (id) => posts.find((post) => post.id === id)?.body);
    await api.writePost(project, discussion, {
      body: draft.body,
      ...(replyTo === null ? {} : { replyTo }),
      ...(draft.concern === true ? { concern: true } : {}),
      ...(quotedPost === undefined ? {} : { quotedPost }),
    });
    setAttempt((value) => value + 1);
  };

  const viewer = state.status === "ready" ? state.topic.viewer : null;
  const moderates = state.status === "ready" && state.topic.moderates;
  // Edits, earlier wordings, hiding and showing again reach the server by the topic's own number.
  const manage = useMemo<PostManageValue>(
    () => ({
      viewer,
      moderates,
      run: async (action, options) => {
        await action(
          {
            editPost: async (key, _number, post, text, version) => {
              await api.editPost(key, discussion, seqOf(post) ?? 0, text.trim(), version);
            },
            postHistory: async (key, _number, post) => {
              const history = await api.postHistory(key, discussion, seqOf(post) ?? 0);
              return history.versions.map((wording) => ({ version: wording.version, body: wording.body, at: wording.at }));
            },
            hidePost: async (key, _number, post, reason) => {
              await api.hidePost(key, discussion, seqOf(post) ?? 0, reason.trim());
            },
            restorePost: async (key, _number, post) => {
              await api.restorePost(key, discussion, seqOf(post) ?? 0);
            },
          },
          project,
          String(discussion),
        );
        if (options?.reload !== false) setAttempt((value) => value + 1);
      },
    }),
    [api, project, discussion, viewer, moderates],
  );

  const body = (): ReactNode => {
    switch (state.status) {
      case "loading":
        return <p className="p-6 text-ui text-text-secondary">{t("topic.loading")}</p>;
      case "missing":
        return <p className="p-6 text-ui text-text-secondary">{t("topic.notFound")}</p>;
      case "failed":
        return (
          <div role="alert" className="flex flex-wrap items-center gap-3 p-6 text-ui">
            <span>{t("topic.failed")}</span>
            <Button onClick={() => setAttempt((value) => value + 1)}>
              {t("topic.retry")}
            </Button>
          </div>
        );
      case "ready": {
        const shown = state.topic;
        return (
          <>
            <div className="border-b border-border px-5 pt-5 pb-4 sm:px-6">
              <p className="flex flex-wrap items-center gap-x-1.5 gap-y-1 text-ui text-text-secondary">
                {shown.resolved === null ? (
                  <span className="inline-flex items-center gap-1 font-semibold text-accent-text">
                    <CircleDot className="size-3.5" strokeWidth={2} aria-hidden="true" />
                    {shown.promotedTo === null ? t("topic.open") : t("topics.becameMark", { proposal: shown.promotedName ?? "" })}
                  </span>
                ) : (
                  <span className="inline-flex items-center gap-1 font-semibold text-state-done-text">
                    <CircleCheck className="size-3.5" strokeWidth={2} aria-hidden="true" />
                    {t("topic.resolved")}
                  </span>
                )}
                <span aria-hidden="true">·</span>
                <span>{t("topic.kind", { project: shown.projectName })}</span>
                {shown.starter === null ? null : (
                  <>
                    <span aria-hidden="true">·</span>
                    <span>{t("topic.startedBy", { name: shown.starter })}</span>
                  </>
                )}
                {shown.openedAt === null ? null : (
                  <>
                    <span aria-hidden="true">·</span>
                    <span>{t("topic.opened", { date: formatDay(shown.openedAt, i18n.language) })}</span>
                  </>
                )}
              </p>
              <h1 className="mt-1.5 text-title font-semibold text-pretty">{shown.title}</h1>
              {shown.resolved === null ? null : (
                <div className="mt-3 rounded-[10px] bg-wash-quiet px-3.5 py-2.5 text-ui">
                  <p className="font-semibold text-state-done-text">{t("topic.resolvedBy", { name: shown.resolved.name, date: formatDay(shown.resolved.at, i18n.language) })}</p>
                  {shown.resolved.note === "" ? null : <p className="mt-1 text-post whitespace-pre-line text-foreground">{shown.resolved.note}</p>}
                </div>
              )}
              {shown.promotedTo === null ? null : (
                <p className="mt-3 flex flex-wrap items-center gap-x-2 gap-y-1 text-ui text-text-secondary">
                  <span>
                    {t("topic.becameProposal", { proposal: shown.promotedName ?? "" })} {t("topic.closedToPosts")}
                  </span>
                  <Link to={pathOf({ page: "proposal", project, number: shown.promotedTo })} className="inline-flex items-center gap-1 font-semibold text-accent-text underline-offset-2 hover:underline">
                    {t("topic.promotedLink")}
                    <ArrowRight className="size-3.5" aria-hidden="true" />
                  </Link>
                </p>
              )}
              {follow === null && !shown.mayResolve && !shown.mayPromote ? null : (
                <div role="group" aria-label={t("topic.actions")} className="mt-3.5 flex flex-wrap items-center gap-2">
                  {follow}
                  {shown.mayResolve ? (
                    <Button variant="secondary" onClick={() => setDialog(shown.resolved === null ? "resolve" : "reopen")}>
                      {shown.resolved === null ? <CircleCheck className="size-4" aria-hidden="true" /> : <CircleDot className="size-4" aria-hidden="true" />}
                      {shown.resolved === null ? t("topic.resolve") : t("topic.reopen")}
                    </Button>
                  ) : null}
                  {shown.mayPromote ? (
                    <Button variant="secondary" onClick={() => setDialog("promote")}>
                      <ArrowRight className="size-4" aria-hidden="true" />
                      {t("topic.promote")}
                    </Button>
                  ) : null}
                </div>
              )}
            </div>
            <div className="h-[min(72dvh,56rem)] min-h-[24rem]">
              <DiscussionPane
                data={state.topic.data}
                viewer={state.topic.viewer}
                signInHref={signInHref}
                decides={false}
                sectionTitles={new Map()}
                passages={new Map()}
                activePassage={null}
                activePost={null}
                fresh={{ first: null, count: 0 }}
                onShowPassage={() => undefined}
                onReply={reply}
                suggestPeople={suggestPeople}
              />
            </div>
            {dialog === "resolve" || dialog === "reopen" ? (
              <ResolveDialog
                api={api}
                project={project}
                number={discussion}
                resolve={dialog === "resolve"}
                onClose={() => setDialog(null)}
                onDone={() => {
                  setDialog(null);
                  setAttempt((value) => value + 1);
                }}
              />
            ) : null}
            {dialog === "promote" ? (
              <PromoteDialog
                api={api}
                project={project}
                number={discussion}
                title={shown.title}
                onClose={() => setDialog(null)}
                onDone={(proposal) => {
                  setDialog(null);
                  navigate(pathOf({ page: "edit-proposal", project, number: proposal }));
                }}
              />
            ) : null}
          </>
        );
      }
    }
  };

  return (
    <div className="relative min-h-dvh text-foreground">
      <div className="fixed inset-0">
        <GlassBackground />
      </div>
      <div className="relative flex min-h-dvh flex-col">
        <AppBar crumbs={<ProjectCrumbs project={project} name={projectName} current={topic?.title ?? t("topic.loading")} />} end={end} />
        <main className="mx-auto w-full max-w-[56rem] flex-1 px-3 pt-4 pb-12 sm:px-6 sm:pt-8">
          <Link to={pathOf({ page: "topics", project })} className="inline-flex items-center gap-1.5 rounded-[6px] text-ui font-semibold text-text-secondary hover:text-foreground">
            <ArrowLeft className="size-4" aria-hidden="true" />
            {t("topic.backToList")}
          </Link>
          <section aria-label={topic?.title ?? t("topic.loading")} className="glass-pane-strong mt-3 overflow-hidden rounded-[16px]">
            <PostManageContext value={manage}>{body()}</PostManageContext>
          </section>
        </main>
      </div>
    </div>
  );
}
