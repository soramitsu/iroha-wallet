import { randomBytes } from "node:crypto";
import {
  buildAcceptAssetEscrowInstruction,
  buildCancelAssetEscrowInstruction,
  buildCastPlainBallotInstruction,
  buildCreateCitizenReferendumInstruction,
  buildMarkEscrowPaymentSentInstruction,
  buildOpenAssetEscrowInstruction,
  buildOpenEscrowDisputeInstruction,
  buildParliamentTransitionInstruction,
  buildRegisterCitizenInstruction,
  buildReleaseAssetEscrowInstruction,
  buildResolveEscrowDisputeInstruction,
  buildUnregisterCitizenInstruction,
  buildUpdatePlainConvictionInstruction,
} from "@iroha/iroha-js";
import type { EndpointFeature } from "../src/types/endpointInspection";
import type {
  CivicAction,
  CivicActionKind,
  CivicReviewBody,
} from "../src/types/parliament";
import { hashLiteralFromBytes } from "../src/utils/irohaHash";
import {
  parseCanonicalQuantity,
  subtractCanonicalQuantities,
} from "../src/utils/quantity";
import { normalizeCanonicalAssetDefinitionId } from "./assetDefinitionId";
import {
  TransactionReviewBoundary,
  type TransactionReviewDependencies,
} from "./transactionReview";
import type { PrepareCivicActionInput } from "../src/types/parliament";

/** Exactly the fields of each action; anything else is refused. */
const ACTION_FIELDS: Record<CivicActionKind, readonly string[]> = {
  citizenship_bond: ["assetDefinitionId", "amount", "currentAmount"],
  citizenship_release: [],
  referendum_create: ["title", "question", "startHeight", "endHeight"],
  ballot_cast: [
    "referendumId",
    "choice",
    "assetDefinitionId",
    "amount",
    "durationBlocks",
  ],
  ballot_raise: [
    "referendumId",
    "assetDefinitionId",
    "amount",
    "currentAmount",
    "durationBlocks",
  ],
  invitation_respond: ["attemptId", "electionAttemptId", "body", "decision"],
  absence_record: ["attemptId", "bodyInstanceId", "assignmentId"],
  finding_endorse: ["attemptId", "bodyInstanceId", "resultRoot"],
  escrow_open: ["assetDefinitionId", "amount"],
  escrow_accept: ["escrowId"],
  escrow_payment_sent: ["escrowId"],
  escrow_release: ["escrowId"],
  escrow_cancel: ["escrowId"],
  dispute_open: ["escrowId", "evidenceHashes"],
  dispute_rule: [
    "escrowId",
    "assetDefinitionId",
    "buyerAmount",
    "sellerAmount",
    "evidenceHashes",
  ],
};

const COURT_ACTIONS: ReadonlySet<CivicActionKind> = new Set([
  "escrow_open",
  "escrow_accept",
  "escrow_payment_sent",
  "escrow_release",
  "escrow_cancel",
  "dispute_open",
  "dispute_rule",
]);

const BALLOT_DIRECTIONS = { AYE: 0, NAY: 1, ABSTAIN: 2 } as const;

/** The endpoint operations an action needs before it may be signed. */
export const civicActionFeature = (kind: CivicActionKind): EndpointFeature =>
  COURT_ACTIONS.has(kind) ? "courtWrites" : "governanceWrites";

export const requireCivicAction = (value: unknown): CivicAction => {
  const action = value as Record<string, unknown> | null;
  if (
    !action ||
    Array.isArray(action) ||
    typeof action !== "object" ||
    typeof action.kind !== "string" ||
    !Object.hasOwn(ACTION_FIELDS, action.kind)
  ) {
    throw new Error("This action is not supported by the wallet.");
  }
  const fields = ACTION_FIELDS[action.kind as CivicActionKind];
  const actual = Object.keys(action).filter((key) => key !== "kind");
  if (
    actual.length !== fields.length ||
    fields.some((field) => !Object.hasOwn(action, field))
  ) {
    throw new Error("This action has missing or unsupported fields.");
  }
  for (const field of fields) {
    const item = action[field];
    const valid =
      field === "evidenceHashes"
        ? Array.isArray(item) &&
          Array.from(item).every((hash) => typeof hash === "string")
        : typeof item === "string";
    if (!valid) throw new Error(`Invalid civic action field: ${field}.`);
  }
  return structuredClone(action) as CivicAction;
};

/**
 * A readable, collision-free referendum ID. The suffix keeps two questions with
 * one title apart and keeps the ID from looking like a 64-digit proposal ID.
 */
export const newReferendumId = (title: string, random: Buffer): string => {
  const slug = title
    .normalize("NFKD")
    .toLowerCase()
    .replace(/[^a-z0-9]+/gu, "-")
    .replace(/^-+|-+$/gu, "")
    .slice(0, 48)
    .replace(/-+$/u, "");
  return `${slug || "referendum"}-${random.toString("hex")}`;
};

/** The 32 bytes a finding commits to. `Buffer.from` alone would drop bad hex. */
const resultRootBytes = (resultRoot: string): Buffer => {
  if (!/^[0-9a-f]{64}$/u.test(resultRoot)) {
    throw new Error(
      "The result reference must be 64 lowercase hex characters.",
    );
  }
  return Buffer.from(resultRoot, "hex");
};

const debitOf = (
  assetDefinitionId: string,
  amount: string,
  currentAmount = "0",
): CivicReviewBody["debit"] => {
  const quantity = subtractCanonicalQuantities(
    parseCanonicalQuantity(amount),
    parseCanonicalQuantity(currentAmount),
  );
  if (quantity === null) {
    throw new Error("The new amount cannot be lower than the current one.");
  }
  return {
    assetDefinitionId: normalizeCanonicalAssetDefinitionId(assetDefinitionId),
    quantity,
  };
};

