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
 * The start page: it opens the instance's default project when there is one this visitor may read, and otherwise
 * lists the projects. The list itself stays at `/projects`, which never moves on.
 *
 * @packageDocumentation
 */

import { useEffect, useMemo, useState, type ReactElement, type ReactNode } from "react";

import type { ApiClient } from "@/api/client.ts";
import { settingsOf, type InstanceInfo } from "@/api/settings.ts";
import { navigate, pathOf } from "@/app/router.tsx";
import { HomePage } from "@/pages/home/home-page.tsx";

/**
 * Decides where the start page goes: the default project's list, or nowhere (the start page lists the projects).
 * Only `/` asks; the address it gives is a project's, which never sends anyone on, so no loop is possible.
 *
 * @param mode - `start` for `/`, `all` for `/projects`
 * @param instance - what the instance says, or `null` when it could not be read
 * @returns the address to open instead, or `null` to list the projects
 */
export function startTarget(mode: "start" | "all", instance: InstanceInfo | null): string | null {
  if (mode !== "start" || instance === null) return null;
  const key = instance.defaultProject;
  if (key === null || key.trim() === "") return null;
  return pathOf({ page: "project", project: key });
}

/** The parts of a {@link StartPage}. */
export interface StartPageProps {
  /** The server's API. */
  readonly api: ApiClient;
  /** `start` for `/`, `all` for `/projects`. */
  readonly mode: "start" | "all";
  /** Whether someone is signed in; the list reads again when this changes. */
  readonly signedIn: boolean;
  /** Whether the session is still being read; the instance is asked only once it is known, so a private default does not flash the list first. */
  readonly waiting?: boolean;
  /** The bar's end. */
  readonly end?: ReactNode;
}

/**
 * Shows the start page or the list of every project.
 *
 * @param props - the API, the mode, the sign-in and the bar's end
 * @returns the page
 */
export function StartPage({ api, mode, signedIn, waiting = false, end = null }: StartPageProps): ReactElement | null {
  const settings = useMemo(() => settingsOf(api), [api]);
  const [instance, setInstance] = useState<{ readonly read: boolean; readonly value: InstanceInfo | null }>({ read: false, value: null });

  useEffect(() => {
    if (waiting) return;
    let live = true;
    settings.instance().then(
      (value) => {
        if (live) setInstance({ read: true, value });
      },
      // Without the instance's answer the start page is the list, as it was before there were default projects.
      () => {
        if (live) setInstance({ read: true, value: null });
      },
    );
    return () => {
      live = false;
    };
  }, [settings, signedIn, waiting]);

  const target = instance.read ? startTarget(mode, instance.value) : null;
  useEffect(() => {
    if (target !== null) navigate(target, { replace: true });
  }, [target]);

  if (mode === "start" && (!instance.read || target !== null)) return null;
  return <HomePage api={api} signedIn={signedIn} end={end} title={instance.value?.name ?? null} showDemo={instance.value?.showDemo === true} />;
}
