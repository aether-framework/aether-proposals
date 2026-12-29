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
 * The proposal page: one proposal, its discussion and its decision on one screen.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useMemo, useRef, useState, type CSSProperties, type KeyboardEvent, type MouseEvent, type ReactElement, type ReactNode, type UIEvent } from "react";
import { flushSync } from "react-dom";
import { useTranslation } from "react-i18next";

import { GlassBackground } from "@/glass/glass-background.tsx";
import { useReducedMotion } from "@/glass/motion.ts";
import { parseMarkdown, type Block, type Inline } from "@/markdown/markdown.ts";
import type { SuggestPeople } from "@/mentions/use-mention-completion.tsx";
import { announceInboxChanged } from "@/notifications/use-unread-count.ts";
import { markPassages, type Passage } from "@/markdown/passages.ts";
import { AcceptDialog } from "@/pages/proposal/accept-dialog.tsx";
import { ReviewLayer, reviewRunner, type ReviewRunner } from "@/pages/proposal/review/review-layer.tsx";
import { DecisionBand } from "@/pages/proposal/decision-band.tsx";
import { DiscussionPane } from "@/pages/proposal/discussion-pane.tsx";
import { OutlineList, OutlinePane } from "@/pages/proposal/outline.tsx";
import { ApiError } from "@/api/client.ts";
import { Link } from "@/app/router.tsx";
import type { ProposalPageData, ProposalSource, ReplyDraft } from "@/pages/proposal/proposal-source.ts";
import { sectionsOf } from "@/pages/proposal/sections.ts";
import { DiscussionRail } from "@/pages/proposal/split/discussion-rail.tsx";
import { Splitter } from "@/pages/proposal/split/splitter.tsx";
import { useDiscussionSplit } from "@/pages/proposal/split/use-discussion-split.ts";
import { TextPane, type WritingSlot } from "@/pages/proposal/text-pane.tsx";
import { TopBar } from "@/pages/proposal/top-bar.tsx";
import { Button } from "@/ui/button.tsx";
import { WINDOW_FRAME, WINDOW_GRID } from "@/ui/page-frame.ts";

/** The views a narrow screen switches between. */
type Tab = "text" | "outline" | "discussion";

/** The order of the tabs. */
const TABS: readonly Tab[] = ["text", "outline", "discussion"];

/** How far below the top of the text a heading may lie and still count as the section in view, in pixels. */
const SPY_OFFSET = 120;

/** How long, in milliseconds, the text pane must be still before a jump from the outline counts as finished. */
const JUMP_SETTLE = 150;

/**
 * Collects the running text of every mark in a document.
 *
 * @param blocks - the blocks
 * @param found - where the marks are collected
 * @returns the marks' running text by id
 */
function marksOf(blocks: readonly Block[], found = new Map<string, readonly Inline[]>()): Map<string, readonly Inline[]> {
  const visit = (nodes: readonly Inline[]) => {
    for (const node of nodes) {
      if (node.kind === "mark") {
        found.set(node.id, node.children);
      } else if (node.kind !== "text" && node.kind !== "code") {
        visit(node.children);
      }
    }
  };
  for (const block of blocks) {
    if (block.kind === "paragraph") {
      visit(block.children);
    } else if (block.kind === "list") {
      block.items.forEach((item) => marksOf(item, found));
    } else if (block.kind === "quote") {
      marksOf(block.children, found);
    }
  }
  return found;
}

/** A request to bring an element into view and give it focus. */
interface ScrollRequest {
  /** The element's id. */
  readonly id: string;
  /** Where in its scrolling pane the element should come to lie. */
  readonly block: ScrollLogicalPosition;
}

/** What the page around the data offers the view. */
interface ViewActions {
  /** The address of the project's list of proposals, or `null`. */
  readonly projectHref: string | null;
  /** The address of the sign-in, returning here, or `null`. */
  readonly signInHref: string | null;
  /** Signs the person out, or `null`. */
  readonly onSignOut: (() => void) | null;
  /**
   * Views the demo as another person.
   *
   * @param id - the person's id
   */
  readonly onViewerChange: (id: string) => void;
  /**
   * Sends a post and shows the discussion with it.
   *
   * @param draft - the post
   * @returns when it is stored
   */
  readonly onReply: (draft: ReplyDraft) => Promise<void>;
  /**
   * Notes that the person has read up to a post.
   *
   * @param upTo - the post's id
   */
  readonly onRead: (upTo: string) => void;
  /** The writing steps the text pane offers, or `null` for none. */
  readonly writing: WritingSlot | null;
  /** The inbox button for the bar, or `null`. */
  readonly inbox: ReactNode;
  /** The search box for the bar, or `null`. */
  readonly search: ReactNode;
  /** The controls to follow the proposal, in the discussion's header, or `null`. */
  readonly discussionTools: ReactNode;
  /** Finds the people to mention in a post, or `null` where mentions are not completed. */
  readonly suggestPeople: SuggestPeople | null;
  /** Runs a review action and reloads the page; `null` where the source offers no reviewing. */
  readonly onReview: ReviewRunner | null;
}

