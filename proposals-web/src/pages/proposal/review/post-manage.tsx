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
 * Looking after a post once it is written: its author edits it, everyone reads its earlier wordings, a moderator hides
 * it with a reason or shows it again.
 *
 * @packageDocumentation
 */

import { createContext, useContext, useEffect, useMemo, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ApiError } from "@/api/client.ts";
import { parseInline } from "@/markdown/markdown.ts";
import { InlineView } from "@/markdown/markdown-view.tsx";
import { formatDay } from "@/lib/time.ts";
import type { Person, Post, PostWording } from "@/pages/proposal/proposal-source.ts";
import { Modal } from "@/pages/proposal/review/modal.tsx";
import { failureText, useReview } from "@/pages/proposal/review/review-context.ts";
import type { ReviewSource } from "@/pages/proposal/review/review-model.ts";
import { Button } from "@/ui/button.tsx";

/** What looking after a post asks of the server: its edits, its earlier wordings, hiding and showing it again. */
export type PostManageSource = Pick<ReviewSource, "editPost" | "postHistory" | "hidePost" | "restorePost">;

/**
 * What a page offers for looking after the posts of its discussion.
 *
 * @remarks
 * A proposal page offers it through its review; a topic page, which has no review, offers it on its own through
 * {@link PostManageContext}.
 */
export interface PostManageValue {
  /** The person looking, or `null` when nobody is signed in. */
  readonly viewer: Person | null;
  /** Whether the person looking moderates the discussion: hides comments and shows hidden ones again. */
  readonly moderates: boolean;
  /**
   * Runs an action against the server and reloads the page.
   *
   * @param action - the action, given the source, the project's key and the page's number
   * @param options - `reload: false` for an action that only reads, such as a post's history
   * @returns when it is stored and the page shows it
   * @throws the action's error
   */
  readonly run: (
    action: (source: PostManageSource, project: string, number: string) => Promise<void>,
    options?: { readonly reload?: boolean },
  ) => Promise<void>;
}

/** Looking after posts on a page without a review, such as a topic page; `null` leaves it to the review. */
export const PostManageContext = createContext<PostManageValue | null>(null);

/**
 * Reads what the page offers for looking after posts: its own {@link PostManageContext}, else the review's.
 *
 * @returns the offer, or `null` where the page offers none
 */
export function usePostManage(): PostManageValue | null {
  const own = useContext(PostManageContext);
  const review = useReview();
  return useMemo(
    () => own ?? (review === null ? null : { viewer: review.data.viewer, moderates: review.review.moderates, run: review.run }),
    [own, review],
  );
}

/**
 * What the person looking may do with a post once it is written.
 *
 * @remarks
 * Only comments are looked after this way: a review round's announcement and a decision are records of the process.
 * The author edits a post that is not hidden; a moderator hides any comment and shows a hidden one again.
 *
 * @param post - the post
 * @param context - what the page offers for looking after posts, or `null` where it offers nothing
 * @returns which of the actions the post offers
 *
 * @example
 * ```ts
 * if (manageOf(post, context).edit) startEditing();
 * ```
 */
export function manageOf(
  post: Post,
  context: Pick<PostManageValue, "viewer" | "moderates"> | null,
): { readonly edit: boolean; readonly hide: boolean; readonly restore: boolean } {
  if (context === null || (post.kind ?? "comment") !== "comment") return { edit: false, hide: false, restore: false };
  const viewer = context.viewer;
  const own = viewer !== null && viewer.id === post.author.id;
  const hidden = post.hidden === true;
  return { edit: own && !hidden, hide: context.moderates && !hidden, restore: context.moderates && hidden };
}

/**
 * The form that replaces a post's words while its author edits them.
 *
 * @remarks
 * Escape cancels and Ctrl or Cmd with Enter saves. When later posts quote this one, the form says that they keep
 * the words they quoted and will say the post changed.
 *
 * @param props - the post, how many later posts quote it, what the page offers for looking after posts and what closing does
 * @returns the form
 */
