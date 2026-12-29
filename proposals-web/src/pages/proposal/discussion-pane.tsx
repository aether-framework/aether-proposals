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
 * The discussion beside the text: the pinned review round, the posts with the passages they quote, what is new since
 * the last visit, a slim timeline, and the reply field.
 *
 * @packageDocumentation
 */

import { Check, Eye, EyeOff, LogIn, PanelRightClose, Pencil, Pin, Quote, Reply, TriangleAlert, X } from "lucide-react";
import { useEffect, useRef, useState, type FormEvent, type ReactElement, type ReactNode, type Ref, type UIEvent } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { parseInline, type Inline } from "@/markdown/markdown.ts";
import { InlineView } from "@/markdown/markdown-view.tsx";
import { MentionText } from "@/markdown/mentions.tsx";
import { useMentionCompletion, type SuggestPeople } from "@/mentions/use-mention-completion.tsx";
import { actingName } from "@/lib/acting.ts";
import { formatDay, formatMoment } from "@/lib/time.ts";
import { Avatar } from "@/pages/proposal/people.tsx";
import { ApiError } from "@/api/client.ts";
import { knownProblemText } from "@/api/problem-text.ts";
import { Link } from "@/app/router.tsx";
import type { Person, Post, ProposalPageData, ReplyDraft, ReviewRound } from "@/pages/proposal/proposal-source.ts";
import { firstWords, QuotedPostCard, RepliesList, ReplyReference } from "@/pages/proposal/post-references.tsx";
import { PostSelectionMenu } from "@/pages/proposal/post-selection-menu.tsx";
import { PinnedDecision } from "@/pages/proposal/review/pinned-decision.tsx";
import { PostReviewActions } from "@/pages/proposal/review/post-actions.tsx";
import { EditedMark, EditPostForm, HidePostDialog, manageOf, usePostManage } from "@/pages/proposal/review/post-manage.tsx";
import { failureText } from "@/pages/proposal/review/review-context.ts";
import { useReview } from "@/pages/proposal/review/review-context.ts";
import { Button } from "@/ui/button.tsx";

/**
 * What the pane reads of its page: the posts, the pinned review round, whether the person may reply, and the version
 * the discussion is on. A proposal page hands its whole data; a general topic has no version and gives `null`.
 */
export type DiscussionData = Pick<ProposalPageData, "posts" | "reviewRound" | "replying"> & {
  /** The proposal the discussion belongs to, for the version it is on; `null` for a general topic. */
  readonly proposal: { readonly version: number } | null;
};

/**
 * What the discussion pane needs.
 */
export interface DiscussionPaneProps {
  /** The page's data. */
  readonly data: DiscussionData;
  /** The person looking, or `null` when nobody is signed in. */
  readonly viewer: Person | null;
  /** The address of the sign-in, returning here; `null` in the demo. */
  readonly signInHref: string | null;
  /** Whether the person looking decides; the reply's button is then not the lime one. */
  readonly decides: boolean;
  /** The titles of the sections by id. */
  readonly sectionTitles: ReadonlyMap<string, string>;
  /** The running text of each quoted passage as it stands in the text, by passage id. */
  readonly passages: ReadonlyMap<string, readonly Inline[]>;
  /** The id of the passage looked at. */
  readonly activePassage: string | null;
  /** The id of the post looked at. */
  readonly activePost: string | null;
  /** The first post written since the last visit, and how many are new. */
  readonly fresh: { readonly first: string | null; readonly count: number };
  /**
   * Shows a quoted passage in the text.
   *
   * @param passage - the passage's id
   */
  readonly onShowPassage: (passage: string) => void;
  /**
   * Sends a post.
   *
   * @param draft - the post
   * @returns when it is stored
   * @throws an error when it is not; the pane keeps the text
   */
  readonly onReply: (draft: ReplyDraft) => Promise<void>;
  /**
   * Folds the pane to its rail; the header then offers a button for it where text and discussion stand side by side.
   * Leave it out where the pane cannot fold.
   */
  readonly onCollapse?: () => void;
  /** Receives the header's fold button, so the focus can return to it when the pane opens again. */
  readonly collapseRef?: Ref<HTMLButtonElement>;
  /** Controls shown in the header beside the counts, such as following the proposal. */
  readonly tools?: ReactNode;
  /** Finds the people to mention while a post is written; leave it out to write mentions without completion. */
  readonly suggestPeople?: SuggestPeople | null;
}

/**
 * Draws the plain words of a post with its mentions marked.
 *
 * @param text - the words
 * @returns the words with their mentions
 */
