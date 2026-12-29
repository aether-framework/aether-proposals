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
 * The sections of a proposal as its outline lists them: number, title, open threads and whether the current version
 * changed them.
 *
 * @packageDocumentation
 */

import { plainText, type Block } from "@/markdown/markdown.ts";
import type { Post } from "@/pages/proposal/proposal-source.ts";

/**
 * One section of the outline.
 */
export interface Section {
  /** The id of its heading. */
  readonly id: string;
  /** Its place, from 1. */
  readonly number: number;
  /** Its title. */
  readonly title: string;
  /** How many threads quote it and are not resolved. */
  readonly openThreads: number;
  /** Whether the version shown changed it. */
  readonly changed: boolean;
}

/**
 * Lists the sections of a read proposal.
 *
 * @param blocks - the proposal's blocks
 * @param posts - the discussion's posts
 * @param changed - the ids of the sections the version shown changed
 * @returns one entry per second-level heading, in order
 */
export function sectionsOf(blocks: readonly Block[], posts: readonly Post[], changed: readonly string[]): Section[] {
  const sections: Section[] = [];
  for (const block of blocks) {
    if (block.kind === "heading" && block.level === 2) {
      sections.push({
        id: block.id,
        number: sections.length + 1,
        title: plainText(block.children),
        openThreads: posts.filter((post) => post.quote?.section === block.id && post.resolved === null).length,
        changed: changed.includes(block.id),
      });
    }
  }
  return sections;
}

/**
 * Counts the posts written after the viewer's last visit.
 *
 * @param posts - the posts, oldest first
 * @param lastVisit - the last visit, or `null` on a first visit
 * @returns the id of the first new post and how many are new
 */
export function newSince(posts: readonly Post[], lastVisit: string | null): { readonly first: string | null; readonly count: number } {
  if (lastVisit === null) {
    return { first: null, count: 0 };
  }
  const since = Date.parse(lastVisit);
  const fresh = posts.filter((post) => Date.parse(post.at) > since);
  return { first: fresh[0]?.id ?? null, count: fresh.length };
}
