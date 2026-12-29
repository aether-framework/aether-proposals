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
 * Completes a mention while a post is written: typing an at sign offers the project's people, the arrow keys choose,
 * Enter or Tab writes the username, Escape closes the list. The field stays a plain text area that works without it.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent, type ReactElement, type RefObject } from "react";
import { useTranslation } from "react-i18next";

import type { PersonName } from "@/api/types.ts";
import { applyMention, mentionAt, type TypedMention } from "@/mentions/mentions.ts";
import { cn } from "@/lib/cn.ts";

/** Finds the people whose username or name begins with the letters typed after the at sign. */
export type SuggestPeople = (prefix: string) => Promise<readonly PersonName[]>;

/** How long typing rests before the people are asked for. */
export const SUGGEST_DELAY_MS = 120;

/** What the text area needs to take part. */
export interface MentionFieldProps {
  /** The list's id. */
  readonly "aria-controls"?: string;
  /** The completion is a list. */
  readonly "aria-autocomplete"?: "list";
  /** The chosen option's id. */
  readonly "aria-activedescendant"?: string;
  /** Looks at the text after each change. */
  readonly onInput?: () => void;
  /** Looks at the text when the caret moves by mouse. */
  readonly onClick?: () => void;
  /** Looks at the text when the caret moves by key. */
  readonly onKeyUp?: (event: KeyboardEvent<HTMLTextAreaElement>) => void;
  /** Closes the list when the field is left. */
  readonly onBlur?: () => void;
}

/** The completion of one text area. */
export interface MentionCompletion {
  /** Spread onto the text area. */
  readonly field: MentionFieldProps;
  /**
   * Handles the list's keys; call it first in the field's own key handler and stop when it prevented the default.
   *
   * @param event - the key event
   */
  readonly onKeyDown: (event: KeyboardEvent<HTMLTextAreaElement>) => void;
  /**
   * Closes the list and drops a question still on its way; call it when the field's text is replaced from code, as
   * after a post is sent, since no input event tells the completion so.
   */
  readonly close: () => void;
  /** The list, to render beside the field in a positioned box; `null` while closed. */
  readonly list: ReactElement | null;
}

/** The list's state. */
interface Open {
  readonly mention: TypedMention;
  readonly people: readonly PersonName[];
  readonly active: number;
}

/**
 * Completes mentions in a text area.
 *
 * A field whose text lives in React state (a `value` with an `onChange`) passes its setter as `setText`: the chosen
 * name then goes into that state, and the caret follows once React has written it. Without a setter the field is
 * taken as uncontrolled and its text is replaced in place. A controlled field without its setter would lose the name
 * on its next render, as React writes its own state back.
 *
 * @example
 * ```tsx
 * const [body, setBody] = useState("");
 * const mention = useMentionCompletion(suggest, field, "body-mentions", setBody);
 * <textarea ref={field} value={body} onChange={(event) => setBody(event.target.value)} {...mention.field} />
 * ```
 *
 * @param suggest - finds people, or `null` to leave the field without completion
 * @param field - the text area
 * @param id - a page-unique id for the list
 * @param setText - sets the text of a field controlled by React state; absent for an uncontrolled field
 * @returns the field's properties, the key handler and the list
 */
