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
 * Proves that the first migration builds exactly the schema the migrations before 0.1.0 built step by step: it takes
 * those migrations from a git revision, runs them on one empty PostgreSQL database and `V1__initial_schema.sql` on
 * another, and compares the tables, columns, constraints, indexes, sequences, functions, triggers, comments, grants
 * and rows of both. The comparison is `SchemaEquivalenceTest`; its other check compares the first migration with the
 * record `schema-v1.txt` on every build, and this script proves that record against the old migrations.
 *
 * @remarks
 * ```
 * node scripts/schema-equivalence.mjs              # the migrations of the last commit before they were folded
 * node scripts/schema-equivalence.mjs --rev <rev>  # the migrations of another revision
 * ```
 *
 * The old migrations land in `proposals-server/target/schema-chain`. On a difference the test fails and leaves both
 * texts in `proposals-server/target/schema-equivalence` (`chain.txt` and `v1.txt`) for a diff. Needs the git history
 * of the repository and the PostgreSQL binaries the server tests unpack.
 */

import { spawnSync } from "node:child_process";
import { mkdirSync, rmSync } from "node:fs";
import { join, resolve } from "node:path";
import { parseArgs } from "node:util";

/** The repository's root. */
const ROOT = resolve(import.meta.dirname, "..");

/** The last commit whose migrations were the steps that version 1 folds into one. */
const LAST_CHAIN = "405a4e93b06f84be44f66c110bb2004203ae852c";

/** The migrations' folder, relative to the root. */
const MIGRATIONS = "proposals-server/src/main/resources/db/migration";

const { values } = parseArgs({ options: { rev: { type: "string", default: LAST_CHAIN } } });

const chain = join(ROOT, "proposals-server", "target", "schema-chain");
rmSync(chain, { recursive: true, force: true });
mkdirSync(chain, { recursive: true });

const archive = spawnSync("git", ["archive", "--format=tar", values.rev, MIGRATIONS], { cwd: ROOT, maxBuffer: 1 << 28 });
if (archive.status !== 0) {
  console.error(`git archive of ${values.rev} failed: ${archive.stderr.toString().trim()}`);
  process.exit(1);
}
const strip = MIGRATIONS.split("/").length;
const untar = spawnSync("tar", ["-x", "-C", chain, `--strip-components=${strip}`], { input: archive.stdout });
if (untar.status !== 0) {
  console.error(`unpacking the migrations failed: ${untar.stderr.toString().trim()}`);
  process.exit(1);
}

const test = spawnSync(
  "mvn",
  [
    "-B",
    "test",
    "-pl",
    "proposals-server",
    "-am",
    "-Dproposals.web.skip",
    "-Dproposals.tests=**/SchemaEquivalenceTest.java",
    `-Dproposals.schema.chain=${chain}`,
  ],
  { cwd: ROOT, stdio: "inherit", shell: process.platform === "win32" },
);
process.exit(test.status ?? 1);