/**
 * The page once its data is there.
 *
 * @param props - the data and what the page around it offers
 * @returns the page
 */
function ProposalView({
  data,
  projectHref,
  signInHref,
  onSignOut,
  onViewerChange,
  onReply,
  onRead,
  writing,
  inbox,
  search,
  discussionTools,
  suggestPeople,
  onReview,
}: ViewActions & { readonly data: ProposalPageData }): ReactElement {
  const { t } = useTranslation();
  const reducedMotion = useReducedMotion();
  const { proposal, posts } = data;

  const blocks = useMemo(() => parseMarkdown(proposal.markdown), [proposal.markdown]);
  const quoted = useMemo(() => {
    const passages = new Map<string, Passage>();
    const owners = new Map<string, string>();
    for (const post of posts) {
      // Words no longer in the text are not marked; a passage that moved or changed is marked as it reads now.
      if (post.quote !== null && post.quote.anchor !== "outdated") {
        passages.set(post.quote.id, { id: post.quote.id, section: post.quote.section, text: post.quote.current ?? post.quote.text });
        owners.set(post.quote.id, post.id);
      }
    }
    const outdated = new Set(posts.flatMap((post) => (post.quote?.anchor === "outdated" ? [post.quote.id] : []))).size;
    return { passages: [...passages.values()], owners, outdated };
  }, [posts]);
  const marked = useMemo(() => markPassages(blocks, quoted.passages), [blocks, quoted.passages]);
  const passageText = useMemo(() => marksOf(marked.blocks), [marked.blocks]);
  const sections = useMemo(() => sectionsOf(blocks, posts, proposal.changedSections), [blocks, posts, proposal.changedSections]);
  const sectionTitles = useMemo(() => new Map(sections.map((section) => [section.id, section.title])), [sections]);
  const fresh = data.fresh;
  const viewer = data.viewer;
  const decides = viewer !== null && viewer.id === data.decider.id;

  // The page shows every post at once, so the person has read them once it is there.
  useEffect(() => {
    if (data.readUpTo !== null) onRead(data.readUpTo);
  }, [data.readUpTo, onRead]);

  const [activePassage, setActivePassage] = useState<string | null>(
    () =>
      [...posts].reverse().find((post) => post.concern && post.resolved === null && post.quote !== null && post.quote.anchor !== "outdated")?.quote
        ?.id ?? null,
  );
  const [activePost, setActivePost] = useState<string | null>(null);
  const [currentSection, setCurrentSection] = useState<string | null>(sections[0]?.id ?? null);
  const [tab, setTab] = useState<Tab>("text");
  const [accepting, setAccepting] = useState(false);
  const [scrollRequest, setScrollRequest] = useState<ScrollRequest | null>(null);
  const textScroll = useRef<HTMLDivElement | null>(null);
  const spyFrame = useRef(0);
  // While the text pane scrolls to a section chosen in the outline, that section stays the current one: the scroll passes
  // the sections in between, and following them would make the outline jump back and forth before it settles.
  const jump = useRef<{ readonly id: string; settle: number } | null>(null);
  const grid = useRef<HTMLDivElement | null>(null);
  const outlinePane = useRef<HTMLElement | null>(null);
  const rail = useRef<HTMLButtonElement | null>(null);
  const collapseButton = useRef<HTMLButtonElement | null>(null);
  // Where the focus goes once the discussion has folded or opened through one of its buttons: that button is gone then.
  const focusAfterFold = useRef<"rail" | "collapse" | null>(null);
  const split = useDiscussionSplit(grid, outlinePane);
  const { expand: expandDiscussion, limits: splitLimits } = split;
  const openConcerns = useMemo(() => posts.filter((post) => post.concern && post.resolved === null).length, [posts]);

  useEffect(() => {
    document.title = t("page.title", { number: proposal.number, title: proposal.title, project: data.project.name });
  }, [t, proposal.number, proposal.title, data.project.name]);

  // A request is carried out after the render that shows its pane, so an element on a hidden tab can be reached. Only the
  // panes scroll: everything around them clips instead of hiding its overflow, so bringing an element into view can
  // never shift the page itself.
  useEffect(() => {
    if (scrollRequest === null) {
      return;
    }
    const element = document.getElementById(scrollRequest.id);
    element?.scrollIntoView({ block: scrollRequest.block, behavior: reducedMotion ? "auto" : "smooth" });
    element?.focus({ preventScroll: true });
  }, [scrollRequest, reducedMotion]);

  useEffect(
    () => () => {
      cancelAnimationFrame(spyFrame.current);
      window.clearTimeout(jump.current?.settle);
    },
    [],
  );

  const showPassage = useCallback(
    (id: string) => {
      setActivePassage(id);
      setActivePost(quoted.owners.get(id) ?? null);
      setTab("text");
      setScrollRequest({ id, block: "center" });
    },
    [quoted.owners],
  );

  useEffect(() => {
    const target = focusAfterFold.current;
    focusAfterFold.current = null;
    if (target === "rail") rail.current?.focus();
    else if (target === "collapse") collapseButton.current?.focus();
  }, [split.collapsed]);

  // Whatever shows a post opens a folded discussion first; the scroll waits for the render that shows the pane. On a
  // narrow screen the discussion is a tab, and the folded state of the wide layout stays as the person left it.
  const revealPost = useCallback(
    (post: string) => {
      setActivePost(post);
      setTab("discussion");
      if (splitLimits !== null) expandDiscussion();
      setScrollRequest({ id: post, block: "center" });
    },
    [expandDiscussion, splitLimits],
  );

  const showPost = useCallback(
    (passage: string) => {
      const post = quoted.owners.get(passage);
      setActivePassage(passage);
      if (post !== undefined) {
        revealPost(post);
      }
    },
    [quoted.owners, revealPost],
  );

  // A link to a post, as a notification carries it, names the post after the hash: on arrival and while on the page.
  const postIds = useMemo(() => new Set(posts.map((post) => post.id)), [posts]);
  const linked = useRef({ reveal: revealPost, ids: postIds });
  useEffect(() => {
    linked.current = { reveal: revealPost, ids: postIds };
  });
  useEffect(() => {
    const follow = () => {
      const id = decodeURIComponent(window.location.hash.slice(1));
      if (linked.current.ids.has(id)) linked.current.reveal(id);
    };
    // Only on arrival and on a new hash: a reload of the posts after a reply never pulls the reader back to the link.
    // The first look waits a frame, until the panes are measured and a folded discussion can open for the post.
    const frame = requestAnimationFrame(follow);
    window.addEventListener("hashchange", follow);
    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener("hashchange", follow);
    };
  }, []);

  const collapseDiscussion = () => {
    focusAfterFold.current = "rail";
    split.collapse();
  };
  const openDiscussion = () => {
    focusAfterFold.current = "collapse";
    split.expand();
  };
  // Words picked in the text for a post show the discussion, where the post is written.
  const pickPassage = useCallback(() => {
    setTab("discussion");
    expandDiscussion();
  }, [expandDiscussion]);

  const selectSection = useCallback((id: string) => {
    window.clearTimeout(jump.current?.settle);
    // A jump that never scrolls (the section is already in place) ends on its own.
    jump.current = { id, settle: window.setTimeout(() => (jump.current = null), JUMP_SETTLE * 4) };
    setCurrentSection(id);
    setTab("text");
    setScrollRequest({ id, block: "start" });
    const menu = document.getElementById("outline-menu");
    if (menu !== null && typeof menu.hidePopover === "function" && menu.matches(":popover-open")) {
      menu.hidePopover();
    }
  }, []);

  const spy = (event: UIEvent<HTMLDivElement>) => {
    const pane = event.currentTarget;
    const jumping = jump.current;
    if (jumping !== null) {
      // The jump ends once the pane has stopped scrolling for a moment; the chosen section stays current then too, as
      // long as its heading is in view, which a section near the end of the text may only be partly.
      window.clearTimeout(jumping.settle);
      jumping.settle = window.setTimeout(() => {
        jump.current = null;
        const heading = document.getElementById(jumping.id);
        const box = pane.getBoundingClientRect();
        const offset = heading === null ? -1 : heading.getBoundingClientRect().top - box.top;
        if (offset < 0 || offset >= pane.clientHeight) {
          pane.dispatchEvent(new Event("scroll"));
        }
      }, JUMP_SETTLE);
      return;
    }
    cancelAnimationFrame(spyFrame.current);
    spyFrame.current = requestAnimationFrame(() => {
      const top = pane.getBoundingClientRect().top;
      const headings = [...pane.querySelectorAll<HTMLElement>("article h2")];
      const atEnd = pane.scrollTop + pane.clientHeight >= pane.scrollHeight - 2;
      let current = headings[0]?.id ?? null;
      for (const heading of headings) {
        const offset = heading.getBoundingClientRect().top - top;
        if (offset <= SPY_OFFSET || (atEnd && offset < pane.clientHeight)) {
          current = heading.id;
        }
      }
      setCurrentSection(current);
    });
  };

  const moveTab = (event: KeyboardEvent<HTMLButtonElement>) => {
    const step = event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0;
    if (step === 0) {
      return;
    }
    event.preventDefault();
    const next = TABS[(TABS.indexOf(tab) + step + TABS.length) % TABS.length] ?? "text";
    setTab(next);
    document.getElementById(`tab-${next}`)?.focus();
  };

  const outline = { sections, current: currentSection, version: proposal.version, onSelect: selectSection };
  const pane = (name: Tab) => (tab === name ? "max-lg:flex" : "max-lg:hidden");
  // The columns of the wide layout: until the panes are measured the text takes 1.12 parts to the discussion's 1;
  // then the discussion has its width in pixels, or only its rail when folded, and the text takes the rest.
  const tracks: CSSProperties = {
    ["--split-text" as string]: split.width === null && !split.collapsed ? "minmax(0,1.12fr)" : "minmax(0,1fr)",
    ["--split-discussion" as string]: split.collapsed ? "auto" : split.width === null ? "minmax(0,1fr)" : `${split.width}px`,
  };

  // The first stop of the keyboard: past the outline and the bars straight into the text, shown first on a phone.
  const skipToText = (event: MouseEvent<HTMLAnchorElement>) => {
    event.preventDefault();
    flushSync(() => setTab("text"));
    textScroll.current?.focus();
  };

  return (
    <ReviewLayer data={data} run={onReview} onPick={pickPassage}>
    <div className={`${WINDOW_FRAME} ${split.dragging ? "cursor-col-resize select-none" : ""}`}>
      <a
        href="#pane-text"
        onClick={skipToText}
        className="glass-pane-strong sr-only z-50 rounded-[10px] px-3.5 py-2 text-ui font-semibold text-foreground focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
      >
        {t("page.skipToText")}
      </a>
      <GlassBackground />
      <div
        ref={grid}
        style={tracks}
        className={`${WINDOW_GRID} grid-cols-1 grid-rows-[auto_auto_minmax(0,1fr)] gap-2 p-2 sm:gap-3 sm:p-3 lg:grid-cols-[var(--split-text)_var(--split-discussion)] lg:grid-rows-[auto_minmax(0,1fr)] lg:px-4 lg:pt-3 lg:pb-4 xl:grid-cols-[240px_var(--split-text)_var(--split-discussion)]`}
      >
        <aside
          ref={outlinePane}
          id="pane-outline"
          aria-label={t("outline.label")}
          className={`glass-pane col-start-1 row-start-3 hidden min-h-0 flex-col overflow-clip rounded-[20px] xl:row-span-2 xl:row-start-1 xl:flex ${pane("outline")}`}
        >
          <OutlinePane {...outline} project={data.project.name} number={proposal.number} />
        </aside>

        <header className="glass-pane col-start-1 row-start-1 rounded-[16px] lg:col-span-2 xl:col-start-2">
          <TopBar
            project={data.project.name}
            projectHref={projectHref}
            number={proposal.number}
            demo={data.demo}
            viewer={viewer}
            signInHref={signInHref}
            onSignOut={onSignOut}
            viewers={data.viewers}
            deciderId={data.decider.id}
            onViewerChange={onViewerChange}
            outline={<OutlineList {...outline} />}
            inbox={inbox}
            search={search}
          />
          <DecisionBand data={data} decides={decides} onAccept={() => setAccepting(true)} />
        </header>

        <div role="tablist" aria-label={t("tabs.label")} className="glass-pane col-start-1 row-start-2 flex gap-1 rounded-[12px] p-1 lg:hidden">
          {TABS.map((name) => (
            <button
              key={name}
              id={`tab-${name}`}
              type="button"
              role="tab"
              aria-selected={tab === name}
              aria-controls={`pane-${name}`}
              tabIndex={tab === name ? 0 : -1}
              onClick={() => setTab(name)}
              onKeyDown={moveTab}
              className={`h-9 flex-1 rounded-[8px] text-ui font-semibold transition-colors duration-150 ${
                tab === name ? "bg-glass-selected text-foreground shadow-[inset_0_0_0_1px_var(--border)]" : "text-muted-foreground hover:bg-glass-hover"
              }`}
            >
              {t(`tabs.${name}`)}
            </button>
          ))}
        </div>

        <main
          id="pane-text"
          className={`glass-pane-strong col-start-1 row-start-3 flex min-h-0 flex-col overflow-clip rounded-[20px] lg:row-start-2 xl:col-start-2 ${pane("text")}`}
        >
          <TextPane
            ref={textScroll}
            data={data}
            blocks={marked.blocks}
            missing={marked.missing.length + quoted.outdated}
            activePassage={activePassage}
            onPassage={showPost}
            onScroll={spy}
            writing={writing}
          />
        </main>

        <Splitter split={split} controls="pane-discussion" className="col-start-1 row-start-3 -translate-x-[18px] justify-self-start lg:col-start-2 lg:row-start-2 xl:col-start-3" />

        {split.collapsed ? (
          <DiscussionRail
            ref={rail}
            openConcerns={openConcerns}
            unread={fresh.count}
            controls="pane-discussion"
            onOpen={openDiscussion}
            animated={split.toggled}
            className="col-start-1 row-start-3 lg:col-start-2 lg:row-start-2 xl:col-start-3"
          />
        ) : null}

        {/* Folded, the discussion stays in the page, hidden, so a reply being written is kept. */}
        <section
          id="pane-discussion"
          aria-label={t("discussion.title")}
          className={`glass-pane-strong col-start-1 row-start-3 flex min-h-0 flex-col overflow-clip rounded-[20px] lg:col-start-2 lg:row-start-2 xl:col-start-3 ${pane("discussion")} ${split.collapsed ? "lg:hidden" : split.toggled ? "motion-safe:animate-split-pane" : ""}`}
        >
          <DiscussionPane
            data={data}
            viewer={viewer}
            signInHref={signInHref}
            decides={decides}
            sectionTitles={sectionTitles}
            passages={passageText}
            activePassage={activePassage}
            activePost={activePost}
            fresh={fresh}
            onShowPassage={showPassage}
            onReply={onReply}
            onCollapse={collapseDiscussion}
            collapseRef={collapseButton}
            tools={discussionTools}
            suggestPeople={suggestPeople}
          />
        </section>
      </div>
      {accepting ? <AcceptDialog data={data} onClose={() => setAccepting(false)} /> : null}
    </div>
    </ReviewLayer>
  );
}