export function useMentionCompletion(
  suggest: SuggestPeople | null,
  field: RefObject<HTMLTextAreaElement | null>,
  id: string,
  setText?: (text: string) => void,
): MentionCompletion {
  const { t } = useTranslation();
  const [open, setOpen] = useState<Open | null>(null);
  const asked = useRef(0);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  // Where the caret goes once React has written a chosen name into a controlled field.
  const caretAfter = useRef<{ readonly element: HTMLTextAreaElement; readonly caret: number } | null>(null);

  useLayoutEffect(() => {
    const pending = caretAfter.current;
    if (pending === null) return;
    caretAfter.current = null;
    pending.element.setSelectionRange(pending.caret, pending.caret);
  });

  useEffect(
    () => () => {
      if (timer.current !== null) clearTimeout(timer.current);
    },
    [],
  );

  const close = useCallback(() => {
    asked.current += 1;
    if (timer.current !== null) clearTimeout(timer.current);
    setOpen(null);
  }, []);

  const look = useCallback(() => {
    const element = field.current;
    if (suggest === null || element === null) return;
    const caret = element.selectionStart;
    if (caret !== element.selectionEnd) {
      close();
      return;
    }
    const mention = mentionAt(element.value, caret);
    if (mention === null) {
      close();
      return;
    }
    const ticket = ++asked.current;
    if (timer.current !== null) clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      suggest(mention.prefix).then(
        (people) => {
          // Only the answer to the newest question counts; an older one arriving late would show stale names.
          if (ticket !== asked.current) return;
          // The text may have changed without an input event meanwhile, as when a post was sent and its field emptied.
          const now = field.current;
          const still = now === null || now.selectionStart !== now.selectionEnd ? null : mentionAt(now.value, now.selectionStart);
          if (still === null || still.prefix !== mention.prefix) {
            setOpen(null);
            return;
          }
          setOpen(people.length === 0 ? null : { mention: still, people, active: 0 });
        },
        () => {
          if (ticket === asked.current) setOpen(null);
        },
      );
    }, SUGGEST_DELAY_MS);
  }, [close, field, suggest]);

  const choose = useCallback(
    (person: PersonName) => {
      const element = field.current;
      if (element === null || open === null) return;
      const caret = element.selectionStart;
      const written = applyMention(element.value, open.mention, caret, person.username);
      if (setText === undefined) {
        // An uncontrolled field: its text is replaced in place, through its own range.
        element.setRangeText(written.text, 0, element.value.length, "end");
        element.setSelectionRange(written.caret, written.caret);
      } else {
        // A controlled field: the text goes into its state, and the caret follows after React wrote it.
        caretAfter.current = { element, caret: written.caret };
        setText(written.text);
      }
      element.focus();
      close();
    },
    [close, field, open, setText],
  );

  const onKeyDown = useCallback(
    (event: KeyboardEvent<HTMLTextAreaElement>) => {
      if (open === null) return;
      const count = open.people.length;
      if (event.key === "ArrowDown" || event.key === "ArrowUp") {
        event.preventDefault();
        const step = event.key === "ArrowDown" ? 1 : -1;
        setOpen({ ...open, active: (open.active + step + count) % count });
      } else if ((event.key === "Enter" && !event.shiftKey) || event.key === "Tab") {
        const person = open.people[open.active];
        if (person === undefined) return;
        event.preventDefault();
        choose(person);
      } else if (event.key === "Escape") {
        event.preventDefault();
        close();
      }
    },
    [choose, close, open],
  );

  if (suggest === null) {
    return { field: {}, onKeyDown, close, list: null };
  }
  const optionId = (index: number) => `${id}-option-${String(index)}`;
  return {
    field: {
      "aria-controls": id,
      "aria-autocomplete": "list",
      "aria-activedescendant": open === null ? undefined : optionId(open.active),
      onInput: look,
      onClick: look,
      onKeyUp: (event) => {
        if (["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) look();
      },
      onBlur: close,
    },
    onKeyDown,
    close,
    list: (
      <>
      <span aria-live="polite" className="sr-only">
        {open === null ? "" : t("mention.count", { count: open.people.length })}
      </span>
      <ul
        id={id}
        role="listbox"
        aria-label={t("mention.label")}
        hidden={open === null}
        className="absolute bottom-full left-0 z-20 mb-1.5 max-h-[248px] w-[min(100%,300px)] overflow-y-auto rounded-[10px] border border-border bg-card p-1 text-foreground shadow-[0_8px_24px_rgb(0_0_0/0.16)]"
      >
        {open?.people.map((person, index) => (
          <li
            key={person.id}
            id={optionId(index)}
            role="option"
            aria-selected={index === open.active}
            // Choosing by mouse must not take the focus from the field first, or the list closes before the click.
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => choose(person)}
            className={cn(
              "flex cursor-default items-baseline gap-2 rounded-[7px] px-2 py-1.5 text-ui",
              index === open.active ? "bg-glass-selected" : "hover:bg-glass-hover",
            )}
          >
            <span className="min-w-0 truncate font-semibold">{person.displayName}</span>
            <span className="ident min-w-0 truncate text-caption text-muted-foreground">@{person.username}</span>
          </li>
        ))}
      </ul>
      </>
    ),
  };
}
