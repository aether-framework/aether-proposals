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
 * Reads the note an import leaves on a version and in the history in the reader's language. The server stores it in
 * one form for every language, `import:FILE` alone or after the version's own message in parentheses, and each
 * reader sees it in their own words.
 *
 * @packageDocumentation
 */

import type { TFunction } from "i18next";

/** How the server marks the file an import came from. */
const MARK = "import:";

/** A note the server wrote before it stored the language-neutral form, read the same way. */
const EARLIER_MARK = "Imported from file ";

/** A version message split into the person's own words and the file an import took it from. */
export interface VersionMessage {
  /** What the person wrote; empty when the import gave no message. */
  readonly text: string;
  /** The file the version was imported from, or `null` when it was not imported. */
  readonly file: string | null;
}

/**
 * Splits a stored message into its own words and the file of an import.
 *
 * @example
 * ```ts
 * splitVersionMessage("import:XIP-0004.md"); // { text: "", file: "XIP-0004.md" }
 * splitVersionMessage("Fix typos (import:XIP-0004.md)"); // { text: "Fix typos", file: "XIP-0004.md" }
 * splitVersionMessage("Fix typos"); // { text: "Fix typos", file: null }
 * ```
 *
 * @param message - the message as stored
 * @returns its parts
 */
export function splitVersionMessage(message: string): VersionMessage {
  for (const mark of [MARK, EARLIER_MARK]) {
    if (message.startsWith(mark)) return { text: "", file: message.slice(mark.length) };
    const opening = ` (${mark}`;
    const at = message.lastIndexOf(opening);
    if (at >= 0 && message.endsWith(")")) return { text: message.slice(0, at), file: message.slice(at + opening.length, -1) };
  }
  return { text: message, file: null };
}

/**
 * Words a stored version message in the reader's language: an import's note becomes a sentence of the page's
 * language, the person's own words stay as written.
 *
 * @example
 * ```ts
 * versionMessageText(t, "Fix typos (import:XIP-0004.md)"); // "Fix typos (imported from file XIP-0004.md)"
 * ```
 *
 * @param t - the translation function
 * @param message - the message as stored
 * @returns the words to show, empty when the message is empty
 */
export function versionMessageText(t: TFunction, message: string): string {
  const { text, file } = splitVersionMessage(message);
  if (file === null) return text;
  return text === "" ? t("versions.importedFrom", { file }) : t("versions.importedWithNote", { text, file });
}
