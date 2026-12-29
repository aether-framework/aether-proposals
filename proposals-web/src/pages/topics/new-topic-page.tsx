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
 * The form that starts a general topic in a project: a title and the first post.
 *
 * @packageDocumentation
 */

import { ArrowLeft } from "lucide-react";
import { useEffect, useId, useRef, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { Link, navigate, pathOf, setLeaveGuard } from "@/app/router.tsx";
import { GlassBackground } from "@/glass/glass-background.tsx";
import { useMentionCompletion, type SuggestPeople } from "@/mentions/use-mention-completion.tsx";
import { failureText } from "@/pages/proposal/review/review-context.ts";
import { TOPIC_TITLE_LENGTH } from "@/pages/topics/topics-model.ts";
import { AppBar } from "@/ui/app-bar.tsx";
import { Button, buttonClass } from "@/ui/button.tsx";
import { ProjectCrumbs } from "@/ui/project-crumbs.tsx";

/** What the new topic page needs. */
export interface NewTopicPageProps {
  /** The server's client. */
  readonly api: ApiClient;
  /** The project's key. */
  readonly project: string;
  /** Whether somebody is signed in; `null` while the session is not known yet. */
  readonly signedIn: boolean | null;
  /** The address of the sign-in, returning here. */
  readonly signInHref: string;
  /** Finds the people to mention while the first post is written; `null` to write mentions without completion. */
  readonly suggestPeople?: SuggestPeople | null;
  /** What stands at the end of the top bar: the inbox and the person's menu, or the sign-in. */
  readonly end?: ReactNode;
}

/** What the person may do here: not known yet, start a topic, or only read. */
type May = "loading" | "open" | "read" | "missing";

/**
 * Checks a new topic before it is sent.
 *
 * @param title - the title as typed
 * @param body - the first post as typed
 * @returns the problem of each field, or `null` where the field is fine
 */
export function checkTopic(title: string, body: string): { readonly title: "missing" | "long" | null; readonly body: "missing" | null } {
  const words = title.trim();
  return {
    title: words === "" ? "missing" : words.length > TOPIC_TITLE_LENGTH ? "long" : null,
    body: body.trim() === "" ? "missing" : null,
  };
}

/**
 * Lets a member start a topic and leads to it once it is there. Leaving with written text asks first.
 *
 * @param props - the client, the project, the session, the sign-in address and the top bar's end
 * @returns the page
 */
export function NewTopicPage({ api, project, signedIn, signInHref, suggestPeople = null, end = null }: NewTopicPageProps): ReactElement {
  const { t } = useTranslation();
  const ids = useId();
  const [name, setName] = useState(project);
  const [may, setMay] = useState<May>("loading");
  const [title, setTitle] = useState("");
  const [body, setBody] = useState("");
  const [tried, setTried] = useState(false);
  const [sending, setSending] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const field = useRef<HTMLTextAreaElement | null>(null);
  const titleField = useRef<HTMLInputElement | null>(null);
  const leaving = useRef(false);
  const mention = useMentionCompletion(suggestPeople, field, `${ids}-mentions`, setBody);
  const list = pathOf({ page: "topics", project });

  useEffect(() => {
    let live = true;
    Promise.all([api.project(project), api.topics(project, {}, { limit: 1 })]).then(
      ([found, page]) => {
        if (!live) return;
        setName(found.name);
        setMay(page.mayOpen === true ? "open" : "read");
      },
      (error: unknown) => {
        if (live) setMay(error instanceof ApiError && error.kind === "not-found" ? "missing" : "read");
      },
    );
    return () => {
      live = false;
    };
  }, [api, project]);

  useEffect(() => {
    document.title = t("topics.newTitle", { project: name });
  }, [t, name]);

  useEffect(() => {
    if (may === "open") titleField.current?.focus();
  }, [may]);

  const dirty = title.trim() !== "" || body.trim() !== "";
  useEffect(() => {
    if (!dirty) return;
    const warn = (event: BeforeUnloadEvent) => {
      if (leaving.current) return;
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", warn);
    const release = setLeaveGuard(() => leaving.current || window.confirm(t("topics.leave")));
    return () => {
      window.removeEventListener("beforeunload", warn);
      release();
    };
  }, [dirty, t]);

  const problems = checkTopic(title, body);
  const submit = (event: FormEvent) => {
    event.preventDefault();
    setTried(true);
    if (problems.title !== null) {
      titleField.current?.focus();
      return;
    }
    if (problems.body !== null) {
      field.current?.focus();
      return;
    }
    setSending(true);
    setFailure(null);
    api.openTopic(project, { title: title.trim(), body }).then(
      (topic) => {
        leaving.current = true;
        navigate(pathOf({ page: "topic", project, discussion: topic.number }), { replace: true });
      },
      (error: unknown) => {
        setSending(false);
        setFailure(!(error instanceof ApiError) || error.kind === "network" || error.kind === "server" ? t("topics.createFailed") : failureText(error, t));
      },
    );
  };

  const titleProblem = !tried ? null : problems.title === "missing" ? t("topics.titleMissing") : problems.title === "long" ? t("topics.titleTooLong", { max: TOPIC_TITLE_LENGTH }) : null;
  const bodyProblem = tried && problems.body !== null ? t("topics.bodyMissing") : null;

  const content = (): ReactNode => {
    if (signedIn === false) {
      return (
        <div className="flex flex-col items-start gap-3">
          <p className="text-post">{t("topics.signInFirst")}</p>
          <Link to={signInHref} className={buttonClass("primary")}>
            {t("topics.signIn")}
          </Link>
        </div>
      );
    }
    if (may === "loading" || signedIn === null) return <p className="text-ui text-text-secondary">{t("topics.loading")}</p>;
    if (may === "missing") return <p className="text-post">{t("finder.notFound", { project })}</p>;
    if (may === "read") return <p className="text-post">{t("topics.mayNotOpen")}</p>;
    return (
      <form noValidate onSubmit={submit} className="flex flex-col gap-5">
        <p className="max-w-[60ch] text-post text-text-secondary text-pretty">{t("topics.newIntro", { project: name })}</p>
        <label className="flex flex-col gap-1.5">
          <span className="text-ui font-semibold">{t("topics.titleLabel")}</span>
          <input
            ref={titleField}
            value={title}
            maxLength={TOPIC_TITLE_LENGTH + 20}
            onChange={(event) => setTitle(event.target.value)}
            aria-invalid={titleProblem === null ? undefined : true}
            aria-describedby={`${ids}-title-hint`}
            className="h-11 rounded-[10px] border border-field-edge bg-card/85 px-3 text-post text-foreground outline-none focus:outline-2 focus:outline-ring aria-invalid:border-state-objection-text"
          />
          <span id={`${ids}-title-hint`} className={titleProblem === null ? "text-caption text-text-secondary" : "text-caption font-semibold text-state-objection-text"}>
            {titleProblem ?? t("topics.titleHint")}
          </span>
        </label>
        <div className="relative flex flex-col gap-1.5">
          <label htmlFor={`${ids}-body`} className="text-ui font-semibold">
            {t("topics.bodyLabel")}
          </label>
          <textarea
            ref={field}
            id={`${ids}-body`}
            value={body}
            onChange={(event) => setBody(event.target.value)}
            aria-invalid={bodyProblem === null ? undefined : true}
            aria-describedby={`${ids}-body-hint`}
            rows={9}
            {...mention.field}
            onKeyDown={(event) => {
              mention.onKeyDown(event);
              if (event.defaultPrevented) return;
              if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) submit(event);
            }}
            className="min-h-[12rem] resize-y rounded-[10px] border border-field-edge bg-card/85 px-3 py-2.5 text-post text-foreground outline-none focus:outline-2 focus:outline-ring aria-invalid:border-state-objection-text"
          />
          {mention.list}
          <span id={`${ids}-body-hint`} className={bodyProblem === null ? "text-caption text-text-secondary" : "text-caption font-semibold text-state-objection-text"}>
            {bodyProblem ?? t("topics.bodyHint")}
          </span>
        </div>
        {failure === null ? null : (
          <p role="alert" className="text-ui font-semibold text-state-objection-text">
            {failure}
          </p>
        )}
        <div className="flex flex-wrap items-center gap-2">
          <Button variant="primary" type="submit" disabled={sending}>
            {sending ? t("topics.creating") : t("topics.create")}
          </Button>
          <Link to={list} className={buttonClass("ghost")}>
            {t("topics.cancel")}
          </Link>
        </div>
      </form>
    );
  };

  return (
    <div className="relative min-h-dvh text-foreground">
      <div className="fixed inset-0">
        <GlassBackground />
      </div>
      <div className="relative flex min-h-dvh flex-col">
        <AppBar crumbs={<ProjectCrumbs project={project} name={name} current={t("topics.newCrumb")} />} end={end} />
        <main className="mx-auto w-full max-w-[48rem] flex-1 px-3 pt-4 pb-12 sm:px-6 sm:pt-8">
          <Link to={list} className="inline-flex items-center gap-1.5 rounded-[6px] text-ui font-semibold text-text-secondary hover:text-foreground">
            <ArrowLeft className="size-4" aria-hidden="true" />
            {t("topic.backToList")}
          </Link>
          <section aria-labelledby={`${ids}-heading`} className="glass-pane-strong mt-3 rounded-[16px] px-5 py-5 sm:px-7 sm:py-6">
            <h1 id={`${ids}-heading`} className="mb-4 text-title font-semibold">
              {t("topics.newHeading")}
            </h1>
            {content()}
          </section>
        </main>
      </div>
    </div>
  );
}
