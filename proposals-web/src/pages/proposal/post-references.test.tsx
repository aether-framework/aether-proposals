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

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { changeLanguage } from "@/i18n/i18n.ts";
import { demoProposalSource, ERIK, MARA } from "@/pages/proposal/demo/demo-source.ts";
import { firstWords } from "@/pages/proposal/post-references.tsx";
import { ProposalPage } from "@/pages/proposal/proposal-page.tsx";
import type { Post, ProposalPageData, ProposalSource, ReplyDraft } from "@/pages/proposal/proposal-source.ts";

/** Every element scrolled into view, in order. */
let scrolled: Element[] = [];

beforeEach(async () => {
  scrolled = [];
  Element.prototype.scrollIntoView = vi.fn(function (this: Element) {
    scrolled.push(this);
  });
  await changeLanguage("en");
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

/**
 * A post of the test's own, after the demo's posts.
 *
 * @param id - the post's id
 * @param fields - what differs from a plain comment by Erik
 * @returns the post
 */
function extra(id: string, fields: Partial<Post>): Post {
  return { id, author: ERIK, replyTo: null, at: "2026-12-23T09:00:00Z", quote: null, body: "Noted.", concern: false, resolved: null, replies: 0, ...fields };
}

/**
 * Renders the demo proposal with posts added after the demo's own, and keeps every reply sent.
 *
 * @param added - the posts to add
 * @param viewer - the person looking
 * @param replying - whether the viewer may post
 * @returns the drafts sent
 */
async function renderWith(added: readonly Post[] = [], viewer: string = MARA.id, replying: ProposalPageData["replying"] = "open"): Promise<ReplyDraft[]> {
  const sent: ReplyDraft[] = [];
  const source: ProposalSource = {
    ...demoProposalSource,
    load: async (project, number, who) => {
      const page = await demoProposalSource.load(project, number, who);
      return { ...page, replying, posts: [...page.posts, ...added] };
    },
    reply: (_project, _number, draft) => {
      sent.push(draft);
      return Promise.resolve();
    },
  };
  render(<ProposalPage source={source} project="XINI" number="XIP-0004" viewerId={viewer} onViewerChange={() => undefined} />);
  await screen.findByRole("heading", { level: 1, name: "Attributes" });
  return sent;
}

/**
 * Finds a post's element.
 *
 * @param id - the post's id
 * @returns the element
 */
function post(id: string): HTMLElement {
  const element = document.getElementById(id);
  if (element === null) throw new Error(`no post ${id}`);
  return element;
}

/**
 * Writes a reply and posts it.
 *
 * @param text - the reply
 */
async function send(text: string): Promise<void> {
  fireEvent.change(screen.getByRole("textbox", { name: "Your reply" }), { target: { value: text } });
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Post" }));
  });
}

describe("quoting a post", () => {
  it("quotes the whole post it is pressed on, named in the composer, and sends that post", async () => {
    const sent = await renderWith();
    fireEvent.click(within(post("post-tomas-line")).getByRole("button", { name: "Quote" }));
    const draft = document.querySelector("[data-quote-draft]");
    expect(draft?.textContent).toContain("Quoting Tomás");
    expect(draft?.textContent).toContain("Rust lets #[a] #[b] share a line.");
    expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Your reply" }));
    expect(screen.getByRole("textbox", { name: "Your reply" }).getAttribute("placeholder")).toBe("What you say to the quoted words…");
    await send("Diff noise, mostly.");
    expect(sent).toEqual([{ body: "Diff noise, mostly.", replyTo: null, quoting: { post: "post-tomas-line", text: null } }]);
  });

  it("offers Quote over words selected in a post, and quotes only those words", async () => {
    const sent = await renderWith();
    const words = post("post-tomas-line").querySelector("[data-post-body]");
    const text = words?.lastChild;
    expect(text?.nodeType).toBe(Node.TEXT_NODE);
    const range = document.createRange();
    range.setStart(text as Node, 1);
    range.setEnd(text as Node, 13);
    act(() => {
      window.getSelection()?.removeAllRanges();
      window.getSelection()?.addRange(range);
      document.dispatchEvent(new Event("selectionchange"));
    });
    const menu = await screen.findByRole("toolbar", { name: "Selected words" });
    fireEvent.click(within(menu).getByRole("button", { name: "Quote" }));
    const picked = (text as Text).data.slice(1, 13).trim();
    expect(document.querySelector("[data-quote-draft]")?.textContent).toContain("Quoting part of Tomás");
    expect(document.querySelector("[data-quote-draft]")?.textContent).toContain(picked);
    await send("This part.");
    expect(sent).toEqual([{ body: "This part.", replyTo: null, quoting: { post: "post-tomas-line", text: picked } }]);
  });

  it("drops the quote before sending, with the remove button or with Escape", async () => {
    const sent = await renderWith();
    fireEvent.click(within(post("post-tomas-line")).getByRole("button", { name: "Quote" }));
    fireEvent.click(screen.getByRole("button", { name: "Remove the quote" }));
    expect(document.querySelector("[data-quote-draft]")).toBeNull();
    fireEvent.click(within(post("post-tomas-line")).getByRole("button", { name: "Quote" }));
    fireEvent.keyDown(screen.getByRole("textbox", { name: "Your reply" }), { key: "Escape" });
    expect(document.querySelector("[data-quote-draft]")).toBeNull();
    await send("Plain words.");
    expect(sent).toEqual([{ body: "Plain words.", replyTo: null }]);
  });

  it("works with a tap on a phone, where no selection menu is needed", async () => {
    window.innerWidth = 390;
    window.dispatchEvent(new Event("resize"));
    const sent = await renderWith();
    const quote = within(post("post-erik-line")).getByRole("button", { name: "Quote" });
    fireEvent.pointerDown(quote, { pointerType: "touch" });
    fireEvent.click(quote);
    expect(document.querySelector("[data-quote-draft]")?.textContent).toContain("Quoting Erik");
    await send("Yes.");
    expect(sent[0]?.quoting).toEqual({ post: "post-erik-line", text: null });
    window.innerWidth = 1024;
  });
});

