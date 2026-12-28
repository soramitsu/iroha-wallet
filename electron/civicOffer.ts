import type { createCivicReads } from "./civicReads";
import type { GovernanceCapabilitiesV1 } from "./governanceCapabilities";
import type {
  CivicAction,
  CivicReadContext,
  ParliamentAttempt,
  Referendum,
} from "../src/types/parliament";
import { readCivicPages } from "../src/utils/civicPages";
import { splitForBuyer } from "../src/utils/disputeSplit";
import {
  compareCanonicalQuantities,
  parseCanonicalQuantity,
} from "../src/utils/quantity";

type CivicReads = Pick<
  ReturnType<typeof createCivicReads>,
  | "getCitizenshipRelease"
  | "listReferenda"
  | "listParliamentAttempts"
  | "getEscrow"
> & {
  getGovernanceCapabilities(
    context: CivicReadContext,
  ): Promise<GovernanceCapabilitiesV1>;
};

const escrowActions = {
  escrow_accept: "ACCEPT_ASSET_ESCROW",
  escrow_payment_sent: "MARK_ESCROW_PAYMENT_SENT",
  escrow_release: "RELEASE_ASSET_ESCROW",
  escrow_cancel: "CANCEL_ASSET_ESCROW",
  dispute_open: "OPEN_ESCROW_DISPUTE",
  dispute_rule: "RESOLVE_ESCROW_DISPUTE",
} as const;

/** The upper bound is fixed at opening and does not shrink as blocks pass. */
const ballotWithinLimits = (
  vote: Referendum,
  action: Extract<CivicAction, { kind: "ballot_cast" | "ballot_raise" }>,
) => {
  const { ballot, policy } = vote;
  // The offer applies to the next block, even on the last block before opening.
  if (!ballot || !policy || vote.mode !== "PLAIN") return false;
  const amount = parseCanonicalQuantity(action.amount);
  const duration = BigInt(action.durationBlocks);
  if (
    amount.scale > policy.asset_scale ||
    compareCanonicalQuantities(
      amount,
      parseCanonicalQuantity(ballot.minimum_amount),
    ) < 0 ||
    duration < BigInt(ballot.minimum_duration_blocks)
  )
    return false;
  if (vote.origin !== "CITIZEN") return true;
  const step = BigInt(policy.conviction_step_blocks);
  return [
    step,
    (BigInt(policy.max_conviction) - 1n) * step,
    BigInt(vote.end_height) - BigInt(vote.start_height),
    BigInt(vote.own_ballot?.duration_blocks ?? "0"),
  ].some((limit) => duration <= limit);
};

/**
 * Another wallet can vote after the page loads. A second cast on a different
 * side can be slashed. Check the exact offer and inputs to the displayed
 * debit again for this signer at both preparation and confirmation.
 */
export async function verifyCivicOffer(
  reads: CivicReads,
  context: CivicReadContext,
  action: CivicAction,
  signal: AbortSignal,
): Promise<void> {
  signal.throwIfAborted();
  const page = (cursor?: string) => {
    signal.throwIfAborted();
    return { ...context, cursor };
  };
  const requireOffer = (available: boolean) => {
    signal.throwIfAborted();
    if (!available)
      throw new Error(
        "This action is no longer offered. Refresh and review it again.",
      );
  };
  switch (action.kind) {
    case "citizenship_bond": {
      const release = await reads.getCitizenshipRelease(context);
      requireOffer((release.bonded_amount ?? "0") === action.currentAmount);
      const policy = await reads.getGovernanceCapabilities(context);
      return requireOffer(
        action.assetDefinitionId === policy.citizenshipAssetId &&
          action.amount === policy.citizenshipBondAmount,
      );
    }
    case "citizenship_release":
      return requireOffer(
        (await reads.getCitizenshipRelease(context)).releasable,
      );
    case "referendum_create": {
      const { creation } = await reads.listReferenda(context);
      requireOffer(creation.available);
      const start = BigInt(action.startHeight);
      const span = BigInt(action.endHeight) - start + 1n;
      if (
        start < BigInt(creation.earliest_start_height) ||
        start > BigInt(creation.latest_start_height) ||
        span < BigInt(creation.minimum_window_blocks) ||
        span > BigInt(creation.maximum_window_blocks)
      )
        throw new Error(
          "The voting window must have dates allowed by the current network.",
        );
      return;
    }
    case "ballot_cast":
    case "ballot_raise": {
      const match = (row: Referendum) =>
        row.referendum_id === action.referendumId;
      const { rows } = await readCivicPages(
        (cursor) => reads.listReferenda(page(cursor)),
        (response) => response.referenda,
        match,
      );
      const vote = rows.find(match);
      return requireOffer(
        vote?.policy?.asset_definition_id === action.assetDefinitionId &&
          ballotWithinLimits(vote, action) &&
          (action.kind === "ballot_cast"
            ? vote.ballot?.action === "CAST_PLAIN_BALLOT" &&
              vote.own_ballot === null
            : vote.ballot?.action === "UPDATE_PLAIN_CONVICTION" &&
              vote.own_ballot?.amount === action.currentAmount),
      );
    }
    case "invitation_respond":
    case "absence_record":
    case "finding_endorse": {
      const match = (row: ParliamentAttempt) =>
        row.governance_attempt_id === action.attemptId;
      const { rows } = await readCivicPages(
        (cursor) => reads.listParliamentAttempts(page(cursor)),
        (response) => response.attempts,
        match,
      );
      const attempt = rows.find(match);
      return requireOffer(
        attempt?.actions.some((offer) => {
          switch (action.kind) {
            case "invitation_respond":
              return (
                offer.kind === "RECORD_INVITATION_RESPONSE" &&
                offer.election_attempt_id === action.electionAttemptId &&
                offer.body === action.body
              );
            case "absence_record":
              return (
                offer.kind === "RECORD_ATTEMPT_ABSENCE" &&
                offer.body_instance_id === action.bodyInstanceId &&
                offer.assignment_id === action.assignmentId
              );
            case "finding_endorse":
              return (
                offer.kind === "ENDORSE_PUBLIC_FINDING" &&
                offer.body_instance_id === action.bodyInstanceId
              );
          }
        }) === true,
      );
    }
    case "escrow_open":
      // A new sale has no existing escrow. Asset and amount are signed directly.
      return;
    default: {
      const result = await reads.getEscrow({
        ...context,
        escrowId: action.escrowId,
      });
      const sale = result?.escrow;
      return requireOffer(
        sale?.kind === "MARKETPLACE" &&
          sale.actions.includes(escrowActions[action.kind]) &&
          (action.kind !== "dispute_rule" ||
            (action.assetDefinitionId === sale.asset_definition_id &&
              splitForBuyer(sale.amount, action.buyerAmount)?.sellerAmount ===
                action.sellerAmount)),
      );
    }
  }
}
