import { File as NodeFile } from "node:buffer";
import { describe, expect, it } from "vitest";
import {
  hashEvidenceFile,
  MAX_EVIDENCE_FILE_BYTES,
} from "@/utils/evidenceFiles";
import { hashContent } from "@/utils/irohaHash";

describe("evidence files", () => {
  it("fingerprints a file larger than one read exactly like its bytes", async () => {
    const bytes = new Uint8Array(3_000_001).map((_, index) => index % 251);
    const file = new NodeFile([bytes], "scan.pdf") as unknown as File;
    await expect(hashEvidenceFile(file)).resolves.toEqual({
      name: "scan.pdf",
      size: bytes.length,
      hash: hashContent(bytes),
    });
  });

  it("fingerprints an empty file", async () => {
    const file = new NodeFile([], "empty.txt") as unknown as File;
    await expect(hashEvidenceFile(file)).resolves.toMatchObject({
      hash: hashContent(new Uint8Array()),
    });
  });

  it("refuses a file that changes while it is read", async () => {
    const file = {
      name: "log.txt",
      size: 10,
      slice: () => new NodeFile(["short"], "log.txt"),
    } as unknown as File;
    await expect(hashEvidenceFile(file)).rejects.toThrow("changed");
  });

  it("refuses a file above the limit before reading it", async () => {
    const file = {
      name: "video.mov",
      size: MAX_EVIDENCE_FILE_BYTES + 1,
      slice: () => {
        throw new Error("must not be read");
      },
    } as unknown as File;
    await expect(hashEvidenceFile(file)).rejects.toBeInstanceOf(RangeError);
  });
});
