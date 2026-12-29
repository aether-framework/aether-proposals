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
 * Tests of the review actions on the proposal page: positions, concerns, changes of state and the decision, against a
 * source that keeps what the actions change, so every reload shows the new state.
 *
 * @packageDocumentation
 */

/**
 * Tests of the menus over selected words, for words that were selected before a menu began to listen.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it } from "vitest";

import { changeLanguage } from "@/i18n/i18n.ts";
import { PostSelectionMenu } from "@/pages/proposal/post-selection-menu.tsx";
import { ReviewContext, type ReviewContextValue } from "@/pages/proposal/review/review-context.ts";
import { SelectionMenu } from "@/pages/proposal/review/selection-menu.tsx";

/**
 * Puts markup into the page and selects all words of one of its elements, as a person does before a menu listens.
 *
 * @param markup - the markup
 * @param selector - the element whose words are selected
 * @returns the element that holds the markup
 */
function selected(markup: string, selector: string): HTMLElement {
  const element = document.createElement("div");
  element.innerHTML = markup;
  document.body.append(element);
  const range = document.createRange();
  range.selectNodeContents(element.querySelector(selector) as HTMLElement);
  window.getSelection()?.addRange(range);
  return element;
}

beforeEach(async () => {
  await changeLanguage("en");
});

afterEach(() => {
  cleanup();
  window.getSelection()?.removeAllRanges();
  document.body.replaceChildren();
});

describe("words selected before the menu listens", () => {
  it("in the text get the menu", () => {
    const article = selected(`<h2 id="motivation">Motivation</h2><p>Words to pick</p>`, "p");
    const context = { data: { replying: "open" }, pick: () => undefined } as unknown as ReviewContextValue;
    render(
      <ReviewContext.Provider value={context}>
        <SelectionMenu article={{ current: article }} />
      </ReviewContext.Provider>,
    );
    expect(screen.getByRole("toolbar", { name: "Selected text" })).toBeTruthy();
  });

  it("in a post get the menu", () => {
    const posts = selected(`<div data-post-body="post-1"><p>Words to quote</p></div>`, "p");
    render(<PostSelectionMenu container={{ current: posts }} enabled onQuote={() => undefined} />);
    expect(screen.getByRole("toolbar")).toBeTruthy();
  });
});
