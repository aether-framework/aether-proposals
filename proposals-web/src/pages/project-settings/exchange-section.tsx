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
 * The exchange of proposal files: downloading the project, or some proposals, as the server's archive, and importing
 * an archive or loose Markdown files, with a dry run that shows what each file would do before anything is written.
 *
 * @packageDocumentation
 */

import { Download, FileUp } from "lucide-react";
import { useId, useRef, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { FileOutcome, FileReport, ImportResult, SettingsClient } from "@/api/settings-client.ts";
import { storeZip } from "@/api/store-zip.ts";
import { AREA, Check, Labeled, Problems, SectionFrame } from "@/pages/project-settings/settings-ui.tsx";
import { Button } from "@/ui/button.tsx";
import { FIELD } from "@/ui/plain-page.tsx";

/** The props of {@link ExchangeSection}. */
export interface ExchangeSectionProps {
  /** The project management client. */
  readonly client: SettingsClient;
  /** The project key. */
  readonly project: string;
}

/**
 * Reads the proposal numbers of a selection such as "4, 7 12-14".
 *
 * @param text - what the person typed
 * @returns the numbers in order without repeats, or null if a part is not a number or range
 */
export function numbersOf(text: string): number[] | null {
  const numbers: number[] = [];
  for (const part of text.split(/[\s,;]+/u).filter((item) => item !== "")) {
    const range = /^(?:[A-Za-z][A-Za-z0-9]*-)?0*(\d{1,9})(?:-(?:[A-Za-z][A-Za-z0-9]*-)?0*(\d{1,9}))?$/u.exec(part);
    if (range?.[1] === undefined) return null;
    const first = Number(range[1]);
    const last = range[2] === undefined ? first : Number(range[2]);
    if (first < 1 || last < first || last - first > 999) return null;
    for (let number = first; number <= last; number++) if (!numbers.includes(number)) numbers.push(number);
  }
  return numbers;
}

/**
 * Turns the chosen files into the archive the import reads: a zip archive as it is, Markdown files packed into one.
 *
 * @param files - the chosen files
 * @returns the archive
 */
export async function archiveOf(files: readonly File[]): Promise<Blob> {
  const only = files[0];
  if (files.length === 1 && only !== undefined && /\.zip$/iu.test(only.name)) return only;
  const entries = await Promise.all(files.map(async (file) => ({ name: file.name, bytes: new Uint8Array(await file.arrayBuffer()) })));
  return new Blob([storeZip(entries)], { type: "application/zip" });
}

const COUNTED: readonly FileOutcome[] = ["created", "revised", "unchanged", "kept", "conflict", "refused", "stored", "ignored"];

/**
 * The exchange section.
 *
 * @param props - the client and the project
 * @returns the section
 */
export function ExchangeSection({ client, project }: ExchangeSectionProps): ReactElement {
  const { t } = useTranslation();
  const [selection, setSelection] = useState("");
  const [exportError, setExportError] = useState<unknown>(null);
  const [files, setFiles] = useState<readonly File[]>([]);
  const [message, setMessage] = useState("");
  const [skipConflicts, setSkipConflicts] = useState(false);
  const [take, setTake] = useState<ReadonlySet<string>>(new Set());
  const [keep, setKeep] = useState<ReadonlySet<string>>(new Set());
  const [result, setResult] = useState<ImportResult | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const picker = useRef<HTMLInputElement>(null);
  const numbers = numbersOf(selection);

  const download = (event: FormEvent) => {
    event.preventDefault();
    if (numbers === null) return;
    setExportError(null);
    client.exportArchive(project, numbers).then(
      (archive) => {
        const url = URL.createObjectURL(archive.blob);
        const link = document.createElement("a");
        link.href = url;
        link.download = archive.name;
        link.click();
        URL.revokeObjectURL(url);
      },
      (failure: unknown) => setExportError(failure),
    );
  };
  const run = (dryRun: boolean) => {
    setBusy(true);
    setError(null);
    archiveOf(files)
      .then((archive) => client.importArchive(project, archive, { dryRun, skipConflicts: skipConflicts || (!dryRun && kept > 0), message, take: [...take] }))
      .then(
        (found) => {
          setBusy(false);
          setResult(found);
        },
        (failure: unknown) => {
          setBusy(false);
          setResult(null);
          setError(failure);
        },
      );
  };

  const report = result?.report ?? null;
  const conflicts = report?.files.filter((file) => file.outcome === "conflict" && !(file.takeable && (take.has(file.name) || keep.has(file.name)))).length ?? 0;
  const kept = report?.files.filter((file) => file.outcome === "conflict" && file.takeable && keep.has(file.name)).length ?? 0;
  const refused = report?.files.filter((file) => file.outcome === "refused").length ?? 0;
  const checked = report !== null && !report.applied;
  const canApply = checked && refused === 0 && (conflicts === 0 || skipConflicts);

  return (
    <SectionFrame title={t("projectSettings.section_exchange")} lead={t("exchange.lead")}>
      <form onSubmit={download} className="flex flex-col gap-3">
        <h3 className="text-ui font-semibold">{t("exchange.exportTitle")}</h3>
        <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_auto] sm:items-end">
          <Labeled label={t("exchange.selection")} hint={numbers === null ? t("exchange.selectionInvalid") : numbers.length === 0 ? t("exchange.selectionAll") : t("exchange.selectionSome", { count: numbers.length })}>
            {(id, hint) => (
              <input id={id} aria-describedby={hint} aria-invalid={numbers === null} className={FIELD} value={selection} placeholder="4, 7, 12-14" onChange={(event) => setSelection(event.target.value)} />
            )}
          </Labeled>
          <Button type="submit" variant="secondary" className="h-10 sm:mb-[22px]" disabled={numbers === null}>
            <Download className="size-4" aria-hidden="true" />
            {numbers !== null && numbers.length > 0 ? t("exchange.downloadSome") : t("exchange.downloadAll")}
          </Button>
        </div>
        <Problems error={exportError} />
      </form>

      <div className="flex flex-col gap-3 border-t border-border pt-5">
        <h3 className="text-ui font-semibold">{t("exchange.importTitle")}</h3>
        <p className="max-w-[62ch] text-ui text-text-secondary">{t("exchange.importLead")}</p>
        <div className="flex flex-wrap items-center gap-3">
          <input
            ref={picker}
            type="file"
            multiple
            accept=".zip,.md,application/zip,text/markdown"
            className="sr-only"
            aria-label={t("exchange.choose")}
            onChange={(event) => {
              setFiles([...(event.target.files ?? [])]);
              setTake(new Set());
              setResult(null);
              setError(null);
            }}
          />
          <Button variant="secondary" onClick={() => picker.current?.click()}>
            <FileUp className="size-4" aria-hidden="true" />
            {t("exchange.choose")}
          </Button>
          <span className="min-w-0 text-ui text-text-secondary">
            {files.length === 0 ? t("exchange.noFiles") : files.length === 1 ? (files[0]?.name ?? "") : t("exchange.files", { count: files.length })}
          </span>
        </div>
        <Labeled label={t("exchange.message")} hint={t("exchange.messageHint")}>
          {(id, hint) => <textarea id={id} aria-describedby={hint} className={AREA} value={message} maxLength={2000} onChange={(event) => setMessage(event.target.value)} />}
        </Labeled>
        <Problems error={error} />
        {report === null ? null : (
          <ImportReportView
            result={result}
            take={take}
            keep={keep}
            onTake={(name, taken) => {
              const toggle = (before: ReadonlySet<string>, add: boolean) => {
                const next = new Set(before);
                if (add) next.add(name);
                else next.delete(name);
                return next;
              };
              setTake((before) => toggle(before, taken));
              setKeep((before) => toggle(before, !taken));
            }}
          />
        )}
        {conflicts > 0 && checked ? <Check label={t("exchange.skipConflicts", { count: conflicts })} checked={skipConflicts} onChange={setSkipConflicts} /> : null}
        <div className="flex flex-wrap items-center gap-3">
          {checked ? (
            <>
              <Button variant="ghost" disabled={busy} onClick={() => run(true)}>
                {t("exchange.checkAgain")}
              </Button>
              <Button variant="primary" disabled={!canApply || busy} onClick={() => run(false)}>
                {busy ? t("exchange.importing") : t("exchange.apply")}
              </Button>
            </>
          ) : (
            <Button variant="primary" disabled={files.length === 0 || busy} onClick={() => run(true)}>
              {busy ? t("exchange.checking") : t("exchange.check")}
            </Button>
          )}
        </div>
      </div>
    </SectionFrame>
  );
}

