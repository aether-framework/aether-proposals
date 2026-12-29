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
 * The dialogs of a topic's own actions: resolving it or opening it again, and turning it into a proposal.
 *
 * @packageDocumentation
 */

import { useEffect, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import type { GroupDefinition } from "@/api/types.ts";
import { Modal } from "@/pages/proposal/review/modal.tsx";
import { failureText } from "@/pages/proposal/review/review-context.ts";
import { TOPIC_TITLE_LENGTH } from "@/pages/topics/topics-model.ts";
import { Button } from "@/ui/button.tsx";

/** The classes of a text field in these dialogs. */
const FIELD = "rounded-[8px] border border-field-edge bg-card px-3 text-post text-foreground outline-none focus:outline-2 focus:outline-ring";

/** What {@link ResolveDialog} needs. */
export interface ResolveDialogProps {
  /** The server's client. */
  readonly api: Pick<ApiClient, "resolveTopic">;
  /** The project's key. */
  readonly project: string;
  /** The topic's discussion number. */
  readonly number: number;
  /** `true` to resolve the topic, `false` to open it again. */
  readonly resolve: boolean;
  /** Called once the change is stored. */
  readonly onDone: () => void;
  /** Called when the dialog closes without a change. */
  readonly onClose: () => void;
}

/**
 * Resolves a topic or opens it again, with an optional line that the topic keeps: what came out of it, or why it is
 * open again.
 *
 * @param props - the client, the topic, which way, and what happens afterwards
 * @returns the dialog
 */
export function ResolveDialog({ api, project, number, resolve, onDone, onClose }: ResolveDialogProps): ReactElement {
  const { t } = useTranslation();
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const send = () => {
    if (busy) return;
    setBusy(true);
    setFailure(null);
    api.resolveTopic(project, number, resolve, note.trim()).then(onDone, (error: unknown) => {
      setBusy(false);
      setFailure(error instanceof ApiError ? failureText(error, t) : t("topic.resolveFailed"));
    });
  };
  return (
    <Modal
      title={resolve ? t("topic.resolveTitle") : t("topic.reopenTitle")}
      description={resolve ? t("topic.resolveText") : t("topic.reopenText")}
      onClose={onClose}
      onSubmit={send}
      busy={busy}
      actions={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("review.cancel")}
          </Button>
          <Button variant="primary" type="submit" disabled={busy}>
            {busy ? t("topic.resolving") : resolve ? t("topic.resolveConfirm") : t("topic.reopenConfirm")}
          </Button>
        </>
      }
    >
      <label className="flex flex-col gap-1.5">
        <span className="text-ui font-semibold">{resolve ? t("topic.resolveNote") : t("topic.reopenNote")}</span>
        <textarea rows={3} value={note} maxLength={2000} onChange={(event) => setNote(event.target.value)} className={`${FIELD} resize-y py-2`} />
        {resolve ? <span className="text-caption text-text-secondary">{t("topic.resolveNoteHint")}</span> : null}
      </label>
      <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {failure ?? ""}
      </p>
    </Modal>
  );
}

/** What {@link PromoteDialog} needs. */
export interface PromoteDialogProps {
  /** The server's client. */
  readonly api: Pick<ApiClient, "promoteTopic" | "template">;
  /** The project's key. */
  readonly project: string;
  /** The topic's discussion number. */
  readonly number: number;
  /** The topic's title, which the proposal's title starts as. */
  readonly title: string;
  /**
   * Called with the new proposal's number once it is there.
   *
   * @param proposal - the proposal's number
   */
  readonly onDone: (proposal: number) => void;
  /** Called when the dialog closes without a proposal. */
  readonly onClose: () => void;
}

/**
 * Turns a topic into a proposal: a draft with the given title, and a group where the template has groups. It says
 * exactly what happens: only the title is carried over, the proposal links back, and the topic takes no new posts.
 *
 * @param props - the client, the topic and its title, and what happens afterwards
 * @returns the dialog
 */
export function PromoteDialog({ api, project, number, title, onDone, onClose }: PromoteDialogProps): ReactElement {
  const { t } = useTranslation();
  const [name, setName] = useState(title);
  const [groups, setGroups] = useState<readonly GroupDefinition[]>([]);
  const [group, setGroup] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);

  useEffect(() => {
    let live = true;
    api.template(project).then(
      (template) => {
        if (live) setGroups(template.definition.groups);
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, project]);

  const words = name.trim();
  const send = () => {
    if (busy || words === "" || words.length > TOPIC_TITLE_LENGTH) return;
    setBusy(true);
    setFailure(null);
    api.promoteTopic(project, number, { title: words, group }).then(
      (promoted) => onDone(promoted.proposal),
      (error: unknown) => {
        setBusy(false);
        setFailure(error instanceof ApiError && error.problem === "already-promoted" ? t("topic.promoteAlready") : error instanceof ApiError ? failureText(error, t) : t("topic.promoteFailed"));
      },
    );
  };
  return (
    <Modal
      title={t("topic.promoteTitle")}
      description={t("topic.promoteText")}
      onClose={onClose}
      onSubmit={send}
      busy={busy}
      actions={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("review.cancel")}
          </Button>
          <Button variant="primary" type="submit" disabled={busy || words === "" || words.length > TOPIC_TITLE_LENGTH}>
            {busy ? t("topic.promoting") : t("topic.promoteConfirm")}
          </Button>
        </>
      }
    >
      <label className="flex flex-col gap-1.5">
        <span className="text-ui font-semibold">{t("topic.promoteTitleLabel")}</span>
        <input value={name} required maxLength={TOPIC_TITLE_LENGTH} onChange={(event) => setName(event.target.value)} className={`${FIELD} h-10`} />
      </label>
      {groups.length === 0 ? null : (
        <label className="flex flex-col gap-1.5">
          <span className="text-ui font-semibold">{t("topic.promoteGroup")}</span>
          <select value={group ?? ""} onChange={(event) => setGroup(event.target.value === "" ? null : event.target.value)} className={`${FIELD} h-10`}>
            <option value="">{t("topic.promoteGroupNone")}</option>
            {groups.map((entry) => (
              <option key={entry.key} value={entry.key}>
                {entry.name}
              </option>
            ))}
          </select>
        </label>
      )}
      <p role="alert" className={failure === null ? "sr-only" : "text-ui text-state-objection-text"}>
        {failure ?? ""}
      </p>
    </Modal>
  );
}
