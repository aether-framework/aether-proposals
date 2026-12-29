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
 * The person's saved views: read once, changed with the server's version checks, and every failure told in words.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useState } from "react";

import { ApiError, type ApiClient } from "@/api/client.ts";
import type { SavedView } from "@/api/types.ts";

/** How far the saved views are read. */
export type SavedViewsStatus = "off" | "loading" | "ready" | "failed";

/** The saved views and what can be done with them; every change answers with a message key, or `null` on success. */
export interface SavedViews {
  /** `off` when nobody is signed in, then `loading`, `ready` or `failed`. */
  readonly status: SavedViewsStatus;
  /** The views in their order. */
  readonly views: readonly SavedView[];
  /** Saves a search under a name. */
  readonly create: (name: string, query: string) => Promise<string | null>;
  /** Gives a view another name. */
  readonly rename: (view: SavedView, name: string) => Promise<string | null>;
  /** Moves a view one place to the left (`-1`) or the right (`1`). */
  readonly move: (view: SavedView, delta: -1 | 1) => Promise<string | null>;
  /** Deletes a view. */
  readonly remove: (view: SavedView) => Promise<string | null>;
  /** Saves a deleted view again, at the place it had. */
  readonly restore: (view: SavedView, position: number) => Promise<string | null>;
}

/**
 * Words a failed change. A view someone changed or deleted meanwhile is read again, so the next try starts from what
 * the server holds.
 *
 * @param error - the failure
 * @returns the message key
 */
export function viewProblemOf(error: unknown): string {
  if (!(error instanceof ApiError)) return "finder.viewFailed";
  if (error.problem === "view-name-taken") return "finder.viewNameTaken";
  if (error.problem === "view-limit-reached") return "finder.viewLimit";
  if (error.problem === "version-conflict" || error.status === 404 || error.status === 409) return "finder.viewChanged";
  if (error.status === 422 || error.status === 400) return "finder.viewInvalid";
  return "finder.viewFailed";
}

/**
 * Reads and changes the signed-in person's saved views of a project.
 *
 * @param api - the client
 * @param project - the project's key
 * @param signedIn - whether someone is signed in; nobody else has saved views
 * @returns the views and their changes
 */
export function useSavedViews(api: ApiClient, project: string, signedIn: boolean): SavedViews {
  const [read, setRead] = useState<{ readonly status: "loading" | "ready" | "failed"; readonly views: readonly SavedView[] }>({
    status: "loading",
    views: [],
  });
  const [generation, setGeneration] = useState(0);

  useEffect(() => {
    if (!signedIn) return undefined;
    let live = true;
    api.views(project).then(
      (views) => {
        if (live) setRead({ status: "ready", views: [...views].sort((a, b) => a.position - b.position) });
      },
      () => {
        if (live) setRead((now) => ({ status: now.status === "ready" ? "ready" : "failed", views: now.views }));
      },
    );
    return () => {
      live = false;
    };
  }, [api, project, signedIn, generation]);

  const failed = useCallback((error: unknown) => {
    const key = viewProblemOf(error);
    if (key === "finder.viewChanged") setGeneration((value) => value + 1);
    return key;
  }, []);

  const create = useCallback(
    (name: string, query: string) =>
      api.createView(project, { name, query }).then(
        (created) => {
          setRead((now) => ({ status: "ready", views: [...now.views, created] }));
          return null;
        },
        failed,
      ),
    [api, project, failed],
  );

  const rename = useCallback(
    (view: SavedView, name: string) =>
      api.changeView(project, view.number, { name, version: view.version }).then(
        (changed) => {
          setRead((now) => ({ ...now, views: now.views.map((each) => (each.number === changed.number ? changed : each)) }));
          return null;
        },
        failed,
      ),
    [api, project, failed],
  );

  const order = useCallback(
    (numbers: readonly number[]) =>
      api.orderViews(project, numbers).then(
        (ordered) => {
          setRead({ status: "ready", views: [...ordered].sort((a, b) => a.position - b.position) });
          return null;
        },
        failed,
      ),
    [api, project, failed],
  );

  const move = useCallback(
    (view: SavedView, delta: -1 | 1) => {
      const numbers = read.views.map((each) => each.number);
      const from = numbers.indexOf(view.number);
      const to = from + delta;
      if (from < 0 || to < 0 || to >= numbers.length) return Promise.resolve(null);
      [numbers[from], numbers[to]] = [numbers[to] ?? view.number, view.number];
      return order(numbers);
    },
    [read.views, order],
  );

  const remove = useCallback(
    (view: SavedView) =>
      api.deleteView(project, view.number, view.version).then(
        () => {
          setRead((now) => ({ ...now, views: now.views.filter((each) => each.number !== view.number) }));
          return null;
        },
        failed,
      ),
    [api, project, failed],
  );

  const restore = useCallback(
    async (view: SavedView, position: number) => {
      let created: SavedView;
      try {
        created = await api.createView(project, { name: view.name, query: view.query });
      } catch (error) {
        return failed(error);
      }
      const numbers = read.views.map((each) => each.number).filter((number) => number !== created.number);
      numbers.splice(Math.min(position, numbers.length), 0, created.number);
      setRead((now) => ({ status: "ready", views: [...now.views, created] }));
      return order(numbers);
    },
    [api, project, failed, read.views, order],
  );

  return { status: signedIn ? read.status : "off", views: signedIn ? read.views : [], create, rename, move, remove, restore };
}
