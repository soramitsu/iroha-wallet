import { expect, it, vi } from "vitest";
import SendView from "@/views/SendView.vue";
import type { PreparedAssetTransfer } from "@/types/assetTransfer";
import { XOR } from "./helpers/civicFixtures";
import {
  holdings,
  inspection,
  mountCivicPage,
  press,
  reviewContext,
} from "./helpers/civicPage";

const api = vi.hoisted(() => ({
  getPendingAssetTransfer: vi.fn(),
  fetchAccountAssets: vi.fn(),
  prepareAssetTransfer: vi.fn(),
  cancelAssetTransfer: vi.fn(),
  confirmAssetTransfer: vi.fn(),
}));
vi.mock("@/services/iroha", async () => ({
  ...(await import("./helpers/singleAccountBridge")).singleAccountBridge,
  ...api,
}));

const quote = (fee: string, reviewToken: string): PreparedAssetTransfer => ({
  context: reviewContext,
  reviewToken,
  reviewExpiresAtMs: Date.now() + 120_000,
  observation: { ledgerTimeMs: 1, nextBlockHeight: 8, routeDataspaceId: 0 },
  transfer: {
    destinationAccountId: "recipient",
    assetDefinitionId: XOR,
    quantity: "1",
    memo: null,
  },
  feeLines: [{ assetDefinitionId: XOR, kind: "nexus", maximumAmount: fee }],
  maximumDebits: [
    { assetDefinitionId: XOR, maximumAmount: "1" + fee.slice(1) },
  ],
});

it("starts at the review and compares each requote to the last one the user saw", async () => {
  api.getPendingAssetTransfer.mockResolvedValue(null);
  api.fetchAccountAssets.mockResolvedValue(holdings("42"));
  api.prepareAssetTransfer.mockResolvedValue(quote("0.1", "first"));
  api.confirmAssetTransfer
    .mockResolvedValueOnce({
      kind: "review_changed",
      review: quote("0.3", "second"),
    })
    .mockResolvedValueOnce({
      kind: "review_changed",
      review: quote("0.2", "third"),
    })
    .mockResolvedValueOnce({
      kind: "pending",
      transactionHash: "ab".repeat(32),
    });
  const { wrapper } = await mountCivicPage(SendView, {
    endpoint: inspection(["assetTransfers"]),
  });
  try {
    await wrapper
      .get('[data-testid="destination-account-input"]')
      .setValue("recipient");
    await wrapper.get('[data-testid="send-amount-input"]').setValue("1");
    await press("send-review-button");
    expect(document.activeElement).toBe(wrapper.get(".review-header").element);
    expect(api.confirmAssetTransfer).not.toHaveBeenCalled();
    await press("send-confirm-button");
    expect(document.activeElement?.textContent).toContain(
      "Network fee updated",
    );
    expect(document.activeElement).not.toBe(document.body);
    expect(wrapper.get(".total small").text()).toBe("+0.2");
    await press("send-confirm-button");
    expect(wrapper.get(".total td").text()).toBe("1.3");
    expect(wrapper.get(".total small").text()).toBe("−0.1");
    expect(wrapper.get(".remaining td").text()).toBe("40.8");
    await press("send-confirm-button");
    expect(
      api.confirmAssetTransfer.mock.calls.map(([input]) => input.reviewToken),
    ).toEqual(["first", "second", "third"]);
    expect(wrapper.text()).toContain("Check payment status");
    expect(wrapper.text()).not.toContain("Previous quote");
    expect(wrapper.find(".remaining").exists()).toBe(false);
  } finally {
    wrapper.unmount();
  }
});
