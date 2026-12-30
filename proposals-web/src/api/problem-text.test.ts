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

import { readFileSync, readdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

import { afterEach, describe, expect, it } from "vitest";

import { ApiError } from "./client.ts";
import { knowsProblem, knowsRule, problemField, problemKey, problemLines, problemListOf, problemText, ruleKey } from "./problem-text.ts";
import { changeLanguage, i18n } from "@/i18n/i18n.ts";
import { de } from "@/i18n/locales/de.ts";
import { en } from "@/i18n/locales/en.ts";

/**
 * Reads the names of every problem type the server declares, from its source.
 *
 * @returns the names, for example `project-archived`
 */
function serverProblems(): string[] {
  const here = dirname(fileURLToPath(import.meta.url));
  const source = readFileSync(join(here, "../../../proposals-server/src/main/java/de/splatgames/aether/proposals/server/platform/web/ProblemType.java"), "utf8");
  return [...source.matchAll(/^\s+[A-Z_]+\("([a-z-]+)", "/gm)].map((match) => match[1] ?? "");
}

/** The server's production sources, relative to this file. */
const SERVER_SOURCES = "../../../proposals-server/src/main/java/de/splatgames/aether/proposals/server";

/**
 * Reads every server source file once.
 *
 * @returns the files' texts
 */
function serverSources(): string[] {
  const root = join(dirname(fileURLToPath(import.meta.url)), SERVER_SOURCES);
  return readdirSync(root, { recursive: true, encoding: "utf8" })
    .filter((path) => path.endsWith(".java"))
    .map((path) => readFileSync(join(root, path), "utf8"));
}

/**
 * Reads the code of every validation rule the server names, from the refusals that name a field and a rule and from
 * the broken rules of a list.
 *
 * @returns the codes, for example `password-too-short`
 */
function serverRules(): string[] {
  const rules = new Set<string>();
  for (const source of serverSources()) {
    for (const match of source.matchAll(/ApiException\.invalid\("[A-Za-z0-9.[\]]+",\s*"([a-z-]+)"/g)) rules.add(match[1] ?? "");
    for (const match of source.matchAll(/RuleBreach\.of\("([a-z-]+)"/g)) rules.add(match[1] ?? "");
  }
  return [...rules].sort();
}

/**
 * Reads the codes of the reasons a move between steps is refused, from the server's source.
 *
 * @returns the codes, for example `review-period`
 */
function serverRefusalReasons(): string[] {
  const here = dirname(fileURLToPath(import.meta.url));
  const source = readFileSync(join(here, SERVER_SOURCES, "proposal/workflow/RefusalReason.java"), "utf8");
  return [...source.matchAll(/@JsonProperty\("([a-z-]+)"\)/g)].map((match) => match[1] ?? "");
}

afterEach(async () => {
  await changeLanguage("en");
});

describe("problem texts", () => {
  it("has a sentence for every problem type the server declares, and none it does not", () => {
    const declared = serverProblems();
    expect(declared.length).toBeGreaterThan(40);
    for (const problem of declared) expect(knowsProblem(problem), problem).toBe(true);
    expect(Object.keys(en.problem).sort()).toEqual(declared.map((problem) => problemKey(problem).slice("problem.".length)).sort());
  });

  it("answers in the person's language instead of the server's English", async () => {
    const archived = new ApiError({ kind: "conflict", status: 409, problem: "project-archived", detail: "The project X is archived" });
    expect(problemText(archived, i18n.t)).toBe("This project is archived; it can be read but not changed.");
    await changeLanguage("de");
    expect(problemText(archived, i18n.t)).toBe("Dieses Projekt ist archiviert; man kann es lesen, aber nicht ändern.");
  });

  it("has an English and a German sentence for every validation rule the server names, and none it does not", () => {
    const declared = serverRules();
    expect(declared.length).toBeGreaterThanOrEqual(40);
    for (const rule of declared) expect(knowsRule(rule), rule).toBe(true);
    const keys = declared.map((rule) => ruleKey(rule).slice("rule.".length)).sort();
    expect(Object.keys(en.rule).sort()).toEqual(keys);
    expect(Object.keys(de.rule).sort()).toEqual(keys);
  });

  it("has a German sentence for every reason the server refuses a move between steps", () => {
    const reasons = serverRefusalReasons();
    expect(reasons.length).toBeGreaterThan(5);
    for (const reason of reasons) {
      expect(Object.hasOwn(en.review, `refusal_${reason}`), reason).toBe(true);
      expect(Object.hasOwn(de.review, `refusal_${reason}`), reason).toBe(true);
    }
  });

  it("says a broken rule in German with the values the refusal carries, and names its field", async () => {
    const short = new ApiError({ kind: "invalid", status: 422, detail: "The password needs at least 10 characters", properties: { field: "password", rule: "password-too-short", min: 10 } });
    expect(problemField(short)).toBe("password");
    expect(problemText(short, i18n.t)).toBe("A password needs at least 10 characters.");
    await changeLanguage("de");
    expect(problemText(short, i18n.t)).toBe("Ein Passwort braucht mindestens 10 Zeichen.");
  });

  it("never shows the server's English on a German page, so the caller says it in its own words", async () => {
    await changeLanguage("de");
    expect(problemText(new ApiError({ kind: "invalid", status: 422, detail: "The name is longer than 80 characters", properties: { field: "name" } }), i18n.t)).toBeNull();
    expect(problemText(new ApiError({ kind: "invalid", status: 422, problem: "brand-new", detail: "Detail", title: "Title" }), i18n.t)).toBeNull();
    expect(problemText(new ApiError({ kind: "invalid", status: 422, properties: { rule: "brand-new-rule" }, detail: "Detail" }), i18n.t)).toBeNull();
  });

  it("says a template's problems in German, with the parts in words, and shows the server's sentence for the ones it has no words for", async () => {
    const refusal = new ApiError({
      kind: "invalid",
      status: 422,
      problem: "template-invalid",
      properties: {
        problems: ["The state review needs a name of 1 to 120 characters", "A template has 1 to 30 states, not 0", "Something brand new", "Something else new"],
        rules: [{ rule: "name-length", part: "state", key: "review", max: 120 }, { rule: "part-count", parts: "states", min: 1, max: 30, count: 0 }, { rule: "brand-new" }],
      },
    });
    const list = problemListOf(refusal);
    expect(problemLines(list.problems, list.rules, i18n.t)).toEqual(["The step review needs a name of 1 to 120 characters.", "A template has 1 to 30 steps, not 0.", "Something brand new", "Something else new"]);
    await changeLanguage("de");
    expect(problemLines(list.problems, list.rules, i18n.t)).toEqual([
      "Der Schritt review braucht einen Namen mit 1 bis 120 Zeichen.",
      "Eine Vorlage hat 1 bis 30 Schritte, nicht 0.",
      "Something brand new",
      "Something else new",
    ]);
  });

  it("says what is wrong with the changes of a new template version by the parts' names, never their keys", async () => {
    const problems = ["The change retire-section of summary names a section the new version still has", "A template version lists at most 200 changes, not 201"];
    const rules = [
      { rule: "template-change-still-present", change: "retire-section", key: "summary", part: "section", name: "Summary" },
      { rule: "template-changes-too-many", max: 200, count: 201 },
    ];
    await changeLanguage("de");
    expect(problemLines(problems, rules, i18n.t)).toEqual([
      "Der Abschnitt „Summary“ soll umbenannt oder entfernt werden, steht unter dem bisherigen technischen Namen aber noch in der Vorlage. Hol den veröffentlichten Teil mit „Zurückholen“ zurück, statt ihn neu anzulegen, oder entferne die Kopie.",
      "Eine neue Version kann höchstens 200 Teile auf einmal umbenennen oder entfernen, nicht 201. Veröffentliche erst einen Teil deiner Änderungen, dann den Rest.",
    ]);
    for (const line of problemLines(problems, rules, i18n.t)) expect(line).not.toContain("retire-section");
  });

  it("has words for every kind of template part the server names", () => {
    const parts = new Set<string>();
    for (const source of serverSources()) for (const match of source.matchAll(/(?:key|name|help|requiredFrom)\(problems, "([a-z ]+)"/g)) parts.add((match[1] ?? "").replace(/ ([a-z])/g, (_m, letter: string) => letter.toUpperCase()));
    expect([...parts].sort()).toEqual(Object.keys(en.rulePart).sort());
    expect(Object.keys(de.rulePart).sort()).toEqual(Object.keys(en.rulePart).sort());
    expect(Object.keys(de.ruleParts).sort()).toEqual(Object.keys(en.ruleParts).sort());
  });

  it("keeps the server's detail, then its title, for a problem it does not know, and says nothing for other failures", () => {
    expect(problemText(new ApiError({ kind: "invalid", status: 422, problem: "brand-new", detail: "Detail", title: "Title" }), i18n.t)).toBe("Detail");
    expect(problemText(new ApiError({ kind: "invalid", status: 422, title: "Title" }), i18n.t)).toBe("Title");
    expect(problemText(new ApiError({ kind: "server", status: 500 }), i18n.t)).toBeNull();
    expect(problemText(new Error("boom"), i18n.t)).toBeNull();
  });
});
