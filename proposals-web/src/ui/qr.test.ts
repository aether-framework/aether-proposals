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

import { describe, expect, it } from "vitest";

import { formatBits, qrModules, reedSolomon, versionBits } from "@/ui/qr.ts";

describe("the QR code encoder", () => {
  it("computes the standard's error correction of HELLO WORLD at 1-M", () => {
    const data = [32, 91, 11, 120, 209, 114, 220, 77, 67, 64, 236, 17, 236, 17, 236, 17];
    expect(reedSolomon(data, 10)).toEqual([196, 35, 39, 119, 235, 215, 231, 226, 93, 23]);
  });

  it("computes the standard's format and version bits", () => {
    expect(formatBits(0).toString(2).padStart(15, "0")).toBe("101010000010010");
    expect(formatBits(5).toString(2).padStart(15, "0")).toBe("100000011001110");
    expect(formatBits(7).toString(2).padStart(15, "0")).toBe("100101010100000");
    expect(versionBits(7).toString(2).padStart(18, "0")).toBe("000111110010010100");
  });

  it("draws the finder, timing and dark modules at their places and grows with the text", () => {
    const address = "otpauth://totp/Aether%20Proposals:dev?secret=JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP&issuer=Aether%20Proposals";
    const grid = qrModules(address);
    expect(grid).not.toBeNull();
    const modules = grid ?? [];
    const size = modules.length;
    expect((size - 17) % 4).toBe(0);
    for (const [x, y] of [
      [0, 0],
      [size - 7, 0],
      [0, size - 7],
    ] as const) {
      expect(modules[y]?.[x]).toBe(true);
      expect(modules[y + 1]?.[x + 1]).toBe(false);
      expect(modules[y + 3]?.[x + 3]).toBe(true);
    }
    for (let i = 8; i < size - 8; i++) expect(modules[6]?.[i]).toBe(i % 2 === 0);
    expect(modules[size - 8]?.[8]).toBe(true);
    expect(qrModules("a")?.length).toBe(21);
    expect(qrModules("x".repeat(300))).toBeNull();
  });
});
