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
 * The review actions under a post: resolve or reopen a concern, mark a post answered in a version, and the lines that
 * tell a post is hidden or answered.
 *
 * @packageDocumentation
 */

import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { Post } from "@/pages/proposal/proposal-source.ts";
import { failureText, useReview, type ReviewContextValue } from "@/pages/proposal/review/review-context.ts";
import { Modal } from "@/pages/proposal/review/modal.tsx";
import { DECIDED_KINDS, type ReviewSource } from "@/pages/proposal/review/review-model.ts";
import { Button } from "@/ui/button.tsx";

/**
 * What the person may do with a post. "I answered this" is offered only under an open, unanswered concern raised by
 * someone else, to a person who may answer it, while the proposal is not decided.
 *
 * @param post - the post
 * @param context - the review context
 * @returns which actions the post offers
 */
export function postActions(
  post: Post,
  context: Pick<ReviewContextValue, "data" | "review">,
): { readonly resolve: boolean; readonly reopen: boolean; readonly mark: boolean } {
  const viewer = context.data.viewer;
  const raiser = viewer !== null && post.author.id === viewer.id;
  const hidden = post.hidden === true;
  return {
    resolve: post.concern && post.resolved === null && raiser && !hidden,
    reopen: post.concern && post.resolved?.how === "resolved" && (raiser || context.review.moderates) && !hidden,
    // Only an open concern someone else raised waits for an answer, and only while the proposal can still change.
    mark:
      context.review.answers &&
      post.concern &&
      post.resolved === null &&
      (post.addressed ?? null) === null &&
      !raiser &&
      !hidden &&
      !DECIDED_KINDS.has(context.data.workflow.current.kind),
  };
}

/** The dialog the actions open. */
type NoteKind = "resolve" | "mark";

/**
 * A dialog that asks for a note and sends it.
 *
 * @param props - the kind, the post and what closing does
 * @returns the dialog
 */
function NoteDialog({
  kind,
  post,
  context,
  onClose,
}: {
  readonly kind: NoteKind;
  readonly post: Post;
  readonly context: ReviewContextValue;
  readonly onClose: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const version = context.review.revision;
  // An answer names its version only where that version is newer than the one the post was written on.
  const named = post.predatesHead === true;
  const send = () => {
    if (busy || (kind === "mark" && note.trim() === "")) return;
    setBusy(true);
    setFailure(null);
    const action = (source: ReviewSource, project: string, number: string) =>
      kind === "resolve"
        ? source.resolveConcern(project, number, post.id, note.trim(), version)
        : source.address(project, number, post.id, version, note.trim());
    context.run(action).then(onClose, (error: unknown) => {
      setBusy(false);
      setFailure(failureText(error, t));
    });
  };
  return (
    <Modal
      title={kind === "resolve" ? t("review.resolveTitle") : named ? t("review.markTitle", { version }) : t("review.markTitlePlain")}
      description={
        kind === "resolve" ? t("review.resolveBody", { version }) : named ? t("review.markBody", { version }) : t("review.markBodyPlain")
      }
      onClose={onClose}
      onSubmit={send}
      busy={busy}
      actions={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("review.cancel")}
          </Button>
          <Button variant="primary" type="submit" disabled={busy || (kind === "mark" && note.trim() === "")}>
            {busy
              ? t("review.saving")
              : kind === "resolve"
                ? t("review.resolve")
                : named
                  ? t("review.markAnswered", { version })
                  : t("review.markAnsweredPlain")}
          </Button>
        </>
      }
    >
      <label className="flex flex-col gap-1.5">
        <span className="text-ui font-semibold">{t("review.note")}</span>
        <textarea
          rows={3}
          required={kind === "mark"}
          value={note}
          onChange={(event) => setNote(event.target.value)}
          className="resize-y rounded-[8px] border border-field-edge bg-card px-3 py-2 text-post text-foreground"
        />
      </label>
      <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {failure ?? ""}
      </p>
    </Modal>
  );
}

/**
 * The review actions and lines under a post.
 *
 * @param props - the post
 * @returns the actions, or nothing where the page offers no reviewing or the post has none
 */
export function PostReviewActions({ post }: { readonly post: Post }): ReactElement | null {
  const { t } = useTranslation();
  const context = useReview();
  const [dialog, setDialog] = useState<NoteKind | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  if (context === null) return null;
  const can = postActions(post, context);
  const addressed = post.addressed ?? null;
  // A post withheld from the reader already says in its place that a moderator hid it.
  const hiddenBadge = post.hidden === true && post.withheld !== true;
  if (!can.resolve && !can.reopen && !can.mark && addressed === null && !hiddenBadge) return null;

  const reopen = () => {
    if (busy) return;
    setBusy(true);
    setFailure(null);
    context
      .run((source, project, number) => source.reopenConcern(project, number, post.id))
      .then(
        () => setBusy(false),
        (error: unknown) => {
          setBusy(false);
          setFailure(failureText(error, t));
        },
      );
  };

  return (
    <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-caption">
      {hiddenBadge ? (
        <span className="text-text-secondary">
          <span className="rounded-full border border-border px-2 py-px font-semibold">{t("review.hidden")}</span>
          {post.hiddenReason === null || post.hiddenReason === undefined || post.hiddenReason === "" ? null : <span> · {post.hiddenReason}</span>}
        </span>
      ) : null}
      {addressed === null ? null : (
        <span className="text-state-done-text">
          {t("review.answeredIn", { version: addressed.version })}
          {/* An answered concern stays open until its raiser resolves it; say whose turn it is. */}
          {post.concern && post.resolved === null ? (
            <span className="text-text-secondary">
              {" · "}
              {can.resolve ? t("review.waitingForYou") : t("review.waitingFor", { name: post.author.name })}
            </span>
          ) : null}
          {addressed.note === "" ? null : <span className="text-text-secondary"> · {addressed.note}</span>}
        </span>
      )}
      {can.resolve ? (
        <button type="button" className="font-semibold text-accent-text hover:underline" onClick={() => setDialog("resolve")}>
          {t("review.resolve")}
        </button>
      ) : null}
      {can.reopen ? (
        <button type="button" disabled={busy} className="font-semibold text-accent-text hover:underline disabled:opacity-55" onClick={reopen}>
          {t("review.reopen")}
        </button>
      ) : null}
      {can.mark ? (
        <button type="button" className="font-semibold text-accent-text hover:underline" onClick={() => setDialog("mark")}>
          {post.predatesHead === true ? t("review.markAnswered", { version: context.review.revision }) : t("review.markAnsweredPlain")}
        </button>
      ) : null}
      <span role="alert" className={failure === null ? "sr-only" : "text-state-objection-text"}>
        {failure ?? ""}
      </span>
      {dialog === null ? null : <NoteDialog kind={dialog} post={post} context={context} onClose={() => setDialog(null)} />}
    </div>
  );
}
