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

import { describe, expect, it } from "vitest";

import { builtInViews, finderQuery, queryOf, readFinderAddress, sameSearch, viewOf, type FinderView } from "@/pages/project/finder-address.ts";

/** The built-in views of 2026 for a signed-in person, and one saved view that repeats "In review". */
const views: readonly FinderView[] = [...builtInViews(2026, true), { id: "7", query: "is:review", saved: 7 }, { id: "9", query: "group:kabuki", saved: 9 }];

describe("the finder's address", () => {
  it("offers Mine only to a signed-in person", () => {
    expect(builtInViews(2026, false).map((view) => view.id)).toEqual(["review", "active", "decided"]);
    expect(builtInViews(2026, true).map((view) => view.query)).toEqual(["is:review", "", "decided:2026", "by:me"]);
  });

  it("names a view by its id, the default view by nothing and any other search by itself", () => {
    expect(finderQuery("is:review", views)).toBe("?view=review");
    expect(finderQuery("", views)).toBe("");
    expect(finderQuery("group:kabuki", views)).toBe("?view=9");
    expect(finderQuery("is:review attributes", views)).toBe("?q=is%3Areview+attributes");
  });

  it("keeps the chosen tab when two views run the same search", () => {
    expect(finderQuery("is:review", views, "7")).toBe("?view=7");
    expect(viewOf("is:review", views, "7")?.id).toBe("7");
    expect(viewOf("is:review", views, "9")?.id).toBe("review");
  });

  it("reads back every address it writes, for any search", () => {
    const searches = ["", "is:review", "  is:review  ", "a&b=c", "q=view", "#4", "“quoted” -not", "decided:2026", "?view=1", "ü ß 😀"];
    for (const search of searches) {
      for (const selected of [null, "7", "active"]) {
        const address = readFinderAddress(finderQuery(search, views, selected));
        const back = queryOf(address, views);
        expect(back === null ? null : sameSearch(back, search), `${search} / ${String(selected)}`).toBe(true);
      }
    }
  });

  it("waits for a saved view it does not know yet instead of guessing its search", () => {
    expect(queryOf(readFinderAddress("?view=42"), views)).toBeNull();
    expect(queryOf(readFinderAddress("?view=%20"), views)).toBe("");
    expect(queryOf(readFinderAddress("?q=&view=review"), views)).toBe("");
  });

  it("compares searches without the white space between their parts", () => {
    expect(sameSearch(" is:review\\tattributes ", "is:review attributes")).toBe(false);
    expect(sameSearch(" is:review\tattributes ", "is:review attributes")).toBe(true);
    expect(sameSearch("is:review", "is:draft")).toBe(false);
  });
});
