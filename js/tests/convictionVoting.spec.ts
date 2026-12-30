import { describe, expect, it } from "vitest";
import {
  ballotWeight,
  convictionMultiplier,
  describeDuration,
  estimateHeightTimeMs,
  lockOptions,
  summarizeTally,
  toSmallestUnits,
} from "@/utils/convictionVoting";
import type { ReferendumPolicy } from "@/types/parliament";

const policy: ReferendumPolicy = {
  asset_definition_id: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
  asset_scale: 2,
  minimum_bond: "150",
  conviction_step_blocks: "100",
  max_conviction: "6",
  approval_threshold_numerator: "1",
  approval_threshold_denominator: "2",
  minimum_turnout: "10",
  bond_escrow_account: "escrow",
  slash_receiver_account: "treasury",
};

describe("conviction voting", () => {
  it("converts amounts to exact units and refuses what the ledger refuses", () => {
    expect(toSmallestUnits("150", 2)).toBe(15_000n);
    expect(toSmallestUnits("1.5", 2)).toBe(150n);
    expect(toSmallestUnits("1.555", 2)).toBeNull();
    expect(toSmallestUnits("", 2)).toBeNull();
    expect(toSmallestUnits("-1", 2)).toBeNull();
    expect(toSmallestUnits(String(1n << 128n), 0)).toBeNull();
  });

  it("matches the ledger's floored square root and capped multiplier", () => {
    // floor(sqrt(15000)) = 122
    expect(ballotWeight("150", 0n, policy)).toBe(122n);
    expect(ballotWeight("150", 99n, policy)).toBe(122n);
    expect(ballotWeight("150", 100n, policy)).toBe(244n);
    expect(ballotWeight("150", 1_000_000n, policy)).toBe(732n);
    expect(ballotWeight("1.555", 100n, policy)).toBeNull();
    expect(convictionMultiplier(500n, policy)).toBe(6n);
  });

  it("offers the ledger's minimum, then the cheapest lock for each multiplier", () => {
    expect(lockOptions("250", policy)).toEqual([
      { durationBlocks: 250n, multiplier: 3n },
      { durationBlocks: 300n, multiplier: 4n },
      { durationBlocks: 400n, multiplier: 5n },
      { durationBlocks: 500n, multiplier: 6n },
    ]);
  });

  it("keeps the choice list short for a policy with many steps", () => {
    const options = lockOptions("100", { ...policy, max_conviction: "1000" });
    expect(options).toHaveLength(7);
    expect(options[0].durationBlocks).toBe(100n);
    expect(options[6].multiplier).toBe(1000n);
  });

  it("offers a single lock when the minimum already earns the maximum", () => {
    expect(lockOptions("9000", policy)).toEqual([
      { durationBlocks: 9000n, multiplier: 6n },
    ]);
  });

  it("applies the threshold to decisive votes and counts abstentions as turnout", () => {
    const summary = summarizeTally(
      { approve: "4", reject: "4", abstain: "2" },
      policy,
    );
    expect(summary).toMatchObject({
      turnout: 10n,
      ayeShare: 4000,
      nayShare: 4000,
      abstainShare: 2000,
      approvalShare: 5000,
      turnoutReached: true,
      thresholdReached: true,
    });
    expect(
      summarizeTally({ approve: "0", reject: "0", abstain: "20" }, policy),
    ).toMatchObject({
      approvalShare: null,
      turnoutReached: true,
      thresholdReached: false,
    });
    expect(
      summarizeTally({ approve: "0", reject: "0", abstain: "0" }, policy),
    ).toMatchObject({ ayeShare: 0, turnoutReached: false });
  });

  it("estimates times from the ledger clock and declines absurd heights", () => {
    const clock = {
      current_height: "100",
      current_block_timestamp_ms: "1000000",
      target_block_time_ms: "2000",
    };
    expect(estimateHeightTimeMs("130", clock)).toBe(1_060_000);
    expect(estimateHeightTimeMs("90", clock)).toBe(980_000);
    expect(estimateHeightTimeMs("18446744073709551615", clock)).toBeNull();
  });

  it("describes waits in the largest honest unit", () => {
    expect(describeDuration(10)).toEqual({ value: 1, unit: "minute" });
    expect(describeDuration(45 * 60_000)).toEqual({
      value: 45,
      unit: "minute",
    });
    expect(describeDuration(5 * 3_600_000)).toEqual({ value: 5, unit: "hour" });
    expect(describeDuration(3 * 86_400_000)).toEqual({ value: 3, unit: "day" });
  });
});
