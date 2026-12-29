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
 * The pinned decision with answers shaped as the server records them.
 */

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, beforeAll, describe, expect, it } from "vitest";

import { changeLanguage } from "@/i18n/i18n.ts";
import { ERIK, JONAS } from "@/pages/proposal/demo/demo-source.ts";
import { PinnedDecision } from "@/pages/proposal/review/pinned-decision.tsx";
import type { ReviewDecision } from "@/pages/proposal/review/review-model.ts";

beforeAll(async () => {
  await changeLanguage("en");
});

afterEach(cleanup);

describe("the pinned decision", () => {
  it("names a post's author, and leaves out the positions the decider did not answer", () => {
    const decision: ReviewDecision = {
      post: "post-3",
      outcome: "Accepted",
      to: "accepted",
      by: ERIK,
      at: "2026-12-27T17:06:43Z",
      revision: 1,
      reason: "Measured and additive.",
      answers: [
        { post: "post-2", person: ERIK, stance: null, answer: "A follow-up covers it." },
        { post: null, person: JONAS, stance: "concern", answer: "" },
      ],
    };
    render(<PinnedDecision decision={decision} authorOf={(post) => (post === "post-2" ? JONAS : null)} />);
    const items = screen.getAllByRole("listitem");
    expect(items).toHaveLength(1);
    expect(items[0]?.textContent).toContain(JONAS.name);
    expect(items[0]?.textContent).toContain("A follow-up covers it.");
  });

  it("keeps the reason of an acceptance and says the delivery that followed without a note", () => {
    const decision: ReviewDecision = {
      post: "post-3",
      outcome: "Accepted",
      to: "accepted",
      by: ERIK,
      at: "2026-12-27T17:06:43Z",
      revision: 1,
      reason: "Good idea, comes in 0.5.",
      answers: [],
      followedBy: { outcome: "Implemented", to: "implemented", by: ERIK, at: "2026-12-28T10:00:00Z", revision: 1 },
    };
    render(<PinnedDecision decision={decision} authorOf={() => null} />);
    const card = screen.getByRole("region", { name: "Decision" });
    expect(card.textContent).toContain("Good idea, comes in 0.5.");
    expect(card.textContent).toContain(`Then “Implemented” on 28 Dec by ${ERIK.name}, without a note.`);
  });
});
