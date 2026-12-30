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

// compose.swarm.yaml runs as a Docker Swarm stack, such as a Portainer stack on a Swarm environment. docker stack deploy
// refuses entries that only Compose knows (mem_limit, pids_limit) and quietly ignores others (restart, depends_on,
// security_opt, the short tmpfs entry), so the file must name none of them; CI deploys it for real as well
// (scripts/swarm-smoke.sh).

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

const swarm = readFileSync(new URL("../compose.swarm.yaml", import.meta.url), "utf8");
const compose = readFileSync(new URL("../compose.yaml", import.meta.url), "utf8");
const lines = swarm.split("\n").filter((line) => line.trim() !== "" && !line.trimStart().startsWith("#"));

test("compose.swarm.yaml names a Compose format 3 version as its first entry", () => {
  assert.equal(lines[0], 'version: "3.8"');
});

test("compose.swarm.yaml names no entry a stack refuses or ignores", () => {
  for (const key of ["mem_limit", "pids_limit", "restart", "depends_on", "security_opt", "tmpfs", "build", "container_name"]) {
    assert.ok(!new RegExp(`^\\s{4}${key}:`, "m").test(swarm), key);
  }
});

test("compose.swarm.yaml names no hyphen in the message of a required variable", () => {
  // docker stack deploy splits ${NAME:?message} at the first hyphen and takes the rest as a default value: with
  // "openssl rand -base64 32" in the message, the server got "base64 32" as its secret key.
  for (const [entry] of swarm.matchAll(/\$\{[A-Z_]+:\?[^}]*\}/g)) {
    assert.ok(!entry.includes("-"), entry);
  }
});

test("compose.swarm.yaml limits the memory of both services", () => {
  assert.equal(swarm.match(/^\s+memory: \$\{(PROPOSALS|POSTGRES)_MEMORY:-\d+m\}$/gm)?.length, 2);
});

test("compose.swarm.yaml runs the same images and settings as compose.yaml", () => {
  const images = (text) => text.match(/^\s+image: .+$/gm).map((line) => line.trim());
  assert.deepEqual(images(swarm), images(compose));
  const settings = (text) => [...text.matchAll(/^\s{6}([A-Z_]+):/gm)].map((match) => match[1]).sort();
  assert.deepEqual(settings(swarm), settings(compose));
});