/** The props of {@link ImportReportView}. */
export interface ImportReportViewProps {
  /** The import's result, or null before the first check. */
  readonly result: ImportResult | null;
  /** The names of the clashing files whose text the person takes; leave it out for a report without choices. */
  readonly take?: ReadonlySet<string>;
  /** The names of the clashing files whose project text the person keeps, leaving the file out; leave it out for none. */
  readonly keep?: ReadonlySet<string>;
  /**
   * Takes a clashing file's text, or keeps the project's; leave it out for a report without choices.
   *
   * @param name - the file's name in the archive
   * @param taken - true to take the file's text, false to keep the project's
   */
  readonly onTake?: (name: string, taken: boolean) => void;
}

/**
 * The report of an import, file by file: the counts first, then each file with its outcome and what to do. A clash
 * shows, part by part, what the file says and what the project says, and where the file may replace the project's
 * text it asks which one the proposal keeps; the project's text is the default, so nothing is overwritten unasked.
 *
 * @param props - see {@link ImportReportViewProps}
 * @returns the report
 */
export function ImportReportView({ result, take = new Set(), keep = new Set(), onTake }: ImportReportViewProps): ReactElement | null {
  const { t } = useTranslation();
  if (result === null) return null;
  const { report, refusal } = result;
  const counts = COUNTED.map((outcome) => ({ outcome, count: report.files.filter((file) => file.outcome === outcome).length })).filter((entry) => entry.count > 0);
  return (
    <div className="flex flex-col gap-3 rounded-[12px] border border-border bg-card/40 p-3" aria-live="polite">
      <p className="text-ui font-semibold">
        {report.applied ? t("exchange.applied") : refusal === null ? t("exchange.dryRun") : refusal.problem === "import-conflict" ? t("exchange.wouldConflict") : t("exchange.wouldRefuse")}
      </p>
      <p className="text-ui text-text-secondary">{counts.map((entry) => t(`exchange.count_${entry.outcome}`, { count: entry.count })).join(" · ")}</p>
      <ul className="flex flex-col divide-y divide-border">
        {report.files.map((file) => (
          <FileRow key={file.name} file={file} taken={take.has(file.name)} kept={keep.has(file.name)} onTake={report.applied ? undefined : onTake} />
        ))}
      </ul>
    </div>
  );
}

