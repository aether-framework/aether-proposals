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
 * A short note at the bottom of the screen after an action, with an optional way to take it back.
 *
 * @packageDocumentation
 */

import { useEffect, type ReactElement } from "react";

import { Button } from "@/ui/button.tsx";

/** What a {@link Toast} says and offers. */
export interface ToastProps {
  /** The sentence that says what happened. */
  readonly message: string;
  /** The label of the button that takes it back, or `null` for none. */
  readonly actionLabel?: string | null;
  /** Called by the button. */
  readonly onAction?: () => void;
  /** The label of the button that closes the note. */
  readonly dismissLabel: string;
  /** Called when the note goes, by its button or after ten seconds. */
  readonly onDismiss: () => void;
}

/** How long a note stays, in milliseconds. */
const STAYS = 10_000;

/**
 * Shows a note as a polite live region, so screen readers say it without moving focus.
 *
 * @param props - what it says and offers
 * @returns the note
 */
export function Toast({ message, actionLabel = null, onAction, dismissLabel, onDismiss }: ToastProps): ReactElement {
  useEffect(() => {
    const timer = window.setTimeout(onDismiss, STAYS);
    return () => window.clearTimeout(timer);
  }, [message, onDismiss]);
  return (
    <div className="pointer-events-none fixed inset-x-0 bottom-4 z-30 flex justify-center px-3">
      <div
        role="status"
        className="glass-pane-strong pointer-events-auto flex max-w-[34rem] items-center gap-3 rounded-[14px] py-2 pr-2 pl-4 text-ui shadow-[0_12px_32px_rgb(0_0_0/0.22)]"
      >
        <span className="text-pretty">{message}</span>
        {actionLabel === null ? null : (
          <Button variant="secondary" onClick={onAction}>
            {actionLabel}
          </Button>
        )}
        <Button variant="ghost" onClick={onDismiss}>
          {dismissLabel}
        </Button>
      </div>
    </div>
  );
}
