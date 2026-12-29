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

import { act, fireEvent, render, screen } from "@testing-library/react";
import { useRef, useState, type ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { PersonName } from "@/api/types.ts";
import { SUGGEST_DELAY_MS, useMentionCompletion, type SuggestPeople } from "@/mentions/use-mention-completion.tsx";
import "@/i18n/i18n.ts";

/** People the suggestions answer with. */
const PEOPLE: readonly PersonName[] = [
  { id: "1", username: "ada", displayName: "Ada Lovelace" },
  { id: "2", username: "adam", displayName: "Adam Smith" },
];

/**
 * A text area with mention completion, as the composer has it.
 *
 * @param props - the suggestions
 * @returns the field
 */
function Field({ suggest }: { readonly suggest: SuggestPeople | null }): ReactElement {
  const field = useRef<HTMLTextAreaElement | null>(null);
  const mention = useMentionCompletion(suggest, field, "mentions");
  return (
    <div>
      <label>
        Post
        <textarea ref={field} {...mention.field} onKeyDown={(event) => mention.onKeyDown(event)} />
      </label>
      {mention.list}
      <button
        type="button"
        onClick={() => {
          // As the composer does after a post: the text goes from code, without an input event.
          if (field.current !== null) field.current.value = "";
          mention.close();
        }}
      >
        Send
      </button>
    </div>
  );
}

/**
 * A text area whose text lives in React state, as the new topic page has it; it shows what the state holds, as the
 * page sends it.
 *
 * @param props - the suggestions
 * @returns the field
 */
function ControlledField({ suggest }: { readonly suggest: SuggestPeople }): ReactElement {
  const field = useRef<HTMLTextAreaElement | null>(null);
  const [text, setText] = useState("");
  const [renders, setRenders] = useState(0);
  const mention = useMentionCompletion(suggest, field, "mentions", setText);
  return (
    <div>
      <label>
        Post
        <textarea
          ref={field}
          value={text}
          onChange={(event) => setText(event.target.value)}
          {...mention.field}
          onKeyDown={(event) => mention.onKeyDown(event)}
        />
      </label>
      {mention.list}
      <output aria-label="Sent">{text}</output>
      <button type="button" onClick={() => setRenders(renders + 1)}>
        Render {renders}
      </button>
    </div>
  );
}

/**
 * Types into the field with the caret at the end, as a person does.
 *
 * @param text - the whole text
 */
function type(text: string): void {
  const field = screen.getByRole("textbox", { name: "Post" }) as HTMLTextAreaElement;
  field.value = text;
  field.setSelectionRange(text.length, text.length);
  fireEvent.input(field);
}

/** Lets the pause before asking pass, with the answer. */
async function settle(): Promise<void> {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(SUGGEST_DELAY_MS);
  });
}

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