describe("a sent quote", () => {
  const quotedLine = { post: "post-tomas-line", author: { ...MARA, name: "Tomás Ruiz" }, text: "Is one per line about diff noise", changed: false, hidden: false };
  const quoting = extra("post-quoting", {
    quoted: quotedLine,
  });

  it("names who wrote the words, and a click jumps to that post and marks it for a moment", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    await renderWith([quoting]);
    const card = within(post("post-quoting")).getByRole("link", { name: /Tomás Ruiz wrote/u });
    expect(card.textContent).toContain("Is one per line about diff noise");
    fireEvent.click(card);
    expect(scrolled.at(-1)).toBe(post("post-tomas-line"));
    expect(post("post-tomas-line").hasAttribute("data-flash")).toBe(true);
    act(() => {
      vi.advanceTimersByTime(2000);
    });
    expect(post("post-tomas-line").hasAttribute("data-flash")).toBe(false);
  });

  it("says when the quoted post was edited since, and keeps the words as quoted", async () => {
    await renderWith([extra("post-quoting", { quoted: { ...quotedLine, changed: true } })]);
    const card = within(post("post-quoting")).getByRole("link", { name: /wrote/u });
    expect(card.textContent).toContain("edited since");
    expect(card.textContent).toContain("Is one per line about diff noise");
  });

  it("withholds the words of a quoted post a moderator hid, and says so", async () => {
    await renderWith([extra("post-quoting", { quoted: { ...quotedLine, text: null, hidden: true } })]);
    const card = within(post("post-quoting")).getByRole("link", { name: /wrote/u });
    expect(card.textContent).toContain("hidden by a moderator");
    expect(card.textContent).toContain("A moderator hid this post.");
    expect(card.textContent).not.toContain("diff noise");
  });
});

