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

import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

import { afterEach, describe, expect, it } from "vitest";

import { splitVersionMessage, versionMessageText } from "./version-message.ts";
import { changeLanguage, i18n } from "@/i18n/i18n.ts";

/**
 * Reads the mark the server puts before the file of an import, from its source.
 *
 * @returns the mark, for example `import:`
 */
function serverMark(): string {
  const here = dirname(fileURLToPath(import.meta.url));
  const source = readFileSync(join(here, "../../../proposals-server/src/main/java/de/splatgames/aether/proposals/server/exchange/ExchangeService.java"), "utf8");
  return /IMPORTED_FROM = "([^"]*)"/.exec(source)?.[1] ?? "";
}

afterEach(async () => {
  await changeLanguage("en");
});

describe("the note an import leaves on a version", () => {
  it("reads the mark the server writes, alone and after the person's words", () => {
    const mark = serverMark();
    expect(mark).toBe("import:");
    expect(splitVersionMessage(`${mark}XIP-0004.md`)).toEqual({ text: "", file: "XIP-0004.md" });
    expect(splitVersionMessage(`Fix (typos) (${mark}a (b).md)`)).toEqual({ text: "Fix (typos)", file: "a (b).md" });
    expect(splitVersionMessage("Fix typos")).toEqual({ text: "Fix typos", file: null });
    expect(splitVersionMessage("")).toEqual({ text: "", file: null });
  });

  it("words the note in the reader's language and never shows the stored English", async () => {
    expect(versionMessageText(i18n.t, "import:XIP-0004.md")).toBe("Imported from file XIP-0004.md");
    await changeLanguage("de");
    expect(versionMessageText(i18n.t, "import:XIP-0004.md")).toBe("Aus der Datei XIP-0004.md importiert");
    expect(versionMessageText(i18n.t, "Tippfehler (import:XIP-0004.md)")).toBe("Tippfehler (aus der Datei XIP-0004.md importiert)");
    expect(versionMessageText(i18n.t, "Imported from file XIP-0004.md")).toBe("Aus der Datei XIP-0004.md importiert");
    expect(versionMessageText(i18n.t, "Tippfehler")).toBe("Tippfehler");
  });
});
