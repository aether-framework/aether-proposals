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

import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import type { TemplateDefinition } from "@/api/types.ts";
import { FinderUnderstood, groupFilter } from "@/pages/project/finder-understood.tsx";
import type { SearchState } from "@/pages/project/use-finder-search.ts";
import "@/i18n/i18n.ts";

describe("the finder's suggestions", () => {
  it("names a group the way lists show it, quoted when the name has a space", () => {
    expect(groupFilter({ key: "bonsai", name: "Samurai" })).toBe("group:Samurai");
    expect(groupFilter({ key: "core", name: "Core team" })).toBe('group:"Core team"');
    expect(groupFilter({ key: "odd", name: 'Say "hi"' })).toBe("group:odd");
    expect(groupFilter({ key: "blank", name: "  " })).toBe("group:blank");
  });

  it("suggests the first group by its name and adds it on a click", () => {
    const onTry = vi.fn();
    const template = { groups: [{ key: "bonsai", name: "Samurai", description: null }], fields: [] } as unknown as TemplateDefinition;
    render(<FinderUnderstood state={{ status: "loading" } as unknown as SearchState} template={template} signedIn={false} onTry={onTry} />);

    expect(screen.queryByRole("button", { name: "group:bonsai" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "group:Samurai" }));
    expect(onTry).toHaveBeenCalledWith("group:Samurai");
  });
});
