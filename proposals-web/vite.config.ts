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

import { fileURLToPath, URL } from "node:url";

import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

/**
 * Builds the browser application into the jar's static resources, where the Aether Proposals server serves it from.
 *
 * @remarks
 * In development `npm run dev` serves the application with hot reload and forwards the API, its description and the
 * health check to a server on `http://127.0.0.1:8080`, or to the address in the `PROPOSALS_SERVER` environment
 * variable.
 *
 * The npm scripts load this file with `--configLoader native`, Node's own TypeScript support, so Vite writes no
 * bundled copy of it into `node_modules/.vite-temp`.
 */
const server = process.env.PROPOSALS_SERVER ?? "http://127.0.0.1:8080";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  // Vite's pre-bundled dependencies live under target/, which `mvn clean` removes, never in node_modules: `npm ci`
  // replaces node_modules and must not meet files a build left there.
  cacheDir: "target/vite-cache",
  resolve: {
    alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
  },
  build: {
    outDir: "target/classes/static",
    emptyOutDir: true,
  },
  server: {
    // Listen on every address: in a dev container the IDE forwards the port over IPv4, and Vite would otherwise bind
    // only to the IPv6 loopback and send nothing.
    host: true,
    strictPort: true,
    proxy: {
      "/api": server,
      "/actuator": server,
      // Agents connect here; the page shows this origin as their address, so the dev server must pass it on.
      "/mcp": server,
    },
  },
});
