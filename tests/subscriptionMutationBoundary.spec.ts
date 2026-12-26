import { Buffer } from "node:buffer";
import { describe, expect, it, vi } from "vitest";
import { SubscriptionMutationBoundary } from "../electron/subscriptionMutationBoundary";
import type { SubscriptionCreateMutationDraft } from "../electron/subscriptionMutationDraft";
import drafts from "./fixtures/torii-drafts/drafts.json";

const draft: SubscriptionCreateMutationDraft = {
  ...drafts.create,
  action: "create",
  version: 1,
  resulting_subscription: {
    ...drafts.create.resulting_subscription,
    status: { status: "active", value: null },
  },
  decoded_instructions: [{ operation: "reviewed" }],
};
const hash = "ab".repeat(32);
const finality = {
  status: "finalized" as const,
  transactionHash: hash,
  blockHash: "cd".repeat(32),
  blockHeight: 5,
  finalizedBlockHeight: 6,
};

const mutation = () => {
  const key = Buffer.alloc(32, 1);
  const plan = { plan_id: draft.plan_id };
  const steps = {
    loadSnapshot: vi.fn(async () => plan),
    resolvePrivateKey: vi.fn(async () => key),
    reviewDraft: vi.fn(async () => ({ draft, plan })),
    submit: vi.fn(async () => ({ hash, finality })),
    confirm: vi.fn(async () => ({ stateStatus: "confirmed" as const })),
  };
  return { key, plan, steps };
};

describe("subscription mutation boundary", () => {
  it("reviews the authenticated draft before submission and clears the key before confirmation", async () => {
    const { key, plan, steps } = mutation();
    steps.confirm.mockImplementationOnce(async () => {
      expect(key).toEqual(Buffer.alloc(32));
      return { stateStatus: "confirmed" };
    });
    const receipt = await new SubscriptionMutationBoundary().execute(
      "a",
      steps,
    );
    expect(steps.loadSnapshot).toHaveBeenCalledBefore(steps.resolvePrivateKey);
    expect(steps.resolvePrivateKey).toHaveBeenCalledBefore(steps.reviewDraft);
    expect(steps.reviewDraft).toHaveBeenCalledWith(plan, key);
    expect(steps.reviewDraft).toHaveBeenCalledBefore(steps.submit);
    expect(steps.submit).toHaveBeenCalledWith(draft, key);
    expect(steps.submit).toHaveBeenCalledBefore(steps.confirm);
    expect(steps.confirm).toHaveBeenCalledWith({
      expected: draft.resulting_subscription,
      plan,
    });
    expect(receipt).toMatchObject({
      ok: true,
      finality,
      tx_hash_hex: hash,
      state_status: "confirmed",
      subscription_id: draft.subscription_id,
      billing_trigger_id: draft.billing_trigger_id,
      first_charge_ms: draft.first_charge_ms,
    });
  });

  it("does not read a key when the public snapshot fails", async () => {
    const { steps } = mutation();
    steps.loadSnapshot.mockRejectedValueOnce(new Error("invalid snapshot"));
    await expect(
      new SubscriptionMutationBoundary().execute("a", steps),
    ).rejects.toThrow("invalid snapshot");
    expect(steps.resolvePrivateKey).not.toHaveBeenCalled();
    expect(steps.submit).not.toHaveBeenCalled();
  });

  it("confirms actions against the state in the draft details", async () => {
    const { steps } = mutation();
    const cancel = drafts.cancel_immediate.response;
    const expected = cancel.details.resulting_subscription;
    const receipt = await new SubscriptionMutationBoundary().execute("a", {
      ...steps,
      reviewDraft: async () => ({
        plan: null,
        draft: {
          ...cancel,
          version: 1,
          action: "cancel",
          decoded_instructions: [{ operation: "reviewed" }],
          details: {
            ...cancel.details,
            billing_trigger_operation: "unregister",
            cancel_mode: { mode: "immediate", value: null },
            resulting_subscription: {
              ...expected,
              status: { status: "canceled", value: null },
            },
          },
        },
      }),
    });
    expect(steps.confirm).toHaveBeenCalledWith({ expected, plan: null });
    expect(receipt.action).toBe("cancel");
    expect(receipt).not.toHaveProperty("first_charge_ms");
  });

  it.each(["reviewDraft", "submit", "confirm"] as const)(
    "releases the key and reservation without a receipt if %s fails",
    async (stage) => {
      const boundary = new SubscriptionMutationBoundary();
      const { key, steps } = mutation();
      steps[stage].mockRejectedValueOnce(new Error("rejected"));
      await expect(boundary.execute("a", steps)).rejects.toThrow("rejected");
      if (stage === "reviewDraft") expect(steps.submit).not.toHaveBeenCalled();
      if (stage !== "confirm") expect(steps.confirm).not.toHaveBeenCalled();
      expect(key).toEqual(Buffer.alloc(32));
      await expect(
        boundary.execute("a", mutation().steps),
      ).resolves.toMatchObject({ ok: true });
    },
  );

  it("keeps the original reservation when another caller is refused", async () => {
    const boundary = new SubscriptionMutationBoundary();
    const { steps, plan } = mutation();
    let release!: () => void;
    steps.loadSnapshot.mockReturnValueOnce(
      new Promise((resolve) => {
        release = () => resolve(plan);
      }),
    );
    const first = boundary.execute("a", steps);
    const duplicate = mutation().steps;
    await expect(boundary.execute("a", duplicate)).rejects.toThrow(
      "already in progress",
    );
    await expect(boundary.execute("a", duplicate)).rejects.toThrow(
      "already in progress",
    );
    expect(duplicate.loadSnapshot).not.toHaveBeenCalled();
    await boundary.execute("b", mutation().steps);
    release();
    await first;
    await boundary.execute("a", duplicate);
  });

  it("holds an indexing receipt until the same scope, action and transaction are reconciled", async () => {
    const boundary = new SubscriptionMutationBoundary();
    await boundary.execute("a", {
      ...mutation().steps,
      confirm: async () => ({
        stateStatus: "indexing",
        reconciliationMessage: "Waiting",
      }),
    });
    const check = vi.fn(async () => "advanced" as const);
    await expect(
      boundary.reconcile("b", "create", hash, check),
    ).rejects.toThrow("No pending");
    await expect(boundary.reconcile("a", "pause", hash, check)).rejects.toThrow(
      "No pending",
    );
    await expect(
      boundary.reconcile("a", "create", "cd".repeat(32), check),
    ).rejects.toThrow("No pending");
    expect(check).not.toHaveBeenCalled();
    await expect(
      boundary.reconcile("a", "create", hash, async () => null),
    ).resolves.toMatchObject({
      state_status: "indexing",
      finality,
    });
    await expect(boundary.execute("a", mutation().steps)).rejects.toThrow(
      "still indexing",
    );
    const receipt = await boundary.reconcile("a", "create", hash, check);
    expect(receipt).toMatchObject({ state_status: "advanced", finality });
    expect(receipt).not.toHaveProperty("reconciliation_message");
    await boundary.execute("a", mutation().steps);
  });
});
