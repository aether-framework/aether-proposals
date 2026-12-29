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
 * How one post points at another in the discussion: the card of a quoted post, the line naming the post a reply
 * answers, and the list of a post's replies. Each jumps to the post it names.
 *
 * @packageDocumentation
 */

import { ChevronDown, CornerDownRight, PencilLine, Quote } from "lucide-react";
import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { parseInline, plainText } from "@/markdown/markdown.ts";
import { InlineView } from "@/markdown/markdown-view.tsx";
import type { Post, QuotedPostRef } from "@/pages/proposal/proposal-source.ts";

/**
 * The first words of a post, on one line.
 *
 * @param body - the post's Markdown
 * @param length - the most characters to keep
 * @returns the words, cut with an ellipsis when longer
 *
 * @example
 * ```ts
 * firstWords("Keep **names** case-sensitive.\n\nMore.", 20); // "Keep names case-sen…"
 * ```
 */
export function firstWords(body: string, length = 80): string {
  const text = plainText(parseInline(body)).replace(/\s+/gu, " ").trim();
  return text.length > length ? `${text.slice(0, length - 1).trimEnd()}…` : text;
}

/**
 * The card of an earlier post a post quotes: who wrote it, the words taken from it, and whether it changed since or
 * was hidden. A click jumps to the quoted post.
 *
 * @param props - the quoted post, and what a click does
 * @returns the card
 */
export function QuotedPostCard({
  quoted,
  onJump,
}: {
  readonly quoted: QuotedPostRef;
  readonly onJump: (post: string) => void;
}): ReactElement {
  const { t } = useTranslation();
  const notes = [quoted.changed ? t("quoted.changed") : null, quoted.hidden ? t("quoted.hidden") : null].filter((note) => note !== null);
  return (
    <a
      href={`#${quoted.post}`}
      onClick={(event) => {
        event.preventDefault();
        onJump(quoted.post);
      }}
      title={t("quoted.show")}
      data-quoted-post={quoted.post}
      className="mt-1.5 mb-2 grid grid-cols-[16px_minmax(0,1fr)] gap-x-2 rounded-[8px] border border-border bg-wash-quiet/60 px-2.5 py-2 text-ui leading-[19px] text-text-secondary transition-colors duration-150 hover:border-accent-text/45 hover:bg-wash-quiet"
    >
      <Quote className="mt-0.5 size-4 text-accent-text" strokeWidth={1.75} aria-hidden="true" />
      <span className="min-w-0">
        <span className="block text-caption text-muted-foreground">
          <b className="font-semibold text-foreground">{t("quoted.wrote", { name: quoted.author.name })}</b>
          {notes.map((note) => (
            <span key={note}> · {note}</span>
          ))}
          <span className="sr-only"> · {t("quoted.show")}</span>
        </span>
        {quoted.text !== null ? (
          <span className="mt-0.5 line-clamp-4 block whitespace-pre-line">
            <InlineView nodes={parseInline(quoted.text)} />
          </span>
        ) : (
          <span className="mt-0.5 block italic">{t("quoted.withheld")}</span>
        )}
      </span>
    </a>
  );
}

/**
 * The line above a reply naming the post it answers: its author and the first words it had when the reply was written,
 * never words added later. When the post was edited since, the line says so, and a click jumps to the post as it reads
 * now. When the post is not on the page, or a moderator hid it, the line says so.
 *
 * @param props - the post answered, or `null` when it is not on the page; the words the reply answered, or `null` when
 *   they are not known and the post's own words stand in; and what a click does
 * @returns the line
 */
