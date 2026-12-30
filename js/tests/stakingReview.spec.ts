// @vitest-environment node
import { afterEach, describe, expect, it, vi } from "vitest";
import type {
  StakingPreparationV1,
  TransactionPayloadDraftResult,
  FeeQuoteResponse,
} from "@iroha/iroha-js";
import { createStakingBridge } from "../electron/stakingReview";
import { SORA_XOR_ASSET_DEFINITION_ID as xor } from "../src/utils/assetId";
import type { TransactionSubmissionResult } from "../src/types/iroha";
import {
  TEST_TAIRA_GENESIS_HASH,
  TEST_TAIRA_NETWORK_ID,
} from "./helpers/networkIdentityFixture";

const builders = vi.hoisted(() => ({
  buildBondPublicLaneStakeInstruction: vi.fn(() => ({
    BondPublicLaneStake: {},
  })),
  buildRegisterPublicLaneValidatorInstruction: vi.fn(() => ({
    RegisterPublicLaneValidator: {},
  })),
  buildFinalizePublicLaneUnbondInstruction: vi.fn(() => ({
    FinalizePublicLaneUnbond: {},
  })),
  buildClaimPublicLaneRewardsInstruction: vi.fn(() => ({
    ClaimPublicLaneRewards: {},
  })),
}));
vi.mock("@iroha/iroha-js", async (original) => ({
  ...(await original<typeof import("@iroha/iroha-js")>()),
  ...builders,
}));
vi.mock("../electron/accountAddress", () => ({
  normalizeCanonicalAccountIdLiteral: (value: string) => value,
}));

const context = {
  toriiUrl: "https://torii.example",
  chainId: "display",
  networkId: TEST_TAIRA_NETWORK_ID,
  networkPrefix: 369,
  accountId: "staker",
  laneId: 0,
};
const action = {
  kind: "bond" as const,
  validator: "validator",
  peerId: "peer",
  amount: "3.000000001",
  delegation: { commissionBps: 525 },
};
const withdrawal = {
  kind: "finalize_unbond" as const,
  validator: "validator",
  requestId: TEST_TAIRA_GENESIS_HASH,
};
function setup() {
  const validator = {
    validator: "validator",
    peer_id: "peer",
    stake_account: "validator",
    lane_id: 0,
    total_stake: "25",
    self_stake: "20",
    status: { type: "Active" as const },
    authority_source: "staking" as const,
    activation_height: 2,
    deactivation_height: null,
    election_exit_height: null,
    metadata: {
      operator_commission_bps: 525,
    },
  };
  const pending = {
    request_id: withdrawal.requestId,
    amount: "2",
    lots: [],
    release_at_ms: 500,
    slashable_through_height: 3,
    liability_release_height: 6,
  };
  const share = {
    validator: "validator",
    staker: "staker",
    lane_id: 0,
    bonded: "5",
    pending_unbonds: [pending],
    metadata: {},
    lots: [],
  };
  const precondition = {
    kind: "bond",
    value: { peer_id: { public_key: "peer" }, activation_height: 2n },
  };
  const plan = {
    observed_ledger_time_ms: 500n,
    assumed_execution_height: 6n,
    plan: {
      kind: "monetary",
      value: { valid_until_height: 15n, precondition, amount: "2" },
    },
  };
  const preparePublicLanePlan = vi.fn(
    async () => plan as unknown as StakingPreparationV1,
  );
  const payload = {
    authority: context.accountId,
    creation_time_ms: Date.now(),
    time_to_live_ms: 60000,
    nonce: 1,
    metadata: {},
    instructions: ["stake"],
  };
  const draft: TransactionPayloadDraftResult = {
    payload,
    payloadJson: JSON.stringify(payload),
    payloadBytes: Buffer.from("exact draft"),
    payloadHash: Buffer.alloc(32, 1),
  };
  const components = [
    {
      asset_definition_id: xor,
      max_amount: "0.09",
      kind: { kind: "nexus" as const, value: null },
    },
  ];
  const quote: FeeQuoteResponse = {
    components,
    observation: {
      next_block_height: 7,
      ledger_time_ms: 500,
      route_dataspace_id: 0,
    },
    intent: {
      payer: "authority",
      value: { charge_limits: components, gas_limit: null },
    },
    capacities: [],
    decision: {
      status: "accepted",
      value: {
        debit_source: { kind: "account", value: context.accountId },
        program_revision: null,
      },
    },
  };
  const fresh = structuredClone(quote);
  const signed = vi.fn();
  const deps = {
    verify: vi.fn(async () => {}),
    validators: vi.fn(async () => ({
      lane_id: 0,
      total: 1,
      items: [validator],
    })),
    stake: vi.fn(async () => ({ lane_id: 0, total: 1, items: [share] })),
    client: () => ({ preparePublicLanePlan }),
    quote: vi.fn(async () => ({ draft, quote })),
    submit: vi.fn(
      async (
        _context: unknown,
        _prepared: unknown,
        _signal: AbortSignal,
        checkQuote: (fresh: FeeQuoteResponse) => void,
      ) => {
        checkQuote(fresh);
        signed();
        return { hash: "submitted" } as TransactionSubmissionResult;
      },
    ),
  };
  return {
    bridge: createStakingBridge(deps),
    deps,
    validator,
    pending,
    preparePublicLanePlan,
    plan,
    quote,
    fresh,
    signed,
    draft,
  };
}

