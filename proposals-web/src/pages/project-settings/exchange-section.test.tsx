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

import { ApiError } from "@/api/client.ts";
import type { FileReport, ImportOptions } from "@/api/settings-client.ts";
import { archiveOf, ExchangeSection, numbersOf } from "@/pages/project-settings/exchange-section.tsx";
import { fakeClient } from "@/pages/project-settings/settings-fakes.ts";
import "@/i18n/i18n.ts";

/**
 * A file's report.
 *
 * @param name - the file
 * @param outcome - what it does
 * @param takeable - whether the person may take a clashing file's text
 * @returns the report
 */
function file(name: string, outcome: FileReport["outcome"], takeable = false): FileReport {
  const differences = outcome === "conflict" ? [{ part: "Summary", file: "Edited in the file.", server: "Written here." }] : [];
  return { name, outcome, number: 1, line: null, reason: outcome === "conflict" ? "server says why" : "", notes: [], differences, takeable };
}

describe("the selection of an export", () => {
  it("reads numbers, display numbers and ranges, and refuses anything else", () => {
    expect(numbersOf("")).toEqual([]);
    expect(numbersOf("4, 7 12-14 XIP-0004")).toEqual([4, 7, 12, 13, 14]);
    expect(numbersOf("four")).toBeNull();
    expect(numbersOf("9-3")).toBeNull();
  });

  it("packs Markdown files into one archive and passes an archive as it is", async () => {
    const zip = new File(["zip"], "xini.zip");
    expect(await archiveOf([zip])).toBe(zip);
    const packed = await archiveOf([new File(["# A"], "0001-a.md"), new File(["# B"], "0002-b.md")]);
    expect(new Uint8Array(await packed.arrayBuffer()).slice(0, 4)).toEqual(new Uint8Array([0x50, 0x4b, 0x03, 0x04]));
  });
});

