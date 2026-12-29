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
 * The editor of a proposal: a new one, the shared draft of an existing one, or its next version. It never loses what
 * someone typed: every change is copied to the browser at once, the copy comes back after a reload with a note, the
 * page warns before it is left with unsaved changes, and a save that collides with another one shows both texts
 * instead of overwriting either.
 *
 * @packageDocumentation
 */

import { Fragment, useCallback, useEffect, useId, useMemo, useRef, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { knownProblemText, problemText } from "@/api/problem-text.ts";
import type { Draft, FieldDefinition, Project, Proposal, Revision, TemplateDefinition, TransitionDefinition } from "@/api/types.ts";
import { Link, navigate, pathOf, setLeaveGuard } from "@/app/router.tsx";
import { cn } from "@/lib/cn.ts";
import { formatMoment, formatTime } from "@/lib/time.ts";
import { autoFillOf, autoFilled, localDay, missingFor, requiredRule } from "@/pages/write/publish-rules.ts";
import { GlassBackground } from "@/glass/glass-background.tsx";
import { ChangedParts, type ChangedPart } from "@/pages/write/diff-view.tsx";
import {
  browserStorage,
  draftKey,
  isBlank,
  moveLocalDraft,
  readLocalDraft,
  removeLocalDraft,
  sameText,
  writeLocalDraft,
  type DraftStorage,
  type DraftText,
} from "@/pages/write/local-draft.ts";
import { MarkdownEditor } from "@/pages/write/markdown-editor.tsx";
import { diffText } from "@/pages/write/text-diff.ts";
import { AppBar } from "@/ui/app-bar.tsx";
import { Button } from "@/ui/button.tsx";
import { PINNED_PANE, WINDOW_FRAME } from "@/ui/page-frame.ts";
import { ProjectCrumbs } from "@/ui/project-crumbs.tsx";

/** What the editor page needs. */
export interface EditorPageProps {
  /** The client of the server. */
  readonly api: ApiClient;
  /** The project key. */
  readonly project: string;
  /** The proposal's number, or `null` for a new proposal. */
  readonly number: number | null;
  /** What stands at the end of the top bar, such as the account menu. */
  readonly end?: ReactNode;
  /** Where the browser keeps the copy of the text; the browser's own storage when not given. */
  readonly storage?: DraftStorage | null;
  /** The signed-in person's name, which goes into an empty Author field; `null` or absent when unknown. */
  readonly writer?: string | null;
  /** The signed-in person's account id, to tell which moves their roles in the project open; `null` or absent when unknown. */
  readonly account?: string | null;
  /** Whether it is known that nobody is signed in; a refusal then asks the person to sign in instead of to be added. */
  readonly signedOut?: boolean;
}

/** Everything the editor reads before it shows the form. */
interface Loaded {
  /** The project. */
  readonly project: Project;
  /** The template the text follows. */
  readonly template: TemplateDefinition;
  /** Its version. */
  readonly templateVersion: number;
  /** The proposal, or `null` for a new one. */
  readonly proposal: Proposal | null;
  /** Its shared draft, or `null` for a new one. */
  readonly draft: Draft | null;
  /** Its newest version, or `null` before the first. */
  readonly head: Revision | null;
}

/** Why the editor cannot be shown. */
type Refusal = "sign-in" | "not-allowed" | "frozen" | "not-found" | "failed";

/** What the page knows. */
type Load = { readonly status: "loading" } | { readonly status: "refused"; readonly why: Refusal; readonly number?: string } | { readonly status: "ready"; readonly data: Loaded };

/**
 * Takes the text out of a draft.
 *
 * @param draft - the draft
 * @returns its text
 */
export function textOf(draft: Draft): DraftText {
  return { title: draft.title, group: draft.group ?? null, fields: { ...draft.fields }, sections: { ...draft.sections } };
}

/**
 * Tells why a load failed, in the page's terms.
 *
 * @param error - the failure
 * @returns the reason
 */
function refusalOf(error: unknown): Refusal {
  if (error instanceof ApiError) {
    if (error.kind === "unauthorized") return "sign-in";
    if (error.kind === "forbidden") return "not-allowed";
    if (error.kind === "not-found") return "not-found";
  }
  return "failed";
}

/**
 * The editor page: reads the project, its template and, for an existing proposal, the draft and the newest version.
 *
 * @param props - the client, the project, the proposal's number and the top bar's end
 * @returns the page
 */
export function EditorPage({ api, project, number, end = null, storage: given, writer = null, account = null, signedOut = false }: EditorPageProps): ReactElement {
  const { t } = useTranslation();
  const storage = useMemo(() => (given === undefined ? browserStorage() : given), [given]);
  const [load, setLoad] = useState<Load>({ status: "loading" });
  const [attempt, setAttempt] = useState(0);
  // Somebody signed out is refused because nobody is signed in: the way on is to sign in, not to be added.
  const why: Refusal | null = load.status === "refused" ? (load.why === "not-allowed" && signedOut ? "sign-in" : load.why) : null;

  useEffect(() => {
    let live = true;
    const read = async (): Promise<Load> => {
      const found = await api.project(project);
      if (number === null) {
        if (found.mayCreateProposal === false) return { status: "refused", why: "not-allowed" };
        const template = await api.template(project);
        return { status: "ready", data: { project: found, template: template.definition, templateVersion: template.version, proposal: null, draft: null, head: null } };
      }
      const proposal = await api.proposal(project, number);
      const display = proposal.proposal.displayNumber;
      if (!proposal.roles.includes("author") && !proposal.roles.includes("owner")) return { status: "refused", why: "not-allowed", number: display };
      if (proposal.text === "frozen") return { status: "refused", why: "frozen", number: display };
      const draft = await api.draft(project, number);
      const [template, head] = await Promise.all([
        draft.templateVersion === found.templateVersion ? api.template(project) : api.templateVersion(project, draft.templateVersion),
        proposal.proposal.headRevision > 0 ? api.revision(project, number, proposal.proposal.headRevision) : Promise.resolve(null),
      ]);
      return { status: "ready", data: { project: found, template: template.definition, templateVersion: template.version, proposal, draft, head } };
    };
    read().then(
      (next) => {
        if (live) setLoad(next);
      },
      (error: unknown) => {
        if (live) setLoad({ status: "refused", why: refusalOf(error) });
      },
    );
    return () => {
      live = false;
    };
  }, [api, project, number, attempt]);

  const name = load.status === "ready" ? load.data.project.name : project;
  return (
    <div className={WINDOW_FRAME}>
      <GlassBackground />
      <AppBar
        fixed
        crumbs={
          <ProjectCrumbs
            project={project}
            name={name}
            current={number === null ? t("write.newTitle") : load.status === "ready" && load.data.proposal !== null ? load.data.proposal.proposal.displayNumber : String(number)}
          />
        }
        end={end}
      />
      <main className={cn("glass-pane-strong overflow-hidden rounded-[16px] md:rounded-[20px]", PINNED_PANE)}>
        {load.status === "ready" ? (
          <Editor
            key={`${project}/${String(number)}`}
            api={api}
            project={project}
            number={number}
            data={load.data}
            storage={storage}
            writer={writer}
            account={account}
            onReload={() => {
              setLoad({ status: "loading" });
              setAttempt((value) => value + 1);
            }}
          />
        ) : (
          <div className="flex h-full flex-col items-start gap-3 p-6">
            {load.status === "loading" ? (
              <p role="status" className="text-ui text-text-secondary">
                {t("write.loading")}
              </p>
            ) : (
              <>
                <p role="alert" className="max-w-prose text-post">
                  {why === "sign-in"
                    ? t("write.signInFirst")
                    : why === "not-allowed"
                      ? t("write.notAllowed")
                      : why === "frozen"
                        ? t("write.frozen", { number: load.number ?? "" })
                        : why === "not-found"
                          ? t("page.notFound")
                          : t("write.loadFailed")}
                </p>
                {why === "sign-in" ? (
                  <Link to={pathOf({ page: "sign-in", next: window.location.pathname })} className="text-ui font-semibold text-accent-text underline underline-offset-2">
                    {t("account.signIn")}
                  </Link>
                ) : number !== null && why !== "failed" ? (
                  <Link to={pathOf({ page: "proposal", project, number })} className="text-ui font-semibold text-accent-text underline underline-offset-2">
                    {t("write.toProposal")}
                  </Link>
                ) : null}
                {why === "failed" ? (
                  <Button
                    variant="primary"
                    onClick={() => {
                      setLoad({ status: "loading" });
                      setAttempt((value) => value + 1);
                    }}
                  >
                    {t("page.retry")}
                  </Button>
                ) : null}
              </>
            )}
          </div>
        )}
      </main>
    </div>
  );
}

/** The start of an address fragment that names one part of the proposal to open the editor at, such as `#part-title`. */
const PART_HASH = "#part-";

/** Where the text stands against the server. */
type Status =
  | { readonly kind: "idle" }
  | { readonly kind: "saving" }
  | { readonly kind: "publishing" }
  | { readonly kind: "saved"; readonly at: string; readonly created: string | null }
  | { readonly kind: "failed"; readonly message: string };

/**
 * The first save of a new proposal, handed from the editor of the new proposal to the editor of its number, which
 * replaces it on the move: keyed by the draft's key, read once.
 */
const firstSaves = new Map<string, { readonly at: string; readonly created: string }>();

/** A version that was published while the move asked for with it failed. */
interface PublishedNotMoved {
  /** The published version's number. */
  readonly version: number;
  /** The name of the state the move should have reached. */
  readonly state: string;
  /** The keys of the parts the server named as empty; empty when it refused for another reason. */
  readonly missing: readonly string[];
  /** The refusal in words, for another reason than empty parts. */
  readonly detail: string;
}

/**
 * The versions published without their move, handed to the editor that opens on the published version (the same
 * proposal reloaded, or a new proposal's number): keyed by the draft's key, shown once.
 */
const publishedNotMoved = new Map<string, PublishedNotMoved>();

/**
 * Reads the parts a refused state change names as empty.
 *
 * @param error - the refusal
 * @returns the keys of the empty parts, in the server's order
 */
function missingOf(error: unknown): readonly string[] {
  if (!(error instanceof ApiError)) return [];
  const refusals = error.properties.refusals;
  if (!Array.isArray(refusals)) return [];
  return refusals.flatMap((refusal: unknown) => {
    const missing = (refusal as { readonly missing?: unknown } | null)?.missing;
    return Array.isArray(missing) ? missing.filter((key): key is string => typeof key === "string") : [];
  });
}

/**
 * Says when something was saved: the time of day today, the date and time before. The time has the short form the
 * rest of the application writes, so an hour has no leading zero where the language writes none.
 *
 * @param at - the instant, as an ISO string
 * @param language - the language to write it in
 * @param now - the present
 * @returns the words
 */
export function savedTime(at: string, language: string, now: Date = new Date()): string {
  const today = new Date(at).toDateString() === now.toDateString();
  return today ? formatTime(at, language) : formatMoment(at, language, now);
}

/** The server's save a text started from. */
interface Base {
  /** The draft's save count. */
  readonly draftVersion: number;
  /** The template version. */
  readonly templateVersion: number;
}

/**
 * Words a failed save or publish for the person, always saying where their text is.
 *
 * @param error - the failure
 * @param t - the translation function
 * @param head - the newest version, for "nothing to publish"
 * @returns the message
 */
function failureMessage(error: unknown, t: TFunction, head: number): string {
  if (!(error instanceof ApiError)) return t("write.failedOther");
  switch (error.problem) {
    case "text-frozen":
      return t("write.failedFrozen");
    case "template-changed":
      return t("write.failedTemplate");
    case "nothing-to-publish":
      return t("write.failedNothing", { version: head });
    case "message-required":
      return t("write.failedMessage");
    default: {
      const known = knownProblemText(error, t);
      if (known !== null) return known;
      break;
    }
  }
  switch (error.kind) {
    case "network":
      return t("write.failedNetwork");
    case "unauthorized":
      return t("write.failedSignedOut");
    case "forbidden":
      return t("write.failedForbidden");
    case "invalid":
      return t("write.failedInvalid", { detail: problemText(error, t) ?? t("write.invalidUnsaid") });
    default:
      return t("write.failedOther");
  }
}

/**
 * Tells whether a failure is a save that collided with another one.
 *
 * @param error - the failure
 * @returns whether it is a version conflict
 */
function isConflict(error: unknown): boolean {
  return error instanceof ApiError && error.problem === "version-conflict";
}

/**
 * The parts of a text that differ from another one, title, group, fields and sections in template order.
 *
 * @param template - the template
 * @param before - the older text
 * @param after - the newer text
 * @param words - the names of the title and group
 * @returns the changed parts and how many parts stayed the same
 */
export function changedParts(
  template: TemplateDefinition,
  before: DraftText,
  after: DraftText,
  words: { readonly title: string; readonly group: string },
): { readonly parts: ChangedPart[]; readonly unchanged: number } {
  const parts: ChangedPart[] = [];
  let unchanged = 0;
  const add = (key: string, name: string, a: string, b: string, markdown = false) => {
    if (a === b) {
      unchanged++;
      return;
    }
    parts.push({ key, name, status: a === "" ? "added" : b === "" ? "removed" : "changed", passages: [diffText(a, b)], markdown });
  };
  add("title", words.title, before.title, after.title);
  if (template.groups.length > 0) add("group", words.group, before.group ?? "", after.group ?? "");
  for (const field of template.fields ?? []) add(`field:${field.key}`, field.name, before.fields[field.key] ?? "", after.fields[field.key] ?? "");
  for (const section of template.sections) add(`section:${section.key}`, section.title, before.sections[section.key] ?? "", after.sections[section.key] ?? "", true);
  return { parts, unchanged };
}

/**
 * Takes the text of a version.
 *
 * @param revision - the version
 * @returns its text
 */
function revisionText(revision: Revision): DraftText {
  return {
    title: revision.title,
    group: revision.group,
    fields: Object.fromEntries(revision.fields.map((field) => [field.key, field.value])),
    sections: Object.fromEntries(revision.sections.map((section) => [section.key, section.markdown])),
  };
}

/** A review state the editor offers to move the proposal to after publishing. */
interface ReviewTarget {
  /** The key of the state. */
  readonly to: string;
  /** Whether the person may only ask for the move, so publishing sends an ask. */
  readonly ask: boolean;
}

/** A role the template's moves name. */
type MoveRole = TransitionDefinition["who"][number];

/**
 * The roles the person writing a new proposal holds in the project, the way the server counts them: everyone takes
 * part, whoever writes it is its author, and the project names its owner and deciders.
 *
 * @param project - the project
 * @param account - the person's account id, or `null` when unknown
 * @returns the roles
 */
export function rolesOf(project: Project, account: string | null): readonly MoveRole[] {
  const roles: MoveRole[] = ["participant", "author"];
  if (account !== null && project.owner === account) roles.push("owner");
  if (account !== null && project.deciders.includes(account)) roles.push("decider");
  return roles;
}

/**
 * The review states the template lets a new proposal move to from its first state, for the given roles: made where a
 * role may make the move, asked for where a role may only ask.
 *
 * @param template - the project's template
 * @param roles - the roles the person holds
 * @returns the states, in the template's order
 */
export function reviewTargetsOf(template: TemplateDefinition, roles: readonly MoveRole[]): readonly ReviewTarget[] {
  const from = template.states[0]?.key ?? "";
  return (template.transitions ?? []).flatMap((transition): ReviewTarget[] => {
    if (transition.from !== from || template.states.find((state) => state.key === transition.to)?.kind !== "review") return [];
    if (transition.who.some((role) => roles.includes(role))) return [{ to: transition.to, ask: false }];
    return (transition.ask ?? []).some((role) => roles.includes(role)) ? [{ to: transition.to, ask: true }] : [];
  });
}

/** What the editor form needs. */
interface EditorProps {
  /** The client. */
  readonly api: ApiClient;
  /** The project key. */
  readonly project: string;
  /** The proposal's number, or `null` for a new one. */
  readonly number: number | null;
  /** What was read. */
  readonly data: Loaded;
  /** Where the copy of the text lives. */
  readonly storage: DraftStorage | null;
  /** The signed-in person's name, or `null` when unknown. */
  readonly writer: string | null;
  /** The signed-in person's account id, or `null` when unknown. */
  readonly account: string | null;
  /** Reads the proposal again and opens a fresh editor on it, such as after a version was published. */
  readonly onReload: () => void;
}

/**
 * The form of the editor with its saving, publishing, copy, leave warning and conflict view.
 *
 * @param props - the client, the proposal and what was read
 * @returns the form
 */
function Editor({ api, project, number, data, storage, writer, account, onReload }: EditorProps): ReactElement {
  const { t, i18n } = useTranslation();
  const { template, draft, head, proposal } = data;
  const key = draftKey(project, number);
  const ids = useId();
  const serverText = draft === null ? null : textOf(draft);
  // A new proposal starts with the writer in its Author field; that alone is no text worth keeping or warning about.
  const [pristine] = useState<DraftText>(() => autoFilled(template, { title: "", group: null, fields: {}, sections: {} }, { writer, day: null }));
  const untouched = (text: DraftText) => isBlank(text) || sameText(text, pristine);
  const [initial] = useState(() => {
    const copy = readLocalDraft(storage, key);
    if (copy === null || (serverText !== null && sameText(copy.text, serverText)) || untouched(copy.text)) {
      if (copy !== null) removeLocalDraft(storage, key);
      return { text: serverText ?? pristine, restoredAt: null as string | null, base: draft === null ? null : { draftVersion: draft.draftVersion, templateVersion: draft.templateVersion } };
    }
    const base =
      draft === null
        ? null
        : { draftVersion: copy.baseVersion ?? draft.draftVersion, templateVersion: copy.templateVersion ?? draft.templateVersion };
    return { text: copy.text, restoredAt: copy.savedAt, base };
  });
  const [form, setForm] = useState<DraftText>(initial.text);
  const [saved, setSaved] = useState<DraftText | null>(serverText);
  const [base, setBase] = useState<Base | null>(initial.base);
  const [restoredAt, setRestoredAt] = useState<string | null>(initial.restoredAt);
  const [status, setStatus] = useState<Status>(() => {
    const first = firstSaves.get(key);
    firstSaves.delete(key);
    return first === undefined ? { kind: "idle" } : { kind: "saved", at: first.at, created: first.created };
  });
  const [savedAt, setSavedAt] = useState<string | null>(draft?.updatedAt ?? null);
  const [kept, setKept] = useState(true);
  const [conflict, setConflict] = useState<Draft | null>(null);
  const [message, setMessage] = useState("");
  const [showChanges, setShowChanges] = useState(false);
  const [submitTo, setSubmitTo] = useState<string | null>(null);
  const [notMoved] = useState<PublishedNotMoved | null>(() => publishedNotMoved.get(key) ?? null);
  const leaving = useRef(false);
  const formRef = useRef(form);

  /**
   * Copies a text to the browser at once, so a crash right after a keystroke keeps it; a text equal to the server's
   * needs no copy and loses the one it had.
   *
   * @param text - the text in the form
   * @param from - the server's save it started from
   * @param against - the server's text, or `null` before the first save
   * @param where - the key of the copy
   */
  const keep = (text: DraftText, from: Base | null, against: DraftText | null, where: string = key) => {
    const differs = against === null ? !untouched(text) : !sameText(text, against);
    if (!differs) {
      removeLocalDraft(storage, where);
      setKept(true);
      return;
    }
    setKept(writeLocalDraft(storage, where, { text, baseVersion: from?.draftVersion ?? null, templateVersion: from?.templateVersion ?? data.templateVersion, savedAt: new Date().toISOString() }));
  };
  const busy = status.kind === "saving" || status.kind === "publishing";
  const dirty = saved === null ? !untouched(form) : !sameText(form, saved);
  const headNumber = proposal?.proposal.headRevision ?? 0;
  const nextVersion = headNumber + 1;
  const needsMessage = proposal?.text === "amendment";
  const currentState = proposal?.proposal.state ?? template.states[0]?.key ?? "";
  /**
   * Lists what the offered move would still wait for if a text were published now, as the server will check it.
   *
   * @param text - the text in the form
   * @returns the keys of the empty parts; empty when nothing is missing or no move is offered
   */
  const blockingFor = (text: DraftText): readonly string[] =>
    offered === null ? [] : missingFor(template, autoFilled(template, text, { writer, day: localDay(new Date()) }), currentState, offered);
  const stateName = (state: string) => template.states.find((candidate) => candidate.key === state)?.name ?? state;

  // Leaving with unsaved changes asks first, both for a reload or closed tab and for a move inside the application.
  useEffect(() => {
    if (!dirty) return;
    const warn = (event: BeforeUnloadEvent) => {
      if (leaving.current) return;
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", warn);
    const release = setLeaveGuard(() => leaving.current || window.confirm(t("write.leaveConfirm")));
    return () => {
      window.removeEventListener("beforeunload", warn);
      release();
    };
  }, [dirty, t]);

  // The note of a version published without its move is shown once: a later visit starts without it.
  useEffect(() => {
    publishedNotMoved.delete(key);
  }, [key]);

  /**
   * Scrolls to one part of the text and puts the cursor in it.
   *
   * @param part - `title`, `group`, or the key of a field or section
   */
  const focusPart = useCallback(
    (part: string) => {
      const element =
        part === "title" || part === "group"
          ? document.getElementById(`${ids}-${part}`)
          : (document.getElementById(`${ids}-field-${part}`) ?? document.getElementById(`${ids}-section-${part}`));
      if (element === null) return;
      element.scrollIntoView?.({ block: "center" });
      element.focus({ preventScroll: true });
    },
    [ids],
  );

  // A link to one part, such as the proposal page's list of what is still empty, opens the editor at that part.
  useEffect(() => {
    const hash = window.location.hash;
    if (!hash.startsWith(PART_HASH)) return;
    focusPart(decodeURIComponent(hash.slice(PART_HASH.length)));
  }, [focusPart]);

  useEffect(() => {
    const what = number === null ? t("write.newTitle") : headNumber > 0 ? t("write.editPublishedTitle", { number: proposal?.proposal.displayNumber ?? "" }) : t("write.editTitle", { number: proposal?.proposal.displayNumber ?? "" });
    document.title = t("write.pageTitle", { what, project: data.project.name });
  }, [t, number, headNumber, proposal, data.project.name]);

  const change = (next: DraftText) => {
    formRef.current = next;
    setForm(next);
    keep(next, base, saved);
    if (status.kind === "saved" || status.kind === "failed") setStatus({ kind: "idle" });
    // Emptying a part the move needs takes the tick away; the person ticks it again once the part is back.
    if (blockingFor(next).length > 0) setSubmitTo(null);
  };

  const leaveTo = (to: string) => {
    leaving.current = true;
    navigate(to);
  };

  /**
   * Saves a text from a base; on a collision it opens the conflict view. A new proposal is created first, and its
   * copy moves to the new number before anything else, so a failure after the creation still keeps the text.
   *
   * @param text - the text to save
   * @param from - the base, or `null` for a new proposal
   * @returns the number, the saved draft and the new proposal's display number (`null` for one that existed), or
   *     `null` when the save failed
   */
  const save = async (text: DraftText, from: Base | null): Promise<{ readonly number: number; readonly draft: Draft; readonly created: string | null } | null> => {
    setStatus({ kind: "saving" });
    let target = number;
    let start = from;
    let created: string | null = null;
    try {
      if (target === null) {
        const made = await api.createProposal(project, { title: text.title, group: text.group });
        target = made.proposal.number;
        created = made.proposal.displayNumber;
        moveLocalDraft(storage, key, draftKey(project, target), { text, baseVersion: null, templateVersion: data.templateVersion, savedAt: new Date().toISOString() });
        const fresh = await api.draft(project, target);
        start = { draftVersion: fresh.draftVersion, templateVersion: fresh.templateVersion };
        writeLocalDraft(storage, draftKey(project, target), { text, baseVersion: start.draftVersion, templateVersion: start.templateVersion, savedAt: new Date().toISOString() });
      }
      if (start === null) throw new Error("no base");
      const result = await api.saveDraft(project, target, { draftVersion: start.draftVersion, templateVersion: start.templateVersion, ...text });
      const next = { draftVersion: result.draftVersion, templateVersion: result.templateVersion };
      setBase(next);
      setSaved(text);
      setRestoredAt(null);
      setSavedAt(result.updatedAt);
      setStatus({ kind: "saved", at: result.updatedAt, created: target === number ? null : (created ?? null) });
      // What was typed while the save ran stays copied, now on top of the new save.
      if (target !== number) removeLocalDraft(storage, key);
      keep(formRef.current, next, text, draftKey(project, target));
      return { number: target, draft: result, created };
    } catch (error) {
      if (target !== null && target !== number) {
        // The proposal exists now; its editor brings the kept copy back with a note.
        setStatus({ kind: "failed", message: failureMessage(error, t, headNumber) });
        leaveTo(pathOf({ page: "edit-proposal", project, number: target }));
        return null;
      }
      if (isConflict(error) && target !== null) {
        try {
          setConflict(await api.draft(project, target));
          setStatus({ kind: "idle" });
        } catch (reread) {
          setStatus({ kind: "failed", message: failureMessage(reread, t, headNumber) });
        }
        return null;
      }
      setStatus({ kind: "failed", message: failureMessage(error, t, headNumber) });
      return null;
    }
  };

  const saveNow = async () => {
    const result = await save(form, base);
    if (result !== null && number === null) {
      // The editor of the new number names the number once and keeps the saved moment in view.
      firstSaves.set(draftKey(project, result.number), { at: result.draft.updatedAt, created: result.created ?? result.number.toString() });
      leaveTo(pathOf({ page: "edit-proposal", project, number: result.number }));
    }
  };

  const publish = async (event?: FormEvent) => {
    event?.preventDefault();
    if (needsMessage && message.trim() === "") {
      setStatus({ kind: "failed", message: t("write.failedMessage") });
      return;
    }
    // An empty Author gets the writer and an empty Created the day of publishing; the form shows what goes in.
    const text = autoFilled(template, form, { writer, day: localDay(new Date()) });
    if (text !== form) {
      formRef.current = text;
      setForm(text);
      keep(text, base, saved);
    }
    let target = number;
    let version = base?.draftVersion ?? null;
    if (dirty || number === null || text !== form) {
      const result = await save(text, base);
      if (result === null) return;
      target = result.number;
      version = result.draft.draftVersion;
    }
    if (target === null || version === null) return;
    setStatus({ kind: "publishing" });
    try {
      await api.publish(project, target, { draftVersion: version, message: message.trim() });
    } catch (error) {
      if (isConflict(error)) {
        try {
          setConflict(await api.draft(project, target));
          setStatus({ kind: "idle" });
        } catch (reread) {
          setStatus({ kind: "failed", message: failureMessage(reread, t, headNumber) });
        }
      } else {
        setStatus({ kind: "failed", message: failureMessage(error, t, headNumber) });
        if (target !== number) leaveTo(pathOf({ page: "edit-proposal", project, number: target }));
      }
      return;
    }
    if (moveTo !== null) {
      try {
        if (asks) await api.askState(project, target, { from: currentState, to: moveTo, reason: "" });
        else await api.changeState(project, target, { from: currentState, to: moveTo, reason: "" });
      } catch (error) {
        // The version is published: the editor opens on it, with what the move still waits for.
        publishedNotMoved.set(draftKey(project, target), { version: nextVersion, state: stateName(moveTo), missing: missingOf(error), detail: problemText(error, t) ?? t("write.invalidUnsaid") });
        if (target !== number) leaveTo(pathOf({ page: "edit-proposal", project, number: target }));
        else onReload();
        return;
      }
    }
    leaveTo(pathOf({ page: "proposal", project, number: target }));
  };

  const discard = () => {
    if (!window.confirm(t("write.discardConfirm"))) return;
    const back = saved ?? pristine;
    const from = draft === null ? base : { draftVersion: draft.draftVersion, templateVersion: draft.templateVersion };
    setBase(from);
    formRef.current = back;
    setForm(back);
    keep(back, from, saved);
    setRestoredAt(null);
  };

  const resolve = async (merged: DraftText, theirs: Draft) => {
    const next = { draftVersion: theirs.draftVersion, templateVersion: theirs.templateVersion };
    formRef.current = merged;
    setForm(merged);
    setSaved(textOf(theirs));
    setBase(next);
    keep(merged, next, textOf(theirs));
    setConflict(null);
    await save(merged, next);
  };

  const preview = useCallback((markdown: string) => api.preview(project, markdown), [api, project]);

  // The review states the person may move the proposal to, or ask for, once it has a version: for an existing proposal
  // the server's judgement for them, where only the missing version or text may still stand in the way; for a new one
  // the template, read with the roles the person holds in the project.
  const reviewTargets = useMemo((): readonly ReviewTarget[] => {
    const textOnly = (refusals: readonly { readonly reason: string }[]) =>
      refusals.every((refusal) => refusal.reason === "no-version" || refusal.reason === "required-missing");
    if (proposal !== null) {
      return proposal.transitions.flatMap((option): ReviewTarget[] =>
        option.kind !== "review"
          ? []
          : textOnly(option.refusals)
            ? [{ to: option.to, ask: false }]
            : (option.askAllowed ?? false) && textOnly(option.askRefusals ?? [])
              ? [{ to: option.to, ask: true }]
              : [],
      );
    }
    return reviewTargetsOf(template, rolesOf(data.project, account));
  }, [template, proposal, data.project, account]);
  const reviewTarget = reviewTargets[0] ?? null;
  const offered = reviewTarget?.to ?? null;
  const blocking = blockingFor(form);
  const moveTo = blocking.length === 0 ? submitTo : null;
  // The person may only ask for the move: publishing then sends the ask instead of making it.
  const asks = reviewTarget !== null && reviewTarget.ask && moveTo === reviewTarget.to;
  const partName = (part: string): string =>
    part === "title"
      ? t("write.titleLabel")
      : part === "group"
        ? t("write.groupLabel")
        : ((template.fields ?? []).find((field) => field.key === part)?.name ?? template.sections.find((section) => section.key === part)?.title ?? part);
  const partButtons = (parts: readonly string[]): ReactElement[] =>
    parts.map((part, index) => (
      <Fragment key={part}>
        {index > 0 ? ", " : null}
        <button type="button" onClick={() => focusPart(part)} className="rounded-[4px] font-semibold text-accent-text underline underline-offset-[3px] hover:decoration-2">
          {partName(part)}
        </button>
      </Fragment>
    ));

  const autoText = (field: FieldDefinition): string | null => {
    const fill = autoFillOf(field);
    return fill === "writer" ? (writer === null ? null : t("write.autoWriter")) : fill === "day" ? t("write.autoDay") : null;
  };
  const requiredText = (from: string | null | undefined): string | null => {
    const rule = requiredRule(template, from);
    return rule === null ? null : t(rule.kind === "leave" ? "write.requiredLeave" : "write.requiredReach", { state: rule.state });
  };
  const changes = head === null ? null : changedParts(template, revisionText(head), form, { title: t("write.titleLabel"), group: t("write.groupLabel") });
  const statusText =
    status.kind === "saving"
      ? t("write.statusSaving")
      : status.kind === "publishing"
        ? t("write.statusPublishing")
        : status.kind === "failed"
          ? status.message
          : dirty
            ? kept
              ? t("write.statusUnsaved")
              : t("write.statusUnkept")
            : status.kind === "saved"
              ? status.created === null
                ? t("write.statusSavedAt", { time: savedTime(status.at, i18n.language) })
                : t("write.statusCreatedAt", { number: status.created, time: savedTime(status.at, i18n.language) })
              : head !== null && (savedAt === null || Date.parse(head.createdAt) >= Date.parse(savedAt))
                ? // A version published after the last save is the newer point to measure from.
                  t("write.statusCleanVersion", { version: head.number, time: savedTime(head.createdAt, i18n.language) })
                : savedAt === null
                  ? t("write.statusClean")
                  : t("write.statusCleanAt", { time: savedTime(savedAt, i18n.language) });

  if (conflict !== null) {
    return (
      <div className="h-full overflow-y-auto overscroll-contain">
        <ConflictView template={template} mine={form} mineBase={base?.draftVersion ?? 0} theirs={conflict} busy={busy} onResolve={(merged) => void resolve(merged, conflict)} />
      </div>
    );
  }

  const heading = number === null ? t("write.newTitle") : headNumber > 0 ? t("write.editPublishedTitle", { number: proposal?.proposal.displayNumber ?? "" }) : t("write.editTitle", { number: proposal?.proposal.displayNumber ?? "" });
  return (
    <form noValidate onSubmit={(event) => void publish(event)} className="grid h-full grid-rows-[minmax(0,1fr)_auto]" aria-busy={busy}>
      <div className="overflow-y-auto overscroll-contain">
        <div className="mx-auto flex max-w-[46rem] flex-col gap-6 px-4 pt-5 pb-10 sm:px-8 md:pt-7">
          <div className="flex flex-col gap-1">
            <h1 className="text-title font-[650] tracking-[-0.01em] text-balance">{heading}</h1>
            <p className="max-w-prose text-ui text-text-secondary">
              {headNumber === 0 ? t("write.explainFirst") : t("write.explainNext", { version: headNumber, next: nextVersion })}
            </p>
            {number !== null ? (
              <Link to={pathOf({ page: "proposal", project, number })} className="w-fit text-ui text-accent-text underline-offset-2 hover:underline">
                {t("write.toProposal")}
              </Link>
            ) : null}
          </div>
          {restoredAt !== null ? (
            <div role="status" className="flex flex-wrap items-center gap-x-3 gap-y-2 rounded-[12px] border border-state-review-edge bg-state-review-wash px-3.5 py-2.5 text-ui">
              <span className="min-w-0 flex-1">{t("write.restored", { time: savedTime(restoredAt, i18n.language) })}</span>
              <Button variant="ghost" className="h-8 px-2.5" onClick={discard}>
                {t("write.restoredDiscard")}
              </Button>
            </div>
          ) : null}
          {notMoved !== null ? (
            <div role="status" className="flex flex-col gap-1 rounded-[12px] border border-state-review-edge bg-state-review-wash px-3.5 py-2.5 text-ui">
              {notMoved.missing.length > 0 ? (
                <>
                  <p>
                    {t("write.publishedNotMoved", { version: notMoved.version, state: notMoved.state })} {partButtons(notMoved.missing)}.
                  </p>
                  <p className="text-text-secondary">{t("write.publishedNotMovedNext", { next: nextVersion })}</p>
                </>
              ) : (
                <p>{t("write.publishedMoveFailed", { version: notMoved.version, state: notMoved.state, detail: notMoved.detail })}</p>
              )}
            </div>
          ) : null}
          <div className="flex flex-col gap-1.5">
            <label htmlFor={`${ids}-title`} className="text-ui font-semibold">
              {t("write.titleLabel")}
            </label>
            <input
              id={`${ids}-title`}
              value={form.title}
              onChange={(event) => change({ ...form, title: event.target.value })}
              required
              maxLength={300}
              aria-describedby={`${ids}-title-hint`}
              className="h-11 rounded-[10px] border border-field-edge bg-card/85 px-3.5 text-section font-[620] text-foreground outline-none focus:outline-2 focus:outline-ring"
            />
            <span id={`${ids}-title-hint`} className="text-caption text-muted-foreground">
              {t("write.titleHint")}
            </span>
          </div>
          {template.groups.length > 0 || (template.fields ?? []).length > 0 ? (
            <fieldset className="grid gap-x-4 gap-y-4 sm:grid-cols-2">
              <legend className="sr-only">{t("write.fieldsLabel")}</legend>
              {template.groups.length > 0 ? (
                <label className="flex flex-col gap-1.5">
                  <span className="text-ui font-semibold">{t("write.groupLabel")}</span>
                  <select
                    id={`${ids}-group`}
                    value={form.group ?? ""}
                    onChange={(event) => change({ ...form, group: event.target.value === "" ? null : event.target.value })}
                    className="h-10 rounded-[10px] border border-field-edge bg-card/85 px-3 text-ui text-foreground outline-none focus:outline-2 focus:outline-ring"
                  >
                    <option value="">{t("write.groupNone")}</option>
                    {template.groups.map((group) => (
                      <option key={group.key} value={group.key}>
                        {group.name}
                      </option>
                    ))}
                  </select>
                </label>
              ) : null}
              {(template.fields ?? []).map((field) => (
                <FieldInput
                  key={field.key}
                  id={`${ids}-field-${field.key}`}
                  field={field}
                  value={form.fields[field.key] ?? ""}
                  required={[autoText(field), requiredText(field.requiredFrom)].filter((part) => part !== null).join(" ") || null}
                  onChange={(value) => change({ ...form, fields: { ...form.fields, [field.key]: value } })}
                />
              ))}
            </fieldset>
          ) : null}
          {template.sections.map((section) => {
            const id = `${ids}-section-${section.key}`;
            const help = [section.help ?? "", requiredText(section.requiredFrom) ?? ""].filter((part) => part !== "").join(" ");
            return (
              <section key={section.key} className="flex flex-col gap-1.5">
                <label htmlFor={id} className="text-section font-[620]">
                  {section.title}
                </label>
                {help === "" ? null : (
                  <p id={`${id}-help`} className="max-w-prose text-ui text-text-secondary">
                    {help}
                  </p>
                )}
                <MarkdownEditor
                  id={id}
                  title={section.title}
                  describedBy={help === "" ? undefined : `${id}-help`}
                  value={form.sections[section.key] ?? ""}
                  onChange={(value) => change({ ...form, sections: { ...form.sections, [section.key]: value } })}
                  preview={preview}
                />
              </section>
            );
          })}
          {headNumber > 0 && changes !== null ? (
            <section className="flex flex-col gap-3 rounded-[14px] border border-border bg-card/60 p-4">
              <div className="flex flex-col gap-1.5">
                <label htmlFor={`${ids}-message`} className="text-ui font-semibold">
                  {t("write.messageLabel")}
                </label>
                <textarea
                  id={`${ids}-message`}
                  value={message}
                  onChange={(event) => setMessage(event.target.value)}
                  rows={3}
                  required={needsMessage}
                  aria-describedby={`${ids}-message-hint`}
                  className="resize-y rounded-[10px] border border-field-edge bg-card px-3 py-2 text-post text-foreground outline-none focus:outline-2 focus:outline-ring"
                />
                <span id={`${ids}-message-hint`} className="text-caption text-muted-foreground">
                  {needsMessage ? t("write.messageRequired") : t("write.messageHint", { version: nextVersion })}
                </span>
              </div>
              <button
                type="button"
                aria-expanded={showChanges}
                aria-controls={`${ids}-changes`}
                onClick={() => setShowChanges((value) => !value)}
                className="w-fit rounded-[6px] text-ui font-semibold text-accent-text underline-offset-2 hover:underline"
              >
                {showChanges ? t("write.changesHide") : t("write.changesShow", { version: headNumber })}
              </button>
              {showChanges ? (
                <div id={`${ids}-changes`} className="border-t border-border pt-3">
                  <h2 className="mb-3 text-ui font-semibold text-text-secondary">{t("write.changesTitle", { version: headNumber })}</h2>
                  <ChangedParts parts={changes.parts} unchanged={changes.unchanged} nothing={t("write.changesNone", { version: headNumber })} />
                </div>
              ) : null}
            </section>
          ) : null}
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2 border-t border-border bg-glass-band px-4 py-2.5 sm:px-6">
        <p role="status" aria-live="polite" className={`min-w-0 basis-full text-ui sm:flex-1 sm:basis-auto ${status.kind === "failed" ? "font-semibold text-state-objection-text" : "text-text-secondary"}`}>
          {statusText}
        </p>
        {offered !== null ? (
          <label className={`flex items-center gap-2 text-ui ${blocking.length > 0 ? "text-muted-foreground" : ""}`}>
            <input
              type="checkbox"
              checked={moveTo !== null}
              disabled={blocking.length > 0}
              aria-describedby={blocking.length > 0 ? `${ids}-move-needs` : undefined}
              onChange={(event) => setSubmitTo(event.target.checked ? offered : null)}
              className="size-4 accent-[var(--accent-text)] disabled:cursor-not-allowed"
            />
            {reviewTarget?.ask === true ? t("write.askAfter", { state: stateName(offered) }) : t("write.submitAfter", { state: stateName(offered) })}
          </label>
        ) : null}
        {offered !== null && blocking.length > 0 ? (
          <p id={`${ids}-move-needs`} className="basis-full text-caption text-text-secondary sm:order-last">
            {t("write.submitNeeds", { state: stateName(offered) })} {partButtons(blocking)}
          </p>
        ) : null}
        <div className="ml-auto flex flex-none items-center gap-2">
          <Button onClick={() => void saveNow()} disabled={busy || !dirty || form.title.trim() === ""}>
            {t("write.saveDraft")}
          </Button>
          <Button variant="primary" type="submit" disabled={busy || form.title.trim() === ""}>
            {headNumber === 0 ? t("write.publishFirst") : t("write.publishNext", { version: nextVersion })}
          </Button>
        </div>
      </div>
    </form>
  );
}

/**
 * One header field as an input that fits its type.
 *
 * @param props - the field, its value, when it is needed and what a change does
 * @returns the input with its label and help
 */
function FieldInput({
  id,
  field,
  value,
  required,
  onChange,
}: {
  readonly id: string;
  readonly field: FieldDefinition;
  readonly value: string;
  readonly required: string | null;
  readonly onChange: (value: string) => void;
}): ReactElement {
  const { t } = useTranslation();
  const help = [field.help ?? "", required ?? ""].filter((part) => part !== "").join(" ");
  const classes = "h-10 rounded-[10px] border border-field-edge bg-card/85 px-3 text-ui text-foreground outline-none focus:outline-2 focus:outline-ring";
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-ui font-semibold">
        {field.name}
      </label>
      {field.type === "choice" ? (
        <select id={id} value={value} onChange={(event) => onChange(event.target.value)} aria-describedby={help === "" ? undefined : `${id}-help`} className={classes}>
          <option value="">{t("write.choiceNone")}</option>
          {(field.choices ?? []).map((choice) => (
            <option key={choice} value={choice}>
              {choice}
            </option>
          ))}
        </select>
      ) : (
        <input
          id={id}
          type={field.type === "date" ? "date" : "text"}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          aria-describedby={help === "" ? undefined : `${id}-help`}
          className={classes}
        />
      )}
      {help === "" ? null : (
        <span id={`${id}-help`} className="text-caption text-muted-foreground">
          {help}
        </span>
      )}
    </div>
  );
}

/** What the conflict view needs. */
interface ConflictViewProps {
  /** The template, for the parts and their names. */
  readonly template: TemplateDefinition;
  /** The person's text. */
  readonly mine: DraftText;
  /** The save count the person started from. */
  readonly mineBase: number;
  /** The draft on the server now. */
  readonly theirs: Draft;
  /** Whether a save runs. */
  readonly busy: boolean;
  /**
   * Saves the chosen text over the server's current draft.
   *
   * @param merged - the text with each part as chosen
   */
  readonly onResolve: (merged: DraftText) => void;
}

/**
 * Shows both texts of a collision part by part, the person's and the server's, and lets them choose for each part;
 * their own text is chosen until they pick the other one, so nothing they wrote goes without a choice.
 *
 * @param props - both texts and what saving the choice does
 * @returns the view
 */
export function ConflictView({ template, mine, mineBase, theirs, busy, onResolve }: ConflictViewProps): ReactElement {
  const { t } = useTranslation();
  const theirText = textOf(theirs);
  const parts = changedParts(template, theirText, mine, { title: t("write.titleLabel"), group: t("write.groupLabel") }).parts;
  const [choice, setChoice] = useState<Readonly<Record<string, "mine" | "theirs">>>({});
  const pick = (part: string) => choice[part] ?? "mine";
  const valueOf = (text: DraftText, part: string): string => {
    if (part === "title") return text.title;
    if (part === "group") return text.group ?? "";
    if (part.startsWith("field:")) return text.fields[part.slice(6)] ?? "";
    return text.sections[part.slice(8)] ?? "";
  };
  const merged = (): DraftText => {
    let result: DraftText = { ...mine, fields: { ...mine.fields }, sections: { ...mine.sections } };
    for (const part of parts) {
      if (pick(part.key) === "mine") continue;
      const value = valueOf(theirText, part.key);
      if (part.key === "title") result = { ...result, title: value };
      else if (part.key === "group") result = { ...result, group: value === "" ? null : value };
      else if (part.key.startsWith("field:")) result = { ...result, fields: { ...result.fields, [part.key.slice(6)]: value } };
      else result = { ...result, sections: { ...result.sections, [part.key.slice(8)]: value } };
    }
    return result;
  };
  return (
    <div className="mx-auto flex max-w-[64rem] flex-col gap-5 px-4 pt-5 pb-10 sm:px-8 md:pt-7">
      <div role="alert" className="flex flex-col gap-1.5">
        <h1 className="text-title font-[650] tracking-[-0.01em] text-balance">{t("write.conflictTitle")}</h1>
        <p className="max-w-prose text-post text-text-secondary">{t("write.conflictBody", { theirs: theirs.draftVersion, mine: mineBase })}</p>
      </div>
      {parts.length === 0 ? <p className="text-ui text-text-secondary">{t("write.conflictNone")}</p> : null}
      {parts.map((part) => (
        <fieldset key={part.key} className="flex flex-col gap-2.5 rounded-[14px] border border-border bg-card/60 p-4">
          <legend className="px-1 text-section font-[620]">{part.name}</legend>
          <div className="grid gap-3 md:grid-cols-2">
            {(["mine", "theirs"] as const).map((side) => {
              const text = valueOf(side === "mine" ? mine : theirText, part.key);
              return (
                <label
                  key={side}
                  className="flex cursor-pointer flex-col gap-2 rounded-[12px] border border-border bg-card p-3 has-checked:border-accent-text has-checked:outline-1 has-checked:outline-accent-text"
                >
                  <span className="flex items-center gap-2 text-ui font-semibold">
                    <input type="radio" name={`conflict-${part.key}`} checked={pick(part.key) === side} onChange={() => setChoice({ ...choice, [part.key]: side })} className="size-4 accent-[var(--accent-text)]" />
                    {side === "mine" ? t("write.keepMine") : t("write.takeTheirs")}
                    <span className="font-normal text-muted-foreground">· {side === "mine" ? t("write.conflictMine") : t("write.conflictTheirs")}</span>
                  </span>
                  <span className="max-h-72 overflow-auto text-post break-words whitespace-pre-wrap text-foreground">
                    {text === "" ? <span className="text-muted-foreground">{t("write.empty")}</span> : text}
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>
      ))}
      <div className="flex justify-end">
        <Button variant="primary" disabled={busy} onClick={() => onResolve(merged())}>
          {t("write.conflictSave")}
        </Button>
      </div>
    </div>
  );
}
