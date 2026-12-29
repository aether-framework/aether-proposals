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
 * Turns the server's problem documents into sentences in the person's language.
 *
 * The server writes its problem texts in English. Every problem type it names has a sentence of its own in the
 * catalog, under `problem.<name in camel case>`, and every validation rule it names in the member `rule` has one
 * under `rule.<name in camel case>`, filled with the values the document carries (such as `min`). The member `field`
 * names the input the rule checks, so a form marks the right one without reading the English text. The server's own
 * text shows only on an English page; on any other page a refusal the catalog does not know gives `null`, and the
 * caller says it in its own words.
 *
 * @packageDocumentation
 */

import type { TOptions } from "i18next";

import { ApiError } from "./client.ts";
import { i18n } from "@/i18n/i18n.ts";
import { en } from "@/i18n/locales/en.ts";

/**
 * The part of a translation function the problem texts use: a key, and the values it names if any, in; its sentence
 * out.
 */
export interface Translate {
  /**
   * Says a sentence that names no values.
   *
   * @param key - the sentence's key
   * @returns the sentence
   */
  (key: string): string;
  /**
   * Says a sentence filled with values.
   *
   * @param key - the sentence's key
   * @param values - the values the sentence names
   * @returns the sentence
   */
  // Two signatures on purpose: i18next's overloaded TFunction is assignable to these, not to one with an optional parameter.
  // eslint-disable-next-line @typescript-eslint/unified-signatures
  (key: string, values: TOptions): string;
}

/**
 * Returns the catalog key of a problem type's sentence.
 *
 * @param problem - the problem's name, the part after `urn:aether-proposals:problem:`, for example `project-archived`
 * @returns the key, for example `problem.projectArchived`
 */
export function problemKey(problem: string): string {
  return `problem.${problem.replace(/-([a-z])/g, (_match, letter: string) => letter.toUpperCase())}`;
}

/**
 * Tells whether the catalog has a sentence for a problem type.
 *
 * @param problem - the problem's name
 * @returns `true` if `problem.<name>` exists in the catalog
 */
export function knowsProblem(problem: string): boolean {
  return Object.hasOwn(en.problem, problemKey(problem).slice("problem.".length));
}

/**
 * Returns the catalog's sentence for a failed request's problem type, without any fallback.
 *
 * For views that have their own general sentence and only want to be more precise where the problem type allows.
 *
 * @param error - what the request threw
 * @param t - the translation function
 * @returns the sentence, or `null` if the failure names no problem type the catalog knows
 */
export function knownProblemText(error: unknown, t: Translate): string | null {
  if (!(error instanceof ApiError) || error.problem === null || !knowsProblem(error.problem)) return null;
  return t(problemKey(error.problem));
}

/**
 * Says in the person's language what a failed request's problem document says.
 *
 * The sentence of the problem type wins, then the sentence of the validation rule; without either, the server's
 * detail, then its title stands in, but only on an English page. A failure that is no {@link ApiError}, one without
 * any text, or one the catalog does not know on a page in another language gives `null`, so the caller can pick its
 * own general sentence.
 *
 * @example
 * ```ts
 * setMessage(problemText(error, t) ?? t("discussion.postFailed"));
 * ```
 *
 * @param error - what the request threw
 * @param t - the translation function
 * @returns the sentence, or `null` if there is nothing to say
 */
export function problemText(error: unknown, t: Translate): string | null {
  if (!(error instanceof ApiError)) return null;
  return knownProblemText(error, t) ?? ruleText(error, t) ?? (speaksServerLanguage() ? (error.detail ?? error.title) : null);
}

/**
 * Returns the catalog key of a validation rule's sentence.
 *
 * @param rule - the rule's code, for example `password-too-short`
 * @returns the key, for example `rule.passwordTooShort`
 */
export function ruleKey(rule: string): string {
  return `rule.${camel(rule)}`;
}

/**
 * Tells whether the catalog has a sentence for a validation rule.
 *
 * @param rule - the rule's code
 * @returns whether `rule.<code in camel case>` exists
 */
export function knowsRule(rule: string): boolean {
  return Object.hasOwn(en.rule, ruleKey(rule).slice("rule.".length));
}

/**
 * Says in the person's language which validation rule a refusal names, filled with the values its document carries.
 *
 * @example
 * ```ts
 * // {"status":422,"field":"password","rule":"password-too-short","min":10}
 * ruleText(error, t); // "A password needs at least 10 characters."
 * ```
 *
 * @param error - what the request threw
 * @param t - the translation function
 * @returns the sentence, or `null` if the failure names no rule the catalog knows
 */
