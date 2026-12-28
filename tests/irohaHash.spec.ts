import { describe, expect, it } from "vitest";
import { NetworkId } from "@iroha/iroha-js";
import {
  hashContent,
  hashLiteralFromBytes,
  hashLiteralToHex,
  isHashLiteral,
} from "@/utils/irohaHash";

const LITERAL =
  "hash:4978D0BD15FC32B834672B27BBD8A03653B1DF060A1EEE7E9374D29AF3886D91#6774";

describe("Iroha hash literals", () => {
  it("frames bytes exactly like the SDK", () => {
    const body = LITERAL.slice(5, 69);
    const bytes = Uint8Array.from(body.match(/.{2}/gu) ?? [], (pair) =>
      Number.parseInt(pair, 16),
    );
    expect(hashLiteralFromBytes(bytes)).toBe(LITERAL);
    expect(NetworkId.parse(hashContent(new Uint8Array([1, 2]))).literal).toBe(
      hashContent(new Uint8Array([1, 2])),
    );
  });

  it("always sets the marker bit and separates different content", () => {
    expect(hashLiteralFromBytes(new Uint8Array(32))).toMatch(/01#/u);
    const text = (value: string) =>
      hashContent(new TextEncoder().encode(value));
    expect(text("evidence")).not.toBe(text("Evidence"));
    expect(isHashLiteral(text("evidence"))).toBe(true);
    expect(() => hashLiteralFromBytes(new Uint8Array(31))).toThrow();
  });

  it("refuses a mistyped, lowercase or unmarked literal", () => {
    expect(isHashLiteral(LITERAL)).toBe(true);
    expect(isHashLiteral(LITERAL.replace("4978", "4979"))).toBe(false);
    expect(isHashLiteral(LITERAL.toLowerCase())).toBe(false);
    expect(isHashLiteral(` ${LITERAL}`)).toBe(false);
    expect(hashLiteralToHex(LITERAL)).toBe(LITERAL.slice(5, 69).toLowerCase());
    expect(() => hashLiteralToHex("hash:00#0000")).toThrow();
  });
});