export function EditPostForm({
  post,
  quotedBy,
  context,
  onClose,
}: {
  readonly post: Post;
  readonly quotedBy: number;
  readonly context: PostManageValue;
  readonly onClose: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const [body, setBody] = useState(post.body);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const field = useRef<HTMLTextAreaElement | null>(null);
  useEffect(() => {
    const element = field.current;
    if (element === null) return;
    element.focus();
    element.setSelectionRange(element.value.length, element.value.length);
  }, []);
  const unchanged = body.trim() === post.body.trim();
  const save = () => {
    if (busy || body.trim() === "") return;
    if (unchanged) {
      onClose();
      return;
    }
    setBusy(true);
    setFailure(null);
    context.run((source, project, number) => source.editPost(project, number, post.id, body, post.version ?? 1)).then(onClose, (error: unknown) => {
      setBusy(false);
      setFailure(
        error instanceof ApiError && error.problem === "version-conflict" ? t("manage.editConflict") : failureText(error, t),
      );
    });
  };
  return (
    <form
      className="mt-1"
      onSubmit={(event) => {
        event.preventDefault();
        save();
      }}
    >
      <label className="sr-only" htmlFor={`${post.id}-edit`}>
        {t("manage.editLabel")}
      </label>
      <textarea
        id={`${post.id}-edit`}
        ref={field}
        rows={Math.min(10, Math.max(3, body.split("\n").length + 1))}
        value={body}
        onChange={(event) => setBody(event.target.value)}
        onKeyDown={(event) => {
          if (event.key === "Escape") {
            event.preventDefault();
            onClose();
          } else if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
            event.preventDefault();
            save();
          }
        }}
        className="block w-full resize-y rounded-[8px] border border-field-edge bg-card px-3 py-2 text-post text-foreground"
      />
      {quotedBy > 0 ? <p className="mt-1 text-caption text-text-secondary">{t("manage.quotedBy", { count: quotedBy })}</p> : null}
      <p role="alert" className={failure === null ? "sr-only" : "mt-1 text-caption text-state-objection-text"}>
        {failure ?? ""}
      </p>
      <div className="mt-1.5 flex items-center gap-1.5">
        <Button type="submit" variant="secondary" className="h-7 px-2.5 text-caption" disabled={busy || body.trim() === ""}>
          {busy ? t("review.saving") : t("manage.save")}
        </Button>
        <Button type="button" variant="ghost" className="h-7 px-2.5 text-caption" onClick={onClose}>
          {t("review.cancel")}
        </Button>
        <span className="ml-auto hidden text-caption text-muted-foreground sm:inline">{t("manage.keys")}</span>
      </div>
    </form>
  );
}

/**
 * The "edited" mark beside a post's time, which opens every earlier wording.
 *
 * @param props - the post and what the page offers for looking after posts
 * @returns the mark and, once pressed, the history
 */
export function EditedMark({ post, context }: { readonly post: Post; readonly context: PostManageValue }): ReactElement {
  const { t, i18n } = useTranslation();
  const [open, setOpen] = useState(false);
  const [wordings, setWordings] = useState<readonly PostWording[] | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const show = () => {
    setOpen(true);
    setWordings(null);
    setFailure(null);
    context
      .run(async (source, project, number) => setWordings(await source.postHistory(project, number, post.id)), { reload: false })
      .catch((error: unknown) => setFailure(failureText(error, t)));
  };
  return (
    <>
      <button
        type="button"
        onClick={show}
        title={post.edited === null || post.edited === undefined ? undefined : t("manage.editedAt", { date: formatDay(post.edited, i18n.language) })}
        className="rounded-[4px] text-muted-foreground underline decoration-dotted underline-offset-2 hover:text-foreground"
      >
        {t("manage.edited")}
      </button>
      {open ? (
        <Modal
          wide
          title={t("manage.historyTitle")}
          description={t("manage.historyBody", { name: post.author.name })}
          onClose={() => setOpen(false)}
          actions={
            <Button variant="ghost" onClick={() => setOpen(false)}>
              {t("manage.close")}
            </Button>
          }
        >
          {failure !== null ? (
            <p role="alert" className="text-ui text-state-objection-text">
              {failure}
            </p>
          ) : wordings === null ? (
            <p className="text-ui text-muted-foreground">{t("manage.loading")}</p>
          ) : (
            <ol className="space-y-3">
              {[...wordings].reverse().map((wording, index) => (
                <li key={wording.version} className="text-post">
                  <p className="text-caption text-muted-foreground">
                    <b className="font-semibold text-foreground">{t("manage.wording", { version: wording.version })}</b>
                    {" · "}
                    {formatDay(wording.at, i18n.language)}
                    {index === 0 ? ` · ${t("manage.current")}` : ""}
                  </p>
                  <p className="mt-0.5 whitespace-pre-line">
                    <InlineView nodes={parseInline(wording.body)} />
                  </p>
                </li>
              ))}
            </ol>
          )}
        </Modal>
      ) : null}
    </>
  );
}

/**
 * The dialog in which a moderator hides a post, with the reason its author will read.
 *
 * @param props - the post, what the page offers for looking after posts and what closing does
 * @returns the dialog
 */
export function HidePostDialog({
  post,
  context,
  onClose,
}: {
  readonly post: Post;
  readonly context: PostManageValue;
  readonly onClose: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const send = () => {
    if (busy || reason.trim() === "") return;
    setBusy(true);
    setFailure(null);
    context.run((source, project, number) => source.hidePost(project, number, post.id, reason)).then(onClose, (error: unknown) => {
      setBusy(false);
      setFailure(failureText(error, t));
    });
  };
  return (
    <Modal
      title={t("manage.hideTitle", { name: post.author.name })}
      description={t("manage.hideBody")}
      onClose={onClose}
      onSubmit={send}
      busy={busy}
      actions={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("review.cancel")}
          </Button>
          <Button variant="primary" type="submit" disabled={busy || reason.trim() === ""}>
            {busy ? t("review.saving") : t("manage.hide")}
          </Button>
        </>
      }
    >
      <label className="flex flex-col gap-1.5">
        <span className="text-ui font-semibold">{t("manage.reason")}</span>
        <textarea
          rows={3}
          required
          value={reason}
          onChange={(event) => setReason(event.target.value)}
          className="resize-y rounded-[8px] border border-field-edge bg-card px-3 py-2 text-post text-foreground"
        />
      </label>
      <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {failure ?? ""}
      </p>
    </Modal>
  );
}
