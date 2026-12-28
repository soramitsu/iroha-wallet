import { describe, expect, it } from "vitest";
import type { NexusLifecycleView } from "@/types/iroha";
import {
  acceptsStake,
  commissionFromPercent,
  delegationTerms,
  xorMinor,
  xorLiteral,
  sumXor,
  chooseDefaultDataspaceId,
  compareDecimalStrings,
  collectDataspaceOptions,
  hasClaimableRewards,
  pickDefaultValidator,
  readValidatorEndpoint,
  resolveLaneForDataspace,
} from "@/utils/staking";

const LIFECYCLE_CATALOG_HASH =
  "hash:59121A39E8EADD78D47F29F8E0DC978971ADA23E08D595D5AE24933768B5EAF1#7396";
const LIFECYCLE_INCARNATION_ROOT =
  "hash:C2EC402EDAC329D36F7BF97859AE1CFA335439EF0B73354DAB8162CF139CE14D#ED0D";
const LIFECYCLE_INCARNATIONS = [
  "hash:B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3#F840",
  "hash:C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3C3#064B",
  "hash:D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5D5#A393",
] as const;

const lifecycleLane = (
  id: number,
  dataspace_id: string,
  alias = `Lane ${id}`,
): NexusLifecycleView["lanes"][number] => ({
  id,
  shard_id: null,
  dataspace_id,
  alias,
  description: "",
  visibility: "public",
  lane_type: "default_public",
  governance: null,
  settlement: "xor",
  storage: "full_replica",
  proof_scheme: "sorafs_por_blake3",
  manifest_policy: "strict",
  confidential_compute: null,
  scheduler: null,
  settlement_buffer: null,
  metadata: {},
});

const lifecycleFixture = (
  lanes: NexusLifecycleView["lanes"],
): NexusLifecycleView => {
  if (!lanes.length) {
    throw new Error("Lifecycle fixtures require at least one active lane.");
  }
  const orderedLanes = [...lanes].sort((left, right) => left.id - right.id);
  return {
    version: 1,
    runtime_catalog_hash: null,
    lane_count: orderedLanes.at(-1)!.id + 1,
    lanes: orderedLanes,
    catalog_hash: LIFECYCLE_CATALOG_HASH,
    incarnations: orderedLanes.map((lane, index) => ({
      lane_id: lane.id,
      incarnation:
        LIFECYCLE_INCARNATIONS[index % LIFECYCLE_INCARNATIONS.length],
    })),
    incarnation_root: LIFECYCLE_INCARNATION_ROOT,
  };
};

