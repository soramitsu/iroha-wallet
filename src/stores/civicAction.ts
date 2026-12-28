import { defineStore } from "pinia";
import {
  cancelCivicAction,
  confirmCivicAction,
  prepareCivicAction,
} from "@/services/iroha";
import type {
  CivicAction,
  PendingCivicAction,
  PreparedCivicAction,
} from "@/types/parliament";
import type { TransactionReviewContext } from "@/types/transactionReview";
import type { TransactionSubmissionResult } from "@/types/iroha";
import { sanitizeErrorMessage } from "@/utils/errorMessage";
import { assertFinalizedSubmissionResult } from "@/utils/transactionFinality";

/**
 * `failed` means nothing was signed. `pending` means one transaction exists and
 * checking again only reads its status.
 */
export type CivicActionPhase =
  | "idle"
  | "preparing"
  | "review"
  | "confirming"
  | "pending"
  | "finalized"
  | "rejected"
  | "failed";

type CivicActionState = {
  phase: CivicActionPhase;
  action: CivicAction | null;
  review: PreparedCivicAction | null;
  expired: boolean;
  feeChanged: boolean;
  transactionHash: string;
  result: TransactionSubmissionResult | null;
  error: string;
  generation: number;
  /** Rises with every finalized action so open pages reload their ledger data. */
  finalizedCount: number;
};

const errorText = (cause: unknown) =>
  sanitizeErrorMessage(cause instanceof Error ? cause.message : cause);

let expiryTimer: ReturnType<typeof setTimeout> | undefined;

export const useCivicActionStore = defineStore("civicAction", {
  state: (): CivicActionState => ({
    phase: "idle",
    action: null,
    review: null,
    expired: false,
    feeChanged: false,
    transactionHash: "",
    result: null,
    error: "",
    generation: 0,
    finalizedCount: 0,
  }),
  getters: {
    /** The dialog must stay open while a signature or submission is in flight. */
    busy: (state) =>
      state.phase === "preparing" || state.phase === "confirming",
    active: (state) => state.phase !== "idle",
  },
  actions: {
    adoptReview(review: PreparedCivicAction) {
      clearTimeout(expiryTimer);
      this.review = review;
      this.action = review.action;
      const remaining = review.reviewExpiresAtMs - Date.now();
      this.expired = remaining <= 0;
      const generation = this.generation;
      expiryTimer = setTimeout(
        () => {
          if (generation === this.generation) this.expired = true;
        },
        Math.max(0, remaining),
      );
    },
    async prepare(context: TransactionReviewContext, action: CivicAction) {
      // A submitted transaction is never abandoned for a new one.
      if (this.phase === "pending" || this.phase === "confirming") return;
      this.reset();
      const generation = this.generation;
      this.phase = "preparing";
      this.action = action;
      try {
        const review = await prepareCivicAction({ ...context, action });
        if (generation !== this.generation) {
          cancelCivicAction({ reviewToken: review.reviewToken });
          return;
        }
        this.adoptReview(review);
        this.phase = "review";
      } catch (cause) {
        if (generation !== this.generation) return;
        this.error = errorText(cause);
        this.phase = "failed";
      }
    },
    async confirm(current: TransactionReviewContext) {
      const { review } = this;
      if (
        !review ||
        (this.phase !== "review" && this.phase !== "pending") ||
        (this.phase === "review" && this.expired)
      )
        return;
      const generation = this.generation;
      const submitted = this.phase === "pending";
      this.phase = "confirming";
      this.feeChanged = false;
      this.error = "";
      try {
        const outcome = await confirmCivicAction({
          reviewToken: review.reviewToken,
          // Preload compares the live wallet with the one that prepared the draft.
          expectedContext: { ...current },
        });
        if (generation !== this.generation) {
          if (outcome.kind === "review_changed") {
            cancelCivicAction({ reviewToken: outcome.review.reviewToken });
          }
          return;
        }
        switch (outcome.kind) {
          case "review_changed":
            this.adoptReview(outcome.review);
            this.feeChanged = true;
            this.phase = "review";
            return;
          case "pending":
            this.transactionHash = outcome.transactionHash;
            this.phase = "pending";
            return;
          case "rejected":
            this.transactionHash = outcome.transactionHash;
            this.error = sanitizeErrorMessage(outcome.message);
            this.phase = "rejected";
            return;
          default:
            assertFinalizedSubmissionResult(outcome.result);
            this.result = outcome.result;
            this.transactionHash = outcome.result.hash;
            this.phase = "finalized";
            this.finalizedCount += 1;
        }
      } catch (cause) {
        if (generation !== this.generation) return;
        this.error = errorText(cause);
        // The review is spent, but a submitted hash is still worth checking.
        this.phase = submitted ? "pending" : "failed";
      }
    },
    /** Show a transaction this wallet already submitted from this context. */
    recover(pending: PendingCivicAction) {
      if (this.phase !== "idle") return;
      this.adoptReview(pending.review);
      this.transactionHash = pending.transactionHash;
      this.phase = "pending";
    },
    /** Close the flow. An unsigned review is cancelled; a submitted one is kept. */
    reset() {
      clearTimeout(expiryTimer);
      // Preload cancels a confirmation up to submission. Once submitted the
      // hash remains there for this wallet to check again.
      if (
        this.phase === "preparing" ||
        this.phase === "review" ||
        this.phase === "confirming"
      ) {
        cancelCivicAction(
          this.review ? { reviewToken: this.review.reviewToken } : {},
        );
      }
      this.generation += 1;
      this.phase = "idle";
      this.action = null;
      this.review = null;
      this.expired = false;
      this.feeChanged = false;
      this.transactionHash = "";
      this.result = null;
      this.error = "";
    },
  },
});
