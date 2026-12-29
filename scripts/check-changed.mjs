#!/usr/bin/env node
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
 * Runs the checks of what a change touches: the fast loop while working.
 *
 * @remarks
 * ```
 * node scripts/check-changed.mjs                 # against main
 * node scripts/check-changed.mjs --base feature  # against another branch or commit
 * node scripts/check-changed.mjs --list          # print the plan, run nothing
 * node scripts/check-changed.mjs --all           # every test of the modules and of the web application, not only those near the change
 * ```
 *
 * Changed is every file that differs between the merge base with `--base` and the working tree, new files included.
 *
 * | Changed file | What runs |
 * |---|---|
 * | `proposals-web/` except its `pom.xml`, the root npm files, the license header | `npm run verify` |
 * | a Java file of a Maven module | the build of the module with the tests near the change, without the web application |
 * | any other file of a Maven module | `mvn verify` for the module and the modules that depend on it, without the web application |
 * | the root `pom.xml`, `.mvn/`, `build-config/` | `mvn verify` for all modules, without the web application |
 * | `scripts/` | its own tests and the header check |
 * | anything else | nothing |
 *
 * Near a changed class are the tests of its package and below, those of the packages that use it, the tests that name it or a class that
 * names it, and the tests that build on a test helper that names it. That is read from the text of the sources, so it finds too much rather than too little; what works
 * through the whole application without naming the class is left to the gate. The script says which tests it left out.
 *
 * `npm run verify` includes the tests of `scripts/`. The application inside the jar is the gate's job. Builds take a slot of
 * the machine through `.claude/kit/heavy.sh` where that exists. The steps of the web application and the Maven build run side by side,
 * each in a slot of its own, and each prints its output whole when it ends: Maven builds without the web application, so neither
 * waits for the other. The exit code is 0 when every step passed, 1 when one failed, and 2 for a wrong command line or base.
 *
 * @packageDocumentation
 */

import { execFileSync, spawn } from "node:child_process";
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { basename, dirname, join } from "node:path";
import { parseArgs } from "node:util";
import { pathToFileURL } from "node:url";

/** The npm package with the browser application, which is also a Maven module that packs it. */
const WEB = "proposals-web";

/** Root files that decide how the browser application is installed and checked. */
const WEB_FILES = new Set(["package.json", "package-lock.json", ".npmrc", "build-config/license-header.txt"]);

/**
 * A Maven module of the reactor.
 *
 * @typedef {object} Module
 * @property {string} path - its directory, relative to the root
 * @property {string} pom - the text of its `pom.xml`
 */

/**
 * Reads the modules the root `pom.xml` lists.
 *
 * @param root - the absolute repository root
 * @returns the modules, empty while there is no `pom.xml`
 */
export function readModules(root) {
  const pom = join(root, "pom.xml");
  if (!existsSync(pom)) {
    return [];
  }
  const text = readFileSync(pom, "utf8").replace(/<!--[\s\S]*?-->/g, "");
  return Array.from(text.matchAll(/<module>\s*([^<\s]+)\s*<\/module>/g), ([, path]) => ({
    path,
    pom: readFileSync(join(root, path, "pom.xml"), "utf8").replace(/<!--[\s\S]*?-->/g, ""),
  }));
}

/**
 * Adds the modules that depend on the selected ones, directly or through others.
 *
 * @param modules - every module
 * @param selected - the paths of the changed modules
 * @returns the paths of all affected modules, in the order of the reactor
 */
export function withDependents(modules, selected) {
  const affected = new Set(selected);
  for (let size = -1; size !== affected.size;) {
    size = affected.size;
    for (const { path, pom } of modules) {
      const dependencies = Array.from(pom.matchAll(/<dependency>[\s\S]*?<artifactId>\s*([^<\s]+)/g), (match) => match[1]);
      if (dependencies.some((name) => affected.has(name))) {
        affected.add(path);
      }
    }
  }
  return modules.map(({ path }) => path).filter((path) => affected.has(path));
}