describe("a reply and its parent", () => {
  const filler = Array.from({ length: 8 }, (_, index) => extra(`post-filler-${index}`, { body: `Aside ${index}.` }));
  const reply = extra("post-late-reply", { replyTo: "post-mara-order", body: "Order carries no meaning." });

  it("names the post it answers far up, by author and first words, instead of a bare name", async () => {
    await renderWith([...filler, reply]);
    const reference = within(post("post-late-reply")).getByRole("link", { name: /Reply to Mara/u });
    expect(reference.textContent).toContain("Reply to Mara");
    expect(reference.textContent).toContain("“Can a file carry several");
  });

  it("jumps to the parent on a click and marks it", async () => {
    await renderWith([...filler, reply]);
    fireEvent.click(within(post("post-late-reply")).getByRole("link", { name: /Reply to Mara/u }));
    expect(scrolled.at(-1)).toBe(post("post-mara-order"));
    expect(post("post-mara-order").hasAttribute("data-flash")).toBe(true);
  });

  it("counts the replies on the page under the parent, and lists them to jump to", async () => {
    const second = extra("post-second-reply", { replyTo: "post-mara-order", author: MARA, body: "Thanks, that settles it." });
    await renderWith([...filler, reply, second]);
    const count = within(post("post-mara-order")).getByRole("button", { name: "2 replies" });
    expect(count.getAttribute("aria-expanded")).toBe("false");
    fireEvent.click(count);
    const list = within(post("post-mara-order")).getByRole("list", { name: "Replies" });
    const entries = within(list).getAllByRole("link");
    expect(entries.map((entry) => entry.textContent)).toEqual([`${ERIK.name}Order carries no meaning.`, `${MARA.name}Thanks, that settles it.`]);
    fireEvent.click(entries[1] as HTMLElement);
    expect(scrolled.at(-1)).toBe(post("post-second-reply"));
  });

  it("keeps the words the reply answered after the parent is edited, and says it was edited since", async () => {
    const answered = extra("post-answered-reply", {
      replyTo: "post-mara-order",
      body: "Yes.",
      answered: { text: "Does order matter?", changed: true },
    });
    await renderWith([answered]);
    const reference = within(post("post-answered-reply")).getByRole("link", { name: /Reply to Mara/u });
    expect(reference.textContent).toContain("“Does order matter?”");
    expect(reference.textContent).not.toContain("Can a file carry several");
    expect(reference.textContent).toContain("edited after this reply");
    fireEvent.click(reference);
    expect(scrolled.at(-1)).toBe(post("post-mara-order"));
  });

  it("keeps the answered words and the edit tag apart, so neither crowds the other out on a narrow screen", async () => {
    const answered = extra("post-narrow-reply", {
      replyTo: "post-mara-order",
      body: "Yes.",
      answered: { text: "Does order matter when two attributes name the same key?", changed: true },
    });
    await renderWith([answered]);
    const reference = within(post("post-narrow-reply")).getByRole("link", { name: /Reply to Mara/u });
    const words = reference.querySelector("[data-reply-words]");
    const tag = reference.querySelector("[data-reply-edited]");
    expect(words?.textContent).toContain("“Does order matter when two attributes");
    expect(tag?.textContent).toBe("edited after this reply");
    // The tag is its own item of a wrapping row: it moves to the next line instead of squeezing the words.
    expect(words?.contains(tag ?? null)).toBe(false);
    expect(tag?.parentElement).toBe(words?.parentElement);
    expect(tag?.parentElement?.className).toContain("flex-wrap");
    // The whole label stays readable as a tooltip when the words are cut.
    expect(reference.getAttribute("title")).toContain("Does order matter when two attributes");
    expect(reference.getAttribute("title")).toContain("edited after this reply");
  });

  it("never shows the parent's new words on a hidden reply whose answered words are withheld", async () => {
    const hidden = extra("post-hidden-reply", {
      replyTo: "post-mara-order",
      body: "",
      hidden: true,
      answered: { text: null, changed: true },
    });
    await renderWith([hidden]);
    const reference = within(post("post-hidden-reply")).getByRole("link", { name: /Reply to Mara/u });
    expect(reference.textContent).not.toContain("Can a file carry several");
    expect(reference.textContent).not.toContain("“");
  });

  it("says nothing about an edit while the parent reads as it did", async () => {
    const answered = extra("post-same-reply", { replyTo: "post-mara-order", answered: { text: "Can a file carry several?", changed: false } });
    await renderWith([answered]);
    expect(post("post-same-reply").textContent).not.toContain("edited after this reply");
  });

  it("says the parent was hidden when it is not on the page", async () => {
    await renderWith([extra("post-orphan", { replyTo: "post-gone" })]);
    const element = post("post-orphan");
    expect(element.textContent).toContain("Reply to a post a moderator hid");
    expect(within(element).queryByRole("link", { name: /Reply to/u })).toBeNull();
  });

  it("reads naturally in German", async () => {
    await changeLanguage("de");
    await renderWith([...filler, reply]);
    await waitFor(() => expect(within(post("post-late-reply")).getByRole("link", { name: /Antwort auf Mara/u }).textContent).toContain("„Can a file"));
    await changeLanguage("en");
  });
});

describe("a reader who may not post", () => {
  it("sees no Reply or Quote under any post while signed out, and a working way to sign in instead", async () => {
    await renderWith([extra("post-settled", { concern: true, resolved: { how: "resolved", version: 1, note: "" } })], MARA.id, "sign-in");
    expect(screen.queryAllByRole("button", { name: "Reply" })).toHaveLength(0);
    expect(screen.queryAllByRole("button", { name: "Quote" })).toHaveLength(0);
    expect(screen.queryByRole("textbox", { name: "Your reply" })).toBeNull();
    expect(screen.getByText("Sign in to reply.", { exact: false })).toBeTruthy();
  });

  it("sees no Reply or Quote in a closed discussion", async () => {
    await renderWith([], MARA.id, "closed");
    expect(screen.queryAllByRole("button", { name: "Reply" })).toHaveLength(0);
    expect(screen.queryAllByRole("button", { name: "Quote" })).toHaveLength(0);
  });

  it("keeps Reply and Quote for a person who may post", async () => {
    await renderWith();
    expect(screen.getAllByRole("button", { name: "Reply" }).length).toBeGreaterThan(0);
    expect(screen.getAllByRole("button", { name: "Quote" }).length).toBeGreaterThan(0);
  });
});

