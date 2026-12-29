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
 * The Markdown editor of one section: a plain textarea with toolbar steps and their shortcuts, and a preview that
 * renders the text as a published version shows it, with the code blocks colored and checked by the server.
 *
 * @packageDocumentation
 */

import { Bold, Code, Link2, List, ListOrdered } from "lucide-react";
import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { CodeBlock, Preview } from "@/api/types.ts";
import { codeProblemText } from "@/markdown/code-problem-text.ts";
import { parseMarkdown } from "@/markdown/markdown.ts";
import { BlocksView } from "@/markdown/markdown-view.tsx";
import { applyFormat, shortcutOf, type FormatKind, type Selected } from "@/pages/write/markdown-format.ts";

/** What the editor needs. */
export interface MarkdownEditorProps {
  /** The id of the textarea, for its label. */
  readonly id: string;
  /** The section's title, which names the toolbar. */
  readonly title: string;
  /** The id of the element that describes the section, or `undefined`. */
  readonly describedBy?: string;
  /** The text. */
  readonly value: string;
  /**
   * Takes the changed text.
   *
   * @param value - the new text
   */
  readonly onChange: (value: string) => void;
  /**
   * Renders a text on the server, for the code blocks' colors and checks.
   *
   * @param markdown - the text
   * @returns the rendering
   */
  readonly preview: (markdown: string) => Promise<Preview>;
}

/** The toolbar's steps with their icons, in order. */
const STEPS: readonly { readonly kind: FormatKind; readonly icon: typeof Bold; readonly label: "bold" | "code" | "link" | "bullets" | "numbers" }[] = [
  { kind: "bold", icon: Bold, label: "bold" },
  { kind: "code", icon: Code, label: "code" },
  { kind: "link", icon: Link2, label: "link" },
  { kind: "bullets", icon: List, label: "bullets" },
  { kind: "numbers", icon: ListOrdered, label: "numbers" },
];

/** What the preview knows of the server's check, and for which text; a check of an older text counts as checking. */
type Check =
  | { readonly status: "checking" }
  | { readonly status: "ready"; readonly source: string; readonly code: readonly CodeBlock[] }
  | { readonly status: "failed"; readonly source: string };

/**
 * The editor of one section.
 *
 * @param props - the text, what a change does and how the server renders a preview
 * @returns the editor
 */
export function MarkdownEditor({ id, title, describedBy, value, onChange, preview }: MarkdownEditorProps): ReactElement {
  const { t } = useTranslation();
  const area = useRef<HTMLTextAreaElement | null>(null);
  const pending = useRef<Selected | null>(null);
  const [mode, setMode] = useState<"write" | "preview">("write");
  const [answer, setAnswer] = useState<Check>({ status: "checking" });
  const check: Check = answer.status !== "checking" && answer.source === value ? answer : { status: "checking" };
  const toolbarId = useId();
  const blocks = useMemo(() => (mode === "preview" ? parseMarkdown(value) : []), [mode, value]);

  useLayoutEffect(() => {
    const selection = pending.current;
    const element = area.current;
    if (selection === null || element === null) return;
    pending.current = null;
    element.focus();
    element.setSelectionRange(selection.start, selection.end);
  });

  useEffect(() => {
    if (mode !== "preview" || value.trim() === "") return;
    let live = true;
    preview(value).then(
      (rendered) => {
        if (live) setAnswer({ status: "ready", source: value, code: rendered.code });
      },
      () => {
        if (live) setAnswer({ status: "failed", source: value });
      },
    );
    return () => {
      live = false;
    };
  }, [mode, value, preview]);

  const format = (kind: FormatKind) => {
    const element = area.current;
    if (element === null) return;
    const next = applyFormat({ text: value, start: element.selectionStart, end: element.selectionEnd }, kind, t("write.placeholder"));
    pending.current = next;
    onChange(next.text);
  };

  const keys = (event: KeyboardEvent<HTMLTextAreaElement>) => {
    const kind = shortcutOf(event);
    if (kind === null) return;
    event.preventDefault();
    format(kind);
  };

  return (
    <div className="overflow-hidden rounded-[12px] border border-field-edge bg-card/85 focus-within:outline-2 focus-within:outline-ring">
      <div className="flex items-center gap-1 border-b border-border px-1.5 py-1">
        <div role="toolbar" id={toolbarId} aria-label={t("write.toolbar", { section: title })} aria-controls={id} className="flex items-center gap-0.5">
          {STEPS.map((step) => (
            <button
              key={step.kind}
              type="button"
              disabled={mode === "preview"}
              title={t(`write.${step.label}`)}
              aria-label={t(`write.${step.label}`)}
              onMouseDown={(event) => event.preventDefault()}
              onClick={() => format(step.kind)}
              className="grid size-8 place-items-center rounded-[6px] text-text-secondary hover:bg-glass-hover hover:text-foreground disabled:opacity-40 disabled:hover:bg-transparent"
            >
              <step.icon className="size-4" aria-hidden="true" />
            </button>
          ))}
        </div>
        <div className="ml-auto flex items-center gap-0.5 rounded-[8px] p-0.5" role="group" aria-label={title}>
          {(["write", "preview"] as const).map((choice) => (
            <button
              key={choice}
              type="button"
              aria-pressed={mode === choice}
              onClick={() => setMode(choice)}
              className="h-7 rounded-[6px] px-2.5 text-caption font-semibold text-text-secondary hover:text-foreground aria-pressed:bg-glass-selected aria-pressed:text-foreground aria-pressed:shadow-[inset_0_1px_0_var(--glass-shine)]"
            >
              {choice === "write" ? t("write.modeWrite") : t("write.modePreview")}
            </button>
          ))}
        </div>
      </div>
      {mode === "write" ? (
        <textarea
          ref={area}
          id={id}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          onKeyDown={keys}
          aria-describedby={describedBy}
          spellCheck
          rows={6}
          className="block min-h-[9.5rem] w-full resize-y bg-transparent px-3.5 py-3 text-post text-foreground outline-none [field-sizing:content] placeholder:text-muted-foreground"
        />
      ) : (
        <div className="min-h-[9.5rem] px-3.5 py-2" aria-live="polite">
          {value.trim() === "" ? (
            <p className="py-1.5 text-ui text-muted-foreground">{t("write.previewEmpty")}</p>
          ) : (
            <>
              {check.status === "checking" ? <p className="pt-1 text-caption text-muted-foreground">{t("write.previewChecking")}</p> : null}
              {check.status === "failed" ? <p className="pt-1 text-caption text-state-concern-text">{t("write.previewFailed")}</p> : null}
              <div className="prose-proposal">
                <BlocksView
                  blocks={blocks}
                  tableLabel={t("text.table")}
                  code={{
                    blocks: check.status === "ready" ? check.code : [],
                    problemLabel: (problem, language) => codeProblemText(problem, language, (key, values) => t(key, values)),
                  }}
                />
              </div>
            </>
          )}
        </div>
      )}
    </div>
  );
}
