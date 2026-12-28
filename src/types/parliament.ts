import type { ParliamentBodyNameV1 } from "@iroha/iroha-js";
import type {
  CancelTransactionReviewInput,
  ConfirmTransactionReviewInput,
  PendingTransactionReview,
  TransactionReview,
  TransactionReviewConfirmation,
  TransactionReviewContext,
} from "./transactionReview";

/** Every Parliament and Courts read is signed by one wallet for one network. */
export interface CivicReadContext {
  toriiUrl: string;
  networkId: string;
  networkPrefix: number;
  accountId: string;
}

/*
 * Ledger reads keep Torii's field names and enumeration values. The SDK checks
 * every response strictly before it reaches the wallet, so nothing is renamed
 * or defaulted here. Heights, counts, amounts and millisecond times are
 * canonical decimal strings; a missing value is null.
 */

export interface LedgerClock {
  current_height: string;
  current_block_timestamp_ms: string;
  target_block_time_ms: string;
}

export type BallotChoice = "AYE" | "NAY" | "ABSTAIN";

export interface ReferendumPolicy {
  asset_definition_id: string;
  asset_scale: number;
  conviction_step_blocks: string;
  max_conviction: string;
  approval_threshold_numerator: string;
  approval_threshold_denominator: string;
  minimum_turnout: string;
  minimum_bond: string;
  bond_escrow_account: string;
  slash_receiver_account: string;
}

export interface ReferendumCounts {
  approve: string;
  reject: string;
  abstain: string;
}

export interface OwnBallot {
  direction: BallotChoice;
  amount: string;
  slashed: string;
  duration_blocks: string;
  expiry_height: string;
  weight: string;
}

export type BallotRefusal =
  | "PLAIN_VOTING_DISABLED"
  | "NOT_OPEN_YET"
  | "CLOSED"
  | "CITIZENSHIP_REQUIRED"
  | "BALLOT_PERMISSION_REQUIRED"
  | "BALLOT_SLASHED"
  /** The ledger holds as many ballots as it can, over all votes and voters. */
  | "BALLOT_CAPACITY_REACHED";

export interface BallotRules {
  action: "CAST_PLAIN_BALLOT" | "UPDATE_PLAIN_CONVICTION" | null;
  refusal: BallotRefusal | null;
  minimum_amount: string;
  minimum_duration_blocks: string;
}

export type ReferendumStatus = "PROPOSED" | "OPEN" | "CLOSED";

export interface Referendum {
  referendum_id: string;
  origin: "CITIZEN" | "STANDALONE";
  mode: "PLAIN" | "ZK";
  status: ReferendumStatus;
  start_height: string;
  end_height: string;
  proposal: {
    proposer: string;
    title: string;
    question: string;
    details_digest: string | null;
    created_at_height: string;
  } | null;
  policy: ReferendumPolicy | null;
  tally: ReferendumCounts & { ballots: string };
  decision: (ReferendumCounts & { approved: boolean }) | null;
  own_ballot: OwnBallot | null;
  ballot: BallotRules | null;
}

export type ReferendumCreationRefusal =
  | "FEATURE_NOT_ACTIVE"
  | "PLAIN_VOTING_DISABLED"
  | "CITIZENSHIP_REQUIRED"
  | "ACTIVE_REFERENDUM_EXISTS";

export interface ReferendumCreation {
  available: boolean;
  refusal: ReferendumCreationRefusal | null;
  active_referendum_id: string | null;
  earliest_start_height: string;
  latest_start_height: string;
  minimum_window_blocks: string;
  maximum_window_blocks: string;
  title_max_bytes: number;
  question_max_bytes: number;
}

export interface ReferendaPage {
  version: 1;
  clock: LedgerClock;
  creation: ReferendumCreation;
  referenda: readonly Referendum[];
  next_cursor: string | null;
}

export type ParliamentActionKind =
  | "RECORD_INVITATION_RESPONSE"
  | "RECORD_ATTEMPT_ABSENCE"
  | "ENDORSE_PUBLIC_FINDING"
  | "REGISTER_BALLOT_PARTICIPANT"
  | "RECORD_BALLOT_DROPOUT";

export interface ParliamentMemberAction {
  kind: ParliamentActionKind;
  body: ParliamentBodyNameV1;
  election_attempt_id: string | null;
  body_instance_id: string | null;
  assignment_id: string | null;
  ballot_attempt_id: string | null;
  deadline_height: string | null;
}

export interface ParliamentAttempt {
  governance_attempt_id: string;
  proposal_content_id: string;
  proposal_kind: string;
  proposer: string;
  sequence: number;
  risk_tier: string;
  stage: string;
  status: string;
  terminal_height: string | null;
  bodies: ReadonlyArray<{
    body: ParliamentBodyNameV1;
    decision_mode: "PUBLIC_FINDING" | "HIDDEN_BINDING_BALLOT";
    body_status: string | null;
    deliberation_phase: string | null;
  }>;
  own_seats: ReadonlyArray<{
    body: ParliamentBodyNameV1;
    body_instance_id: string;
    assignment_id: string;
    absent: boolean;
    endorsed_result_root: string | null;
  }>;
  own_invitations: ReadonlyArray<{
    body: ParliamentBodyNameV1;
    election_attempt_id: string;
    rank: "PRIMARY" | "ALTERNATE";
    response: "ACCEPTED" | "DECLINED" | null;
    close_height: string | null;
  }>;
  actions: readonly ParliamentMemberAction[];
}

export interface ParliamentAttemptsPage {
  version: 1;
  clock: LedgerClock;
  attempts: readonly ParliamentAttempt[];
  next_cursor: string | null;
}

