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
 * The proposal page with the writing actions: the version picker with a read-only view and the changes of every
 * version, the way into the editor for those who may write, and the withdrawal of your own proposal.
 *
 * @packageDocumentation
 */

import { ChevronDown, History, PencilLine, ScrollText, Undo2 } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { problemText } from "@/api/problem-text.ts";
import type { BlockChange, Proposal, ProposalDiff, Revision, RevisionSummary, TransitionOption } from "@/api/types.ts";
import { Link, pathOf } from "@/app/router.tsx";
import { formatDay, formatMoment } from "@/lib/time.ts";
import { versionMessageText } from "@/lib/version-message.ts";
import { codeProblemText } from "@/markdown/code-problem-text.ts";
import { parseMarkdown } from "@/markdown/markdown.ts";
import { BlocksView } from "@/markdown/markdown-view.tsx";
import { historyOf, latestMoveOf, type HistoryInput } from "@/pages/proposal/history/history-model.ts";
import { loadHistory } from "@/pages/proposal/history/history-source.ts";
import { HistoryView, StateNote, type HistoryState } from "@/pages/proposal/history/history-view.tsx";
import { ProposalPage, type ProposalPageProps } from "@/pages/proposal/proposal-page.tsx";
import type { ProposalPageData } from "@/pages/proposal/proposal-source.ts";
import type { WritingSlot } from "@/pages/proposal/text-pane.tsx";
import { ChangedParts, type ChangedPart } from "@/pages/write/diff-view.tsx";
import { diffText } from "@/pages/write/text-diff.ts";
import { VersionNews, visitOf, type VersionVisit } from "@/pages/write/version-news.tsx";
import { Button } from "@/ui/button.tsx";

/** What the proposal page with writing needs: the page's own props and the client. */
export interface ProposalWithWritingProps extends Omit<ProposalPageProps, "writing"> {
  /** The client of the server. */
  readonly api: ApiClient;
  /** The proposal's number. */
  readonly proposalNumber: number;
  /** Whether the page opens on the proposal's history, as its address asks. */
  readonly initialHistory?: boolean;
}

/** What the writing actions know about the proposal. */
interface Known {
  /** The proposal as the asker sees it. */
  readonly proposal: Proposal;
  /** Its versions, oldest first. */
  readonly versions: readonly RevisionSummary[];
}

/** The older version being read: which, whether it opens on its text or its changes, and whether it was opened from the history. */
interface Reading {
  /** The version. */
  readonly version: number;
  /** Whether it opens on its text or on its changes against the version before. */
  readonly mode: "text" | "changes";
  /** Whether it was opened from the history, so going back returns there. */
  readonly fromHistory: boolean;
  /** The version its changes are shown against, when not the one before it. */
  readonly since?: number;
}

/**
 * Finds the move to a closed state that withdraws the proposal, when the asker may make it.
 *
 * @param proposal - the proposal as the asker sees it
 * @returns the move, or `null` when there is none for them
 */
export function withdrawalOf(proposal: Proposal): TransitionOption | null {
  if (!proposal.roles.includes("author")) return null;
  return (
    proposal.transitions.find(
      (option) =>
        option.kind === "closed" && (option.who ?? []).includes("author") && option.refusals.every((refusal) => refusal.reason === "decision-note"),
    ) ?? null
  );
}

/**
 * The proposal page with the version picker, the editor link and the withdrawal in its header.
 *
 * @param props - the page's props, the client and the proposal's number
 * @returns the page
 */
