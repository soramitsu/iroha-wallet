import { describe, expect, it } from "vitest";
import {
  buildCivicInstruction,
  civicActionFeature,
  newReferendumId,
  requireCivicAction,
} from "../electron/civicActions";
import type { CivicAction } from "../src/types/parliament";
import {
  ASSIGNMENT_ID,
  ATTEMPT_ID,
  BODY_ID,
  CASE_CODE,
  ELECTION_ID,
  EVIDENCE,
  XOR,
} from "./helpers/civicFixtures";
import { ACCOUNT_ID as OWNER } from "./helpers/singleAccountBridge";
import { TEST_TAIRA_NETWORK_ID } from "./helpers/networkIdentityFixture";
import { buildCanonicalInstructionFeeQuoteRequest } from "../electron/transactionFeeQuote";

const RANDOM = (size: number) => Buffer.alloc(size, 0xab);

export const ACTIONS: readonly CivicAction[] = [
  {
    kind: "citizenship_bond",
    assetDefinitionId: XOR,
    amount: "1000000",
    currentAmount: "0",
  },
  { kind: "citizenship_release" },
  {
    kind: "referendum_create",
    title: "Keep the park lights on",
    question: "Until midnight?",
    startHeight: "22911",
    endHeight: "26510",
  },
  {
    kind: "ballot_cast",
    referendumId: "park-lights",
    choice: "NAY",
    assetDefinitionId: XOR,
    amount: "150",
    durationBlocks: "3600",
  },
  {
    kind: "ballot_raise",
    referendumId: "park-lights",
    assetDefinitionId: XOR,
    amount: "200.5",
    currentAmount: "150",
    durationBlocks: "3600",
  },
  {
    kind: "invitation_respond",
    attemptId: ATTEMPT_ID,
    electionAttemptId: ELECTION_ID,
    body: "rules-committee",
    decision: "Accept",
  },
  {
    kind: "absence_record",
    attemptId: ATTEMPT_ID,
    bodyInstanceId: BODY_ID,
    assignmentId: ASSIGNMENT_ID,
  },
  {
    kind: "finding_endorse",
    attemptId: ATTEMPT_ID,
    bodyInstanceId: BODY_ID,
    resultRoot: "ab".repeat(32),
  },
  { kind: "escrow_open", assetDefinitionId: XOR, amount: "100" },
  { kind: "escrow_accept", escrowId: CASE_CODE },
  { kind: "escrow_payment_sent", escrowId: CASE_CODE },
  { kind: "escrow_release", escrowId: CASE_CODE },
  { kind: "escrow_cancel", escrowId: CASE_CODE },
  { kind: "dispute_open", escrowId: CASE_CODE, evidenceHashes: [EVIDENCE] },
  {
    kind: "dispute_rule",
    escrowId: CASE_CODE,
    assetDefinitionId: XOR,
    buyerAmount: "60",
    sellerAmount: "40",
    evidenceHashes: [],
  },
];

const find = <Kind extends CivicAction["kind"]>(kind: Kind) =>
  ACTIONS.find((action) => action.kind === kind) as Extract<
    CivicAction,
    { kind: Kind }
  >;
const build = (action: CivicAction) =>
  buildCivicInstruction(action, OWNER, RANDOM);

describe("civic action requests", () => {
  it("accepts every supported action unchanged and detached", () => {
    for (const action of ACTIONS) {
      const accepted = requireCivicAction(action);
      expect(accepted).toEqual(action);
      expect(accepted).not.toBe(action);
    }
  });

  it("refuses unknown kinds and missing or extra fields", () => {
    for (const action of [
      null,
      "citizenship_release",
      { kind: "toString" },
      { kind: "escrow_accept" },
      { ...find("escrow_accept"), escrow_id: CASE_CODE },
      { ...find("ballot_cast"), direction: 0 },
      { ...find("ballot_cast"), choice: ["AYE"] },
      { ...find("ballot_cast"), durationBlocks: 3600 },
      { ...find("dispute_open"), evidenceHashes: [null] },
    ]) {
      expect(() => requireCivicAction(action)).toThrow();
    }
  });

  it("asks for the operations of the page it belongs to", () => {
    expect(civicActionFeature("ballot_cast")).toBe("governanceWrites");
    expect(civicActionFeature("finding_endorse")).toBe("governanceWrites");
    expect(civicActionFeature("dispute_rule")).toBe("courtWrites");
  });
});

