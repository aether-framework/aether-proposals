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
 * The dialog that accepts a proposal: it says what changes and asks for the reason that goes with the decision.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ProposalPageData } from "@/pages/proposal/proposal-source.ts";
import { useStateName } from "@/pages/proposal/states.tsx";
import { Button } from "@/ui/button.tsx";

/**
 * What the dialog needs.
 */
export interface AcceptDialogProps {
  /** The page's data. */
  readonly data: ProposalPageData;
  /** Closes the dialog; Esc, Cancel and Accept all close it. */
  readonly onClose: () => void;
}

/**
 * The accept dialog.
 *
 * @remarks
 * The dialog opens as a modal when it is mounted; the page mounts it only while it is wanted. It belongs to the demo
 * proposal, which saves nothing: Accept closes the dialog and changes nothing, which the dialog says before anyone
 * types.
 *
 * @param props - the data and what closing does
 * @returns the dialog
 */
export function AcceptDialog({ data, onClose }: AcceptDialogProps): ReactElement {
  const { t } = useTranslation();
  const stateName = useStateName();
  const dialog = useRef<HTMLDialogElement | null>(null);
  const [reason, setReason] = useState("");
  const titleId = useId();
  const bodyId = useId();
  const openConcerns = data.checklist.find((item) => item.key === "openConcern" && item.status === "open");

  useEffect(() => {
    const element = dialog.current;
    if (element === null) {
      return;
    }
    if (!element.open) {
      if (typeof element.showModal === "function") {
        element.showModal();
      } else {
        element.setAttribute("open", "");
      }
    }
  }, []);

  // Closing the dialog itself gives focus back to where it was before, and its close event tells the page.
  const close = () => {
    const element = dialog.current;
    if (element !== null && typeof element.close === "function" && element.open) {
      element.close();
    } else {
      onClose();
    }
  };

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (reason.trim() === "") {
      return;
    }
    close();
  };

  return (
    <dialog
      ref={dialog}
      aria-labelledby={titleId}
      aria-describedby={bodyId}
      onClose={onClose}
      className="m-auto w-[min(480px,calc(100vw-32px))] rounded-[20px] border border-border bg-card p-0 text-foreground shadow-[0_24px_64px_rgb(0_0_0/0.28)] backdrop:bg-black/40"
    >
      <form onSubmit={submit} className="flex flex-col gap-3 p-6">
        <h2 id={titleId} className="text-section font-[620]">
          {t("accept.title", { number: data.proposal.number })}
        </h2>
        <p id={bodyId} className="text-ui text-text-secondary">
          {t("accept.body", {
            number: data.proposal.number,
            from: stateName(data.workflow.current),
            to: data.workflow.next === null ? "" : stateName(data.workflow.next),
            version: data.proposal.version,
          })}
        </p>
        {openConcerns !== undefined ? <p className="text-ui text-state-concern-text">{t("accept.openConcerns", { count: openConcerns.count })}</p> : null}
        <label className="mt-1 flex flex-col gap-1.5">
          <span className="text-ui font-semibold">{t("accept.reason")}</span>
          <textarea
            required
            rows={4}
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            aria-describedby={`${bodyId}-hint`}
            className="resize-y rounded-[8px] border border-field-edge bg-card px-3 py-2 text-post text-foreground"
          />
          <span id={`${bodyId}-hint`} className="text-caption text-muted-foreground">
            {t("accept.reasonHint")}
          </span>
        </label>
        <p className="text-caption text-muted-foreground">{t("accept.demo")}</p>
        <div className="mt-1 flex justify-end gap-2">
          <Button variant="ghost" onClick={close}>
            {t("accept.cancel")}
          </Button>
          <Button variant="primary" type="submit" disabled={reason.trim() === ""}>
            {t("accept.confirm")}
          </Button>
        </div>
      </form>
    </dialog>
  );
}
