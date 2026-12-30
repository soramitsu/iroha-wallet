// @vitest-environment node
import { readFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import {
  buildCreateKaigiInstruction,
  buildEndKaigiInstruction,
  buildJoinKaigiInstruction,
  buildTransferAssetInstruction,
  noritoEncodeInstruction,
} from "@iroha/iroha-js";
import { describe, expect, it } from "vitest";
import { buildCivicInstruction } from "../electron/civicActions";
import type { BallotChoice, CivicAction } from "../src/types/parliament";
import { hashLiteralFromBytes } from "../src/utils/irohaHash";
import { SORA_XOR_ASSET_DEFINITION_ID as xor } from "../src/utils/assetId";
import accounts from "./fixtures/account-vectors.json";

/**
 * The exact bytes this wallet signs for each action. The macOS, iOS and Android
 * wallets encode the same actions and must produce the same bytes.
 * `UPDATE_VECTORS=1` rewrites the shared file after a deliberate SDK change.
 */
const FILE = resolve("../design/instruction-vectors.json");
const [own, other] = accounts.map((account) => account.taira);
const hash = (byte: string) => byte.repeat(32);
const random = (size: number) => Buffer.alloc(size, 7);
const attemptId = hash("a1");
const escrowId = hashLiteralFromBytes(random(32));
const evidence = [1, 2].map((fill) =>
  hashLiteralFromBytes(Buffer.alloc(32, fill)),
);

const civic: Record<string, CivicAction> = {
  citizenship_bond: {
    kind: "citizenship_bond",
    assetDefinitionId: xor,
    amount: "150.5",
    currentAmount: "0",
  },
  citizenship_release: { kind: "citizenship_release" },
  referendum_create: {
    kind: "referendum_create",
    title: "Fund the archive",
    question: "記録保管所に資金を出しますか?",
    startHeight: "120000",
    endHeight: "180000",
  },
  ballot_cast_aye: ballot("AYE"),
  ballot_cast_nay: ballot("NAY"),
  ballot_cast_abstain: ballot("ABSTAIN"),
  ballot_raise: {
    kind: "ballot_raise",
    referendumId: "fund-the-archive-070707070707",
    assetDefinitionId: xor,
    amount: "25",
    currentAmount: "10",
    durationBlocks: "7200",
  },
  invitation_accept: invitation("Accept"),
  invitation_decline: invitation("Decline"),
  absence_record: {
    kind: "absence_record",
    attemptId,
    bodyInstanceId: hash("c3"),
    assignmentId: hash("d5"),
  },
  finding_endorse: {
    kind: "finding_endorse",
    attemptId,
    bodyInstanceId: hash("c3"),
    resultRoot: hash("e7"),
  },
  escrow_open: { kind: "escrow_open", assetDefinitionId: xor, amount: "40.25" },
  escrow_accept: { kind: "escrow_accept", escrowId },
  escrow_payment_sent: { kind: "escrow_payment_sent", escrowId },
  escrow_release: { kind: "escrow_release", escrowId },
  escrow_cancel: { kind: "escrow_cancel", escrowId },
  dispute_open: { kind: "dispute_open", escrowId, evidenceHashes: evidence },
  dispute_rule: {
    kind: "dispute_rule",
    escrowId,
    assetDefinitionId: xor,
    buyerAmount: "30.25",
    sellerAmount: "10",
    evidenceHashes: evidence,
  },
};

function invitation(decision: "Accept" | "Decline"): CivicAction {
  return {
    kind: "invitation_respond",
    attemptId,
    electionAttemptId: hash("b3"),
    body: "policy-jury",
    decision,
  };
}

function ballot(choice: BallotChoice): CivicAction {
  return {
    kind: "ballot_cast",
    referendumId: "fund-the-archive-070707070707",
    choice,
    assetDefinitionId: xor,
    amount: "10",
    durationBlocks: "3600",
  };
}

/** An encoded instruction is a framed box: the wire ID, then the instruction's own frame. */
const wirePair = (instruction: object) => {
  let boxed: Buffer;
  try {
    boxed = noritoEncodeInstruction(instruction, 369);
  } catch (cause) {
    const name = JSON.stringify(instruction).slice(0, 160);
    throw new Error(`Not encodable: ${name}`, { cause });
  }
  const start = boxed.indexOf("NRT0", 4, "latin1");
  // The name follows its own length; the byte after it can look like a letter.
  const name = boxed
    .subarray(0, start)
    .toString("latin1")
    .search(/iroha|zk::/u);
  if (start < 0 || name < 1) throw new Error("No instruction frame was found.");
  const wireId = boxed
    .subarray(name, name + boxed[name - 1]!)
    .toString("latin1");
  if (!/^[A-Za-z0-9_.:]+$/u.test(wireId)) {
    throw new Error("The instruction's name could not be read.");
  }
  return { wireId, frameHex: boxed.subarray(start).toString("hex") };
};

const build = () => {
  const plain: Record<string, object> = {
    transfer: buildTransferAssetInstruction({
      sourceAssetHoldingId: `${xor}#${own}`,
      quantity: "12.75",
      destinationAccountId: other,
    }),
    // The call ID, title and times are those of electron/preload.ts.
    kaigi_create: buildCreateKaigiInstruction({
      id: "kaigi.universal:standup",
      host: own,
      title: "Standup",
      scheduledStartMs: 1_798_000_000_000,
      privacyMode: "Transparent",
      roomPolicy: "public",
      metadata: { topic: "standup" },
    }),
    kaigi_join: buildJoinKaigiInstruction({
      callId: "kaigi.universal:standup",
      participant: own,
    }),
    kaigi_end: buildEndKaigiInstruction({
      callId: "kaigi.universal:standup",
      endedAtMs: 1_798_000_360_000,
    }),
  };
  return {
    owner: own,
    counterparty: other,
    assetDefinitionId: xor,
    instructions: Object.fromEntries([
      ...Object.entries(plain).map(([name, instruction]) => [
        name,
        { json: instruction, ...wirePair(instruction) },
      ]),
      ...Object.entries(civic).map(([name, action]) => {
        const { instruction } = buildCivicInstruction(action, own, random);
        return [name, { action, json: instruction, ...wirePair(instruction) }];
      }),
    ]),
  };
};

describe("instruction vectors", () => {
  it("match what this wallet signs", () => {
    const current = JSON.parse(JSON.stringify(build()));
    if (process.env.UPDATE_VECTORS === "1") {
      writeFileSync(FILE, JSON.stringify(current, null, 2) + "\n");
    }
    expect(JSON.parse(readFileSync(FILE, "utf8"))).toEqual(current);
  });
});
