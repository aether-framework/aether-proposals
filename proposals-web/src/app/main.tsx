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
 * Entry point of the browser application: sets the language, the theme and how the glass is drawn, then mounts the
 * application into the `#root` element of `index.html`.
 *
 * @packageDocumentation
 */

import { StrictMode } from "react";
import { createRoot } from "react-dom/client";

import { App } from "@/app/app.tsx";
import { applyRendering } from "@/glass/rendering.ts";
import "@/i18n/i18n.ts";
import "@/styles/index.css";
import { applyTheme } from "@/theme/theme.ts";

applyTheme();
applyRendering();

const root = document.getElementById("root");
if (root === null) {
  throw new Error("index.html has no element with the id 'root'");
}
createRoot(root).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
