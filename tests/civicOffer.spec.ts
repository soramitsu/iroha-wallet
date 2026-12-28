import { describe, expect, it, vi } from "vitest";
import { verifyCivicOffer } from "../electron/civicOffer";
import type { CivicAction, ReferendaPage } from "../src/types/parliament";
import {
  ASSIGNMENT_ID,
  ATTEMPT_ID,
  BODY_ID,
  CASE_CODE,
  ELECTION_ID,
  XOR,
  citizenship,
  clock,
  disputedEscrow,
  escrow,
  governanceCapabilities,
  invitedAttempt,
  referendum,
  referendaPage,
  seatedAttempt,
  visitor,
} from "./helpers/civicFixtures";

const context = {
  toriiUrl: "https://torii.example",
  accountId: "alice",
  networkPrefix: 369,
  networkId: "network",
};
const cast = {
  kind: "ballot_cast",
  choice: "AYE",
  amount: "150",
  durationBlocks: "3600",
  assetDefinitionId: XOR,
  referendumId: referendum().referendum_id,
} as const;
const readsFor = () => {
  const reads = {
    getCitizenshipRelease: vi.fn(async () => visitor("alice")),
    getGovernanceCapabilities: vi.fn(async () =>
      governanceCapabilities("network", 369),
    ),
    listReferenda: vi.fn(async (): Promise<ReferendaPage> => referendaPage()),
    listParliamentAttempts: vi.fn(async () => ({
      version: 1 as const,
      clock,
      attempts: [invitedAttempt()],
      next_cursor: null,
    })),
    getEscrow: vi.fn(async () => ({
      version: 1 as const,
      clock,
      escrow: escrow(),
    })),
  };
  const controller = new AbortController();
  const check = (action: CivicAction) =>
    verifyCivicOffer(reads, context, action, controller.signal);
  return { reads, check, controller };
};