export function ProposalWithWriting({ api, proposalNumber, initialHistory = false, ...page }: ProposalWithWritingProps): ReactElement {
  const { t } = useTranslation();
  const [known, setKnown] = useState<Known | null>(null);
  const [reading, setReading] = useState<Reading | null>(null);
  const [showHistory, setShowHistory] = useState(initialHistory);
  const [generation, setGeneration] = useState(0);
  // What the page last loaded, so the history follows every move, version and decision made on the page.
  const [stamp, setStamp] = useState("");
  const [history, setHistory] = useState<HistoryInput | null | "failed">(null);
  const [historyTry, setHistoryTry] = useState(0);
  // What the text gained since the person's last visit, told once per visit: a version published on the page later is
  // the person's own news, not news to them.
  const [visit, setVisit] = useState<{ readonly proposal: string; readonly news: VersionVisit } | null>(null);
  const visited = useRef<string | null>(null);

  useEffect(() => {
    if (known === null) return;
    const head = known.proposal.proposal.headRevision;
    if (head < 1) return;
    const key = `${page.project}/${String(proposalNumber)}`;
    // Signed out the server keeps no visits: nothing is told and nothing noted.
    const note = () => api.markSeen(page.project, proposalNumber, head).then(() => undefined);
    if (visited.current === key) {
      note().catch(() => undefined);
      return;
    }
    visited.current = key;
    api
      .seen(page.project, proposalNumber)
      .then((seen) => {
        const news = visitOf(seen.version, head);
        if (news !== null && visited.current === key) setVisit({ proposal: key, news });
        return note();
      })
      .catch(() => undefined);
  }, [api, known, page.project, proposalNumber]);

  useEffect(() => {
    let live = true;
    Promise.all([api.proposal(page.project, proposalNumber), api.revisions(page.project, proposalNumber)]).then(
      ([proposal, versions]) => {
        if (live) setKnown({ proposal, versions: [...versions].sort((a, b) => a.number - b.number) });
      },
      () => {
        // The page itself shows why the proposal cannot be read; the writing actions stay away.
        if (live) setKnown(null);
      },
    );
    return () => {
      live = false;
    };
  }, [api, page.project, proposalNumber, generation]);

  useEffect(() => {
    if (stamp === "") return undefined;
    let live = true;
    loadHistory(api, page.project, proposalNumber, t("history.someone")).then(
      (found) => live && setHistory(found),
      // The line under the head simply stays away; the history view says it failed and offers to try again.
      () => live && setHistory("failed"),
    );
    return () => {
      live = false;
    };
  }, [api, page.project, proposalNumber, stamp, historyTry, t]);

  const move = useMemo(() => (history === null || history === "failed" ? null : latestMoveOf(history)), [history]);
  const historyState: HistoryState = useMemo(
    () => (history === null ? { status: "loading" } : history === "failed" ? { status: "failed" } : { status: "ready", lines: historyOf(history) }),
    [history],
  );
  const openHistory = () => {
    setReading(null);
    setShowHistory(true);
  };

  let writing: WritingSlot | null = null;
  if (known !== null) {
    const { proposal, versions } = known;
    const head = proposal.proposal.headRevision;
    const mayWrite = (proposal.roles.includes("author") || proposal.roles.includes("owner")) && proposal.text !== undefined && proposal.text !== "frozen";
    const withdrawal = withdrawalOf(proposal);
    writing = {
      actions: (data: ProposalPageData) => (
        <>
          <StampWatch stamp={stampOf(data)} onStamp={setStamp} />
          {visit !== null && visit.proposal === `${page.project}/${String(proposalNumber)}` && reading === null && !showHistory ? (
            <VersionNews
              visit={visit.news}
              versions={versions}
              onChanges={() => setReading({ version: visit.news.head, mode: "changes", fromHistory: false, since: visit.news.since })}
            />
          ) : null}
          {move !== null && !showHistory ? <StateNote move={move} onOpen={openHistory} /> : null}
          <div className="mt-3 flex flex-wrap items-center gap-2">
            {versions.length > 0 ? (
              <VersionPicker
                display={proposal.proposal.displayNumber}
                versions={versions}
                head={head}
                reading={reading?.version ?? null}
                onRead={(version) => {
                  setShowHistory(false);
                  setReading(version === null ? null : { version, mode: "text", fromHistory: false });
                }}
              />
            ) : null}
            {/* The line under the head already leads into the history when there is one: one way in at a time. */}
            {move === null || showHistory ? (
              <Button variant="ghost" className="h-8 px-2.5" aria-pressed={showHistory} onClick={() => (showHistory ? setShowHistory(false) : openHistory())}>
                <ScrollText className="size-4" aria-hidden="true" />
                {t("history.open")}
              </Button>
            ) : null}
            {mayWrite ? (
              <Link
                to={pathOf({ page: "edit-proposal", project: page.project, number: proposalNumber })}
                className="inline-flex h-8 items-center gap-1.5 rounded-[8px] border border-border bg-card/70 px-2.5 text-ui font-semibold text-foreground hover:bg-glass-hover"
              >
                <PencilLine className="size-4" aria-hidden="true" />
                {head > 0 ? t("versions.newVersion") : t("versions.edit")}
              </Link>
            ) : null}
            {withdrawal !== null ? (
              <WithdrawButton
                api={api}
                project={page.project}
                number={proposalNumber}
                display={proposal.proposal.displayNumber}
                from={proposal.proposal.state}
                fromName={proposal.proposal.stateName}
                option={withdrawal}
                onDone={() => {
                  setReading(null);
                  setShowHistory(false);
                  setGeneration((value) => value + 1);
                }}
              />
            ) : null}
          </div>
        </>
      ),
      replacement:
        reading !== null ? (
          <VersionView
            key={`${String(reading.version)}-${reading.mode}-${String(reading.since ?? reading.version - 1)}`}
            api={api}
            project={page.project}
            number={proposalNumber}
            version={reading.version}
            versions={versions}
            head={head}
            initialMode={reading.mode}
            since={reading.since}
            backLabel={reading.fromHistory ? t("versions.backToHistory") : undefined}
            onBack={() => {
              setShowHistory(reading.fromHistory);
              setReading(null);
            }}
          />
        ) : showHistory ? (
          <HistoryView
            display={proposal.proposal.displayNumber}
            history={historyState}
            onBack={() => setShowHistory(false)}
            onRetry={() => {
              setHistory(null);
              setHistoryTry((value) => value + 1);
            }}
            onVersion={(version) => {
              setShowHistory(false);
              setReading({ version, mode: version > 1 ? "changes" : "text", fromHistory: true });
            }}
            onPost={goToPost}
          />
        ) : null,
    };
  }
  return <ProposalPage key={generation} {...page} writing={writing} />;
}

