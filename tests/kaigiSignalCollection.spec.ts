// @vitest-environment node

import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";

import {
  KaigiSignalEndpointFault,
  collectKaigiAnswerSignals,
} from "../electron/kaigiSignalCollection";

type Item = {
  id: string;
  createdAtMs: number;
  bad?: "participant" | "endpoint";
};

const decode = (item: Item) => {
  if (item.bad === "endpoint") {
    throw new KaigiSignalEndpointFault(
      "Torii returned a signal for another call.",
    );
  }
  if (item.bad === "participant") {
    throw new Error("Kaigi answer payload could not be decrypted.");
  }
  return { id: item.id, createdAtMs: item.createdAtMs };
};

describe("Kaigi host signal page collection", () => {
  it("skips a participant's bad signal instead of hiding the real answer", () => {
    expect(
      collectKaigiAnswerSignals(
        [
          { id: "junk-1", createdAtMs: 1, bad: "participant" },
          { id: "answer-late", createdAtMs: 30 },
          { id: "junk-2", createdAtMs: 2, bad: "participant" },
          { id: "answer-early", createdAtMs: 10 },
        ],
        decode,
      ),
    ).toEqual([
      { id: "answer-early", createdAtMs: 10 },
      { id: "answer-late", createdAtMs: 30 },
    ]);
  });

  it("fails the page when the endpoint itself is wrong", () => {
    expect(() =>
      collectKaigiAnswerSignals(
        [
          { id: "answer", createdAtMs: 10 },
          { id: "foreign", createdAtMs: 11, bad: "endpoint" },
        ],
        decode,
      ),
    ).toThrow(KaigiSignalEndpointFault);
  });
});

describe("preload Kaigi signal poll", () => {
  const preload = readFileSync(
    resolve(process.cwd(), "electron/preload.ts"),
    "utf8",
  );
  const poll = preload.slice(
    preload.indexOf("async pollKaigiMeetingSignals({"),
    preload.indexOf("async endKaigiMeeting({"),
  );

  it("checks the pin first, wipes the read key and collects per item", () => {
    expect(poll.length).toBeGreaterThan(0);
    const pin = poll.indexOf("await requireTrustedReadIdentity(");
    const vault = poll.indexOf("resolveSigningMaterial({");
    expect(pin).toBeGreaterThanOrEqual(0);
    expect(vault).toBeGreaterThan(pin);
    expect(poll).toContain("signalReadKey.fill(0);");
    expect(poll).toContain("collectKaigiAnswerSignals(response.items,");
    expect(poll).not.toContain("response.items\n      .map(");
    // Only Torii-rendered fields and the call filter are endpoint faults.
    expect(poll.match(/new KaigiSignalEndpointFault\(/gu)).toHaveLength(2);
  });
});
