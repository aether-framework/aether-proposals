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
 * The modal dialog the review actions open: a native dialog with a title, a line that says what happens, a form and
 * its buttons.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, type FormEvent, type ReactElement, type ReactNode } from "react";

/**
 * What the modal needs.
 */
export interface ModalProps {
  /** The heading. */
  readonly title: string;
  /** What the dialog does, read out with it; `null` for none. */
  readonly description: ReactNode;
  /** Called once the dialog closed, by Esc, a cancel button or the page. */
  readonly onClose: () => void;
  /**
   * Sends the form; leave it out for a dialog that only shows.
   *
   * @param event - the submit event, already kept from reloading the page
   */
  readonly onSubmit?: (event: FormEvent<HTMLFormElement>) => void;
  /** Whether the form is being sent. */
  readonly busy?: boolean;
  /** The content between description and buttons. */
  readonly children: ReactNode;
  /** The buttons at the end. */
  readonly actions: ReactNode;
  /** A wider dialog, for the decision. */
  readonly wide?: boolean;
}

/**
 * The modal.
 *
 * @remarks
 * It opens as a modal when mounted and closes when unmounted, which gives the focus back to where it was. Esc closes
 * it through the dialog's own cancel.
 *
 * @param props - the title, the description, the content and the buttons
 * @returns the dialog
 */
export function Modal({ title, description, onClose, onSubmit, busy = false, children, actions, wide = false }: ModalProps): ReactElement {
  const dialog = useRef<HTMLDialogElement | null>(null);
  const titleId = useId();
  const bodyId = useId();

  useEffect(() => {
    const element = dialog.current;
    if (element === null) return;
    // No close on cleanup: its close event would reach onClose after a remount in strict mode and shut the dialog
    // at once. Leaving the page takes an open dialog out of the top layer by itself.
    if (!element.open) {
      if (typeof element.showModal === "function") element.showModal();
      else element.setAttribute("open", "");
    }
  }, []);

  return (
    <dialog
      ref={dialog}
      aria-labelledby={titleId}
      aria-describedby={description === null ? undefined : bodyId}
      onClose={onClose}
      className={`m-auto max-h-[calc(100dvh-32px)] ${wide ? "w-[min(600px,calc(100vw-24px))]" : "w-[min(480px,calc(100vw-24px))]"} overflow-y-auto overscroll-contain rounded-[20px] border border-border bg-card p-0 text-foreground shadow-[0_24px_64px_rgb(0_0_0/0.28)] backdrop:bg-black/40`}
    >
      <form
        onSubmit={(event) => {
          event.preventDefault();
          onSubmit?.(event);
        }}
        aria-busy={busy}
        className="flex flex-col gap-3 p-5 sm:p-6"
      >
        <h2 id={titleId} className="text-section font-[620] text-balance">
          {title}
        </h2>
        {description === null ? null : (
          <p id={bodyId} className="text-ui text-text-secondary">
            {description}
          </p>
        )}
        {children}
        <div className="mt-1 flex flex-wrap justify-end gap-2">{actions}</div>
      </form>
    </dialog>
  );
}