describe("authenticated civic offers", () => {
  it("checks the minimum offer and the longest lock from the opening block", async () => {
    const { check, reads } = readsFor();
    await expect(check({ ...cast, amount: "149.99" })).rejects.toThrow(
      /no longer offered/,
    );
    await expect(check({ ...cast, durationBlocks: "3599" })).rejects.toThrow(
      /no longer offered/,
    );
    await check({ ...cast, durationBlocks: "6000" });
    await expect(check({ ...cast, durationBlocks: "6001" })).rejects.toThrow(
      /no longer offered/,
    );
    reads.listReferenda.mockResolvedValue(
      referendaPage([
        referendum({ start_height: "20000", end_height: "27000" }),
      ]),
    );
    await check({ ...cast, durationBlocks: "7000" });
    await expect(check({ ...cast, durationBlocks: "7001" })).rejects.toThrow(
      /no longer offered/,
    );
  });

  it("rejects a stale first vote and binds an increase to the actual lock", async () => {
    const { reads, check } = readsFor();
    await check(cast);
    const own = {
      direction: "NAY" as const,
      amount: "150",
      slashed: "0",
      duration_blocks: "3600",
      expiry_height: "26150",
      weight: "1",
    };
    reads.listReferenda.mockResolvedValue(
      referendaPage([
        referendum({
          own_ballot: own,
          ballot: {
            ...referendum().ballot!,
            action: "UPDATE_PLAIN_CONVICTION",
          },
        }),
      ]),
    );
    await expect(check(cast)).rejects.toThrow(/no longer offered/);
    const raise = {
      kind: "ballot_raise",
      referendumId: cast.referendumId,
      amount: "200",
      durationBlocks: "3600",
      currentAmount: "150",
      assetDefinitionId: XOR,
    } as const;
    await check(raise);
    await expect(check({ ...raise, currentAmount: "199" })).rejects.toThrow(
      /no longer offered/,
    );
    await expect(
      check({ ...raise, assetDefinitionId: "other" }),
    ).rejects.toThrow(/no longer offered/);
    reads.listReferenda.mockResolvedValue(
      referendaPage([referendum({ own_ballot: own })]),
    );
    await expect(check(cast)).rejects.toThrow(/no longer offered/);
  });

  it("finds a later offer and stops when it has the reviewed question", async () => {
    const { reads, check } = readsFor();
    reads.listReferenda
      .mockResolvedValueOnce({ ...referendaPage([]), next_cursor: "aa" })
      .mockResolvedValueOnce({ ...referendaPage(), next_cursor: "bb" });
    await check(cast);
    expect(reads.listReferenda).toHaveBeenLastCalledWith({
      ...context,
      cursor: "aa",
    });
    expect(reads.listReferenda).toHaveBeenCalledTimes(2);
    reads.listReferenda.mockResolvedValue({
      ...referendaPage([]),
      next_cursor: "aa",
    });
    await expect(check(cast)).rejects.toThrow(/same page/);
  });

  it("honors an offer for the opening block while the current block precedes it", async () => {
    const { reads, check } = readsFor();
    reads.listReferenda.mockResolvedValue(
      referendaPage([
        referendum({ start_height: "22561", status: "PROPOSED" }),
      ]),
    );
    await check(cast);
  });

  it("stops reading if the wallet closes, and refuses a withdrawn offer", async () => {
    const { reads, check, controller } = readsFor();
    reads.listReferenda.mockResolvedValueOnce(
      referendaPage([
        referendum({
          ballot: { ...referendum().ballot!, action: null, refusal: "CLOSED" },
        }),
      ]),
    );
    await expect(check(cast)).rejects.toThrow(/no longer offered/);
    reads.listReferenda.mockImplementationOnce(async () => {
      controller.abort();
      return { ...referendaPage([]), next_cursor: "aa" };
    });
    await expect(check(cast)).rejects.toMatchObject({ name: "AbortError" });
    expect(reads.listReferenda).toHaveBeenCalledTimes(2);
  });

  it("checks the current bond, asset, policy and release offer", async () => {
    const { reads, check } = readsFor();
    const bond = {
      kind: "citizenship_bond",
      currentAmount: "0",
      amount: "1000000",
      assetDefinitionId: XOR,
    } as const;
    await check(bond);
    await expect(
      check({ ...bond, assetDefinitionId: "other" }),
    ).rejects.toThrow(/no longer offered/);
    await expect(check({ ...bond, amount: "1" })).rejects.toThrow(
      /no longer offered/,
    );
    await expect(check({ kind: "citizenship_release" })).rejects.toThrow(
      /no longer offered/,
    );
    reads.getCitizenshipRelease.mockResolvedValue(citizenship("alice"));
    await expect(check(bond)).rejects.toThrow(/no longer offered/);
    await check({ kind: "citizenship_release" });
  });

  it("refuses a question when the start has passed or the proposal slot was taken", async () => {
    const { reads, check } = readsFor();
    const question = {
      kind: "referendum_create",
      title: "Title",
      question: "Question?",
      startHeight: "22611",
      endHeight: "22660",
    } as const;
    await check(question);
    await expect(check({ ...question, startHeight: "22610" })).rejects.toThrow(
      /voting window/,
    );
    reads.listReferenda.mockResolvedValue(
      referendaPage([], { available: false, refusal: "CITIZENSHIP_REQUIRED" }),
    );
    await expect(check(question)).rejects.toThrow(/no longer offered/);
  });

  it("matches the exact member, election and body instance identifiers", async () => {
    const { reads, check } = readsFor();
    const reply = {
      kind: "invitation_respond",
      attemptId: ATTEMPT_ID,
      body: "rules-committee",
      electionAttemptId: ELECTION_ID,
      decision: "Decline",
    } as const;
    await check(reply);
    await expect(check({ ...reply, body: "policy-jury" })).rejects.toThrow(
      /no longer offered/,
    );
    reads.listParliamentAttempts.mockResolvedValue({
      version: 1,
      clock,
      attempts: [seatedAttempt()],
      next_cursor: null,
    });
    await expect(check(reply)).rejects.toThrow(/no longer offered/);
    const absence = {
      kind: "absence_record",
      attemptId: ATTEMPT_ID,
      bodyInstanceId: BODY_ID,
      assignmentId: ASSIGNMENT_ID,
    } as const;
    await check(absence);
    await expect(
      check({ ...absence, assignmentId: ELECTION_ID }),
    ).rejects.toThrow(/no longer offered/);
    await check({
      kind: "finding_endorse",
      attemptId: ATTEMPT_ID,
      bodyInstanceId: BODY_ID,
      resultRoot: "ab".repeat(32),
    });
  });

  it("requires a current escrow action and an exact payout in its asset", async () => {
    const { reads, check } = readsFor();
    const accept = { kind: "escrow_accept", escrowId: CASE_CODE } as const;
    await check(accept);
    const ruling: CivicAction = {
      kind: "dispute_rule",
      escrowId: CASE_CODE,
      assetDefinitionId: XOR,
      buyerAmount: "30.2",
      sellerAmount: "69.8",
      evidenceHashes: [],
    };
    await expect(check(ruling)).rejects.toThrow(/no longer offered/);
    reads.getEscrow.mockResolvedValue({
      version: 1,
      clock,
      escrow: disputedEscrow({ actions: ["RESOLVE_ESCROW_DISPUTE"] }),
    });
    await expect(check(accept)).rejects.toThrow(/no longer offered/);
    await check(ruling);
    await expect(check({ ...ruling, sellerAmount: "69.81" })).rejects.toThrow(
      /no longer offered/,
    );
    await expect(
      check({ ...ruling, assetDefinitionId: "other" }),
    ).rejects.toThrow(/no longer offered/);
  });
});
