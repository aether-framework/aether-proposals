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
 * Runs the server for development: a PostgreSQL of its own from the binaries the tests unpack, and the built jar on
 * the loopback address. Development only; never a way to run an instance for others.
 *
 * @remarks
 * ```
 * node scripts/dev-server.mjs              # PostgreSQL on 127.0.0.1:15432, the server on 127.0.0.1:8080
 * node scripts/dev-server.mjs --port 8091  # the server on another port
 * node scripts/dev-server.mjs --binaries ../other-checkout/proposals-server/target/postgres/binaries-<hash>
 * node scripts/dev-server.mjs --data ~/proposals-dev/postgres  # keep the cluster in another folder
 * node scripts/dev-server.mjs --database jdbc:postgresql://127.0.0.1:5432/proposals --user proposals --password secret
 * ```
 *
 * Without `--database` the script runs a cluster of its own in `.dev/postgres` at the repository's root (ignored by
 * git), or in the folder `--data` names. It lives outside every `target` folder, so `mvn clean` keeps the development
 * data; delete the folder to start empty. Its binaries are those the server tests unpack
 * (`proposals-server/target/postgres/binaries-*`), which `mvn clean` does delete: a server test run, or
 * `node scripts/check-changed.mjs --all`, unpacks them again, and `--binaries` takes them from another checkout. The jar is `proposals-server/target/proposals-server-<version>.jar` from `mvn package`, of
 * the version in `pom.xml`; a leftover jar of another version is never started. Ctrl+C stops both processes.
 * `node scripts/dev-seed.mjs` fills the instance with XINI's proposals. The setup token is `PROPOSALS_SETUP_TOKEN`
 * from the environment, else the public development token `dev-setup-token`.
 */

import { spawn, spawnSync } from "node:child_process";
import { existsSync, mkdirSync, readdirSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { parseArgs } from "node:util";

import { serverJar } from "./server-jar.mjs";

/** The repository's root. */
const ROOT = resolve(import.meta.dirname, "..");

/** The server module's build folder. */
const TARGET = join(ROOT, "proposals-server", "target");

/** The default folder of the development cluster, outside every build folder so that `mvn clean` keeps it. */
const DEV_DATA = join(ROOT, ".dev", "postgres");

/** A key for the development instance only, never for a real one: it is public. */
const DEV_SECRET_KEY = "ZGV2ZWxvcG1lbnQga2V5IG9mIHRoZSBwcm9wb3NhbHM=";

/** The setup token of the development instance, the one `dev-seed.mjs` sends; public, for development only. */
const DEV_SETUP_TOKEN = "dev-setup-token";

const { values } = parseArgs({
  options: {
    port: { type: "string", default: "8080" },
    "database-port": { type: "string", default: "15432" },
    database: { type: "string" },
    user: { type: "string", default: "proposals" },
    password: { type: "string", default: "" },
    binaries: { type: "string" },
    data: { type: "string" },
  },
});

/**
 * Finds the first entry of a folder whose name starts and ends as given.
 *
 * @param folder - the folder
 * @param prefix - the start of the name
 * @param suffix - the end of the name
 * @returns the entry's path, or `null`
 */
function find(folder, prefix, suffix = "") {
  if (!existsSync(folder)) {
    return null;
  }
  const name = readdirSync(folder).find((entry) => entry.startsWith(prefix) && entry.endsWith(suffix));
  return name === undefined ? null : join(folder, name);
}

/**
 * Starts the development PostgreSQL, creating its cluster on the first run.
 *
 * @returns the running process and the JDBC address of its database
 */
function startDatabase() {
  const binaries = values.binaries ?? find(join(TARGET, "postgres"), "binaries-");
  if (binaries === null) {
    console.error("No PostgreSQL binaries in proposals-server/target/postgres: the server tests unpack them there, and");
    console.error("`mvn clean` deletes them (your development data in .dev/postgres stays). Unpack them again with:");
    console.error("  node scripts/check-changed.mjs --all");
    console.error("or take them from another checkout with --binaries <path to binaries-*>.");
    process.exit(1);
  }
  const data = join(values.data === undefined ? DEV_DATA : resolve(values.data), "data");
  if (!existsSync(join(data, "PG_VERSION"))) {
    mkdirSync(data, { recursive: true });
    const init = spawnSync(join(binaries, "bin", "initdb"), ["-D", data, "-U", values.user, "--auth=trust", "-E", "UTF8", "--no-instructions"], {
      stdio: "inherit",
    });
    if (init.status !== 0) {
      process.exit(init.status ?? 1);
    }
    writeFileSync(join(data, "postgresql.auto.conf"), "listen_addresses = '127.0.0.1'\nunix_socket_directories = ''\nfsync = off\n");
  }
  const port = values["database-port"];
  const database = spawn(join(binaries, "bin", "postgres"), ["-D", data, "-p", port], { stdio: ["ignore", "inherit", "inherit"] });
  return { process: database, url: `jdbc:postgresql://127.0.0.1:${port}/postgres` };
}

let jar;
try {
  jar = serverJar(ROOT);
} catch (error) {
  console.error(error.message);
  process.exit(1);
}

const database = values.database === undefined ? startDatabase() : null;
const url = values.database ?? database?.url ?? "";
// PostgreSQL needs a moment before it takes connections; the server's pool retries until then.
const server = spawn(
  "java",
  [
    "-XX:TieredStopAtLevel=1",
    "-jar",
    jar,
    "--server.address=127.0.0.1",
    `--server.port=${values.port}`,
    `--spring.datasource.url=${url}`,
    `--spring.datasource.username=${values.user}`,
    `--spring.datasource.password=${values.password}`,
    "--spring.datasource.hikari.initialization-fail-timeout=30000",
  ],
  {
    stdio: "inherit",
    env: {
      ...process.env,
      PROPOSALS_SECRET_KEY: process.env.PROPOSALS_SECRET_KEY ?? DEV_SECRET_KEY,
      PROPOSALS_SETUP_TOKEN: process.env.PROPOSALS_SETUP_TOKEN ?? DEV_SETUP_TOKEN,
    },
  },
);

/**
 * Stops both processes and ends this one.
 *
 * @param code - the exit code
 */
function stop(code) {
  server.kill("SIGTERM");
  database?.process.kill("SIGINT");
  process.exitCode = code;
}

process.on("SIGINT", () => stop(0));
process.on("SIGTERM", () => stop(0));
server.on("exit", (code) => {
  database?.process.kill("SIGINT");
  process.exitCode = code ?? 0;
});
database?.process.on("exit", (code) => {
  if (server.exitCode === null) {
    console.error(`PostgreSQL ended (${code}); stopping the server.`);
    server.kill("SIGTERM");
  }
});
