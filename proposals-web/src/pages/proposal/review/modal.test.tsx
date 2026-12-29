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
 * The review modal under React's strict mode, which mounts every effect twice in development.
 */

import { render, screen, waitFor } from "@testing-library/react";
import { StrictMode } from "react";
import { describe, expect, it, vi } from "vitest";

import { Modal } from "@/pages/proposal/review/modal.tsx";

describe("the review modal", () => {
  it("stays open when strict mode runs its effect twice", async () => {
    const onClose = vi.fn();
    render(
      <StrictMode>
        <Modal title="Take a position" description={null} onClose={onClose} actions={null}>
          <p>body</p>
        </Modal>
      </StrictMode>,
    );
    await new Promise((resolve) => setTimeout(resolve, 50));
    await waitFor(() => expect((screen.getByRole("dialog") as HTMLDialogElement).open).toBe(true));
    expect(onClose).not.toHaveBeenCalled();
  });
});