/**
 * Decides what runs for a change.
 *
 * @param files - the changed files, relative to the root, with forward slashes
 * @param modules - the Maven modules
 * @returns whether the checks of `scripts/` and of the web application run, the Maven modules to verify, and the files that need
 *   nothing
 */
export function plan(files, modules) {
  const result = { scripts: false, web: false, maven: [], nothing: [] };
  const changed = new Set();
  for (const file of files) {
    let used = false;
    if (file.startsWith("scripts/")) {
      result.scripts = true;
      used = true;
    }
    if (WEB_FILES.has(file) || file.startsWith(`${WEB}/`) && file !== `${WEB}/pom.xml`) {
      result.web = true;
      used = true;
    } else {
      const everything = file === "pom.xml" || file.startsWith(".mvn/") || file.startsWith("build-config/");
      const touched = modules.filter(({ path }) => everything || file.startsWith(`${path}/`));
      touched.forEach(({ path }) => changed.add(path));
      used ||= touched.length > 0;
    }
    if (file === "build-config/license-header.txt") {
      modules.forEach(({ path }) => changed.add(path));
    }
    if (!used) {
      result.nothing.push(file);
    }
  }
  result.maven = withDependents(modules, changed);
  return result;
}

/**
 * The tests of a module that run for a change.
 *
 * @typedef {object} Selection
 * @property {string[] | undefined} run - the names of the test classes, or nothing where all of them run
 * @property {string[]} left - the names of those that do not run
 */

/** The name of a class, from its file. */
const classOf = (file) => basename(file, ".java");

/**
 * Finds the tests near a change.
 *
 * @param files - the changed files, relative to the root, with forward slashes
 * @param path - the module
 * @param sources - the text of every Java file of the module, by its path from the root
 * @returns the tests that run and those that do not
 */
export function testsFor(files, path, sources) {
  const [main, tests] = ["main", "test"].map((kind) => `${path}/src/${kind}/java/`);
  const isTest = (file) => file.startsWith(tests) && /(?:Test|IT)\.java$/.test(file);
  const all = Array.from(sources.keys()).filter(isTest);
  const shared = (file) => WEB_FILES.has(file) ? file.startsWith("build-config/") : file === "pom.xml" || /^(?:\.mvn|build-config)\//.test(file);
  const changed = files.filter((file) => shared(file) || file.startsWith(`${path}/`));
  if (changed.some((file) => !file.endsWith(".java") || !file.startsWith(main) && !file.startsWith(tests))) {
    return { run: undefined, left: [] };
  }
  const words = new Map(Array.from(sources, ([file, text]) => [file, new Set(text.match(/\w+/g))]));
  /** The files of a source folder that name one of the classes. */
  const naming = (folder, classes) => Array.from(sources.keys()).filter((file) => file.startsWith(folder)
    && classes.some((name) => name !== classOf(file) && words.get(file).has(name)));
  const [seeds, changedTests] = [main, tests].map((folder) => changed.filter((file) => file.startsWith(folder)));
  const names = seeds.map(classOf);
  const using = naming(main, names);
  const users = using.map(classOf);
  const packages = [...seeds, ...using].map((file) => tests + dirname(file.slice(main.length)));
  const near = new Set([
    ...all.filter((file) => packages.some((folder) => file.startsWith(`${folder}/`))),
    ...naming(tests, [...names, ...users]).filter(isTest),
  ]);
  // A test may build on a helper, which builds on another one, or on another test.
  const helpers = new Set([...changedTests, ...naming(tests, names)]);
  for (let size = -1; size !== helpers.size;) {
    size = helpers.size;
    naming(tests, Array.from(helpers, classOf)).forEach((file) => { helpers.add(file); });
  }
  Array.from(helpers).filter((file) => isTest(file) && sources.has(file)).forEach((file) => { near.add(file); });
  return { run: Array.from(near, classOf).sort(), left: all.filter((file) => !near.has(file)).map(classOf).sort() };
}