export function ruleText(error: unknown, t: Translate): string | null {
  if (!(error instanceof ApiError)) return null;
  const rule = error.properties.rule;
  if (typeof rule !== "string" || !knowsRule(rule)) return null;
  return t(ruleKey(rule), { ...error.properties });
}

/**
 * One broken rule in a list of problems, as the server sends it in the member `rules`: the rule's code and the values
 * its sentence names.
 */
export interface RuleEntry {
  /** The rule's code, for example `name-length`. */
  readonly rule: string;
  /** The values the sentence names, for example `part`, `key` and `max`. */
  readonly [value: string]: unknown;
}

/**
 * Says one broken rule of a list in the person's language. A value `part` (one kind of part, such as `state`) or
 * `parts` (a kind of part counted, such as `sections`) is said in words from `rulePart` and `ruleParts` first.
 *
 * @param entry - the rule and its values
 * @param t - the translation function
 * @returns the sentence, or `null` if the catalog does not know the rule
 */
export function ruleEntryText(entry: unknown, t: Translate): string | null {
  if (typeof entry !== "object" || entry === null) return null;
  const values = entry as Readonly<Record<string, unknown>>;
  if (typeof values.rule !== "string" || !knowsRule(values.rule)) return null;
  const words: Record<string, unknown> = { ...values };
  if (typeof values.part === "string") words.part = t(`rulePart.${camel(values.part)}`);
  if (typeof values.parts === "string") words.parts = t(`ruleParts.${camel(values.parts)}`);
  return t(ruleKey(values.rule), words);
}

/**
 * Says a list of problems in the person's language: each entry of `rules` the catalog knows in its own words, the
 * others in the server's English on an English page. On a page in another language the problems the catalog does not
 * know become one line that says how many there are, so nothing is silently dropped and nothing shows in English.
 *
 * @example
 * ```ts
 * problemLines(["The state review needs a name of 1 to 120 characters"],
 *   [{ rule: "name-length", part: "state", key: "review", max: 120 }], t);
 * // ["The step review needs a name of 1 to 120 characters."]
 * ```
 *
 * @param problems - the server's English sentences, in order
 * @param rules - the codes in the same order, or fewer (an entry may be missing)
 * @param t - the translation function
 * @returns the lines to show, in order
 */
export function problemLines(problems: readonly string[], rules: readonly unknown[] | undefined, t: Translate): string[] {
  const lines: string[] = [];
  let unknown = 0;
  problems.forEach((problem, index) => {
    const said = ruleEntryText(rules?.[index], t);
    if (said !== null) lines.push(said);
    else if (speaksServerLanguage()) lines.push(problem);
    else unknown += 1;
  });
  if (unknown > 0) lines.push(t("ruleList.unknown", { count: unknown }));
  return lines;
}

/**
 * Reads the members `problems` and `rules` of a refusal.
 *
 * @param error - what the request threw
 * @returns the English sentences and their codes; both empty if the refusal lists no problems
 */
export function problemListOf(error: unknown): { readonly problems: readonly string[]; readonly rules: readonly unknown[] } {
  if (!(error instanceof ApiError)) return { problems: [], rules: [] };
  const problems = Array.isArray(error.properties.problems) ? (error.properties.problems as unknown[]).filter((item): item is string => typeof item === "string") : [];
  const rules = Array.isArray(error.properties.rules) ? (error.properties.rules as unknown[]) : [];
  return { problems, rules };
}

/**
 * Turns a code written with hyphens into camel case, as the catalog's keys are.
 *
 * @param code - the code, for example `header-field`
 * @returns the key part, for example `headerField`
 */
function camel(code: string): string {
  return code.replace(/-([a-z])/g, (_match, letter: string) => letter.toUpperCase());
}

/**
 * Names the input a refusal is about, as the server wrote it in the member `field`.
 *
 * @example
 * ```ts
 * if (problemField(error) === "password") setPasswordError(problemText(error, t));
 * ```
 *
 * @param error - what the request threw
 * @returns the field, for example `password` or `steps[2].name`, or `null` if the refusal names none
 */
export function problemField(error: unknown): string | null {
  if (!(error instanceof ApiError)) return null;
  const field = error.properties.field;
  return typeof field === "string" ? field : null;
}

/**
 * Tells whether the page speaks the language the server writes its texts in, so its sentences may show as they are.
 *
 * @returns whether the page is in English
 */
function speaksServerLanguage(): boolean {
  return (i18n.resolvedLanguage ?? i18n.language ?? "en").startsWith("en");
}
