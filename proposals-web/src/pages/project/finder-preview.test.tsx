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

import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import { createApiClient } from "@/api/client.ts";
import { recordedResponses, recordedServer } from "@/api/recorded/recorded-server.ts";
import type { SearchHit, TemplateDefinition } from "@/api/types.ts";
import { FinderPreview } from "@/pages/project/finder-preview.tsx";
import "@/i18n/i18n.ts";

/** A proposal with a date field, a field wrapped in backticks and an account that created it. */
const HIT: SearchHit = {
  number: 1,
  displayNumber: "XIP-0001",
  title: "Standard library",
  titleMarks: [],
  state: "review",
  stateName: "Review",
  stateKind: "review",
  fields: { level: "`#xini 1.1`", created: "2026-12-17", note: "needs `a` and `b`" },
  authors: ["0d7b7c2e-0000-0000-0000-000000000001"],
  activityAt: "2026-12-27T10:00:00Z",
  decidedAt: null,
  lead: "",
  stateEnteredAt: "2026-12-20T10:00:00Z",
  match: "filters",
};

/** A template naming the fields of {@link HIT}. */
const TEMPLATE: TemplateDefinition = {
  name: "XIP",
  states: [],
  fields: [
    { key: "level", name: "Language level", type: "text" },
    { key: "created", name: "Created", type: "date" },
    { key: "note", name: "Note", type: "text" },
  ],
  groups: [],
  sections: [],
};

describe("the finder's preview", () => {
  it("writes dates like the rest of the pane, backticks as code and the account as who created it", () => {
    const server = recordedServer(recordedResponses());
    render(
      <FinderPreview
        api={createApiClient({ fetch: server.fetch, cookies: () => "XSRF-TOKEN=recorded" })}
        project="xini"
        hit={HIT}
        template={TEMPLATE}
        viewerId={null}
        now={new Date("2026-12-27T12:00:00Z")}
      />,
    );

    expect(screen.getByText("Created by")).toBeDefined();
    expect(screen.getByText("17 Dec")).toBeDefined();
    expect(screen.queryByText("2026-12-17")).toBeNull();
    expect(screen.getByText("#xini 1.1").tagName).toBe("CODE");
    expect(screen.getByText("a").tagName).toBe("CODE");
    expect(screen.getByRole("article").textContent).not.toContain("`");
  });
});
