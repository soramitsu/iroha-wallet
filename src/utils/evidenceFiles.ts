import { blake2b } from "@noble/hashes/blake2.js";
import { hashLiteralFromBytes } from "@/utils/irohaHash";

/** The ledger keeps at most this many evidence hashes per submission. */
export const MAX_EVIDENCE_FILES = 64;
/** Keeps one selection from taking minutes to read. */
export const MAX_EVIDENCE_FILE_BYTES = 256 * 1024 * 1024;
/** Small enough that the window still answers between two slices. */
const SLICE_BYTES = 1024 * 1024;

export interface EvidenceFile {
  name: string;
  size: number;
  hash: string;
}

/** Let clicks and frames through; a message is not throttled like a timer. */
const breathe = () =>
  new Promise<void>((resolve) => {
    const { port1, port2 } = new MessageChannel();
    port1.onmessage = () => {
      port1.close();
      resolve();
    };
    port2.postMessage(null);
  });

/**
 * Hash a file on this device, slice by slice. Only the hash is ever signed; the
 * name and the content stay here.
 */
export const hashEvidenceFile = async (file: File): Promise<EvidenceFile> => {
  if (file.size > MAX_EVIDENCE_FILE_BYTES) {
    throw new RangeError("The file is too large to check on this device.");
  }
  const hasher = blake2b.create({ dkLen: 32 });
  let read = 0;
  for (let start = 0; start < file.size; start += SLICE_BYTES) {
    const slice = new Uint8Array(
      await file.slice(start, start + SLICE_BYTES).arrayBuffer(),
    );
    hasher.update(slice);
    read += slice.length;
    await breathe();
  }
  // A file that shrinks while it is read would get a hash nobody can repeat.
  if (read !== file.size)
    throw new Error("The file changed while it was read.");
  return {
    name: file.name,
    size: file.size,
    hash: hashLiteralFromBytes(hasher.digest()),
  };
};
