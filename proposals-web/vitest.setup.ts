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
 * Setup of the tests: Testing Library unmounts what a test rendered, and no request leaves the test process.
 *
 * @remarks
 * happy-dom's `fetch` is a real HTTP client, and the page's address is `http://localhost:3000`. A view that loads
 * something its test does not mock would open a connection there. The interceptor answers every such request in the
 * process instead, with a `503` that names the request, exactly as a server that is down would: the view shows its
 * error state, and nothing goes out. A test that cares about a request stubs `fetch`, which replaces this answer.
 *
 * @packageDocumentation
 */

import { cleanup } from "@testing-library/react";
import type { IFetchInterceptor } from "happy-dom";
import { afterEach } from "vitest";

afterEach(() => {
  cleanup();
});

/** The part of happy-dom's window that holds the browser settings. */
interface HappyDomWindow {
  readonly happyDOM?: { readonly settings: { readonly fetch: { interceptor: IFetchInterceptor | null } } };
}

// A test file that runs without a browser environment (`@vitest-environment node`) has no happy-dom to set up.
const happyDom = (globalThis as unknown as HappyDomWindow).happyDOM;
if (happyDom !== undefined) happyDom.settings.fetch.interceptor = {
  beforeAsyncRequest: ({ request, window }) =>
    Promise.resolve(new window.Response(`No server in the tests: ${request.method} ${request.url}`, {
      status: 503,
      statusText: "Service Unavailable",
      headers: { "Content-Type": "text/plain" },
    })),
};