/**
 * Build the one instruction an action signs.
 *
 * Everything is built here from the reviewed action, so no server-drafted bytes
 * are signed. The ledger remains the judge of every rule; this only shapes the
 * request and works out what leaves the wallet.
 */
export const buildCivicInstruction = (
  action: CivicAction,
  owner: string,
  random: (size: number) => Buffer = randomBytes,
): { instruction: object; body: CivicReviewBody } => {
  const result = (
    instruction: object,
    extra: Partial<Omit<CivicReviewBody, "action">> = {},
  ) => ({
    instruction,
    body: { action, createdId: null, debit: null, ...extra },
  });
  switch (action.kind) {
    case "citizenship_bond":
      return result(
        buildRegisterCitizenInstruction({ owner, amount: action.amount }),
        {
          debit: debitOf(
            action.assetDefinitionId,
            action.amount,
            action.currentAmount,
          ),
        },
      );
    case "citizenship_release":
      return result(buildUnregisterCitizenInstruction({ owner }));
    case "referendum_create": {
      const referendumId = newReferendumId(action.title, random(6));
      return result(
        buildCreateCitizenReferendumInstruction({
          referendumId,
          title: action.title,
          question: action.question,
          startHeight: action.startHeight,
          endHeight: action.endHeight,
        }),
        { createdId: referendumId },
      );
    }
    case "ballot_cast": {
      // The SDK reads a missing direction as Aye, so refuse one here.
      const direction = BALLOT_DIRECTIONS[action.choice];
      if (direction === undefined) throw new Error("Choose how to vote.");
      return result(
        buildCastPlainBallotInstruction({
          referendumId: action.referendumId,
          owner,
          amount: action.amount,
          durationBlocks: action.durationBlocks,
          direction,
        }),
        { debit: debitOf(action.assetDefinitionId, action.amount) },
      );
    }
    case "ballot_raise":
      return result(
        buildUpdatePlainConvictionInstruction({
          referendumId: action.referendumId,
          owner,
          amount: action.amount,
          durationBlocks: action.durationBlocks,
        }),
        {
          debit: debitOf(
            action.assetDefinitionId,
            action.amount,
            action.currentAmount,
          ),
        },
      );
    case "invitation_respond":
      return result(
        buildParliamentTransitionInstruction({
          governanceAttemptId: action.attemptId,
          transition: {
            transition: "RecordInvitationResponse",
            payload: {
              election_attempt_id: action.electionAttemptId,
              body: action.body,
              decision: { decision: action.decision },
            },
          },
        }),
      );
    case "absence_record":
      return result(
        buildParliamentTransitionInstruction({
          governanceAttemptId: action.attemptId,
          transition: {
            transition: "RecordAttemptAbsence",
            payload: {
              body_instance_id: action.bodyInstanceId,
              assignment_id: action.assignmentId,
            },
          },
        }),
      );
    case "finding_endorse":
      return result(
        buildParliamentTransitionInstruction({
          governanceAttemptId: action.attemptId,
          transition: {
            transition: "EndorsePublicFinding",
            payload: {
              body_instance_id: action.bodyInstanceId,
              result_root: resultRootBytes(action.resultRoot),
            },
          },
        }),
      );
    case "escrow_open": {
      const escrowId = hashLiteralFromBytes(random(32));
      return result(
        buildOpenAssetEscrowInstruction({
          escrowId,
          assetDefinitionId: action.assetDefinitionId,
          amount: action.amount,
        }),
        {
          createdId: escrowId,
          debit: debitOf(action.assetDefinitionId, action.amount),
        },
      );
    }
    case "escrow_accept":
      return result(
        buildAcceptAssetEscrowInstruction({ escrowId: action.escrowId }),
      );
    case "escrow_payment_sent":
      return result(
        buildMarkEscrowPaymentSentInstruction({ escrowId: action.escrowId }),
      );
    case "escrow_release":
      return result(
        buildReleaseAssetEscrowInstruction({ escrowId: action.escrowId }),
      );
    case "escrow_cancel":
      return result(
        buildCancelAssetEscrowInstruction({ escrowId: action.escrowId }),
      );
    case "dispute_open":
      return result(
        buildOpenEscrowDisputeInstruction({
          escrowId: action.escrowId,
          evidenceHashes: action.evidenceHashes,
        }),
      );
    case "dispute_rule":
      return result(
        buildResolveEscrowDisputeInstruction({
          escrowId: action.escrowId,
          buyerAmount: action.buyerAmount,
          sellerAmount: action.sellerAmount,
          evidenceHashes: action.evidenceHashes,
        }),
      );
  }
};

/** The transaction review boundary, worded for Parliament and Courts. */
export class CivicActionReviewBoundary extends TransactionReviewBoundary<
  PrepareCivicActionInput,
  CivicReviewBody
> {
  constructor(
    dependencies: TransactionReviewDependencies<
      PrepareCivicActionInput,
      CivicReviewBody
    >,
  ) {
    super(dependencies, ({ debit }) => (debit ? [debit] : []), {
      tooManyPending: "Check pending actions before starting another one.",
      unsupportedFields: "The confirmation contains unsupported fields.",
      missing: "Check this action again before signing.",
      contextChanged: "The wallet or network changed. Check this action again.",
      expired: "The review timed out. Check this action again.",
      cancelled: "The review was cancelled.",
      finalityMismatch: "Finality evidence does not match this action.",
      payer: "This action requires an authority-paid fee quote.",
    });
  }
}
