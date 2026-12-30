import type {
  SubscriptionActionResponseView,
  SubscriptionMutationActionView,
  TransactionSubmissionResult,
} from "../src/types/iroha";
import type {
  SubscriptionActionMutationDraft,
  SubscriptionCreateMutationDraft,
  SubscriptionStateDraft,
} from "./subscriptionMutationDraft";

type Draft = SubscriptionCreateMutationDraft | SubscriptionActionMutationDraft;
type Expectation = {
  expected: SubscriptionStateDraft;
  plan: Record<string, unknown> | null;
};
type Pending = Expectation & { receipt: SubscriptionActionResponseView };
type Confirmation = {
  stateStatus: SubscriptionActionResponseView["state_status"];
  reconciliationMessage?: string;
};

/** Keep a subscription reserved through finality and any subsequent indexing. */
export class SubscriptionMutationBoundary {
  readonly #inFlight = new Set<string>();
  readonly #pending = new Map<string, Pending>();

  async execute<Snapshot>(
    scopeKey: string,
    steps: {
      loadSnapshot: () => Promise<Snapshot>;
      resolvePrivateKey: () => Promise<Buffer>;
      reviewDraft: (
        snapshot: Snapshot,
        key: Buffer,
      ) => Promise<{
        draft: Draft;
        plan: Expectation["plan"];
      }>;
      submit: (
        draft: Draft,
        key: Buffer,
      ) => Promise<TransactionSubmissionResult>;
      confirm: (expectation: Expectation) => Promise<Confirmation>;
    },
  ): Promise<SubscriptionActionResponseView> {
    if (this.#pending.has(scopeKey)) {
      throw new Error(
        "A finalized subscription transaction for this subscription is still indexing. Reconcile it before submitting another action.",
      );
    }
    if (this.#inFlight.has(scopeKey)) {
      throw new Error(
        "A subscription transaction for this subscription is already in progress.",
      );
    }
    this.#inFlight.add(scopeKey);
    try {
      // Only the authenticated draft, transaction and finality reads need the key.
      const snapshot = await steps.loadSnapshot();
      const key = await steps.resolvePrivateKey();
      let reviewed;
      let submission;
      try {
        reviewed = await steps.reviewDraft(snapshot, key);
        submission = await steps.submit(reviewed.draft, key);
      } finally {
        key.fill(0);
      }
      const { draft, plan } = reviewed;
      const expected =
        draft.action === "create"
          ? draft.resulting_subscription
          : draft.details.resulting_subscription;
      const confirmation = await steps.confirm({ expected, plan });
      const receipt: SubscriptionActionResponseView = {
        ok: true,
        action: draft.action,
        subscription_id: draft.subscription_id,
        tx_hash_hex: submission.hash,
        finality: submission.finality,
        state_status: confirmation.stateStatus,
        ...(confirmation.reconciliationMessage
          ? { reconciliation_message: confirmation.reconciliationMessage }
          : {}),
        ...(submission.fee ? { fee: submission.fee } : {}),
        ...(draft.action === "create"
          ? {
              billing_trigger_id: draft.billing_trigger_id,
              usage_trigger_id: draft.usage_trigger_id,
              first_charge_ms: draft.first_charge_ms,
            }
          : {}),
      };
      if (receipt.state_status === "indexing") {
        this.#pending.set(scopeKey, { expected, plan, receipt });
      }
      return receipt;
    } finally {
      this.#inFlight.delete(scopeKey);
    }
  }

  async reconcile(
    scopeKey: string,
    action: SubscriptionMutationActionView,
    transactionHash: string,
    check: (expectation: Expectation) => Promise<"exact" | "advanced" | null>,
  ): Promise<SubscriptionActionResponseView> {
    const pending = this.#pending.get(scopeKey);
    if (
      !pending ||
      pending.receipt.action !== action ||
      pending.receipt.tx_hash_hex !== transactionHash
    ) {
      throw new Error(
        "No pending subscription reconciliation matches this endpoint, wallet, action, subscription, and finalized transaction.",
      );
    }
    const confirmation = await check(pending);
    if (confirmation === null) {
      return {
        ...pending.receipt,
        reconciliation_message:
          "The transaction remains proven in a finalized block, but the live subscription projection does not yet match its exact reviewed result or an invoice-proven successor. Do not resubmit; refresh again to reconcile it.",
      };
    }
    const reconciled: SubscriptionActionResponseView = {
      ...pending.receipt,
      state_status: confirmation === "exact" ? "confirmed" : "advanced",
    };
    delete reconciled.reconciliation_message;
    if (this.#pending.get(scopeKey) === pending) this.#pending.delete(scopeKey);
    return reconciled;
  }
}
