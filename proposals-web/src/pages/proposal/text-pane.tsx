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
 * The proposal's text: its head with number, state, title and facts, then every section, with the passages the
 * discussion quotes underlined.
 *
 * @packageDocumentation
 */

import { useRef, type ReactElement, type ReactNode, type Ref, type UIEvent } from "react";
import { useTranslation } from "react-i18next";

import { Link, pathOf } from "@/app/router.tsx";
import { codeProblemText } from "@/markdown/code-problem-text.ts";
import type { Block } from "@/markdown/markdown.ts";
import { BlocksView, InlineCode } from "@/markdown/markdown-view.tsx";
import type { ProposalPageData } from "@/pages/proposal/proposal-source.ts";
import { SelectionMenu } from "@/pages/proposal/review/selection-menu.tsx";
import { StateIcon, stateTone, useStateName } from "@/pages/proposal/states.tsx";

/**
 * What the text pane needs.
 */
export interface TextPaneProps {
  /** The page's data. */
  readonly data: ProposalPageData;
  /** The proposal's blocks, with the quoted passages marked. */
  readonly blocks: readonly Block[];
  /** How many quoted passages no longer occur in the text. */
  readonly missing: number;
  /** The id of the passage looked at, which carries the lime wash. */
  readonly activePassage: string | null;
  /**
   * Opens the discussion of a passage.
   *
   * @param passage - the passage's id
   */
  readonly onPassage: (passage: string) => void;
  /**
   * Follows the scrolling of the text.
   *
   * @param event - the scroll event
   */
  readonly onScroll: (event: UIEvent<HTMLDivElement>) => void;
  /** The element that scrolls. */
  readonly ref?: Ref<HTMLDivElement>;
  /** The writing steps shown under the header, and what replaces the text while an older version is read. */
  readonly writing?: WritingSlot | null;
}

/**
 * What a page that writes adds to the text pane: its steps beside the header, and an older version or a comparison
 * that takes the place of the current text while it is open.
 */
export interface WritingSlot {
  /**
   * The steps, such as the version picker, a link to edit and withdrawing, shown under the header; or a function that
   * draws them from the page's data, so they follow each reload of the page.
   */
  readonly actions: ReactNode | ((data: ProposalPageData) => ReactNode);
  /** What stands in place of the current text, or `null` to show the current text. */
  readonly replacement: ReactNode;
}

/**
 * The text pane's scrolling content.
 *
 * @param props - the data, the marked blocks, the passage looked at, what a click on a passage does and the writing steps
 * @returns the pane's content
 */
export function TextPane({ data, blocks, missing, activePassage, onPassage, onScroll, ref, writing = null }: TextPaneProps): ReactElement {
  const { t } = useTranslation();
  const { proposal, workflow } = data;
  const stateName = useStateName();
  const article = useRef<HTMLElement | null>(null);
  const renderMark = (id: string, children: ReactNode) => (
    <a
      id={id}
      href={`#${id}`}
      className="md-passage"
      data-active={id === activePassage ? "" : undefined}
      title={t("text.passage")}
      onClick={(event) => {
        event.preventDefault();
        onPassage(id);
      }}
    >
      {children}
    </a>
  );
  return (
    <div ref={ref} onScroll={onScroll} className="h-full overflow-y-auto overscroll-contain short:h-auto short:overflow-visible" tabIndex={-1}>
      <div className="mx-auto max-w-[46rem] px-5 pt-5 pb-24 sm:px-8 xl:px-11 xl:pt-[26px]">
        <header>
          <p className="flex flex-wrap items-center gap-x-3.5 gap-y-1 text-ui">
            <span className="ident text-muted-foreground">{proposal.number}</span>
            <span className={`hidden items-center gap-1.5 font-semibold lg:flex ${stateTone(workflow.current)}`}>
              <StateIcon state={workflow.current} className="size-[15px]" strokeWidth={1.75} aria-hidden="true" />
              {/* Before its first version a draft has no version to name. */}
              {proposal.version > 0
                ? t("text.stateLine", { state: stateName(workflow.current), version: proposal.version })
                : t("band.stateLineUnpublished", { state: stateName(workflow.current) })}
            </span>
          </p>
          <h1 className="mt-1.5 mb-1.5 text-title font-[650] tracking-[-0.01em] text-balance">{proposal.title}</h1>
          <p className="flex flex-wrap items-center gap-x-2.5 gap-y-1 text-ui text-muted-foreground">
            {[
              proposal.group === "" ? null : <span key="group">{proposal.group}</span>,
              proposal.author === "" ? null : <span key="author">{proposal.author}</span>,
              proposal.target === "" ? null : (
                <span key="target" className="figures">
                  {t("text.target", { version: proposal.target })}
                </span>
              ),
              proposal.languageLevel === null ? null : <InlineCode key="level" className="text-caption" text={proposal.languageLevel} />,
            ]
              .filter((part) => part !== null)
              .flatMap((part, index) =>
                index === 0
                  ? [part]
                  : [
                      <span key={`dot-${index}`} aria-hidden="true" className="opacity-50">
                        ·
                      </span>,
                      part,
                    ],
              )}
          </p>
          {data.origin === null || data.origin === undefined ? null : (
            <p className="mt-1 text-ui text-muted-foreground">
              {t("topic.origin")}{" "}
              <Link to={pathOf({ page: "topic", project: data.project.key, discussion: data.origin.number })} className="font-semibold text-accent-text underline-offset-2 hover:underline">
                {data.origin.title === "" ? `#${String(data.origin.number)}` : data.origin.title}
              </Link>
            </p>
          )}
          {writing === null ? null : typeof writing.actions === "function" ? writing.actions(data) : writing.actions}
        </header>
        {missing > 0 ? (
          <p className="mt-4 rounded-[8px] bg-wash-quiet px-3 py-2 text-ui text-text-secondary" role="note">
            {t("text.missing", { count: missing })}
          </p>
        ) : null}
        {writing !== null && writing.replacement !== null ? (
          writing.replacement
        ) : (
          <>
            <article ref={article} className="prose-proposal mt-[22px] border-t border-border pt-1.5" aria-label={t("text.label")}>
              <BlocksView
                blocks={blocks}
                renderMark={renderMark}
                tableLabel={t("text.table")}
                code={{
                  blocks: proposal.code ?? [],
                  problemLabel: (problem, language) => codeProblemText(problem, language, (key, values) => t(key, values)),
                }}
              />
            </article>
            <SelectionMenu article={article} />
          </>
        )}
      </div>
    </div>
  );
}