/**
 * Reads the Java files of a module.
 *
 * @param root - the absolute repository root
 * @param path - the module
 * @returns their text by their path from the root, with forward slashes
 */
export function readSources(root, path) {
  const sources = new Map();
  for (const folder of [`${path}/src/main/java`, `${path}/src/test/java`]) {
    if (existsSync(join(root, folder))) {
      for (const file of readdirSync(join(root, folder), { recursive: true })) {
        if (file.endsWith(".java")) {
          sources.set(`${folder}/${file.replaceAll("\\", "/")}`, readFileSync(join(root, folder, file), "utf8"));
        }
      }
    }
  }
  return sources;
}

/**
 * Chooses the tests of the Maven modules of a plan.
 *
 * @param files - the changed files, relative to the root
 * @param planned - the plan
 * @param root - the absolute repository root
 * @returns the selection of each module; none where a module builds on another one that changed, so that all of its tests run
 */
export function select(files, planned, root) {
  return new Map(planned.maven.length > 1 ? [] : planned.maven.map((path) => [path, testsFor(files, path, readSources(root, path))]));
}

/**
 * Writes the command line that builds Maven modules.
 *
 * @param modules - the paths of the modules
 * @param selections - the tests of each of them; a module that is missing here runs all of its tests
 * @returns the command line
 */
function maven(modules, selections) {
  const run = modules.flatMap((path) => selections.get(path)?.run ?? [undefined]);
  const all = run.includes(undefined);
  const patterns = (names) => names.map((name) => `**/${name}.java`).join(",") || "none";
  const [jar, plain] = [true, false].map((wanted) => run.filter((name) => name !== undefined && name.endsWith("IT") === wanted));
  return [
    // The tests of the jar need the jar, and every other goal would build it for nothing.
    "mvn", "-B", all || jar.length > 0 ? "verify" : "test", "-pl", modules.join(","), "-am", "-Dproposals.web.skip",
    ...(all ? [] : [`-Dproposals.tests=${patterns(plain)}`]),
    ...(all || jar.length === 0 ? [] : [`-Dproposals.tests.jar=${patterns(jar)}`]),
  ];
}

/**
 * Turns a plan into command lines.
 *
 * @param planned - the plan
 * @param install - whether the npm packages have to be installed first
 * @param selections - the tests that run in each Maven module; a module that is missing here runs all of them
 * @returns the steps in order, each with its command line and whether it needs a slot of the machine
 */
export function stepsOf(planned, install, selections = new Map()) {
  const steps = [];
  if (planned.scripts && !planned.web) {
    steps.push({ command: ["node", "--test", "scripts/*.test.mjs"], heavy: false });
    steps.push({ command: ["node", `${WEB}/scripts/check-license-headers.mjs`, "."], heavy: false });
  }
  if (planned.web) {
    if (install) {
      steps.push({ command: ["node", `${WEB}/scripts/install-workspace.mjs`], heavy: false });
    }
    steps.push({ command: ["npm", "run", "--silent", "verify"], heavy: true });
  }
  if (planned.maven.length > 0) {
    steps.push({ command: maven(planned.maven, selections), heavy: true });
  }
  return steps;
}

/**
 * Puts the steps into chains that run side by side: the steps of the web application and scripts in their order, and the Maven
 * build, which builds without the web application and so needs none of them.
 *
 * @param steps - the steps in order, as {@link stepsOf} gives them
 * @returns the chains that have steps, the one of the web application first
 */
export function chainsOf(steps) {
  const isMaven = ({ command }) => command[0] === "mvn";
  return [steps.filter((step) => !isMaven(step)), steps.filter(isMaven)].filter((chain) => chain.length > 0);
}

/**
 * Lists the files that differ from the base.
 *
 * @param root - the absolute repository root
 * @param base - the branch or commit to compare with
 * @returns the paths relative to the root: changed, deleted and both names of renamed files, and new files
 * @throws Error if git does not know the base
 */
