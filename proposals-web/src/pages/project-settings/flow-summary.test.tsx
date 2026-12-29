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

import type { StateDefinition } from "@/api/types.ts";
import { FlowSummary, flowShape } from "@/pages/project-settings/flow-summary.tsx";
import "@/i18n/i18n.ts";

const SIMPLE: readonly StateDefinition[] = [
  { key: "draft", name: "Draft", kind: "draft" },
  { key: "review", name: "Review", kind: "review" },
  { key: "revision", name: "Returned for revision", kind: "parked" },
  { key: "accepted", name: "Accepted", kind: "accepted" },
  { key: "implemented", name: "Implemented", kind: "delivered" },
  { key: "rejected", name: "Rejected", kind: "closed" },
  { key: "withdrawn", name: "Withdrawn", kind: "closed" },
];

describe("the flow summary", () => {
  it("puts every step in exactly one place: the main path in order, pauses and other endings apart", () => {
    const shape = flowShape(SIMPLE);
    expect(shape.path.map((state) => state.name)).toEqual(["Draft", "Review", "Accepted", "Implemented"]);
    expect(shape.paused.map((state) => state.name)).toEqual(["Returned for revision"]);
    expect(shape.endings.map((state) => state.name)).toEqual(["Rejected", "Withdrawn"]);
    const placed = [...shape.path, ...shape.paused, ...shape.endings].map((state) => state.key).sort();
    expect(placed).toEqual(SIMPLE.map((state) => state.key).sort());
  });

  it("reads as a path with its side ways, never as one chain where rejection follows delivery", () => {
    render(<FlowSummary states={SIMPLE} />);
    expect(screen.getByRole("list", { name: "Main path" }).textContent).toBe("DraftReviewAcceptedImplemented");
    expect(screen.getByText("Can also end as: Rejected, Withdrawn")).toBeDefined();
    expect(screen.getByText("Can wait in: Returned for revision")).toBeDefined();
    expect(document.body.textContent).not.toContain("Implemented → Rejected");
  });

  it("leaves out the side lines a template does not have", () => {
    render(<FlowSummary states={SIMPLE.filter((state) => state.kind !== "closed" && state.kind !== "parked")} />);
    expect(screen.queryByText(/Can also end as/u)).toBeNull();
    expect(screen.queryByText(/Can wait in/u)).toBeNull();
  });
});