/**
 * Sums up what the page last loaded: a move, a new version or a new post changes it, and the history is read again.
 *
 * @param data - the page's data
 * @returns the stamp
 */
function stampOf(data: ProposalPageData): string {
  return `${data.workflow.current.key}|${String(data.proposal.version)}|${String(data.posts.length)}`;
}

/**
 * Hands the page's stamp up whenever it changes; it draws nothing.
 *
 * @param props - the stamp, and who wants it
 * @returns nothing
 */
function StampWatch({ stamp, onStamp }: { readonly stamp: string; readonly onStamp: (stamp: string) => void }): null {
  useEffect(() => onStamp(stamp), [stamp, onStamp]);
  return null;
}

/**
 * Goes to a post of the discussion through the address, the way a link from a notification does; the page follows
 * the address, also when it already named the same post.
 *
 * @param post - the post's id
 */
function goToPost(post: string): void {
  if (window.location.hash === `#${post}`) {
    window.dispatchEvent(new HashChangeEvent("hashchange"));
  } else {
    window.location.hash = post;
  }
}

/**
 * The button that opens the list of versions, newest first, each with its "what changed" note.
 *
 * @param props - the versions, the newest one, the one being read and what choosing one does
 * @returns the picker
 */
function VersionPicker({
  display,
  versions,
  head,
  reading,
  onRead,
}: {
  readonly display: string;
  readonly versions: readonly RevisionSummary[];
  readonly head: number;
  readonly reading: number | null;
  readonly onRead: (version: number | null) => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const [open, setOpen] = useState(false);
  const id = useId();
  const shown = reading ?? head;
  return (
    <div className="relative">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={id}
        onClick={() => setOpen((value) => !value)}
        onKeyDown={(event) => {
          if (event.key === "Escape") setOpen(false);
        }}
        className="inline-flex h-8 items-center gap-1.5 rounded-[8px] border border-border bg-card/70 px-2.5 text-ui font-semibold text-foreground hover:bg-glass-hover"
      >
        <History className="size-4" aria-hidden="true" />
        {t("versions.picker", { version: shown, head })}
        <ChevronDown className="size-3.5" aria-hidden="true" />
      </button>
      {open ? (
        <ol
          id={id}
          aria-label={t("versions.list", { number: display })}
          onKeyDown={(event) => {
            if (event.key === "Escape") setOpen(false);
          }}
          className="glass-pane-strong absolute top-[calc(100%+6px)] left-0 z-20 flex max-h-80 w-[min(22rem,calc(100vw-3rem))] flex-col gap-0.5 overflow-y-auto rounded-[12px] p-1.5"
        >
          {[...versions].reverse().map((version) => (
            <li key={version.number}>
              <button
                type="button"
                aria-current={shown === version.number ? "true" : undefined}
                onClick={() => {
                  onRead(version.number);
                  setOpen(false);
                }}
                className="flex w-full flex-col items-start gap-0.5 rounded-[8px] px-2.5 py-2 text-left hover:bg-glass-hover aria-[current=true]:bg-wash"
              >
                <span className="flex w-full items-baseline gap-2 text-ui font-semibold">
                  <span className="figures">v{version.number}</span>
                  {version.number === head ? <span className="text-caption font-normal text-accent-text">{t("versions.current")}</span> : null}
                  <span className="ml-auto text-caption font-normal text-muted-foreground">{formatDay(version.createdAt, i18n.language)}</span>
                </span>
                <span className="line-clamp-2 text-ui text-text-secondary">{version.message === "" ? t("versions.noMessage") : versionMessageText(t, version.message)}</span>
              </button>
            </li>
          ))}
        </ol>
      ) : null}
    </div>
  );
}

/**
 * Turns the changes of one passage into segments, using the server's word segments when it sent them.
 *
 * @param block - the changed passage
 * @returns its segments
 */
function segmentsOf(block: BlockChange) {
  if (block.segments !== undefined && block.segments.length > 0) return block.segments;
  return diffText(block.before ?? "", block.after ?? "");
}

/**
 * Turns the server's comparison into changed parts.
 *
 * @param diff - the comparison
 * @returns the changed parts and how many stayed the same
 */
export function partsOfDiff(diff: ProposalDiff): { readonly parts: ChangedPart[]; readonly unchanged: number } {
  const parts: ChangedPart[] = [];
  let unchanged = 0;
  for (const field of diff.header ?? []) {
    if (field.before === field.after) {
      unchanged++;
      continue;
    }
    parts.push({
      key: `field:${field.key}`,
      name: field.name,
      status: (field.before ?? "") === "" ? "added" : (field.after ?? "") === "" ? "removed" : "changed",
      passages: [diffText(field.before ?? "", field.after ?? "")],
    });
  }
  for (const section of diff.sections) {
    if (section.status === "unchanged") {
      unchanged++;
      continue;
    }
    const blocks = (section.blocks ?? []).filter((block) => block.status !== "unchanged");
    parts.push({ key: `section:${section.key}`, name: section.title, status: section.status, passages: blocks.map(segmentsOf), markdown: true });
  }
  return { parts, unchanged };
}

/**
 * The read-only view of one older version, with its text or its changes against the version before, or against an
 * earlier one, such as the version a person coming back saw last.
 *
 * @param props - the proposal, the version, the list of versions, whether it opens on its text or its changes, the
 *   version the changes are shown against when not the one before, the words of the way back when it leads elsewhere
 *   than to the current text, and what going back does
 * @returns the view
 */
function VersionView({
  api,
  project,
  number,
  version,
  versions,
  head,
  initialMode = "text",
  since,
  backLabel,
  onBack,
}: {
  readonly api: ApiClient;
  readonly project: string;
  readonly number: number;
  readonly version: number;
  readonly versions: readonly RevisionSummary[];
  readonly head: number;
  readonly initialMode?: "text" | "changes";
  readonly since?: number | undefined;
  readonly backLabel?: string | undefined;
  readonly onBack: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const [mode, setMode] = useState<"text" | "changes">(initialMode);
  const [revision, setRevision] = useState<Revision | null | "failed">(null);
  const [diff, setDiff] = useState<ProposalDiff | null | "failed">(null);
  const summary = versions.find((candidate) => candidate.number === version);
  const previous = since !== undefined && since >= 1 && since < version ? since : version - 1;

  useEffect(() => {
    let live = true;
    api.revision(project, number, version).then(
      (found) => live && setRevision(found),
      () => live && setRevision("failed"),
    );
    if (version > 1) {
      api.diff(project, number, previous, version).then(
        (found) => live && setDiff(found),
        () => live && setDiff("failed"),
      );
    }
    return () => {
      live = false;
    };
  }, [api, project, number, version, previous]);

  const changes = diff !== null && diff !== "failed" ? partsOfDiff(diff) : null;
  return (
    <div className="mt-[22px] border-t border-border pt-4">
      <div role="status" className="flex flex-wrap items-center gap-x-3 gap-y-2 rounded-[12px] border border-state-review-edge bg-state-review-wash px-3.5 py-2.5 text-ui">
        <span className="min-w-0 flex-1">
          {version === head ? t("versions.readingHead", { version }) : t("versions.reading", { version, head })}
          {summary !== undefined ? (
            <span className="block text-text-secondary">
              {summary.message === "" ? t("versions.noMessage") : versionMessageText(t, summary.message)} · {formatMoment(summary.createdAt, i18n.language)}
            </span>
          ) : null}
        </span>
        <Button variant="ghost" className="h-8 px-2.5" onClick={onBack}>
          {backLabel ?? t("versions.back")}
        </Button>
      </div>
      <div role="group" aria-label={t("versions.picker", { version, head })} className="mt-4 inline-flex rounded-[10px] border border-border bg-card/70 p-0.5">
        {(["text", "changes"] as const).map((option) => (
          <button
            key={option}
            type="button"
            aria-pressed={mode === option}
            onClick={() => setMode(option)}
            className="h-8 rounded-[8px] px-3 text-ui font-semibold text-text-secondary aria-pressed:bg-card aria-pressed:text-foreground aria-pressed:shadow-sm"
          >
            {option === "text" ? t("versions.text") : t("versions.changes")}
          </button>
        ))}
      </div>
      {mode === "text" ? (
        revision === null ? (
          <p className="mt-4 text-ui text-text-secondary">{t("versions.loading", { version })}</p>
        ) : revision === "failed" ? (
          <p role="alert" className="mt-4 text-ui">
            {t("versions.loadFailed", { version })}
          </p>
        ) : (
          <article className="prose-proposal mt-4" aria-label={t("versions.picker", { version, head })}>
            <h2>{revision.title}</h2>
            {revision.sections.map((section) => (
              <section key={section.key}>
                <h2>{section.title}</h2>
                <BlocksView
                  blocks={parseMarkdown(section.markdown)}
                  tableLabel={t("text.table")}
                  code={{
                    blocks: section.code ?? [],
                    problemLabel: (problem, language) => codeProblemText(problem, language, (key, values) => t(key, values)),
                  }}
                />
              </section>
            ))}
          </article>
        )
      ) : version === 1 ? (
        <p className="mt-4 text-ui text-text-secondary">{t("versions.firstVersion")}</p>
      ) : diff === null ? (
        <p className="mt-4 text-ui text-text-secondary">{t("versions.loading", { version })}</p>
      ) : diff === "failed" || changes === null ? (
        <p role="alert" className="mt-4 text-ui">
          {t("versions.loadFailed", { version })}
        </p>
      ) : (
        <div className="mt-4 flex flex-col gap-3">
          <h2 className="text-ui font-semibold text-text-secondary">{t("versions.changesTitle", { version, previous })}</h2>
          <ChangedParts parts={changes.parts} unchanged={changes.unchanged} nothing={t("versions.nothing", { previous })} />
        </div>
      )}
    </div>
  );
}

/**
 * The withdrawal: a quiet button that opens a dialog asking for the note, then withdraws.
 *
 * @param props - the proposal, its state, the move and what a finished withdrawal does
 * @returns the button and its dialog
 */
export function WithdrawButton({
  api,
  project,
  number,
  display,
  from,
  fromName,
  option,
  onDone,
}: {
  readonly api: ApiClient;
  readonly project: string;
  readonly number: number;
  readonly display: string;
  readonly from: string;
  readonly fromName: string;
  readonly option: TransitionOption;
  readonly onDone: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const dialog = useRef<HTMLDialogElement>(null);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const id = useId();
  const needsReason = option.guards.decisionNote;

  const submit = async () => {
    if (needsReason && reason.trim() === "") {
      setError(t("versions.withdrawReasonRequired"));
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await api.withdraw(project, number, { from, to: option.to, reason: reason.trim() === "" ? null : reason.trim() });
      dialog.current?.close();
      onDone();
    } catch (failure) {
      setError(failure instanceof ApiError && failure.problem === "state-changed" ? t("versions.withdrawStale") : t("versions.withdrawFailed", { detail: problemText(failure, t) ?? t("versions.withdrawUnsaid") }));
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <Button
        variant="ghost"
        className="h-8 px-2.5"
        onClick={() => {
          setError(null);
          dialog.current?.showModal();
        }}
      >
        <Undo2 className="size-4" aria-hidden="true" />
        {t("versions.withdraw")}
      </Button>
      <dialog
        ref={dialog}
        aria-labelledby={`${id}-title`}
        className="glass-pane-strong m-auto w-[min(32rem,calc(100vw-2rem))] rounded-[16px] p-5 text-foreground backdrop:bg-black/30"
      >
        <form
          method="dialog"
          noValidate
          className="flex flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            void submit();
          }}
        >
          <h2 id={`${id}-title`} className="text-section font-[620]">
            {t("versions.withdrawTitle", { number: display })}
          </h2>
          <p className="text-post text-text-secondary">{t("versions.withdrawBody", { number: display, from: fromName, to: option.name })}</p>
          <div className="flex flex-col gap-1.5">
            <label htmlFor={`${id}-reason`} className="text-ui font-semibold">
              {t("versions.withdrawReason")}
            </label>
            <textarea
              id={`${id}-reason`}
              value={reason}
              onChange={(event) => setReason(event.target.value)}
              rows={3}
              required={needsReason}
              aria-describedby={`${id}-hint`}
              className="resize-y rounded-[10px] border border-field-edge bg-card px-3 py-2 text-post text-foreground outline-none focus:outline-2 focus:outline-ring"
            />
            <span id={`${id}-hint`} className="text-caption text-muted-foreground">
              {t("versions.withdrawHint")}
            </span>
          </div>
          {error === null ? null : (
            <p role="alert" className="text-ui font-semibold text-state-objection-text">
              {error}
            </p>
          )}
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => dialog.current?.close()} disabled={busy}>
              {t("versions.withdrawCancel")}
            </Button>
            <Button type="submit" disabled={busy}>
              {busy ? t("versions.withdrawing") : t("versions.withdrawConfirm", { number: display })}
            </Button>
          </div>
        </form>
      </dialog>
    </>
  );
}