describe("the import", () => {
  it("checks first, shows what differs in a clash, and imports the rest once the clash is left out", async () => {
    const importArchive = vi.fn((_key: string, _archive: Blob, options: ImportOptions) =>
      Promise.resolve(
        options.dryRun
          ? {
              report: { applied: false, files: [file("0001-a.md", "created"), file("0002-b.md", "conflict", true)] },
              refusal: new ApiError({ kind: "conflict", status: 409, problem: "import-conflict" }),
            }
          : { report: { applied: true, files: [file("0001-a.md", "created"), file("0002-b.md", "conflict", true)] }, refusal: null },
      ),
    );
    render(<ExchangeSection client={fakeClient({ importArchive })} project="xini" />);

    fireEvent.change(screen.getByLabelText("Choose files"), { target: { files: [new File(["# A"], "0001-a.md"), new File(["# B"], "0002-b.md")] } });
    fireEvent.click(screen.getByRole("button", { name: "Check the files" }));

    await screen.findByText("1 part differs");
    expect(importArchive.mock.calls[0]?.[2]).toMatchObject({ dryRun: true, skipConflicts: false, take: [] });
    expect(screen.getByText("1 new · 1 clash")).toBeDefined();
    expect(screen.getByText("server says why")).toBeDefined();
    expect(screen.getByText("Edited in the file.")).toBeDefined();
    expect(screen.getByText("Written here.")).toBeDefined();
    expect((screen.getByLabelText("Keep the project's text") as HTMLInputElement).checked).toBe(false);
    expect((screen.getByLabelText("Take the file's text") as HTMLInputElement).checked).toBe(false);
    const apply = screen.getByRole("button", { name: "Import" }) as HTMLButtonElement;
    expect(apply.disabled).toBe(true);

    fireEvent.click(screen.getByLabelText("Leave the 1 clashing file out and import the rest"));
    fireEvent.click(apply);

    await screen.findByText("The import is done.");
    expect(importArchive.mock.calls[1]?.[2]).toMatchObject({ dryRun: false, skipConflicts: true, take: [] });
  });

  it("takes the file's text only when the person chooses it, and imports with that choice", async () => {
    const importArchive = vi.fn((_key: string, _archive: Blob, options: ImportOptions) =>
      Promise.resolve(
        options.dryRun
          ? {
              report: { applied: false, files: [file("0002-b.md", "conflict", true)] },
              refusal: new ApiError({ kind: "conflict", status: 409, problem: "import-conflict" }),
            }
          : { report: { applied: true, files: [file("0002-b.md", "revised")] }, refusal: null },
      ),
    );
    render(<ExchangeSection client={fakeClient({ importArchive })} project="xini" />);
    fireEvent.change(screen.getByLabelText("Choose files"), { target: { files: [new File(["# B"], "0002-b.md")] } });
    fireEvent.click(screen.getByRole("button", { name: "Check the files" }));
    await screen.findByText("1 part differs");
    const apply = screen.getByRole("button", { name: "Import" }) as HTMLButtonElement;
    expect(apply.disabled).toBe(true);

    fireEvent.click(screen.getByLabelText("Take the file's text"));
    expect(screen.getByText("The project's text stays in the history as the version before.")).toBeDefined();
    expect(screen.queryByLabelText(/clashing file out/u)).toBeNull();
    expect(apply.disabled).toBe(false);
    fireEvent.click(apply);

    await screen.findByText("The import is done.");
    expect(importArchive.mock.calls[1]?.[2]).toMatchObject({ dryRun: false, skipConflicts: false, take: ["0002-b.md"] });
  });

  it("starts a clash undecided, and lets keeping the project's text be the decision that leaves the file out", async () => {
    const importArchive = vi.fn((_key: string, _archive: Blob, options: ImportOptions) =>
      Promise.resolve(
        options.dryRun
          ? {
              report: { applied: false, files: [file("0002-b.md", "conflict", true)] },
              refusal: new ApiError({ kind: "conflict", status: 409, problem: "import-conflict" }),
            }
          : { report: { applied: true, files: [file("0002-b.md", "conflict", true)] }, refusal: null },
      ),
    );
    render(<ExchangeSection client={fakeClient({ importArchive })} project="xini" />);
    fireEvent.change(screen.getByLabelText("Choose files"), { target: { files: [new File(["# B"], "0002-b.md")] } });
    fireEvent.click(screen.getByRole("button", { name: "Check the files" }));
    await screen.findByText("1 part differs");
    const keep = screen.getByLabelText("Keep the project's text") as HTMLInputElement;
    const takeIt = screen.getByLabelText("Take the file's text") as HTMLInputElement;
    expect(keep.checked).toBe(false);
    expect(takeIt.checked).toBe(false);
    const apply = screen.getByRole("button", { name: "Import" }) as HTMLButtonElement;
    expect(apply.disabled).toBe(true);

    fireEvent.click(takeIt);
    fireEvent.click(keep);
    expect(keep.checked).toBe(true);
    expect(takeIt.checked).toBe(false);
    expect(screen.queryByText("The project's text stays in the history as the version before.")).toBeNull();
    expect(screen.queryByLabelText(/clashing file out/u)).toBeNull();
    expect(apply.disabled).toBe(false);
    fireEvent.click(apply);

    await screen.findByText("The import is done.");
    expect(importArchive.mock.calls[1]?.[2]).toMatchObject({ dryRun: false, skipConflicts: true, take: [] });
  });

  it("offers no choice where the file may not replace the project's text", async () => {
    const importArchive = vi.fn(() =>
      Promise.resolve({
        report: { applied: false, files: [file("0002-b.md", "conflict", false)] },
        refusal: new ApiError({ kind: "conflict", status: 409, problem: "import-conflict" }),
      }),
    );
    render(<ExchangeSection client={fakeClient({ importArchive })} project="xini" />);
    fireEvent.change(screen.getByLabelText("Choose files"), { target: { files: [new File(["# B"], "0002-b.md")] } });
    fireEvent.click(screen.getByRole("button", { name: "Check the files" }));
    await screen.findByText("1 part differs");
    expect(screen.queryByLabelText("Take the file's text")).toBeNull();
    expect((screen.getByRole("button", { name: "Import" }) as HTMLButtonElement).disabled).toBe(true);
  });

  it("does not offer to import files the server cannot read", async () => {
    const importArchive = vi.fn(() =>
      Promise.resolve({
        report: { applied: false, files: [{ ...file("0001-a.md", "refused"), line: 3, reason: "the title is missing" }] },
        refusal: new ApiError({ kind: "invalid", status: 422, problem: "import-refused" }),
      }),
    );
    render(<ExchangeSection client={fakeClient({ importArchive })} project="xini" />);

    fireEvent.change(screen.getByLabelText("Choose files"), { target: { files: [new File(["x"], "0001-a.md")] } });
    fireEvent.click(screen.getByRole("button", { name: "Check the files" }));

    await screen.findByText("Some files cannot be imported. Fix them and check again.");
    expect(screen.getByText("the title is missing")).toBeDefined();
    expect(screen.getByText("line 3")).toBeDefined();
    expect((screen.getByRole("button", { name: "Import" }) as HTMLButtonElement).disabled).toBe(true);
    expect(importArchive).toHaveBeenCalledTimes(1);
  });
});
