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

import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";

import { chainsOf, changedFiles, plan, readModules, select, stepsOf, testsFor } from "./check-changed.mjs";

const modules = [
  { path: "proposals-web", pom: "<project/>" },
  { path: "proposals-server", pom: "<dependency><groupId>g</groupId><artifactId>proposals-web</artifactId></dependency>" },
];
const nothing = { scripts: false, web: false, maven: [], nothing: [] };

test("a page runs the checks of the web application alone", () => {
  assert.deepEqual(plan(["proposals-web/src/root.tsx"], modules), { ...nothing, web: true });
});

test("the server runs its module alone", () => {
  assert.deepEqual(plan(["proposals-server/src/main/java/A.java"], modules), { ...nothing, maven: ["proposals-server"] });
});

test("the pom of the web application reaches the server that packs them", () => {
  assert.deepEqual(plan(["proposals-web/pom.xml"], modules), { ...nothing, maven: ["proposals-web", "proposals-server"] });
});

test("the shared build files reach every module, the npm files the web application", () => {
  for (const file of ["pom.xml", ".mvn/jvm.config", "build-config/checkstyle.xml"]) {
    assert.deepEqual(plan([file], modules), { ...nothing, maven: ["proposals-web", "proposals-server"] }, file);
  }
  for (const file of ["package.json", "package-lock.json", ".npmrc"]) {
    assert.deepEqual(plan([file], modules), { ...nothing, web: true }, file);
  }
});

test("the license header reaches both", () => {
  assert.deepEqual(plan(["build-config/license-header.txt"], modules),
    { ...nothing, web: true, maven: ["proposals-web", "proposals-server"] });
});

test("a script runs only the checks of the scripts", () => {
  assert.deepEqual(plan(["scripts/check-changed.mjs"], modules), { ...nothing, scripts: true });
});

test("documentation runs nothing, and a similar name is not a module", () => {
  const files = ["README.md", "decisions/D1.md", "proposals-server-notes.md"];
  assert.deepEqual(plan(files, modules), { ...nothing, nothing: files });
});

test("the steps install packages only when needed and leave the web application out of Maven", () => {
  const commands = (planned, install) => stepsOf(planned, install).map(({ command }) => command.join(" "));
  const planned = { ...nothing, web: true, maven: ["proposals-server"] };
  assert.deepEqual(commands(planned, true), [
    "node proposals-web/scripts/install-workspace.mjs",
    "npm run --silent verify",
    "mvn -B verify -pl proposals-server -am -Dproposals.web.skip",
  ]);
  assert.equal(stepsOf(planned, false).length, 2);
  assert.deepEqual(commands({ ...nothing, scripts: true }, true),
    ["node --test scripts/*.test.mjs", "node proposals-web/scripts/check-license-headers.mjs ."]);
  assert.deepEqual(stepsOf(nothing, true), []);
});