afterEach(() => {
  vi.restoreAllMocks();
  vi.clearAllMocks();
});

describe("staking authorization", () => {
  it("pins the selected lane, network, peer and exact commission, and uses the reviewed draft only once", async () => {
    const { bridge, deps, preparePublicLanePlan, plan, quote, draft } = setup();
    const review = await bridge.prepareStaking({ context, action });
    expect(preparePublicLanePlan).toHaveBeenCalledWith(
      {
        lane_id: 0,
        valid_for_blocks: 10,
        operation: {
          kind: "bond",
          value: {
            validator: "validator",
            staker: "staker",
            amount: action.amount,
          },
        },
      },
      xor,
      { signal: expect.any(AbortSignal) },
    );
    expect(builders.buildBondPublicLaneStakeInstruction).toHaveBeenCalledWith(
      plan,
      {
        networkId: expect.objectContaining({ literal: TEST_TAIRA_NETWORK_ID }),
        networkPrefix: 369,
        laneId: 0,
        xorAssetDefinitionId: xor,
        validator: "validator",
        staker: "staker",
        amount: action.amount,
        delegation: { commissionBps: 525 },
      },
    );
    expect(deps.quote).toHaveBeenCalledWith(
      context,
      { BondPublicLaneStake: {} },
      expect.any(AbortSignal),
    );
    expect(review.maximumDebits).toEqual([
      { assetDefinitionId: xor, maximumAmount: "3.090000001" },
    ]);
    expect(deps.submit).not.toHaveBeenCalled();
    const confirm = () =>
      bridge.confirmStaking({ context, token: review.token });
    const attempt = confirm();
    await expect(confirm()).rejects.toThrow(/does not match/);
    await attempt;
    expect(deps.verify).toHaveBeenCalledTimes(2);
    expect(deps.submit).toHaveBeenCalledExactlyOnceWith(
      context,
      { draft, quote },
      expect.any(AbortSignal),
      expect.any(Function),
    );
  });

  it("refuses a changed endpoint, identity, or account and revokes the previous review on cancellation", async () => {
    const { bridge, deps } = setup();
    const { token } = await bridge.prepareStaking({ context, action });
    for (const change of [
      { networkId: "other" },
      { toriiUrl: "https://other.example" },
      { laneId: 1 },
      { accountId: "another" },
    ]) {
      await expect(
        bridge.confirmStaking({ context: { ...context, ...change }, token }),
      ).rejects.toThrow(/does not match/);
    }
    bridge.cancelStaking();
    await expect(bridge.confirmStaking({ context, token })).rejects.toThrow(
      /does not match/,
    );
    expect(deps.submit).not.toHaveBeenCalled();
  });

  it("honors cancellation while rechecking the endpoint at confirmation", async () => {
    const { bridge, deps } = setup();
    const { token } = await bridge.prepareStaking({ context, action });
    deps.verify.mockImplementationOnce(async () => bridge.cancelStaking());
    await expect(bridge.confirmStaking({ context, token })).rejects.toThrow();
    expect(deps.submit).not.toHaveBeenCalled();
  });

  it("rejects a stale plan before review and an expired review before signing", async () => {
    const { bridge, quote, deps } = setup();
    quote.observation.next_block_height = 16;
    await expect(bridge.prepareStaking({ context, action })).rejects.toThrow(
      /plan expired/,
    );
    quote.observation.next_block_height = 15;
    const { token } = await bridge.prepareStaking({ context, action });
    vi.spyOn(Date, "now").mockReturnValue(Date.now() + 60001);
    await expect(bridge.confirmStaking({ context, token })).rejects.toThrow(
      /review expired/,
    );
    expect(deps.submit).not.toHaveBeenCalled();
  });

  it("prevents signing after the chain passes the deadline or the fee intent changes", async () => {
    const { bridge, fresh, signed } = setup();
    const confirm = async () => {
      const { token } = await bridge.prepareStaking({ context, action });
      return bridge.confirmStaking({ context, token });
    };
    fresh.observation.next_block_height = 16;
    await expect(confirm()).rejects.toThrow(/plan expired/);
    fresh.observation.next_block_height = 8;
    fresh.intent = {
      payer: "authority",
      value: { charge_limits: [], gas_limit: null },
    };
    await expect(confirm()).rejects.toThrow(/fees changed/);
    expect(signed).not.toHaveBeenCalled();
  });

  it("rejects changed commission and a plan for a different peer before quoting", async () => {
    const { bridge, validator, plan, deps } = setup();
    validator.metadata.operator_commission_bps++;
    await expect(bridge.prepareStaking({ context, action })).rejects.toThrow(
      /terms changed/,
    );
    validator.metadata.operator_commission_bps--;
    plan.plan.value.precondition.value.peer_id.public_key = "another";
    await expect(bridge.prepareStaking({ context, action })).rejects.toThrow(
      /selected validator/,
    );
    expect(deps.quote).not.toHaveBeenCalled();
  });

  it("rejects retired limits at the signing boundary", async () => {
    const { bridge, deps } = setup();
    const delegation = { ...action.delegation, limitXorMinor: "100000000000" };
    await expect(
      bridge.prepareStaking({ context, action: { ...action, delegation } }),
    ).rejects.toThrow(/limitXorMinor/);
    await expect(
      bridge.prepareStaking({
        context,
        action: {
          kind: "registration",
          peerId: "peer",
          endpoint: "",
          amount: "7",
          delegation,
        },
      }),
    ).rejects.toThrow(/limitXorMinor/);
    expect(deps.quote).not.toHaveBeenCalled();
  });

  it("rejects commissions over 100% before signing", async () => {
    const { bridge, deps } = setup();
    await expect(
      bridge.prepareStaking({
        context,
        action: { ...action, delegation: { commissionBps: 10_001 } },
      }),
    ).rejects.toThrow(/commissionBps/);
    expect(deps.validators).not.toHaveBeenCalled();
    expect(deps.quote).not.toHaveBeenCalled();
  });

  it("accepts zero commission above u64 minor units without fetching other stakes", async () => {
    const { bridge, validator, deps } = setup();
    validator.metadata.operator_commission_bps = 0;
    const amount = "18446744073.709551616";
    const delegation = { commissionBps: 0 };
    const review = await bridge.prepareStaking({
      context,
      action: { ...action, amount, delegation },
    });
    expect(review.action).toEqual({ ...action, amount, delegation });
    expect(deps.stake).not.toHaveBeenCalled();
  });

  it("keeps self stake separate from nominations and registration", async () => {
    const { bridge, plan, preparePublicLanePlan } = setup();
    const self = { ...context, accountId: "validator" };
    await bridge.prepareStaking({
      context: self,
      action: { ...action, delegation: null },
    });
    expect(builders.buildBondPublicLaneStakeInstruction).toHaveBeenCalledWith(
      plan,
      expect.objectContaining({ staker: "validator", delegation: null }),
    );
    await bridge.prepareStaking({
      context,
      action: {
        kind: "registration",
        peerId: "peer",
        amount: "7",
        endpoint: "",
        delegation: action.delegation,
      },
    });
    expect(preparePublicLanePlan).toHaveBeenLastCalledWith(
      expect.objectContaining({
        operation: {
          kind: "registration",
          value: {
            candidate: false,
            validator: "staker",
            peer_id: { public_key: "peer" },
            amount: "7",
          },
        },
      }),
      xor,
      expect.anything(),
    );
    expect(
      builders.buildRegisterPublicLaneValidatorInstruction,
    ).toHaveBeenCalledWith(
      plan,
      expect.objectContaining({
        initialStake: "7",
        delegation: { commissionBps: 525 },
      }),
    );
  });

  it("waits for both withdrawal conditions and commits the typed request ID", async () => {
    const { bridge, plan, pending, deps } = setup();
    const prepare = () =>
      bridge.prepareStaking({ context, action: withdrawal });
    pending.release_at_ms++;
    await expect(prepare()).rejects.toThrow(/not yet available/);
    pending.release_at_ms--;
    pending.liability_release_height++;
    await expect(prepare()).rejects.toThrow(/not yet available/);
    expect(deps.quote).not.toHaveBeenCalled();
    pending.liability_release_height--;
    const review = await prepare();
    expect(review.amount).toBe("2");
    expect(
      builders.buildFinalizePublicLaneUnbondInstruction,
    ).toHaveBeenCalledWith(
      plan,
      expect.objectContaining({ requestId: TEST_TAIRA_NETWORK_ID }),
    );
  });

  it("reviews the prepared payout and treats only fees as a debit for claims", async () => {
    const { bridge, preparePublicLanePlan } = setup();
    preparePublicLanePlan.mockResolvedValueOnce({
      plan: {
        kind: "claim",
        value: { fee_claim: { amount: "4.75" }, valid_until_height: 10 },
      },
    } as StakingPreparationV1);
    const review = await bridge.prepareStaking({
      context,
      action: { kind: "claim_rewards" },
    });
    expect(review.amount).toBe("4.75");
    expect(review.maximumDebits).toEqual([
      { assetDefinitionId: xor, maximumAmount: "0.09" },
    ]);
  });
});
