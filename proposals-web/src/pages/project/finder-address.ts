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
 * The finder's place in the address: which view is open or what was typed, so a search can be linked and the back
 * button returns to the previous one.
 *
 * @packageDocumentation
 */

/** The id of a built-in view. */
export type BuiltInView = "review" | "active" | "decided" | "mine";

/** A view the finder offers as a tab: built in, or one the person saved. */
export interface FinderView {
  /** The id used in the address: a built-in name, or the saved view's number as text. */
  readonly id: string;
  /** The search the view runs. */
  readonly query: string;
  /** The saved view's number, or `null` for a built-in one. */
  readonly saved: number | null;
}

/** The view a page opens with when the address names none. */
export const DEFAULT_VIEW: BuiltInView = "active";

/**
 * Builds the built-in views, in the order their tabs stand.
 *
 * @example
 * ```ts
 * builtInViews(2026, true).map((view) => view.query); // ["is:review", "", "decided:2026", "by:me"]
 * ```
 *
 * @param year - the current year, which "decided this year" counts
 * @param signedIn - whether someone is signed in; "mine" exists only then
 * @returns the views
 */
export function builtInViews(year: number, signedIn: boolean): readonly FinderView[] {
  const views: FinderView[] = [
    { id: "review", query: "is:review", saved: null },
    { id: "active", query: "", saved: null },
    { id: "decided", query: `decided:${String(year)}`, saved: null },
  ];
  if (signedIn) views.push({ id: "mine", query: "by:me", saved: null });
  return views;
}

/** What the address says about the finder. */
export interface FinderAddress {
  /** The search typed, or `null` when the address names a view instead. */
  readonly query: string | null;
  /** The view named, or `null`. */
  readonly view: string | null;
}

/**
 * Reads the finder's part of an address's query.
 *
 * @example
 * ```ts
 * readFinderAddress("?q=is%3Areview+attributes"); // { query: "is:review attributes", view: null }
 * readFinderAddress("?view=3"); // { query: null, view: "3" }
 * ```
 *
 * @param search - the address's query, with or without its `?`
 * @returns the search typed and the view named
 */
export function readFinderAddress(search: string): FinderAddress {
  const parameters = new URLSearchParams(search);
  const view = parameters.get("view");
  return { query: parameters.get("q"), view: view === null || view.trim() === "" ? null : view.trim() };
}

/**
 * Writes the finder's state as an address query. A view whose search is unchanged is named by its id, the default
 * view by nothing at all, and anything else by the search itself.
 *
 * @example
 * ```ts
 * finderQuery("is:review", views); // "?view=review"
 * finderQuery("", views); // ""
 * finderQuery("attributes", views); // "?q=attributes"
 * ```
 *
 * @param query - the search as it stands
 * @param views - the views the finder offers
 * @param selected - the id of the tab the person chose, preferred when several views run the same search
 * @returns the query, with its `?`, or empty
 */
export function finderQuery(query: string, views: readonly FinderView[], selected: string | null = null): string {
  const view = viewOf(query, views, selected);
  if (view === null) return `?${new URLSearchParams({ q: query }).toString()}`;
  return view.id === DEFAULT_VIEW ? "" : `?${new URLSearchParams({ view: view.id }).toString()}`;
}

/**
 * Finds the view whose search a query is, so its tab shows as chosen.
 *
 * @param query - the search as it stands
 * @param views - the views the finder offers
 * @param selected - the id of the tab the person chose, preferred when several views run the same search
 * @returns the view, or `null` when the search is no view's
 */
export function viewOf(query: string, views: readonly FinderView[], selected: string | null = null): FinderView | null {
  const wanted = normalize(query);
  const preferred = views.find((view) => view.id === selected);
  if (preferred !== undefined && normalize(preferred.query) === wanted) return preferred;
  return views.find((view) => normalize(view.query) === wanted) ?? null;
}

/**
 * Settles the search an address asks for. A typed search wins; a named view runs its search once it is known.
 *
 * @param address - what the address says
 * @param views - the views the finder knows so far
 * @returns the search, or `null` while the named view is not known yet (a saved view still loading, or none)
 */
export function queryOf(address: FinderAddress, views: readonly FinderView[]): string | null {
  if (address.query !== null) return address.query;
  const id = address.view ?? DEFAULT_VIEW;
  return views.find((view) => view.id === id)?.query ?? null;
}

/**
 * Compares searches the way a person reads them: white space between parts does not count.
 *
 * @param query - a search
 * @returns the search with its white space collapsed
 */
function normalize(query: string): string {
  return query.trim().split(/\s+/u).join(" ");
}

/**
 * Tells whether two searches read the same to a person, white space between parts aside.
 *
 * @example
 * ```ts
 * sameSearch("is:review  attributes ", "is:review attributes"); // true
 * ```
 *
 * @param one - a search
 * @param other - another search
 * @returns whether they are the same search
 */
export function sameSearch(one: string, other: string): boolean {
  return normalize(one) === normalize(other);
}