export function changedFiles(root, base) {
  const git = (...args) => execFileSync("git", args, { cwd: root, encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] });
  const mergeBase = git("merge-base", base, "HEAD").trim();
  const tracked = git("diff", "--name-only", "--no-renames", "-z", mergeBase);
  const untracked = git("ls-files", "--others", "--exclude-standard", "-z");
  return [...new Set(`${tracked}${untracked}`.split("\0").filter((file) => file !== ""))].sort();
}

/**
 * Tells whether the installed packages are missing or older than the lock file.
 *
 * @param root - the absolute repository root
 * @returns whether `npm ci` has to run
 */
function needsInstall(root) {
  const installed = join(root, "node_modules", ".proposals-install");
  return !existsSync(installed) || statSync(installed).mtimeMs < statSync(join(root, "package-lock.json")).mtimeMs;
}

/**
 * Runs one step and prints its output whole when it ends, so that steps side by side do not mix their lines.
 *
 * @param root - the absolute repository root
 * @param step - the step
 * @returns a promise whether it passed
 */
function run(root, { command, heavy }) {
  const windows = process.platform === "win32";
  const wrapper = join(root, ".claude", "kit", "heavy.sh");
  const [program, ...args] = heavy && !windows && existsSync(wrapper) ? [wrapper, ...command] : command;
  const child = spawn(program === "node" ? process.execPath : program, args, { cwd: root, stdio: ["ignore", "pipe", "pipe"], shell: windows });
  const output = [];
  child.stdout.on("data", (chunk) => { output.push(chunk); });
  child.stderr.on("data", (chunk) => { output.push(chunk); });
  return new Promise((done) => {
    child.on("error", (error) => { output.push(Buffer.from(`${error.message}\n`)); });
    child.on("close", (code) => {
      process.stdout.write(`\n> ${command.join(" ")}\n`);
      process.stdout.write(Buffer.concat(output));
      done(code === 0);
    });
  });
}

/**
 * Plans and runs the checks.
 *
 * @returns a promise of the exit code
 */
async function main() {
  const root = dirname(import.meta.dirname);
  let options;
  let files;
  try {
    options = parseArgs({ options: { base: { type: "string", default: "main" }, list: { type: "boolean", default: false }, all: { type: "boolean", default: false } } }).values;
    files = changedFiles(root, options.base);
  } catch (error) {
    console.error(String(error.stderr ?? "").trim() || error.message);
    return 2;
  }
  const planned = plan(files, readModules(root));
  const selections = options.all ? new Map() : select(files, planned, root);
  const steps = stepsOf(planned, needsInstall(root), selections);
  console.log(`Changed files against ${options.base}: ${files.length}, without a check: ${planned.nothing.length}.`);
  if (steps.length === 0) {
    console.log("Nothing to run.");
  }
  for (const [path, { run: near, left }] of selections) {
    if (left.length > 0) {
      console.log(`${path}: ${near.length} of ${near.length + left.length} test classes are near the change. Left out, --all runs them: ${left.join(", ")}.`);
    }
  }
  if (options.list) {
    steps.forEach(({ command }) => { console.log(`  ${command.join(" ")}`); });
    return 0;
  }
  const summary = [];
  const began = Date.now();
  steps.forEach(({ command }) => { console.log(`  starts: ${command.join(" ")}`); });
  await Promise.all(chainsOf(steps).map(async (chain) => {
    for (const step of chain) {
      const started = Date.now();
      const passed = await run(root, step);
      summary.push(`${passed ? "passed" : "FAILED"}  ${((Date.now() - started) / 1000).toFixed(1)} s  ${step.command.join(" ")}`);
      if (!passed && step.command[1].endsWith("install-workspace.mjs")) {
        break;
      }
    }
  }));
  summary.push(`${((Date.now() - began) / 1000).toFixed(1)} s in all`);
  console.log(`\n${summary.join("\n")}`);
  return summary.some((line) => line.startsWith("FAILED")) ? 1 : 0;
}

if (process.argv[1] !== undefined && import.meta.url === pathToFileURL(process.argv[1]).href) {
  process.exitCode = await main();
}
