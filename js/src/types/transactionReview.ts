import type { ToriiU64 } from "@iroha/iroha-js";
import type { TransactionSubmissionResult } from "./iroha";

/** The exact wallet and network one reviewed transaction belongs to. */
export interface TransactionReviewContext {
  toriiUrl: string;
  chainId: string;
  networkId: string;
  networkPrefix: number;
  accountId: string;
}

export interface TransactionReviewAmount {
  assetDefinitionId: string;
  maximumAmount: string;
}

/** Display data for one unsigned transaction; `Body` describes the action. */
export type TransactionReview<Body extends object> = Body & {
  reviewToken: string;
  context: TransactionReviewContext;
  feeLines: Array<TransactionReviewAmount & { kind: "nexus" | "pipeline_gas" }>;
  maximumDebits: TransactionReviewAmount[];
  observation: {
    ledgerTimeMs: ToriiU64;
    nextBlockHeight: ToriiU64;
    routeDataspaceId: ToriiU64;
  };
  /** Local wallet review deadline. Torii supplies no quote expiry. */
  reviewExpiresAtMs: number;
};

export interface ConfirmTransactionReviewInput {
  reviewToken: string;
  expectedContext: TransactionReviewContext;
}

export type TransactionReviewConfirmation<Body extends object> =
  | { kind: "finalized"; result: TransactionSubmissionResult }
  | { kind: "review_changed"; review: TransactionReview<Body> }
  | { kind: "pending"; transactionHash: string }
  | { kind: "rejected"; transactionHash: string; message: string };

export interface CancelTransactionReviewInput {
  /** Omit to cancel the current unsigned preparation, including a pending quote. */
  reviewToken?: string;
}

export interface PendingTransactionReview<Body extends object> {
  review: TransactionReview<Body>;
  transactionHash: string;
}