export function ReplyReference({
  parent,
  parentId,
  answered = null,
  onJump,
}: {
  readonly parent: Post | null;
  readonly parentId: string;
  readonly answered?: Post["answered"];
  readonly onJump: (post: string) => void;
}): ReactElement {
  const { t } = useTranslation();
  if (parent === null) {
    return (
      <p className="mt-0.5 flex items-center gap-1.5 text-caption text-muted-foreground">
        <CornerDownRight className="size-3.5 flex-none" strokeWidth={1.75} aria-hidden="true" />
        {t("replyTo.hidden")}
      </p>
    );
  }
  // A reply answers the words its parent had then; when those are withheld from the reader, as on a hidden reply,
  // the parent's present words would put words in the reply's mouth, so the line names only the author.
  const known = answered === null || answered === undefined ? parent.body : answered.text;
  const words = known === null ? null : firstWords(known, 70);
  const edited = answered?.changed === true && parent.hidden !== true;
  const label =
    parent.hidden === true
      ? t("replyTo.hiddenNamed", { name: parent.author.name })
      : words === null
        ? t("replyTo.nameOnly", { name: parent.author.name })
        : t("replyTo.named", { name: parent.author.name, words });
  return (
    <a
      href={`#${parentId}`}
      onClick={(event) => {
        event.preventDefault();
        onJump(parentId);
      }}
      title={edited ? `${label} · ${t("replyTo.editedSince")}` : label}
      data-reply-to={parentId}
      className="-ml-1 mt-0.5 grid max-w-full grid-cols-[14px_minmax(0,1fr)] items-start gap-x-1.5 rounded-[6px] px-1 py-0.5 text-caption text-muted-foreground transition-colors duration-150 hover:bg-glass-hover hover:text-foreground"
    >
      <CornerDownRight className="mt-[2px] size-3.5" strokeWidth={1.75} aria-hidden="true" />
      {/* The edit tag is its own item: when the words fill the line it moves under them instead of cutting them. */}
      <span className="flex min-w-0 flex-wrap items-baseline gap-x-1.5">
        <span className="min-w-0 max-w-full truncate" data-reply-words="">
          {label}
        </span>
        {edited ? (
          <span className="inline-flex flex-none items-center gap-1" data-reply-edited="">
            <PencilLine className="size-3 self-center" strokeWidth={1.75} aria-hidden="true" />
            {t("replyTo.editedSince")}
          </span>
        ) : null}
      </span>
      <span className="sr-only"> · {t("replyTo.show")}</span>
    </a>
  );
}

/**
 * The count of a post's replies, which opens the list of them; each entry jumps to its reply. Replies stand in the
 * order they were written further down, so the list is the way from a post to its answers.
 *
 * @param props - the post's id, its replies on the page, and what a click on one does
 * @returns the count and the list
 */
export function RepliesList({
  postId,
  replies,
  onJump,
}: {
  readonly postId: string;
  readonly replies: readonly Post[];
  readonly onJump: (post: string) => void;
}): ReactElement {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const listId = `${postId}-replies`;
  return (
    <>
      <button
        type="button"
        aria-expanded={open}
        aria-controls={listId}
        onClick={() => setOpen((value) => !value)}
        className="ml-auto inline-flex h-7 items-center gap-1 rounded-[6px] px-2 text-caption text-muted-foreground transition-colors duration-150 hover:bg-glass-hover hover:text-foreground"
      >
        {t("discussion.replies", { count: replies.length })}
        <ChevronDown className={`size-3.5 transition-transform duration-150 motion-reduce:transition-none ${open ? "rotate-180" : ""}`} strokeWidth={1.75} aria-hidden="true" />
      </button>
      {open ? (
        <ol id={listId} aria-label={t("replies.list")} className="order-last mt-1 w-full basis-full space-y-0.5 pl-2">
          {replies.map((reply) => (
            <li key={reply.id}>
              <a
                href={`#${reply.id}`}
                onClick={(event) => {
                  event.preventDefault();
                  onJump(reply.id);
                }}
                className="flex min-w-0 items-baseline gap-1.5 rounded-[6px] px-1.5 py-1 text-caption hover:bg-glass-hover"
              >
                <b className="flex-none font-semibold text-foreground">{reply.author.name}</b>
                <span className="min-w-0 truncate text-text-secondary">{firstWords(reply.body, 90)}</span>
              </a>
            </li>
          ))}
        </ol>
      ) : null}
    </>
  );
}
