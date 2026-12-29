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
 * Finds the server jar of the checkout's own version, so a leftover jar of another version in `target` is never
 * started by mistake.
 *
 * @remarks
 * `mvn package` without `clean` leaves the jars of earlier versions beside the new one, and their names sort
 * unhelpfully (`0.1.1-SNAPSHOT` before `0.1.1`, `0.1.0` before both). The version in the root `pom.xml` names the one
 * jar that belongs to the sources.
 *
 * @packageDocumentation
 */

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

/** The command that builds the jar, named in every refusal. */
const BUILD = "mvn -B package -DskipTests";

/**
 * Reads the project's own version from the root pom, the `<version>` right after `proposals-parent`.
 *
 * @param pom - the text of the root `pom.xml`
 * @returns the version, such as `0.1.0`
 * @throws Error if the pom names no version for `proposals-parent`
 */
export function pomVersion(pom) {
  const match = /<artifactId>proposals-parent<\/artifactId>\s*<version>([^<\s]+)<\/version>/.exec(pom);
  if (match === null) {
    throw new Error("pom.xml names no version right after <artifactId>proposals-parent</artifactId>");
  }
  return match[1];
}

/**
 * Finds `proposals-server/target/proposals-server-<version>.jar` for the version in the root pom.
 *
 * @param root - the repository's root
 * @returns the jar's path
 * @throws Error if that jar is missing, naming the jars of other versions that are there and the build command
 */
export function serverJar(root) {
  const version = pomVersion(readFileSync(join(root, "pom.xml"), "utf8"));
  const target = join(root, "proposals-server", "target");
  const name = `proposals-server-${version}.jar`;
  if (existsSync(join(target, name))) {
    return join(target, name);
  }
  const others = existsSync(target)
    ? readdirSync(target).filter((entry) => entry.startsWith("proposals-server-") && entry.endsWith(".jar")).sort()
    : [];
  const found = others.length === 0 ? "" : ` There are only jars of other versions: ${others.join(", ")}.`;
  throw new Error(`No ${name} in proposals-server/target for version ${version} of pom.xml.${found} Build it first: ${BUILD}`);
}