const mentionText = (text: string): ReactNode => <MentionText text={text} />;

/** What a reply is being written to: a post it answers, or a post it quotes, whole or the words picked in it. */
type ReplyContext =
  | { readonly kind: "reply"; readonly post: Post }
  | { readonly kind: "quote"; readonly post: Post; readonly text: string | null }
  | null;

/**
 * Writes what a review round that opened with the review state asks for, in the reader's language: comment on the
 * version under review, and from when the deciders can decide.
 *
 * @param round - the round
 * @param t - the translation function
 * @param language - the BCP 47 code of the reader's language
 * @returns the line
 */
export function roundLine(round: ReviewRound, t: TFunction, language: string): string {
  const revision = round.revision ?? null;
  if (round.endsAt === null || round.endsAt === undefined) {
    return revision === null ? t("discussion.reviewRoundAnyTimeNoVersion") : t("discussion.reviewRoundAnyTime", { revision });
  }
  const moment = formatMoment(round.endsAt, language);
  return revision === null
    ? t("discussion.reviewRoundUntilNoVersion", { moment })
    : t("discussion.reviewRoundUntil", { revision, moment });
}

/** How long a post jumped to stays marked, in milliseconds. */
const FLASH_MS = 1600;

/**
 * One post.
 *
 * @param props - the post, the post it answers and its replies, how its quote reads, whether it or its passage is
 *   looked at or was just jumped to, whether the viewer may write here (Reply and Quote show only then), and the actions
 * @returns the post
 */
