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
 * People on the proposal page: their initials in a tinted circle, alone or in a stack.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import type { Person, PersonTint } from "@/pages/proposal/proposal-source.ts";

/** The classes of each tint, day and night alike through the theme variables. */
const TINTS: Readonly<Record<PersonTint, string>> = {
  violet: "bg-[var(--tint-violet)] text-[var(--tint-violet-ink)]",
  teal: "bg-[var(--tint-teal)] text-[var(--tint-teal-ink)]",
  rose: "bg-[var(--tint-rose)] text-[var(--tint-rose-ink)]",
  sand: "bg-[var(--tint-sand)] text-[var(--tint-sand-ink)]",
  olive: "bg-[var(--tint-olive)] text-[var(--tint-olive-ink)]",
};

/**
 * A person's initials in a circle of their tint.
 *
 * @param props - the person, the size (`md` 28 px, `sm` 24 px) and whether the name is said beside it already
 * @returns the avatar; it carries the name for assistive technology unless `decorative` is set
 */
export function Avatar({
  person,
  size = "md",
  decorative = false,
  className = "",
}: {
  readonly person: Person;
  readonly size?: "md" | "sm";
  readonly decorative?: boolean;
  readonly className?: string;
}): ReactElement {
  const box = size === "md" ? "size-7" : "size-6";
  return (
    <span
      className={`figures inline-grid flex-none place-items-center rounded-full text-caption font-semibold tracking-[-0.02em] ${box} ${TINTS[person.tint]} ${className}`}
      role={decorative ? undefined : "img"}
      aria-label={decorative ? undefined : person.name}
      aria-hidden={decorative ? true : undefined}
      title={person.name}
    >
      {person.initials}
    </span>
  );
}

/**
 * Several people as overlapping avatars, with their names for assistive technology.
 *
 * @param props - the people
 * @returns the stack, or nothing for nobody
 */
export function AvatarStack({ people }: { readonly people: readonly Person[] }): ReactElement | null {
  if (people.length === 0) {
    return null;
  }
  return (
    <span className="flex items-center pl-1" role="list">
      {people.map((person) => (
        <span key={person.id} role="listitem" className="-ml-1 rounded-full ring-2 ring-[var(--glass-solid)]">
          <Avatar person={person} size="sm" />
        </span>
      ))}
    </span>
  );
}