describe("a post a moderator hid from the reader", () => {
  it("stays in its place with its author and date, says a moderator hid it, and offers nothing to do with it", async () => {
    const stub = extra("post-withheld", { author: MARA, body: "", hidden: true, withheld: true });
    const answer = extra("post-under-stub", { replyTo: "post-withheld", body: "I agree." });
    await renderWith([stub, answer]);
    const element = post("post-withheld");
    expect(element.textContent).toContain(MARA.name);
    expect(element.textContent).toContain("A moderator hid this post.");
    expect(within(element).queryByRole("button", { name: "Reply" })).toBeNull();
    expect(within(element).queryByRole("button", { name: "Quote" })).toBeNull();
    expect(within(post("post-under-stub")).getByRole("link", { name: /Reply to Mara/u }).textContent).toContain("hidden by a moderator");
  });
});

describe("first words", () => {
  it("drops the Markdown and cuts long words with an ellipsis", () => {
    expect(firstWords("Keep **names** `case`-sensitive.\n\nMore.", 200)).toBe("Keep names case-sensitive. More.");
    expect(firstWords("abcdefghij", 5)).toBe("abcd…");
  });
});

/**
 * Renders the demo proposal changed by the test, and returns the discussion's header.
 *
 * @param change - turns the demo's page into the test's
 * @returns the header row of the discussion
 */
async function renderHeader(change: (page: ProposalPageData) => ProposalPageData): Promise<HTMLElement> {
  const source: ProposalSource = {
    ...demoProposalSource,
    load: async (project, number, who) => change(await demoProposalSource.load(project, number, who)),
  };
  render(<ProposalPage source={source} project="XINI" number="XIP-0004" viewerId={MARA.id} onViewerChange={() => undefined} />);
  await screen.findByRole("heading", { level: 1, name: "Attributes" });
  const title = screen.getByRole("heading", { level: 2, name: "Discussion" });
  if (title.parentElement === null) throw new Error("no discussion header");
  return title.parentElement;
}

describe("the discussion header", () => {
  it("counts a concern answered in a version as waiting for its raiser, not as open", async () => {
    const header = await renderHeader((page) => ({
      ...page,
      posts: [
        ...page.posts.map((candidate) => ({ ...candidate, concern: false })),
        extra("post-answered", { concern: true, addressed: { version: 2, note: "" } }),
      ],
    }));
    expect(header.textContent).toContain(`1 concern answered in version 2 · waiting for ${ERIK.name} to resolve it`);
    expect(header.textContent).not.toContain("open concern");
  });

  it("names an unpublished draft as such instead of version 0", async () => {
    const header = await renderHeader((page) => (page.proposal === null ? page : { ...page, proposal: { ...page.proposal, version: 0 } }));
    expect(header.textContent).toContain("not published yet");
    expect(header.textContent).not.toContain("version 0");
  });
});

describe("a post an agent wrote", () => {
  it("names the agent beside the person, and a post the person wrote stays plain", async () => {
    await renderWith([
      extra("p-agent", { body: "Drafted by a bot.", agent: "Walk agent" }),
      extra("p-nameless", { body: "Drafted by a nameless bot.", agent: "" }),
      extra("p-own", { body: "Typed by hand." }),
    ]);
    expect(screen.getByRole("article", { name: "Erik Pförtner via Walk agent" }).id).toBe("p-agent");
    expect(screen.getByRole("article", { name: "Erik Pförtner via an agent" }).id).toBe("p-nameless");
    expect(post("p-own").textContent).not.toContain("via");
  });

  it("says it in German too", async () => {
    await changeLanguage("de");
    try {
      await renderWith([extra("p-agent", { body: "Vom Bot.", agent: "Walk agent" })]);
      expect(post("p-agent").getAttribute("aria-labelledby")).toBe("p-agent-author");
      expect(document.getElementById("p-agent-author")?.textContent).toBe("Erik Pförtner über Walk agent");
    } finally {
      await changeLanguage("en");
    }
  });
});
