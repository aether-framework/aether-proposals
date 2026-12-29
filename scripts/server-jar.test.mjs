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
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";

import { pomVersion, serverJar } from "./server-jar.mjs";

const POM = `<project>
    <parent><artifactId>spring-boot-starter-parent</artifactId><version>4.0.0</version></parent>
    <groupId>de.splatgames.aether.proposals</groupId>
    <artifactId>proposals-parent</artifactId>
    <version>0.1.1</version>
</project>
`;

/**
 * Runs a check against a fresh repository root with the given pom and jars.
 *
 * @param jars - the file names in proposals-server/target
 * @param check - receives the root
 */
function withRoot(jars, check) {
  const root = mkdtempSync(join(tmpdir(), "server-jar-"));
  try {
    writeFileSync(join(root, "pom.xml"), POM);
    mkdirSync(join(root, "proposals-server", "target"), { recursive: true });
    for (const jar of jars) {
      writeFileSync(join(root, "proposals-server", "target", jar), "");
    }
    check(root);
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

test("the version is the project's own, not the parent's", () => {
  assert.equal(pomVersion(POM), "0.1.1");
});

test("the jar of the pom's version wins over a leftover of another version", () => {
  withRoot(["proposals-server-0.1.0.jar", "proposals-server-0.1.1-SNAPSHOT.jar", "proposals-server-0.1.1.jar"], (root) => {
    assert.equal(serverJar(root), join(root, "proposals-server", "target", "proposals-server-0.1.1.jar"));
  });
});

test("only jars of other versions are refused, naming them and the build", () => {
  withRoot(["proposals-server-0.1.0.jar"], (root) => {
    assert.throws(() => serverJar(root), (error) => error.message.includes("proposals-server-0.1.1.jar")
      && error.message.includes("proposals-server-0.1.0.jar") && error.message.includes("mvn"));
  });
});

test("no jar at all is refused with the build command", () => {
  withRoot([], (root) => {
    assert.throws(() => serverJar(root), /mvn -B package -DskipTests/);
  });
});

test("a pom without a version is refused", () => {
  assert.throws(() => pomVersion("<project><artifactId>proposals-parent</artifactId></project>"), /version/);
});