const TONE: Readonly<Record<FileOutcome, string>> = {
  created: "text-state-done-text",
  revised: "text-state-review-text",
  unchanged: "text-text-secondary",
  kept: "text-text-secondary",
  conflict: "text-state-concern-text",
  refused: "text-state-objection-text",
  stored: "text-text-secondary",
  ignored: "text-text-secondary",
};

/**
 * One file of the report, with the comparison and the choice of a clash.
 *
 * @param props - the file's report, whether its text is taken or the project's kept, and how to choose
 * @returns the row
 */
function FileRow({
  file,
  taken,
  kept,
  onTake,
}: {
  readonly file: FileReport;
  readonly taken: boolean;
  readonly kept: boolean;
  readonly onTake: ((name: string, taken: boolean) => void) | undefined;
}): ReactElement {
  const { t } = useTranslation();
  const choice = useId();
  return (
    <li className="flex flex-col gap-0.5 py-2">
      <div className="flex flex-wrap items-baseline gap-x-3">
        <span className={`text-ui font-semibold ${TONE[file.outcome]}`}>{t(`exchange.outcome_${file.outcome}`)}</span>
        <span className="min-w-0 font-mono text-caption break-all text-foreground">{file.name}</span>
        {file.line === null ? null : <span className="text-caption text-text-secondary">{t("exchange.line", { line: file.line })}</span>}
      </div>
      {file.reason === "" ? null : <p className="max-w-[72ch] text-caption text-text-secondary">{file.reason}</p>}
      {file.outcome === "conflict" && file.differences.length > 0 ? (
        <div className="mt-1.5 flex flex-col gap-2">
          <p className="text-caption font-semibold text-foreground">{t("exchange.differences", { count: file.differences.length })}</p>
          <dl className="flex flex-col gap-2">
            {file.differences.map((difference) => (
              <div key={difference.part} className="flex flex-col gap-1">
                <dt className="text-caption font-semibold text-foreground">{difference.part}</dt>
                <dd className="grid gap-1.5 sm:grid-cols-2">
                  <Side label={t("exchange.inFile")} text={difference.file} chosen={taken} />
                  <Side label={t("exchange.inProject")} text={difference.server} chosen={!taken} />
                </dd>
              </div>
            ))}
          </dl>
          {file.takeable && onTake !== undefined ? (
            <fieldset className="flex flex-col gap-1">
              <legend className="text-caption font-semibold text-foreground">{t("exchange.clashChoice")}</legend>
              <label className="flex items-center gap-2 text-ui">
                <input type="radio" name={choice} checked={kept} onChange={() => onTake(file.name, false)} className="size-4 accent-[var(--accent-text)]" />
                {t("exchange.keepServer")}
              </label>
              <label className="flex items-center gap-2 text-ui">
                <input type="radio" name={choice} checked={taken} onChange={() => onTake(file.name, true)} className="size-4 accent-[var(--accent-text)]" />
                {t("exchange.takeFile")}
              </label>
              {taken ? <p className="text-caption text-text-secondary">{t("exchange.takeNote")}</p> : null}
            </fieldset>
          ) : null}
        </div>
      ) : null}
      {file.notes.map((note) => (
        <p key={note} className="text-caption text-text-secondary">
          {note}
        </p>
      ))}
    </li>
  );
}

/**
 * One side of a part that differs: what the file or the project says there, marked when it is the side the
 * proposal keeps.
 *
 * @param props - the side's label, its text and whether it is the chosen one
 * @returns the side
 */
function Side({ label, text, chosen }: { readonly label: string; readonly text: string; readonly chosen: boolean }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className={`flex min-w-0 flex-col gap-0.5 rounded-[8px] border px-2.5 py-1.5 ${chosen ? "border-accent-text/60 bg-glass-selected" : "border-border bg-card/50"}`}>
      <span className="text-caption text-text-secondary">{label}</span>
      {text === "" ? (
        <span className="text-caption text-text-secondary italic">{t("exchange.emptyPart")}</span>
      ) : (
        <p className="max-h-40 overflow-auto text-caption break-words whitespace-pre-wrap text-foreground">{text}</p>
      )}
    </div>
  );
}
