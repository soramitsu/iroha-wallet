import { beforeEach, describe, expect, it, vi } from "vitest";
import { flushPromises } from "@vue/test-utils";
import WalletView from "@/views/WalletView.vue";
import { useEndpointStore } from "@/stores/endpoint";
import {
  holdings,
  inspection,
  mountCivicPage,
  readContext,
  reviewContext,
  SECOND_NETWORK_ID,
} from "./helpers/civicPage";
import {
  ATTEMPT_ID,
  clock,
  invitedAttempt,
  privateBallotAttempt,
  XOR,
} from "./helpers/civicFixtures";

const api = vi.hoisted(() => ({
  getPendingAssetTransfer: vi.fn(),
  listParliamentAttempts: vi.fn(),
  getNexusLifecycle: vi.fn(),
  getNexusPublicLaneRewards: vi.fn(),
  fetchAccountAssets: vi.fn(),
}));
vi.mock("@/services/iroha", async () => ({
  ...(await import("./helpers/singleAccountBridge")).singleAccountBridge,
  ...api,
}));
vi.mock("@/components/WalletActivity.vue", () => ({
  default: { template: "<div/>" },
}));
const endpoint = () => inspection(["governanceWrites", "stakingWrites"]);
const setup = () => mountCivicPage(WalletView, { endpoint: endpoint() });
const next = '[data-testid="wallet-next"]';
const payment = {
  review: { transfer: { quantity: "1.75", assetDefinitionId: XOR } },
};

beforeEach(() => {
  vi.resetAllMocks();
  api.fetchAccountAssets.mockResolvedValue(holdings("12"));
  api.getPendingAssetTransfer.mockResolvedValue(null);
  api.listParliamentAttempts.mockResolvedValue({
    clock,
    attempts: [],
    next_cursor: null,
  });
  api.getNexusLifecycle.mockResolvedValue({
    lanes: [
      { visibility: "public", id: 7, dataspace_id: "1" },
      { visibility: "public", id: 0, dataspace_id: "5" },
    ],
  });
  api.getNexusPublicLaneRewards.mockResolvedValue({
    items: [{ claimable: true, amount: "0.123456789" }],
  });
});

describe("wallet next step", () => {
  it("recovers the exact wallet's pending payment before other prompts even if balances fail", async () => {
    api.getPendingAssetTransfer.mockResolvedValue(payment);
    api.fetchAccountAssets.mockRejectedValue(new Error("offline"));
    const { wrapper } = await setup();
    expect(api.getPendingAssetTransfer).toHaveBeenCalledWith(reviewContext);
    expect(wrapper.get(next).text()).toContain("1.75 XOR");
    expect(wrapper.get(next + " a").attributes("href")).toBe("/send");
    wrapper.unmount();
  });
  it("prefers an actual invitation over rewards, including on a later page", async () => {
    api.listParliamentAttempts
      .mockResolvedValueOnce({
        clock,
        attempts: [privateBallotAttempt()],
        next_cursor: "more",
      })
      .mockResolvedValueOnce({
        clock,
        attempts: [invitedAttempt()],
        next_cursor: null,
      });
    const { wrapper } = await setup();
    expect(api.listParliamentAttempts).toHaveBeenLastCalledWith({
      ...readContext,
      cursor: "more",
    });
    expect(wrapper.get(next).text()).toContain("Rules Committee");
    expect(wrapper.get(next + " a").attributes("href")).toBe(
      `/governance?duty=${encodeURIComponent(ATTEMPT_ID)}`,
    );
    wrapper.unmount();
  });
  it("only links claimable rewards on the default public lane and never offers a binding jury ballot", async () => {
    api.listParliamentAttempts.mockResolvedValue({
      clock,
      attempts: [privateBallotAttempt()],
      next_cursor: null,
    });
    const { wrapper } = await setup();
    expect(api.getNexusPublicLaneRewards).toHaveBeenCalledWith({
      toriiUrl: readContext.toriiUrl,
      laneId: 0,
      account: readContext.accountId,
    });
    expect(wrapper.get(next).text()).toContain("0.123456789 XOR");
    expect(wrapper.get(next + " a").attributes("href")).toBe(
      "/staking#staking-rewards",
    );
    wrapper.unmount();
  });
  it("suggests funding on empty holdings even when optional reads fail", async () => {
    api.fetchAccountAssets.mockResolvedValue({ items: [], nextCursor: null });
    api.listParliamentAttempts.mockRejectedValue(new Error("offline"));
    api.getNexusPublicLaneRewards.mockResolvedValue({
      items: [{ claimable: false, amount: "4" }],
    });
    const { wrapper } = await setup();
    expect(wrapper.get(next + " a").attributes("href")).toBe("/receive");
    wrapper.unmount();
  });
  it("drops stale payment, duty and reward results on a network switch", async () => {
    let resolve!: () => void;
    const delayed = new Promise<void>((done) => {
      resolve = done;
    });
    api.getPendingAssetTransfer.mockReturnValueOnce(
      delayed.then(() => payment),
    );
    api.listParliamentAttempts.mockReturnValueOnce(
      delayed.then(() => ({
        clock,
        attempts: [invitedAttempt()],
        next_cursor: null,
      })),
    );
    api.getNexusLifecycle.mockReturnValueOnce(
      delayed.then(() => ({
        lanes: [{ visibility: "public", id: 0, dataspace_id: "1" }],
      })),
    );
    const { wrapper, session } = await setup();
    session.updateConnection({ networkId: SECOND_NETWORK_ID });
    await flushPromises();
    resolve();
    await flushPromises();
    expect(useEndpointStore().inspection?.observed?.networkId).toBe(
      readContext.networkId,
    );
    expect(api.listParliamentAttempts).toHaveBeenCalledTimes(1);
    expect(api.getNexusPublicLaneRewards).not.toHaveBeenCalled();
    expect(wrapper.find(next).exists()).toBe(false);
    wrapper.unmount();
  });
});
