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
 * A modal dialog for a step that needs protected focus: a confirmation that names its consequence, or the password
 * that confirms it is really the account's owner.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, type FormEvent, type ReactElement, type ReactNode } from "react";

import { Button } from "@/ui/button.tsx";

/** The parts of a {@link ModalDialog}. */
export interface ModalDialogProps {
  /** The heading, a question or the step's name. */
  readonly title: string;
  /** The sentence that says what happens. */
  readonly description: ReactNode;
  /** The fields between the sentence and the buttons, if any. */
  readonly children?: ReactNode;
  /** The label of the button that does it. */
  readonly confirmLabel: string;
  /** The label of the button that closes the dialog. */
  readonly cancelLabel: string;
  /** Whether the step destroys something; its button then carries the objection color, not the primary one. */
  readonly destructive?: boolean;
  /** Whether the step is under way; the buttons wait. */
  readonly busy?: boolean;
  /** An error to show above the buttons, or `null`. */
  readonly error?: string | null;
  /** Called when the person confirms. */
  readonly onConfirm: () => void;
  /** Called when the dialog closes without confirming. */
  readonly onClose: () => void;
}

/**
 * Shows a modal dialog; Escape and the cancel button close it, and focus returns to where it was.
 *
 * @param props - the dialog's parts
 * @returns the dialog
 */
export function ModalDialog({
  title,
  description,
  children = null,
  confirmLabel,
  cancelLabel,
  destructive = false,
  busy = false,
  error = null,
  onConfirm,
  onClose,
}: ModalDialogProps): ReactElement {
  const dialog = useRef<HTMLDialogElement | null>(null);
  const titleId = useId();
  const bodyId = useId();

  useEffect(() => {
    const element = dialog.current;
    if (element === null || element.open) return;
    if (typeof element.showModal === "function") {
      element.showModal();
    } else {
      element.setAttribute("open", "");
    }
  }, []);

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!busy) onConfirm();
  };

  return (
    <dialog
      ref={dialog}
      aria-labelledby={titleId}
      aria-describedby={bodyId}
      onClose={onClose}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      className="m-auto w-[min(440px,calc(100vw-32px))] rounded-[20px] border border-border bg-card p-0 text-foreground shadow-[0_24px_64px_rgb(0_0_0/0.28)] backdrop:bg-black/40"
    >
      <form onSubmit={submit} className="flex flex-col gap-3 p-6">
        <h2 id={titleId} className="text-section font-[620] text-balance">
          {title}
        </h2>
        <div id={bodyId} className="text-post text-text-secondary text-pretty">
          {description}
        </div>
        {children}
        <p role="alert" className={error === null ? "sr-only" : "text-ui text-state-objection-text"}>
          {error ?? ""}
        </p>
        <div className="mt-1 flex flex-wrap justify-end gap-2">
          <Button variant="ghost" onClick={onClose}>
            {cancelLabel}
          </Button>
          <Button variant={destructive ? "danger" : "primary"} type="submit" disabled={busy}>
            {confirmLabel}
          </Button>
        </div>
      </form>
    </dialog>
  );
}
