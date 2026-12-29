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
 * Tells the problem of a broken code block in the reader's language. The server passes on the language's own
 * checker, which writes English; a problem the catalog knows by its code (`codeProblem.<code>`) is told in the
 * catalog's words, any other keeps the checker's words, framed in the reader's language and marked as the checker's,
 * so nothing is lost. Line and column stay in both.
 *
 * @packageDocumentation
 */

import type { CodeProblem } from "@/api/types.ts";
import { en } from "@/i18n/locales/en.ts";

/** The part of a translation function the sentence needs: a key and its values in, the sentence out. */
export type TranslateWith = (key: string, values: Readonly<Record<string, string | number>>) => string;

/**
 * Words the first problem of a code block that does not parse.
 *
 * @example
 * ```ts
 * codeProblemText({ line: 1, column: 9, code: "XINI0020", message: "…" }, "xini", t);
 * // "Not valid xini · line 1, column 9: The section header is not closed; `]` is missing."
 * ```
 *
 * @param problem - the problem, as the server sent it
 * @param language - the block's language, such as `xini`
 * @param t - the translation function
 * @returns the sentence
 */
export function codeProblemText(problem: CodeProblem, language: string, t: TranslateWith): string {
  const place = { language, line: problem.line, column: problem.column };
  if (problem.code !== null && Object.hasOwn(en.codeProblem, problem.code)) {
    return t("text.codeProblem", { ...place, reason: t(`codeProblem.${problem.code}`, {}) });
  }
  return t("text.codeProblemParser", { ...place, message: problem.message });
}
