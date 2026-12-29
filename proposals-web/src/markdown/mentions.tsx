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
 * Mentions in running text: `@username` found the way the server finds the people it tells, drawn as a highlighted
 * link to what the person wrote in the project, and marked once more when it names the person reading.
 *
 * @packageDocumentation
 */

import { Fragment, useContext, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { AccountContext } from "@/account/account-menu.tsx";
import { Link, pathOf, useRoute } from "@/app/router.tsx";

/**
 * A mention as the server reads it: an `@` that follows no letter, digit, `_`, `@`, `.` or `-` (so an e-mail address
 * is none), then a letter or digit and one to 31 more letters, digits, `_` or `-`, ended by anything else.
 */
const MENTION = /(?<![\p{L}\p{N}_@.-])@([\p{L}\p{N}][\p{L}\p{N}_-]{1,31})(?![\p{L}\p{N}_-])/gu;

/** A piece of running text: plain words, or a mention with the user name it names, in lower case. */
export type TextPart = { readonly kind: "text"; readonly text: string } | { readonly kind: "mention"; readonly text: string; readonly username: string };

/**
 * Splits running text into plain words and mentions, the way the server finds the people a post tells.
 *
 * @example
 * ```ts
 * splitMentions("@max look, and ask lea@example.org");
 * // [{ kind: "mention", text: "@max", username: "max" }, { kind: "text", text: " look, and ask lea@example.org" }]
 * ```
 *
 * @param text - the text
 * @returns the parts, in order; their texts joined give the text back
 */
export function splitMentions(text: string): readonly TextPart[] {
  const parts: TextPart[] = [];
  let at = 0;
  for (const match of text.matchAll(MENTION)) {
    const start = match.index;
    if (start > at) parts.push({ kind: "text", text: text.slice(at, start) });
    parts.push({ kind: "mention", text: match[0], username: (match[1] ?? "").toLowerCase() });
    at = start + match[0].length;
  }
  if (at < text.length) parts.push({ kind: "text", text: text.slice(at) });
  return parts;
}

/**
 * Draws running text with its mentions marked: each one links to the finder of the project on the page, filtered to
 * what that person wrote; a mention of the signed-in person carries the lime wash. Without a project on the page a
 * mention is marked but links nowhere.
 *
 * @example
 * ```tsx
 * <InlineView nodes={parseInline(post.body)} renderText={(text) => <MentionText text={text} />} />
 * ```
 *
 * @param props - the text
 * @returns the text with its mentions
 */
export function MentionText({ text }: { readonly text: string }): ReactElement {
  const { t } = useTranslation();
  const account = useContext(AccountContext);
  const { route } = useRoute();
  const project = route.page === "proposal" || route.page === "topic" || route.page === "project" ? route.project : null;
  return (
    <>
      {splitMentions(text).map((part, index): ReactNode => {
        if (part.kind === "text") return <Fragment key={index}>{part.text}</Fragment>;
        const you = account !== null && account.username.toLowerCase() === part.username;
        const title = you ? t("mention.you") : t("mention.title", { username: part.username });
        return project === null ? (
          <span key={index} className="md-mention" data-mention={part.username} data-you={you ? "" : undefined} title={title}>
            {part.text}
          </span>
        ) : (
          <Link
            key={index}
            to={`${pathOf({ page: "project", project })}?q=${encodeURIComponent(`by:${part.username}`)}`}
            className="md-mention"
            data-mention={part.username}
            data-you={you ? "" : undefined}
            title={title}
          >
            {part.text}
          </Link>
        );
      })}
    </>
  );
}