export interface CitizenshipRelease {
  version: 1;
  clock: LedgerClock;
  account_id: string;
  is_citizen: boolean;
  bonded_amount: string | null;
  releasable: boolean;
  blockers: ReadonlyArray<{
    code:
      | "OPEN_REFERENDUM_PROPOSAL"
      | "OPEN_REFERENDUM_BALLOT"
      | "PARLIAMENT_ATTEMPT"
      | "ANONYMOUS_PARLIAMENT_ATTEMPT";
    referendum_id: string | null;
    governance_attempt_id: string | null;
  }>;
  blockers_truncated: boolean;
}

export type EscrowStatus =
  | "OPEN"
  | "ACCEPTED"
  | "PAYMENT_SENT"
  | "DISPUTED"
  | "RELEASED"
  | "CANCELLED"
  | "RESOLVED"
  | "LOCKED"
  | "DRAWN_DOWN"
  | "EXPIRED";

export type EscrowActionKind =
  | "ACCEPT_ASSET_ESCROW"
  | "MARK_ESCROW_PAYMENT_SENT"
  | "RELEASE_ASSET_ESCROW"
  | "CANCEL_ASSET_ESCROW"
  | "OPEN_ESCROW_DISPUTE"
  | "RESOLVE_ESCROW_DISPUTE";

export interface EscrowCase {
  escrow_id: string;
  kind: "MARKETPLACE" | "LOCK" | "CONDITIONAL";
  status: EscrowStatus;
  seller: string;
  buyer: string | null;
  asset_definition_id: string;
  amount: string;
  remaining_amount: string;
  custody: string;
  release_authority: string | null;
  expires_at_ms: string | null;
  condition_count: number;
  evidence_hashes: readonly string[];
  created_at_ms: string;
  accepted_at_ms: string | null;
  payment_sent_at_ms: string | null;
  disputed_at_ms: string | null;
  closed_at_ms: string | null;
  resolution: {
    resolver: string;
    buyer_amount: string;
    seller_amount: string;
    evidence_hashes: readonly string[];
    resolved_at_ms: string;
  } | null;
  caller_role: "SELLER" | "BUYER" | null;
  actions: readonly EscrowActionKind[];
}

export interface EscrowsPage {
  version: 1;
  clock: LedgerClock;
  escrows: readonly EscrowCase[];
  next_cursor: string | null;
}

export interface EscrowRead {
  version: 1;
  clock: LedgerClock;
  escrow: EscrowCase;
}

export type DocketStatus = "DISPUTED" | "RESOLVED";

/** Null for a wallet that is not a court member; an empty docket is not. */
export interface CourtDocketPage {
  version: 1;
  clock: LedgerClock;
  status: DocketStatus;
  disputes: readonly EscrowCase[];
  next_cursor: string | null;
}

/**
 * Everything a person can sign on the Parliament and Courts pages.
 *
 * The renderer names the action only. The preload boundary builds the exact
 * instruction, checks it against the ledger and returns a review.
 */
export type CivicAction =
  | {
      kind: "citizenship_bond";
      assetDefinitionId: string;
      /** The new total bond, not an increase. */
      amount: string;
      /** The bond held now, "0" for a new citizen. */
      currentAmount: string;
    }
  | { kind: "citizenship_release" }
  | {
      kind: "referendum_create";
      title: string;
      question: string;
      startHeight: string;
      endHeight: string;
    }
  | {
      kind: "ballot_cast";
      referendumId: string;
      choice: BallotChoice;
      assetDefinitionId: string;
      amount: string;
      durationBlocks: string;
    }
  | {
      kind: "ballot_raise";
      referendumId: string;
      assetDefinitionId: string;
      /** The new total lock, not an increase. */
      amount: string;
      currentAmount: string;
      durationBlocks: string;
    }
  | {
      kind: "invitation_respond";
      attemptId: string;
      electionAttemptId: string;
      body: ParliamentBodyNameV1;
      decision: "Accept" | "Decline";
    }
  | {
      kind: "absence_record";
      attemptId: string;
      bodyInstanceId: string;
      assignmentId: string;
    }
  | {
      kind: "finding_endorse";
      attemptId: string;
      bodyInstanceId: string;
      resultRoot: string;
    }
  | {
      kind: "escrow_open";
      assetDefinitionId: string;
      amount: string;
    }
  | { kind: "escrow_accept"; escrowId: string }
  | { kind: "escrow_payment_sent"; escrowId: string }
  | { kind: "escrow_release"; escrowId: string }
  | { kind: "escrow_cancel"; escrowId: string }
  | {
      kind: "dispute_open";
      escrowId: string;
      evidenceHashes: string[];
    }
  | {
      kind: "dispute_rule";
      escrowId: string;
      assetDefinitionId: string;
      buyerAmount: string;
      sellerAmount: string;
      evidenceHashes: string[];
    };

export type CivicActionKind = CivicAction["kind"];

export type PrepareCivicActionInput = TransactionReviewContext & {
  action: CivicAction;
};

/** The reviewed action, with the ID the wallet chose for a new record. */
export type CivicReviewBody = {
  action: CivicAction;
  /** The new referendum or escrow this action creates, otherwise null. */
  createdId: string | null;
  /** What leaves the wallet besides the network fee, otherwise null. */
  debit: { assetDefinitionId: string; quantity: string } | null;
};

export type PreparedCivicAction = TransactionReview<CivicReviewBody>;
export type CivicActionConfirmation =
  TransactionReviewConfirmation<CivicReviewBody>;
export type PendingCivicAction = PendingTransactionReview<CivicReviewBody>;
export type ConfirmCivicActionInput = ConfirmTransactionReviewInput;
export type CancelCivicActionInput = CancelTransactionReviewInput;
