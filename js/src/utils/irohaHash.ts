import { blake2b } from "@noble/hashes/blake2.js";

const HASH_LITERAL = /^hash:([0-9A-F]{64})#([0-9A-F]{4})$/u;

/** CRC-16/CCITT-FALSE over `hash:<body>`, the checksum of an Iroha literal. */
const literalChecksum = (body: string): string => {
  let crc = 0xffff;
  for (const byte of new TextEncoder().encode(`hash:${body}`)) {
    crc ^= byte << 8;
    for (let bit = 0; bit < 8; bit += 1) {
      crc = (crc & 0x8000 ? (crc << 1) ^ 0x1021 : crc << 1) & 0xffff;
    }
  }
  return crc.toString(16).toUpperCase().padStart(4, "0");
};

/** Frame 32 bytes as a hash literal, setting the marker bit every hash has. */
export const hashLiteralFromBytes = (bytes: Uint8Array): string => {
  if (bytes.length !== 32) throw new Error("A hash must contain 32 bytes.");
  const marked = Uint8Array.from(bytes);
  marked[31] |= 1;
  const body = Array.from(marked, (byte) => byte.toString(16).padStart(2, "0"))
    .join("")
    .toUpperCase();
  return `hash:${body}#${literalChecksum(body)}`;
};

/** The ledger's hash of any content: Blake2b-256 with the marker bit set. */
export const hashContent = (content: Uint8Array): string =>
  hashLiteralFromBytes(blake2b(content, { dkLen: 32 }));

/** True only for the exact canonical literal, checksum and marker included. */
export const isHashLiteral = (value: string): boolean => {
  const match = HASH_LITERAL.exec(value);
  return Boolean(
    match &&
      match[2] === literalChecksum(match[1]) &&
      Number.parseInt(match[1].slice(-1), 16) & 1,
  );
};

/** The lowercase hex body that Parliament identifiers use. */
export const hashLiteralToHex = (literal: string): string => {
  if (!isHashLiteral(literal)) throw new Error("This is not a valid hash.");
  return literal.slice(5, 69).toLowerCase();
};
