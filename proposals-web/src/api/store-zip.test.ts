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

import { crc32, storeZip } from "@/api/store-zip.ts";

/**
 * Reads a little-endian number from bytes.
 *
 * @param bytes - the bytes
 * @param at - where the number starts
 * @param size - 2 or 4
 * @returns the number
 */
function read(bytes: Uint8Array, at: number, size: 2 | 4): number {
  const view = new DataView(bytes.buffer, bytes.byteOffset);
  return size === 2 ? view.getUint16(at, true) : view.getUint32(at, true);
}

describe("the zip writer", () => {
  it("computes the standard CRC-32", () => {
    expect(crc32(new TextEncoder().encode("123456789"))).toBe(0xcbf43926);
    expect(crc32(new Uint8Array())).toBe(0);
  });

  it("writes stored entries with UTF-8 names, a central directory and its end record", () => {
    const text = new TextEncoder().encode("# Größe\n");
    const zip = storeZip([{ name: "0001-größe.md", bytes: text }]);
    const name = new TextEncoder().encode("0001-größe.md");

    expect(read(zip, 0, 4)).toBe(0x04034b50);
    expect(read(zip, 6, 2) & 0x0800).toBe(0x0800);
    expect(read(zip, 8, 2)).toBe(0);
    expect(read(zip, 14, 4)).toBe(crc32(text));
    expect(read(zip, 18, 4)).toBe(text.length);
    expect(read(zip, 26, 2)).toBe(name.length);
    expect(new TextDecoder().decode(zip.slice(30, 30 + name.length))).toBe("0001-größe.md");
    expect(new TextDecoder().decode(zip.slice(30 + name.length, 30 + name.length + text.length))).toBe("# Größe\n");
    const end = zip.length - 22;
    expect(read(zip, end, 4)).toBe(0x06054b50);
    expect(read(zip, end + 10, 2)).toBe(1);
    expect(read(zip, read(zip, end + 16, 4), 4)).toBe(0x02014b50);
  });
});