function PostView({
  post,
  parent,
  replies,
  quotedBy,
  sectionTitle,
  quote,
  active,
  flash,
  passageActive,
  onShowPassage,
  onJump,
  writable,
  onReply,
  onQuote,
}: {
  readonly post: Post;
  readonly parent: Post | null;
  readonly replies: readonly Post[];
  readonly quotedBy: number;
  readonly sectionTitle: string;
  readonly quote: readonly Inline[] | null;
  readonly active: boolean;
  readonly flash: boolean;
  readonly passageActive: boolean;
  readonly onShowPassage: (passage: string) => void;
  readonly onJump: (post: string) => void;
  readonly writable: boolean;
  readonly onReply: () => void;
  readonly onQuote: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const context = usePostManage();
  const can = manageOf(post, context);
  const [editing, setEditing] = useState(false);
  const [hiding, setHiding] = useState(false);
  const [restoreFailure, setRestoreFailure] = useState<string | null>(null);
  const restore = () => {
    setRestoreFailure(null);
    context?.run((source, project, number) => source.restorePost(project, number, post.id)).catch((error: unknown) => setRestoreFailure(failureText(error, t)));
  };
  return (
    <article
      id={post.id}
      tabIndex={-1}
      aria-labelledby={`${post.id}-author`}
      data-active={active ? "" : undefined}
      data-flash={flash ? "" : undefined}
      className="-mx-2 grid scroll-mt-4 grid-cols-[28px_minmax(0,1fr)] gap-x-2.5 rounded-[12px] px-2 pt-3.5 pb-3 transition-colors duration-500 data-[active]:bg-wash-quiet data-[flash]:bg-wash data-[flash]:duration-150 motion-reduce:transition-none"
    >
      <Avatar person={post.author} decorative />
      <div className="min-w-0">
        <header className="flex min-h-7 flex-wrap items-center gap-x-2 text-ui">
          <b id={`${post.id}-author`} className="font-semibold">
            {post.author.name}
            {post.agent === null || post.agent === undefined ? null : (
              <span className="font-normal text-text-secondary" title={t("discussion.viaAgentHint", { name: post.author.name })}>
                {" "}
                {post.agent === "" ? t("discussion.viaAnAgent") : t("discussion.viaAgent", { agent: post.agent })}
              </span>
            )}
          </b>
          <time dateTime={post.at} className="figures text-muted-foreground">
            {formatDay(post.at, i18n.language)}
          </time>
          {post.edited !== null && post.edited !== undefined && context !== null ? <EditedMark post={post} context={context} /> : null}
          {post.concern ? (
            <span className="flex items-center gap-[5px] font-semibold text-state-concern-text">
              <TriangleAlert className="size-[15px] text-state-concern" strokeWidth={1.75} aria-hidden="true" />
              {t("discussion.concern")}
            </span>
          ) : null}
        </header>
        {post.replyTo !== null ? <ReplyReference parent={parent} parentId={post.replyTo} answered={post.answered ?? null} onJump={onJump} /> : null}
        {post.quote !== null && post.quote.anchor === "outdated" ? (
          <div className="mt-1.5 mb-2 border-l-2 border-border py-1.5 pr-2 pl-3 text-ui leading-[19px] text-text-secondary">
            <span className="mb-0.5 block text-caption text-muted-foreground">
              {t("discussion.quoteSource", { section: sectionTitle, version: post.quote.version })} · {t("discussion.quoteOutdated")}
            </span>
            <InlineView nodes={parseInline(post.quote.text)} />
          </div>
        ) : post.quote !== null ? (
          <a
            href={`#${post.quote.id}`}
            onClick={(event) => {
              event.preventDefault();
              if (post.quote !== null) onShowPassage(post.quote.id);
            }}
            title={t("discussion.showPassage")}
            data-active={passageActive ? "" : undefined}
            className="mt-1.5 mb-2 block border-l-2 border-accent-text/45 py-1.5 pr-2 pl-3 text-ui leading-[19px] text-text-secondary transition-colors duration-200 hover:border-accent-text hover:bg-wash-quiet data-[active]:border-accent-text data-[active]:bg-wash-quiet"
          >
            <span className="mb-0.5 block text-caption text-muted-foreground">
              {t("discussion.quoteSource", { section: sectionTitle, version: post.quote.version })}
              {post.quote.anchor === "changed" ? <> · {t("discussion.quoteChanged", { version: post.quote.version })}</> : null}
              <span className="sr-only"> · {t("discussion.showPassage")}</span>
            </span>
            <InlineView nodes={quote ?? parseInline(post.quote.current ?? post.quote.text)} />
          </a>
        ) : null}
        {post.quoted !== null && post.quoted !== undefined ? <QuotedPostCard quoted={post.quoted} onJump={onJump} /> : null}
        {post.withheld === true ? (
          <p className="text-ui text-text-secondary" data-post-body={post.id}>
            {t("quoted.withheld")}
          </p>
        ) : editing && context !== null ? (
          <EditPostForm post={post} quotedBy={quotedBy} context={context} onClose={() => setEditing(false)} />
        ) : (
          <p className="text-post" data-post-body={post.id}>
            <InlineView nodes={parseInline(post.body)} renderText={mentionText} />
          </p>
        )}
        {post.resolved !== null ? (
          <p className="mt-2 flex flex-wrap items-center gap-x-[5px] text-ui">
            <Check className="size-[15px] text-state-done" strokeWidth={1.75} aria-hidden="true" />
            <span className="font-semibold text-state-done-text">{post.resolved.how === "overruled"
                ? t("discussion.overruledIn", { version: post.resolved.version })
                : t("discussion.resolvedIn", { version: post.resolved.version })}</span>
            {post.resolved.note !== "" ? <span className="text-muted-foreground">· {post.resolved.note}</span> : null}
          </p>
        ) : null}
        {/* A settled post takes no more replies, but may still be quoted, and its replies stay reachable. */}
        {post.resolved !== null ? (
          <div className="-ml-2 mt-1 flex flex-wrap items-center gap-1 text-caption">
            {writable ? (
              <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={onQuote} title={t("quoted.quoteHint")}>
                <Quote className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                {t("discussion.quote")}
              </Button>
            ) : null}
            {can.edit && !editing ? (
              <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={() => setEditing(true)}>
                <Pencil className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                {t("manage.edit")}
              </Button>
            ) : null}
            {can.hide ? (
              <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={() => setHiding(true)}>
                <EyeOff className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                {t("manage.hide")}
              </Button>
            ) : null}
            {can.restore ? (
              <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={restore}>
                <Eye className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                {t("manage.restore")}
              </Button>
            ) : null}
            {replies.length > 0 ? <RepliesList postId={post.id} replies={replies} onJump={onJump} /> : null}
          </div>
        ) : (
          <div className="-ml-2 mt-1.5 flex flex-wrap items-center gap-1 text-caption">
            {/* Signed out or in a closed discussion, Reply and Quote would lead nowhere; the footer says how to take part. */}
            {writable ? (
              <>
                <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={onReply}>
                  <Reply className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                  {t("discussion.reply")}
                </Button>
                <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={onQuote} title={t("quoted.quoteHint")}>
                  <Quote className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                  {t("discussion.quote")}
                </Button>
              </>
            ) : null}
            {can.edit && !editing ? (
              <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={() => setEditing(true)}>
                <Pencil className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                {t("manage.edit")}
              </Button>
            ) : null}
            {can.hide ? (
              <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={() => setHiding(true)}>
                <EyeOff className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                {t("manage.hide")}
              </Button>
            ) : null}
            {can.restore ? (
              <Button variant="ghost" className="h-7 gap-[5px] px-2 text-caption" onClick={restore}>
                <Eye className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
                {t("manage.restore")}
              </Button>
            ) : null}
            {replies.length > 0 ? <RepliesList postId={post.id} replies={replies} onJump={onJump} /> : null}
          </div>
        )}
        <PostReviewActions post={post} />
        {restoreFailure !== null ? (
          <p role="alert" className="mt-1 text-caption text-state-objection-text">
            {restoreFailure}
          </p>
        ) : null}
        {hiding && context !== null ? <HidePostDialog post={post} context={context} onClose={() => setHiding(false)} /> : null}
      </div>
    </article>
  );
}

/**
 * The slim timeline beside the posts: the days with posts, where the new ones start, and which part is in view.
 *
 * @param props - the posts, the first new one, how many are new, the part in view, and what a click on a day does
 * @returns the timeline
 */
function Timeline({
  posts,
  fresh,
  view,
  onJump,
}: {
  readonly posts: readonly Post[];
  readonly fresh: { readonly first: string | null; readonly count: number };
  readonly view: { readonly top: number; readonly height: number };
  readonly onJump: (post: string) => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const span = Math.max(posts.length - 1, 1);
  const days: { day: string; post: Post; at: number }[] = [];
  posts.forEach((post, index) => {
    const day = formatDay(post.at, i18n.language);
    if (days[days.length - 1]?.day !== day) {
      days.push({ day, post, at: index / span });
    }
  });
  const freshIndex = posts.findIndex((post) => post.id === fresh.first);
  return (
    <nav aria-label={t("discussion.timeline")} className="relative my-3.5 hidden w-[92px] flex-none border-l border-border text-caption text-muted-foreground @min-[33rem]:block">
      <div className="absolute top-5 bottom-12 left-[22px] w-0.5 rounded-full bg-foreground/12" aria-hidden="true" />
      <div
        className="absolute left-[21px] w-1 rounded-full bg-foreground/38 transition-[top,height] duration-150"
        style={{ top: `calc(20px + (100% - 68px) * ${view.top})`, height: `max(16px, calc((100% - 68px) * ${view.height}))` }}
        aria-hidden="true"
      />
      <ol className="absolute inset-x-0 top-5 bottom-12">
        {days.map((entry) => {
          const isFresh = freshIndex >= 0 && posts.indexOf(entry.post) === freshIndex;
          return (
            <li key={entry.day} className="absolute left-8 -translate-y-2" style={{ top: `${entry.at * 100}%` }}>
              <button
                type="button"
                onClick={() => onJump(entry.post.id)}
                className={`figures rounded-[4px] px-0.5 text-left hover:text-foreground ${isFresh ? "font-semibold text-foreground" : ""}`}
              >
                {entry.day}
              </button>
            </li>
          );
        })}
        {freshIndex >= 0 ? (
          <li className="absolute left-4 flex -translate-y-full items-start gap-1.5 pb-1" style={{ top: `${(freshIndex / span) * 100}%` }}>
            <span className="mt-2 h-0.5 w-2.5 flex-none bg-accent-text" aria-hidden="true" />
            <span className="leading-4 font-semibold whitespace-nowrap text-accent-text" title={t("discussion.newSince", { count: fresh.count })}>
              <span aria-hidden="true">{t("discussion.newShort", { count: fresh.count })}</span>
              <span className="sr-only">{t("discussion.newSince", { count: fresh.count })}</span>
            </span>
          </li>
        ) : null}
      </ol>
      <span className="absolute bottom-3 left-8">{t("discussion.today")}</span>
    </nav>
  );
}

/**
 * The discussion pane's content.
 *
 * @param props - the data, the person looking, the passages and posts looked at, and what showing a passage does
 * @returns the pane's content
 */
export function DiscussionPane({
  data,
  viewer,
  signInHref,
  decides,
  sectionTitles,
  passages,
  activePassage,
  activePost,
  fresh,
  onShowPassage,
  onReply,
  onCollapse,
  collapseRef,
  tools = null,
  suggestPeople = null,
}: DiscussionPaneProps): ReactElement {
  const { t, i18n } = useTranslation();
  const [context, setContext] = useState<ReplyContext>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [sending, setSending] = useState(false);
  const [view, setView] = useState({ top: 0, height: 1 });
  const field = useRef<HTMLTextAreaElement | null>(null);
  const mention = useMentionCompletion(suggestPeople, field, "reply-mentions");
  const scroller = useRef<HTMLDivElement | null>(null);
  const review = useReview();
  const passage = review?.passage ?? null;
  const { posts, reviewRound } = data;
  const people = new Set([...posts.map((post) => post.author.id), ...(reviewRound === null ? [] : [reviewRound.opener.id])]).size;
  // An answered concern still waits for its raiser to resolve it; the header counts it apart, as the band does.
  const unresolved = posts.filter((post) => post.concern && post.resolved === null);
  const openConcerns = unresolved.filter((post) => (post.addressed ?? null) === null).length;
  const answered = unresolved.filter((post) => (post.addressed ?? null) !== null);
  const answeredIn = Math.max(0, ...answered.map((post) => post.addressed?.version ?? 0));
  const raisers = [...new Set(answered.map((post) => post.author.name))].join(", ");
  const byId = new Map(posts.map((post) => [post.id, post]));
  const repliesOf = new Map<string, Post[]>();
  for (const post of posts) {
    if (post.replyTo !== null) repliesOf.set(post.replyTo, [...(repliesOf.get(post.replyTo) ?? []), post]);
  }
  const quotedByOf = new Map<string, number>();
  for (const post of posts) {
    if (post.quoted !== null && post.quoted !== undefined) quotedByOf.set(post.quoted.post, (quotedByOf.get(post.quoted.post) ?? 0) + 1);
  }
  const [flash, setFlash] = useState<string | null>(null);
  const flashTimer = useRef<number | undefined>(undefined);
  useEffect(() => () => window.clearTimeout(flashTimer.current), []);
  // After posting, the page reloads with the new post at the end, often below the fold: show it and mark it.
  // Set when the viewer's own post was sent; the next list of posts marks it and brings it into view once.
  const [landing, setLanding] = useState(false);
  const [seenPosts, setSeenPosts] = useState(posts);
  const [landedOn, setLandedOn] = useState<string | null>(null);

  // The discussion opens where the person stopped reading: the line above the first new post. A pane that starts out
  // hidden, as on a phone, has no layout yet, so this waits for the first size the pane gets.
  useEffect(() => {
    const element = scroller.current;
    if (element === null || fresh.first === null) {
      return;
    }
    const land = () => {
      const line = element.querySelector<HTMLElement>("[data-fresh]");
      if (line === null || element.clientHeight === 0) {
        return false;
      }
      element.scrollTop = line.getBoundingClientRect().top - element.getBoundingClientRect().top + element.scrollTop - 12;
      return true;
    };
    if (land() || typeof ResizeObserver === "undefined") {
      return;
    }
    const observer = new ResizeObserver(() => {
      // Once something in the pane has the focus, a post was brought into view on purpose; landing would pull it away.
      if (element.contains(document.activeElement) || land()) observer.disconnect();
    });
    observer.observe(element);
    return () => observer.disconnect();
    // Only where the page opens; later posts never pull the reader away from where they are.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Words picked in the text for a post bring the person to the field.
  useEffect(() => {
    if (passage !== null) field.current?.focus();
  }, [passage]);

  const follow = (event: UIEvent<HTMLDivElement>) => {
    const element = event.currentTarget;
    const height = element.scrollHeight > 0 ? element.clientHeight / element.scrollHeight : 1;
    setView({ top: element.scrollHeight > 0 ? element.scrollTop / element.scrollHeight : 0, height: Math.min(height, 1) });
  };
  const startReply = (next: ReplyContext) => {
    // One thing at a time above the field: words picked in the text give way to the post now answered or quoted.
    if (passage !== null) review?.pick(null);
    setContext(next);
    setNotice(null);
    field.current?.focus();
  };
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const body = field.current?.value.trim() ?? "";
    if (body === "") {
      field.current?.focus();
      return;
    }
    if (data.replying !== "open") {
      setNotice(t("reply.demoNotice"));
      return;
    }
    if (sending) {
      return;
    }
    const draft: ReplyDraft =
      passage !== null
        ? { body, replyTo: null, passage: { section: passage.section, text: passage.text }, concern: passage.concern }
        : context === null
        ? { body, replyTo: null }
        : context.kind === "reply"
          ? { body, replyTo: context.post.replyTo ?? context.post.id }
          : { body, replyTo: null, quoting: { post: context.post.id, text: context.text } };
    setSending(true);
    setNotice(null);
    onReply(draft).then(
      () => {
        setSending(false);
        setLanding(true);
        if (field.current !== null) field.current.value = "";
        mention.close();
        setContext(null);
        review?.pick(null);
        // A concern on a passage is no position; say what was posted, so it is not mistaken for one.
        setNotice(t(draft.concern === true ? "reply.sentConcern" : "reply.sent"));
      },
      (error: unknown) => {
        setSending(false);
        setNotice(
          error instanceof ApiError && error.kind === "unauthorized"
            ? t("reply.signedOut")
            : error instanceof ApiError && error.problem === "discussion-closed"
              ? t("reply.closed")
              : error instanceof ApiError && error.problem === "quote-not-found"
                ? t(draft.quoting !== undefined ? "quoted.notFound" : "review.errorQuote")
                : error instanceof ApiError && error.problem === "post-hidden"
                  ? t("quoted.hiddenRefused")
                : (knownProblemText(error, t) ?? t("reply.failed")),
        );
      },
    );
  };
  const jump = (id: string) => {
    const post = document.getElementById(id);
    post?.scrollIntoView({ block: "start", behavior: "smooth" });
    post?.focus({ preventScroll: true });
  };
  // A jump from a quote, a reply or the list of replies marks the post it lands on for a moment, so the eye finds it.
  const jumpAndMark = (id: string) => {
    jump(id);
    window.clearTimeout(flashTimer.current);
    setFlash(id);
    flashTimer.current = window.setTimeout(() => setFlash(null), FLASH_MS);
  };
  if (posts !== seenPosts) {
    setSeenPosts(posts);
    if (landing) {
      setLanding(false);
      const mine = viewer === null ? undefined : posts.findLast((post) => post.author.id === viewer.id);
      if (mine !== undefined) {
        setLandedOn(mine.id);
        setFlash(mine.id);
      }
    }
  }
  useEffect(() => {
    if (landedOn === null) return;
    // Seen, not focused: the person may go on writing in the field.
    document.getElementById(landedOn)?.scrollIntoView({ block: "nearest", behavior: "smooth" });
    window.clearTimeout(flashTimer.current);
    flashTimer.current = window.setTimeout(() => {
      setFlash(null);
      setLandedOn(null);
    }, FLASH_MS);
  }, [landedOn]);

  // The timeline needs room beside the posts; it shows wherever the pane is wide enough, however wide the window is.
  return (
    <div className="@container flex h-full min-h-0 flex-col">
      <div className="flex min-h-[52px] flex-none flex-wrap items-center gap-x-2.5 gap-y-0.5 border-b border-border py-2 pr-5 pl-6">
        <h2 className="text-heading font-semibold">{t("discussion.title")}</h2>
        <span className="figures text-ui text-muted-foreground">
          {t("discussion.posts", { count: posts.length })} · {t("discussion.people", { count: people })}
        </span>
        <span className="ml-auto flex items-center gap-1.5 text-ui text-muted-foreground">
          {data.proposal === null ? null : (
            <>
              <span className="figures">
                {data.proposal.version > 0
                  ? t("discussion.onVersion", { version: data.proposal.version })
                  : t("discussion.unpublished")}
              </span>
              <span aria-hidden="true">·</span>
            </>
          )}
          {openConcerns > 0 || answered.length === 0 ? (
            <span className={openConcerns > 0 ? "font-semibold text-accent-text" : ""}>
              {openConcerns > 0 ? t("discussion.openConcerns", { count: openConcerns }) : t("discussion.noOpenConcerns")}
            </span>
          ) : null}
          {openConcerns > 0 && answered.length > 0 ? <span aria-hidden="true">·</span> : null}
          {answered.length > 0 ? (
            <span>{t("band.answeredConcern", { count: answered.length, version: answeredIn, names: raisers })}</span>
          ) : null}
        </span>
        {tools}
        {onCollapse !== undefined ? (
          <button
            ref={collapseRef}
            type="button"
            aria-expanded={true}
            aria-controls="pane-discussion"
            aria-label={t("discussion.collapse")}
            title={t("discussion.collapse")}
            onClick={onCollapse}
            className="-mr-2 hidden size-8 flex-none items-center justify-center rounded-[8px] text-muted-foreground transition-colors duration-150 hover:bg-glass-hover hover:text-foreground lg:inline-flex"
          >
            <PanelRightClose className="size-[18px]" strokeWidth={1.75} aria-hidden="true" />
          </button>
        ) : null}
      </div>
      <div className="flex min-h-0 flex-1">
        <div ref={scroller} onScroll={follow} className="min-w-0 flex-1 overflow-y-auto overscroll-contain pr-3 pl-6" tabIndex={-1}>
          {review?.review.decision ? (
            <div className="mt-3.5 mb-1">
              <PinnedDecision
                decision={review.review.decision}
                authorOf={(id) => posts.find((candidate) => candidate.id === id)?.author ?? null}
              />
            </div>
          ) : null}
          {reviewRound !== null ? (
            <section aria-label={t("discussion.pinned")} className="mt-3.5 mb-1 rounded-[12px] border border-border bg-glass-selected px-3.5 py-3">
              <p className="flex flex-wrap items-center gap-x-2 text-ui">
                <Pin className="size-[15px] text-muted-foreground" strokeWidth={1.75} aria-hidden="true" />
                <span className="sr-only">{t("discussion.pinned")}: </span>
                <b className="font-semibold">{t("discussion.reviewRound", { round: reviewRound.round })}</b>
                <span className="text-muted-foreground">
                  ·{" "}
                  {reviewRound.endsAt === null || reviewRound.endsAt === undefined
                    ? t("discussion.reviewRoundOpenedBy", { name: actingName(t, reviewRound.opener.name, reviewRound.agent) })
                    : t("discussion.reviewRoundMeta", {
                        name: actingName(t, reviewRound.opener.name, reviewRound.agent),
                        date: formatDay(reviewRound.ends, i18n.language),
                      })}
                </span>
              </p>
              <p className="mt-1 pl-[23px] text-ui leading-[19px] text-text-secondary">
                {reviewRound.body === "" ? (
                  roundLine(reviewRound, t, i18n.language)
                ) : (
                  <InlineView nodes={parseInline(reviewRound.body)} renderText={mentionText} />
                )}
              </p>
            </section>
          ) : null}
          {posts.length === 0 ? <p className="py-6 text-ui text-muted-foreground">{t("discussion.empty")}</p> : null}
          {posts.map((post) => (
            <div key={post.id} className="border-b border-border">
              {post.id === fresh.first ? (
                <div role="separator" data-fresh="" className="mt-2.5 flex items-center gap-2.5 text-caption font-semibold text-accent-text">
                  {t("discussion.newSince", { count: fresh.count })}
                  <span className="h-px flex-1 bg-accent-text/50" aria-hidden="true" />
                </div>
              ) : null}
              <PostView
                post={post}
                parent={post.replyTo === null ? null : (byId.get(post.replyTo) ?? null)}
                replies={repliesOf.get(post.id) ?? []}
                quotedBy={quotedByOf.get(post.id) ?? 0}
                flash={post.id === flash}
                onJump={jumpAndMark}
                sectionTitle={post.quote === null ? "" : (sectionTitles.get(post.quote.section) ?? post.quote.section)}
                quote={post.quote === null ? null : (passages.get(post.quote.id) ?? null)}
                active={post.id === activePost}
                passageActive={post.quote !== null && post.quote.id === activePassage}
                onShowPassage={onShowPassage}
                writable={post.withheld !== true && (data.replying === "open" || data.replying === "demo")}
                onReply={() => startReply({ kind: "reply", post })}
                onQuote={() => startReply({ kind: "quote", post, text: null })}
              />
            </div>
          ))}
          <div className="h-6" aria-hidden="true" />
          <PostSelectionMenu
            container={scroller}
            enabled={data.replying === "open"}
            onQuote={(picked) => {
              const post = byId.get(picked.post);
              if (post !== undefined) startReply({ kind: "quote", post, text: picked.text });
            }}
          />
        </div>
        <Timeline posts={posts} fresh={fresh} view={view} onJump={jump} />
      </div>
      {data.replying === "sign-in" ? (
        <p className="flex flex-none flex-wrap items-center gap-x-3 gap-y-1 border-t border-border bg-glass-band py-3.5 pr-5 pl-6 text-ui text-text-secondary">
          {t("reply.signInFirst")}
          {signInHref !== null ? (
            <Link
              to={signInHref}
              className="inline-flex h-8 items-center gap-1.5 rounded-[8px] border border-border bg-glass-selected px-2.5 font-semibold text-foreground hover:bg-glass-hover"
            >
              <LogIn className="size-4" strokeWidth={1.75} aria-hidden="true" />
              {t("account.signIn")}
            </Link>
          ) : null}
        </p>
      ) : data.replying === "closed" || data.replying === "reader" ? (
        <p className="flex-none border-t border-border bg-glass-band py-3.5 pr-5 pl-6 text-ui text-text-secondary">
          {t(data.replying === "closed" ? "reply.closed" : "reply.readerOnly")}
        </p>
      ) : (
      <form onSubmit={submit} aria-busy={sending} className="flex-none border-t border-border bg-glass-band pt-3 pr-5 pb-3.5 pl-6">
        {passage !== null ? (
          <p className={`mb-2 flex items-center gap-2 pl-[38px] text-caption ${passage.concern ? "text-state-concern-text" : "text-text-secondary"}`}>
            <span className="min-w-0 truncate">
              {t(passage.concern ? "review.passage_concern" : "review.passage_comment", {
                text: passage.text.length > 60 ? `${passage.text.slice(0, 57)}…` : passage.text,
                section: sectionTitles.get(passage.section) ?? passage.section,
              })}
            </span>
            <button
              type="button"
              onClick={() => review?.pick(null)}
              className="inline-flex size-6 flex-none items-center justify-center rounded-[6px] text-muted-foreground hover:bg-glass-hover hover:text-foreground"
            >
              <X className="size-3.5" aria-hidden="true" />
              <span className="sr-only">{t("reply.remove")}</span>
            </button>
          </p>
        ) : context !== null && context.kind === "quote" ? (
          <div data-quote-draft="" className="mb-2 ml-[38px] flex items-start gap-2 rounded-[8px] border border-border bg-wash-quiet/60 py-1.5 pr-1 pl-2.5 text-caption text-text-secondary">
            <Quote className="mt-0.5 size-3.5 flex-none text-accent-text" strokeWidth={1.75} aria-hidden="true" />
            <span className="min-w-0 flex-1">
              <b className="block font-semibold text-foreground">
                {t(context.text === null ? "quoted.draftWhole" : "quoted.draftPart", { name: context.post.author.name })}
              </b>
              <span className="line-clamp-2 block">{context.text ?? firstWords(context.post.body, 160)}</span>
            </span>
            <button
              type="button"
              onClick={() => setContext(null)}
              className="inline-flex size-6 flex-none items-center justify-center rounded-[6px] text-muted-foreground hover:bg-glass-hover hover:text-foreground"
            >
              <X className="size-3.5" aria-hidden="true" />
              <span className="sr-only">{t("quoted.remove")}</span>
            </button>
          </div>
        ) : context !== null ? (
          <p className="mb-2 flex items-center gap-2 pl-[38px] text-caption text-text-secondary">
            <span className="min-w-0 truncate">{t("reply.replyingTo", { name: context.post.author.name })}</span>
            <button
              type="button"
              onClick={() => setContext(null)}
              className="inline-flex size-6 flex-none items-center justify-center rounded-[6px] text-muted-foreground hover:bg-glass-hover hover:text-foreground"
            >
              <X className="size-3.5" aria-hidden="true" />
              <span className="sr-only">{t("reply.remove")}</span>
            </button>
          </p>
        ) : null}
        <div className="flex items-end gap-2.5">
          {viewer !== null ? <Avatar person={viewer} decorative className="mb-1" /> : null}
          <div className="relative min-w-0 flex-1">
          <label className="block">
            <span className="sr-only">{t("reply.label")}</span>
            <textarea
              ref={field}
              rows={2}
              placeholder={
                passage !== null
                  ? t(passage.concern ? "reply.placeholderConcern" : "reply.placeholderPassage")
                  : context === null
                    ? t("reply.placeholder")
                    : context.kind === "reply"
                      ? t("reply.placeholderReply", { name: context.post.author.name })
                      : t("reply.placeholderQuote")
              }
              {...mention.field}
              onKeyDown={(event) => {
                mention.onKeyDown(event);
                if (event.defaultPrevented) return;
                if (event.key === "Escape" && passage !== null) {
                  event.preventDefault();
                  review?.pick(null);
                } else if (event.key === "Escape" && context !== null) {
                  event.preventDefault();
                  setContext(null);
                }
              }}
              className="block h-[58px] w-full resize-none rounded-[8px] border border-field-edge bg-card/85 px-3 py-2 text-post text-foreground placeholder:text-muted-foreground"
            />
          </label>
          {mention.list}
          </div>
          <Button variant={decides || review !== null ? "secondary" : "primary"} type="submit" disabled={sending}>
            {sending ? t("reply.sending") : t("reply.post")}
          </Button>
        </div>
        <p aria-live="polite" className={notice !== null ? "mt-2 pl-[38px] text-caption text-text-secondary" : "sr-only"}>
          {notice ?? ""}
        </p>
      </form>
      )}
    </div>
  );
}