/**
 * What the proposal page needs.
 */
export interface ProposalPageProps {
  /** Where the page reads its data from. */
  readonly source: ProposalSource;
  /** The project's key. */
  readonly project: string;
  /** The proposal's number. */
  readonly number: string;
  /** The id of the person looking. */
  readonly viewerId: string;
  /**
   * Views the page as another person; only the demo offers it.
   *
   * @param id - the person's id
   */
  readonly onViewerChange: (id: string) => void;
  /** The address of the project's list of proposals; leave it out where there is none, as in the demo. */
  readonly projectHref?: string | null;
  /** The address of the sign-in, returning to this page; leave it out in the demo. */
  readonly signInHref?: string | null;
  /** Signs the person out; leave it out in the demo. */
  readonly onSignOut?: (() => void) | null;
  /** The writing steps the text pane offers (versions, edit, withdraw), or `null` for a page that only reads. */
  readonly writing?: WritingSlot | null;
  /** The inbox button for the bar; leave it out where there is no inbox, as in the demo. */
  readonly inbox?: ReactNode;
  /** The search box for the bar; leave it out where nothing can be searched, as in the demo. */
  readonly search?: ReactNode;
  /** The controls to follow the proposal, shown in the discussion's header; leave it out in the demo. */
  readonly discussionTools?: ReactNode;
  /** Finds the people to mention in a post; leave it out where mentions are not completed. */
  readonly suggestPeople?: SuggestPeople | null;
}