test("changed files are committed, edited, deleted, renamed and new ones, without ignored ones", () => {
  const root = mkdtempSync(join(tmpdir(), "check-changed-"));
  try {
    const git = (...args) => execFileSync("git", ["-c", "user.name=T", "-c", "user.email=t@example.org", ...args], { cwd: root, stdio: "pipe" });
    const write = (file, text) => { writeFileSync(join(root, file), text); };
    git("init", "-q", "-b", "main");
    ["kept", "edited", "deleted", "renamed"].forEach((file) => { write(file, file); });
    write(".gitignore", "ignored\n");
    git("add", ".");
    git("commit", "-qm", "Start.");
    git("switch", "-qc", "work");
    write("committed", "");
    git("add", ".");
    git("commit", "-qm", "Change.");
    write("edited", "other");
    git("rm", "-q", "deleted");
    git("mv", "renamed", "new-name");
    write("ignored", "");
    write("with space ü", "");
    assert.deepEqual(changedFiles(root, "main"),
      ["committed", "deleted", "edited", "new-name", "renamed", "with space ü"].sort());
    assert.throws(() => changedFiles(root, "unknown"));
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});

test("modules come from the root pom without comments", () => {
  const root = mkdtempSync(join(tmpdir(), "check-changed-"));
  try {
    assert.deepEqual(readModules(root), []);
    mkdirSync(join(root, "a"));
    writeFileSync(join(root, "a", "pom.xml"), "<project/>");
    writeFileSync(join(root, "pom.xml"), "<modules><module>a</module><!-- <module>b</module> --></modules>");
    assert.deepEqual(readModules(root), [{ path: "a", pom: "<project/>" }]);
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});

/** A small server: a store, a service that uses it, a page that uses the service, and something else. */
const at = (kind, path) => `proposals-server/src/${kind}/java/de/${path}.java`;
const sources = new Map([
  [at("main", "account/Store"), "class Store {}"],
  [at("main", "account/Service"), "class Service { Store store; }"],
  [at("main", "page/Page"), "class Page { Service service; }"],
  [at("main", "mail/Mail"), "class Mail {}"],
  [at("test", "account/StoreTest"), "class StoreTest {}"],
  [at("test", "account/deep/InsideTest"), "class InsideTest {}"],
  [at("test", "page/PageTest"), "class PageTest { Page page; }"],
  [at("test", "page/ServiceUseTest"), "class ServiceUseTest { Service service; }"],
  [at("test", "mail/MailTest"), "class MailTest extends Base {}"],
  [at("test", "mail/MailIT"), "class MailIT { Helper helper; }"],
  [at("test", "testing/Base"), "class Base { Helper helper; }"],
  [at("test", "testing/Helper"), "class Helper {}"],
  [at("test", "testing/StoreHelper"), "class StoreHelper { Store store; }"],
  [at("main", "mail/Sender"), "class Sender { Mail mail; }"],
  [at("main", "news/News"), "class News { Mail mail; }"],
  [at("test", "news/OverHttpTest"), "class OverHttpTest {}"],
  [at("test", "other/FarTest"), "class FarTest { StoreHelper helper; }"],
]);
const chosen = (...files) => testsFor(files, "proposals-server", sources);

test("a changed class runs the tests of its package and of those that use it, those that name it or a class that uses it, and those of a helper around it", () => {
  assert.deepEqual(chosen(at("main", "account/Store")).run, ["FarTest", "InsideTest", "ServiceUseTest", "StoreTest"]);
  assert.deepEqual(chosen(at("main", "mail/Mail")).run, ["MailIT", "MailTest", "OverHttpTest"]);
});

test("a changed test runs alone, a changed helper runs everything that builds on it", () => {
  assert.deepEqual(chosen(at("test", "account/StoreTest")).run, ["StoreTest"]);
  assert.deepEqual(chosen(at("test", "testing/Helper")).run, ["MailIT", "MailTest"]);
});

test("a deleted class still runs the tests that name it, and a deleted test runs nothing by itself", () => {
  assert.deepEqual(chosen(at("test", "testing/Gone"), at("test", "mail/GoneTest")).run, []);
  assert.deepEqual(testsFor([at("main", "gone/Page")], "proposals-server",
    new Map([...sources].filter(([path]) => path !== at("main", "page/Page")))).run, ["PageTest"]);
});

test("what is no Java class runs every test, and what is left out has a name", () => {
  for (const file of ["proposals-server/pom.xml", "proposals-server/src/main/resources/application.yml", "proposals-server/src/test/resources/a.html",
    "pom.xml", "build-config/checkstyle.xml"]) {
    assert.equal(chosen(file, at("main", "mail/Mail")).run, undefined, file);
  }
  assert.deepEqual(chosen(at("main", "mail/Mail"), "README.md", "proposals-web/src/a.ts").left, ["FarTest", "InsideTest", "PageTest", "ServiceUseTest", "StoreTest"]);
});

test("a module that builds on a changed one runs every test", () => {
  assert.deepEqual(select(["proposals-web/pom.xml"], { ...nothing, maven: ["proposals-web", "proposals-server"] }, "/nowhere"), new Map());
  assert.deepEqual(select([at("main", "mail/Mail")], { ...nothing, maven: ["proposals-server"] }, "/nowhere"),
    new Map([["proposals-server", { run: [], left: [] }]]));
});

test("selected tests go to Maven as patterns, and the jar is built only for its own tests", () => {
  const commands = (tests) => stepsOf({ ...nothing, maven: ["proposals-server"] }, false, new Map([["proposals-server", tests]]))
    .map(({ command }) => command.join(" "));
  const [start, end] = ["mvn -B", "-pl proposals-server -am -Dproposals.web.skip"];
  assert.deepEqual(commands({ run: ["ATest", "BTest"], left: ["CIT"] }), [`${start} test ${end} -Dproposals.tests=**/ATest.java,**/BTest.java`]);
  assert.deepEqual(commands({ run: ["ATest", "CIT"], left: [] }),
    [`${start} verify ${end} -Dproposals.tests=**/ATest.java -Dproposals.tests.jar=**/CIT.java`]);
  assert.deepEqual(commands({ run: ["CIT"], left: ["ATest"] }),
    [`${start} verify ${end} -Dproposals.tests=none -Dproposals.tests.jar=**/CIT.java`]);
  assert.deepEqual(commands({ run: [], left: ["ATest"] }), [`${start} test ${end} -Dproposals.tests=none`]);
  assert.deepEqual(commands({ run: undefined, left: [] }), [`${start} verify ${end}`]);
});

test("the steps of the web application and the Maven build run side by side, the steps of the web application in their order", () => {
  const ci = { command: ["node", "proposals-web/scripts/install-workspace.mjs"], heavy: false };
  const verify = { command: ["npm", "run", "--silent", "verify"], heavy: true };
  const build = { command: ["mvn", "-B", "verify", "-pl", "proposals-server", "-am", "-Dproposals.web.skip"], heavy: true };
  assert.deepEqual(chainsOf([ci, verify, build]), [[ci, verify], [build]]);
  assert.deepEqual(chainsOf([build]), [[build]]);
  assert.deepEqual(chainsOf([ci, verify]), [[ci, verify]]);
  assert.deepEqual(chainsOf([]), []);
});