describe("civic instructions", () => {
  it.each(ACTIONS)(
    "encodes $kind as a single instruction for a signed fee quote",
    (action) => {
      const privateKey = Buffer.alloc(32, 1);
      try {
        const quote = buildCanonicalInstructionFeeQuoteRequest({
          networkId: TEST_TAIRA_NETWORK_ID,
          networkPrefix: 369,
          authority: OWNER,
          instructions: [build(action).instruction],
          metadata: {},
          privateKey,
          privateKeyAlgorithm: "ed25519",
        });
        expect(quote.authority).toBe(OWNER);
        expect(quote.payload.payloadBytes.byteLength).toBeGreaterThan(0);
        expect(quote.payload.payload).toHaveProperty(
          "instructions.Instructions.length",
          1,
        );
        expect(quote.payload.payload.metadata).toEqual({});
        expect(quote.authorityWitness.kind).toBe("Single");
      } finally {
        privateKey.fill(0);
      }
    },
  );

  it("signs citizenship for the wallet itself and debits only the difference", () => {
    expect(build(find("citizenship_bond"))).toMatchObject({
      instruction: { RegisterCitizen: { owner: OWNER, amount: "1000000" } },
      body: {
        createdId: null,
        debit: { assetDefinitionId: XOR, quantity: "1000000" },
      },
    });
    expect(
      build({ ...find("citizenship_bond"), currentAmount: "999999.5" }).body
        .debit,
    ).toEqual({ assetDefinitionId: XOR, quantity: "0.5" });
    expect(build(find("citizenship_release"))).toMatchObject({
      instruction: { UnregisterCitizen: { owner: OWNER } },
      body: { debit: null },
    });
  });

  it("names a new referendum itself and reports the name", () => {
    const { instruction, body } = build(find("referendum_create"));
    expect(body.createdId).toBe("keep-the-park-lights-on-abababababab");
    expect(instruction).toEqual({
      CreateCitizenReferendumV1: {
        referendum_id: body.createdId,
        title: "Keep the park lights on",
        question: "Until midnight?",
        details_digest: null,
        start_height: 22911,
        end_height: 26510,
      },
    });
  });

  it("maps every ballot choice to its exact direction", () => {
    const direction = (choice: "AYE" | "NAY" | "ABSTAIN") =>
      (
        build({ ...find("ballot_cast"), choice }).instruction as {
          CastPlainBallot: { direction: number };
        }
      ).CastPlainBallot.direction;
    expect(direction("AYE")).toBe(0);
    expect(direction("NAY")).toBe(1);
    expect(direction("ABSTAIN")).toBe(2);
    expect(() =>
      build({ ...find("ballot_cast"), choice: "aye" as "AYE" }),
    ).toThrow("Choose how to vote.");
  });

  it("raises a ballot to a new total and debits only the increase", () => {
    expect(build(find("ballot_raise"))).toMatchObject({
      instruction: {
        UpdatePlainConviction: {
          referendum_id: "park-lights",
          owner: OWNER,
          amount: "200.5",
          duration_blocks: 3600,
        },
      },
      body: { debit: { quantity: "50.5" } },
    });
    expect(() => build({ ...find("ballot_raise"), amount: "149" })).toThrow(
      "cannot be lower",
    );
  });

  it("builds member transitions locally for the exact seat", () => {
    const transition = (kind: "invitation_respond" | "finding_endorse") =>
      (
        build(find(kind)).instruction as {
          SubmitParliamentLifecycleTransitionV1: {
            governance_attempt_id: string;
            transition: { transition: string; payload: object };
          };
        }
      ).SubmitParliamentLifecycleTransitionV1;
    expect(transition("invitation_respond")).toMatchObject({
      governance_attempt_id: ATTEMPT_ID,
      transition: {
        transition: "RecordInvitationResponse",
        payload: {
          election_attempt_id: ELECTION_ID,
          body: "rules-committee",
          decision: { decision: "Accept" },
        },
      },
    });
    expect(transition("finding_endorse").transition).toEqual({
      transition: "EndorsePublicFinding",
      payload: {
        body_instance_id: BODY_ID,
        result_root: Array.from({ length: 32 }, () => 0xab),
      },
    });
    for (const resultRoot of ["ab", "AB".repeat(32), "zz".repeat(32)]) {
      expect(() => build({ ...find("finding_endorse"), resultRoot })).toThrow(
        "64 lowercase hex",
      );
    }
  });

  it("creates a valid case code for a new sale", () => {
    const { instruction, body } = build(find("escrow_open"));
    expect(body.createdId).toMatch(/^hash:(?:AB){32}#[0-9A-F]{4}$/u);
    expect(instruction).toEqual({
      OpenAssetEscrow: {
        escrow_id: body.createdId,
        asset_definition: XOR,
        amount: "100",
        evidence_hashes: [],
      },
    });
    expect(body.debit).toEqual({ assetDefinitionId: XOR, quantity: "100" });
  });

  it("keeps each sale step bound to its case", () => {
    const step = (kind: CivicAction["kind"]) => build(find(kind)).instruction;
    const only = { escrow_id: CASE_CODE };
    expect(step("escrow_accept")).toEqual({ AcceptAssetEscrow: only });
    expect(step("escrow_payment_sent")).toEqual({
      MarkEscrowPaymentSent: only,
    });
    expect(step("escrow_release")).toEqual({ ReleaseAssetEscrow: only });
    expect(step("escrow_cancel")).toEqual({ CancelAssetEscrow: only });
    expect(step("dispute_open")).toEqual({
      OpenEscrowDispute: { ...only, evidence_hashes: [EVIDENCE] },
    });
    expect(step("dispute_rule")).toEqual({
      ResolveEscrowDispute: {
        ...only,
        buyer_amount: "60",
        seller_amount: "40",
        evidence_hashes: [],
      },
    });
  });

  it("writes readable referendum names that never look like proposal IDs", () => {
    const suffix = Buffer.alloc(6, 1);
    expect(newReferendumId("  Où va-t-on ? ", suffix)).toBe(
      "ou-va-t-on-010101010101",
    );
    expect(newReferendumId("議会", suffix)).toBe("referendum-010101010101");
    expect(newReferendumId("a".repeat(200), suffix)).toHaveLength(61);
  });
});