/** Why the page's data could not be loaded. */
type Failure = "not-found" | "sign-in" | "other";

/** The state of loading the page's data. */
type Load =
  | { readonly status: "loading" }
  | { readonly status: "failed"; readonly why: Failure }
  | { readonly status: "ready"; readonly data: ProposalPageData };

/**
 * Tells why loading failed, so the page can say what helps.
 *
 * @param error - what the source threw
 * @returns why
 */
function failureOf(error: unknown): Failure {
  if (error instanceof ApiError) {
    if (error.kind === "not-found") return "not-found";
    if (error.kind === "unauthorized" || error.kind === "forbidden") return "sign-in";
  }
  return "other";
}

/**
 * The proposal page: it loads the proposal and shows the text beside the discussion, the decision band above them and
 * the outline on the left; on a narrow screen the text comes first and the outline and discussion are tabs.
 *
 * @example
 * ```tsx
 * <ProposalPage source={demoProposalSource} project="XINI" number="XIP-0004" viewerId="erik" onViewerChange={setViewer} />
 * ```
 *
 * @param props - the source, the proposal and the person looking
 * @returns the page
 */
export function ProposalPage({
  source,
  project,
  number,
  viewerId,
  onViewerChange,
  projectHref = null,
  signInHref = null,
  onSignOut = null,
  writing = null,
  inbox = null,
  search = null,
  discussionTools = null,
  suggestPeople = null,
}: ProposalPageProps): ReactElement {
  const { t } = useTranslation();
  const [load, setLoad] = useState<Load>({ status: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    source.load(project, number, viewerId).then(
      (data) => {
        if (live) setLoad({ status: "ready", data });
      },
      (error: unknown) => {
        if (live) setLoad({ status: "failed", why: failureOf(error) });
      },
    );
    return () => {
      live = false;
    };
  }, [source, project, number, viewerId, attempt]);

  const reply = useCallback(
    async (draft: ReplyDraft) => {
      await source.reply(project, number, draft);
      // The post is stored; a failed reload only leaves the older view, it must not ask to send the post again.
      try {
        const data = await source.load(project, number, viewerId);
        setLoad({ status: "ready", data });
      } catch {
        // The next visit shows the post.
      }
    },
    [source, project, number, viewerId],
  );
  const review = useMemo(
    () =>
      reviewRunner(source.review, project, number, async () => {
        const data = await source.load(project, number, viewerId);
        setLoad({ status: "ready", data });
      }),
    [source, project, number, viewerId],
  );
  const read = useCallback(
    (upTo: string) => {
      // A read also settles the inbox entries it covers, so the unread count asks again.
      source.markRead(project, number, upTo).then(announceInboxChanged, () => {
        // Not noting a read costs only a separator on the next visit.
      });
    },
    [source, project, number],
  );

  if (load.status === "ready") {
    return (
      <ProposalView
        key={load.data.proposal.number}
        data={load.data}
        projectHref={projectHref}
        signInHref={signInHref}
        onSignOut={onSignOut}
        onViewerChange={onViewerChange}
        onReply={reply}
        onRead={read}
        writing={writing}
        inbox={inbox}
        search={search}
        discussionTools={discussionTools}
        suggestPeople={suggestPeople}
        onReview={review}
      />
    );
  }
  return (
    <div className={WINDOW_FRAME}>
      <GlassBackground />
      <div className={`${WINDOW_GRID} min-h-dvh place-items-center p-4`}>
        <div className="glass-pane-strong flex max-w-sm flex-col items-center gap-3 rounded-[20px] px-8 py-7 text-center">
          {load.status === "loading" ? (
            <p role="status" className="text-ui text-text-secondary">
              {t("page.loading")}
            </p>
          ) : (
            <>
              <p role="alert" className="text-ui text-foreground">
                {load.why === "not-found" ? t("page.notFound") : load.why === "sign-in" ? t("page.signInNeeded") : t("page.failed")}
              </p>
              {load.why === "sign-in" && signInHref !== null ? (
                <Link to={signInHref} className="text-ui font-semibold text-accent-text underline underline-offset-2">
                  {t("account.signIn")}
                </Link>
              ) : null}
              {load.why === "not-found" && projectHref !== null ? (
                <Link to={projectHref} className="text-ui font-semibold text-accent-text underline underline-offset-2">
                  {t("page.toList")}
                </Link>
              ) : null}
              <Button
                variant="primary"
                onClick={() => {
                  setLoad({ status: "loading" });
                  setAttempt((value) => value + 1);
                }}
              >
                {t("page.retry")}
              </Button>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