describe("useMentionCompletion", () => {
  it("offers people after an at sign and writes the chosen one with Enter", async () => {
    const suggest = vi.fn<SuggestPeople>(() => Promise.resolve(PEOPLE));
    render(<Field suggest={suggest} />);
    type("Thanks @ad");
    await settle();
    expect(suggest).toHaveBeenCalledWith("ad");
    const field = screen.getByRole("textbox", { name: "Post" }) as HTMLTextAreaElement;
    expect(screen.getByRole("listbox", { name: "People to mention" }).hidden).toBe(false);
    expect(screen.getByText("2 people to mention")).toBeTruthy();
    expect(screen.getAllByRole("option").map((option) => option.getAttribute("aria-selected"))).toEqual(["true", "false"]);
    fireEvent.keyDown(field, { key: "ArrowDown" });
    expect(field.getAttribute("aria-activedescendant")).toBe(screen.getAllByRole("option")[1]?.id);
    fireEvent.keyDown(field, { key: "Enter" });
    expect(field.value).toBe("Thanks @adam ");
    expect(field.getAttribute("aria-activedescendant")).toBeNull();
  });

  it("writes the chosen name into a field controlled by React state, where it stays across renders and is sent", async () => {
    const suggest = vi.fn<SuggestPeople>(() => Promise.resolve(PEOPLE));
    render(<ControlledField suggest={suggest} />);
    const field = screen.getByRole("textbox", { name: "Post" }) as HTMLTextAreaElement;
    fireEvent.input(field, { target: { value: "Thanks @ad" } });
    field.setSelectionRange(10, 10);
    fireEvent.click(field);
    await settle();
    expect(suggest).toHaveBeenCalledWith("ad");
    fireEvent.keyDown(field, { key: "Enter" });
    expect(field.value).toBe("Thanks @ada ");
    expect(screen.getByRole("status", { name: "Sent" }).textContent).toBe("Thanks @ada ");
    expect(field.selectionStart).toBe("Thanks @ada ".length);
    fireEvent.click(screen.getByRole("button", { name: /Render/ }));
    expect(field.value).toBe("Thanks @ada ");
    fireEvent.input(field, { target: { value: "Thanks @ada and" } });
    expect(screen.getByRole("status", { name: "Sent" }).textContent).toBe("Thanks @ada and");
  });

  it("closes the list when the field is emptied from code after a post", async () => {
    render(<Field suggest={() => Promise.resolve(PEOPLE)} />);
    type("Over to @ad");
    await settle();
    expect(screen.getByRole("listbox", { name: "People to mention" }).hidden).toBe(false);
    fireEvent.click(screen.getByRole("button", { name: "Send" }));
    expect(document.getElementById("mentions")?.hidden).toBe(true);
    expect(screen.queryAllByRole("option")).toHaveLength(0);
  });

  it("opens no list for an answer that arrives after the field was emptied", async () => {
    let answer: (people: readonly PersonName[]) => void = () => undefined;
    render(<Field suggest={() => new Promise((resolve) => (answer = resolve))} />);
    type("Over to @ad");
    await settle();
    const field = screen.getByRole("textbox", { name: "Post" }) as HTMLTextAreaElement;
    // The field is emptied without an input event and without the list's close, as a script or a browser may do.
    field.value = "";
    await act(async () => {
      answer(PEOPLE);
      await Promise.resolve();
    });
    expect(screen.queryAllByRole("option")).toHaveLength(0);
  });

  it("leaves Enter to the form while no list shows", async () => {
    render(<Field suggest={() => Promise.resolve([])} />);
    type("@zz");
    await settle();
    const field = screen.getByRole("textbox", { name: "Post" });
    const enter = fireEvent.keyDown(field, { key: "Enter" });
    expect(enter).toBe(true);
  });

  it("closes with Escape and keeps the Escape from the composer", async () => {
    render(<Field suggest={() => Promise.resolve(PEOPLE)} />);
    type("@a");
    await settle();
    const field = screen.getByRole("textbox", { name: "Post" });
    expect(fireEvent.keyDown(field, { key: "Escape" })).toBe(false);
    expect(screen.queryAllByRole("option")).toHaveLength(0);
    expect(fireEvent.keyDown(field, { key: "Escape" })).toBe(true);
  });

  it("shows only the answer to the newest letters, even when an older one arrives later", async () => {
    const answers: ((people: readonly PersonName[]) => void)[] = [];
    const suggest: SuggestPeople = () => new Promise((resolve) => answers.push(resolve));
    render(<Field suggest={suggest} />);
    type("@a");
    await settle();
    type("@ada");
    await settle();
    await act(async () => {
      answers[1]?.([PEOPLE[0] as PersonName]);
      await Promise.resolve();
    });
    await act(async () => {
      answers[0]?.(PEOPLE);
      await Promise.resolve();
    });
    expect(screen.getAllByRole("option")).toHaveLength(1);
  });

  it("asks nothing for text that is no mention", async () => {
    const suggest = vi.fn<SuggestPeople>(() => Promise.resolve(PEOPLE));
    render(<Field suggest={suggest} />);
    type("erik@splatgames");
    await settle();
    expect(suggest).not.toHaveBeenCalled();
  });

  it("leaves the field a plain text box without suggestions", () => {
    render(<Field suggest={null} />);
    expect(screen.getByRole("textbox", { name: "Post" }).getAttribute("aria-autocomplete")).toBeNull();
    expect(screen.queryByRole("listbox", { hidden: true })).toBeNull();
  });
});