describe("staking utilities", () => {
  it("collects dataspaces from the current Nexus lifecycle catalog", () => {
    const options = collectDataspaceOptions(
      lifecycleFixture([
        lifecycleLane(1, "1", "Core"),
        lifecycleLane(3, "2", "Public Lane A"),
        lifecycleLane(9, "2", "Public Lane B"),
      ]),
    );

    expect(options.map((option) => option.dataspaceId)).toEqual(["1", "2"]);
    expect(options[1].lanes.map((lane) => lane.laneId)).toEqual([3, 9]);
    expect(resolveLaneForDataspace(options, "2", 9)?.laneId).toBe(9);

    const defaultDataspace = chooseDefaultDataspaceId(options, null);
    expect(defaultDataspace).toBe("1");

    const lane = resolveLaneForDataspace(options, "2");
    expect(lane?.laneId).toBe(3);
    expect(lane?.alias).toBe("Public Lane A");
  });

  it("prefers existing validator selection and falls back to active", () => {
    const validators = [
      {
        validator: "validator-1",
        status: { type: "PendingActivation" },
      },
      {
        validator: "validator-2",
        authority_source: "staking",
        metadata: {
          operator_commission_bps: 0,
        },
        status: { type: "Active" },
      },
    ] as any;

    expect(pickDefaultValidator(validators, "validator-1", "alice")).toBe(
      "validator-1",
    );
    expect(pickDefaultValidator(validators, "", "alice")).toBe("validator-2");
    expect(
      pickDefaultValidator(
        [
          { ...validators[1], metadata: {} },
          { ...validators[1], validator: "validator-3" },
        ],
        "",
        "alice",
      ),
    ).toBe("validator-3");
  });

  it("returns no options when the lifecycle is unavailable", () => {
    const options = collectDataspaceOptions(null);

    expect(options).toEqual([]);
  });

  it("keeps large dataspace identifiers exact while sorting and selecting", () => {
    const options = collectDataspaceOptions(
      lifecycleFixture([
        lifecycleLane(1, "2"),
        lifecycleLane(2, "10"),
        lifecycleLane(3, "6647857470246403404"),
      ]),
    );

    expect(options.map((option) => option.dataspaceId)).toEqual([
      "2",
      "10",
      "6647857470246403404",
    ]);
    expect(chooseDefaultDataspaceId(options, "6647857470246403404")).toBe(
      "6647857470246403404",
    );
    expect(
      resolveLaneForDataspace(options, "6647857470246403404")?.laneId,
    ).toBe(3);
  });

  it("compares decimal strings without floating precision issues", () => {
    expect(compareDecimalStrings("1.200", "1.2")).toBe(0);
    expect(compareDecimalStrings("10", "2.99")).toBe(1);
    expect(compareDecimalStrings("0.099", "0.1")).toBe(-1);
    expect(compareDecimalStrings("0003.000", "3")).toBe(0);

    expect(() => compareDecimalStrings("3e2", "300")).toThrow(
      "decimal numeric string",
    );
  });

  it("ignores restricted lanes and supports a non-default public lane", () => {
    const options = collectDataspaceOptions(
      lifecycleFixture([
        { ...lifecycleLane(1, "1"), visibility: "restricted" },
        lifecycleLane(2, "1"),
        lifecycleLane(3, "1"),
      ]),
    );
    expect(resolveLaneForDataspace(options, "1")?.laneId).toBe(2);
    expect(resolveLaneForDataspace(options, "1", 3)?.laneId).toBe(3);
  });

  it("counts only positive funded entitlements as claimable", () => {
    expect(
      hasClaimableRewards([
        { amount: "0", claimable: true },
        { amount: "10", claimable: false },
      ] as any),
    ).toBe(false);
    expect(
      hasClaimableRewards([{ amount: "0.000000001", claimable: true }] as any),
    ).toBe(true);
  });

  it("keeps full-width XOR exact", () => {
    expect(sumXor(["9007199254740993.000000001", "0.000000009"])).toBe(
      "9007199254740993.00000001",
    );
    expect(xorLiteral(xorMinor("18446744073.709551615"))).toBe(
      "18446744073.709551615",
    );
    expect(() => xorMinor("0.0000000001")).toThrow();
  });

  it("converts every supported percentage to its exact basis points", () => {
    for (let bps = 0; bps <= 10_000; bps++) {
      const input = (bps / 100).toFixed(2);
      expect(commissionFromPercent(input)?.commissionBps).toBe(bps);
    }
  });

  it("requires an explicit whole commission from 0 to 10000 to accept nominations", () => {
    for (const commissionBps of [0, 1, 9999, 10_000]) {
      expect(
        delegationTerms({ operator_commission_bps: commissionBps }),
      ).toEqual({ commissionBps });
    }
    for (const value of [null, -1, 1.1, 10_001, "1", true, 1n]) {
      expect(delegationTerms({ operator_commission_bps: value })).toBeNull();
    }
    expect(delegationTerms({ commission_bps: 250 })).toBeNull();
    expect(
      delegationTerms({
        delegation_limit_xor_minor: 1,
        operator_commission_bps: 0,
      }),
    ).toBeNull();
  });

  it("distinguishes zero commission nominations from self stake only", () => {
    const validator = {
      validator: "v",
      authority_source: "staking",
      status: { type: "PendingActivation" },
      total_stake: "12",
      self_stake: "2",
      metadata: {
        operator_commission_bps: 0,
      },
    } as any;
    expect(acceptsStake(validator, "n")).toBe(true);
    expect(acceptsStake({ ...validator, metadata: {} }, "v")).toBe(true);
    expect(acceptsStake({ ...validator, metadata: {} }, "n")).toBe(false);
    expect(
      acceptsStake({ ...validator, authority_source: "manifest" }, "v"),
    ).toBe(false);
    for (const type of ["Exited", "Exiting", "Slashed", "AwaitingReadiness"]) {
      expect(acceptsStake({ ...validator, status: { type } }, "n")).toBe(false);
    }
  });
  it("reads validator operator metadata for fee commission and endpoint", () => {
    expect(
      readValidatorEndpoint({
        endpoint: "https://validator.example",
      }),
    ).toBe("https://validator.example");
  });

  it("rejects compatibility aliases and non-canonical validator metadata", () => {
    for (const metadata of [
      { rpc_url: "https://validator.example" },
      { rpcUrl: "https://validator.example" },
      { p2p_endpoint: "https://validator.example" },
      { p2pEndpoint: "https://validator.example" },
      { endpoint: " https://validator.example " },
      { endpoint: 42 },
    ]) {
      expect(readValidatorEndpoint(metadata)).toBe("");
    }
  });
});
