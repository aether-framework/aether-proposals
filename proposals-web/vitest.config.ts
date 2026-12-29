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

import { availableParallelism } from "node:os";
import { fileURLToPath, URL } from "node:url";

import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

/**
 * Runs the tests of the browser application in happy-dom.
 *
 * @remarks
 * Tests sit next to their sources as `*.test.ts` and `*.test.tsx`. The `test` script loads this file with
 * `--configLoader native`, so no bundled copy of it lands in `node_modules/.vite-temp`, and every cache lives under
 * `target/`.
 */
export default defineConfig({
  plugins: [react()],
  // Vitest keeps its results and Vite's pre-bundled dependencies under target/, which `mvn clean` removes, never in
  // node_modules: `npm ci` replaces node_modules and must not meet files a test run left there.
  cacheDir: "target/vite-cache",
  resolve: {
    alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
  },
  test: {
    environment: "happy-dom",
    include: ["src/**/*.test.{ts,tsx}"],
    setupFiles: ["./vitest.setup.ts"],
    passWithNoTests: false,
    // The transformed modules are cached beside Vite's cache under target/, not in the workspace's node_modules.
    fsModuleCachePath: fileURLToPath(new URL("./target/vitest-module-cache", import.meta.url)),
    testTimeout: 10_000,
    hookTimeout: 10_000,
    // At most four test files run at a time. Every worker starts its own happy-dom and evaluates React and the module
    // graph again, so workers beyond a few add start-up work rather than speed, and the build runs these tests beside
    // the other checks and the Java modules.
    maxWorkers: Math.min(4, Math.max(1, availableParallelism() - 1)),
  },
});
