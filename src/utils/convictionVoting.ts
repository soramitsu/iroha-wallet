import type {
  LedgerClock,
  ReferendumPolicy,
  ReferendumCounts,
} from "@/types/parliament";
import { parseCanonicalQuantity } from "@/utils/quantity";

const U128_MAX = (1n << 128n) - 1n;

/** A ballot recorded in block h stays locked through h + duration. */
export const ballotReleaseHeight = (recordedAt: bigint, duration: string) =>
  String(recordedAt + BigInt(duration) + 1n);

const integerSqrt = (value: bigint): bigint => {
  if (value < 2n) return value;
  let root = value;
  for (;;) {
    const next = (root + value / root) / 2n;
    if (next >= root) return root;
    root = next;
  }
};

const parseQuantityOrNull = (literal: string) => {
  try {
    return parseCanonicalQuantity(literal);
  } catch {
    return null;
  }
};

/** Smallest asset units, or null when the ledger would refuse the amount. */
export const toSmallestUnits = (
  amount: string,
  assetScale: number,
): bigint | null => {
  const quantity = parseQuantityOrNull(amount);
  if (!quantity || quantity.scale > assetScale) return null;
  const units = quantity.mantissa * 10n ** BigInt(assetScale - quantity.scale);
  return units > U128_MAX ? null : units;
};

export const convictionMultiplier = (
  durationBlocks: bigint,
  policy: Pick<ReferendumPolicy, "conviction_step_blocks" | "max_conviction">,
): bigint => {
  const factor = durationBlocks / BigInt(policy.conviction_step_blocks) + 1n;
  const maximum = BigInt(policy.max_conviction);
  return factor > maximum ? maximum : factor;
};

/**
 * The ledger's exact ballot weight:
 * `floor(sqrt(units)) * min(1 + duration / step, maximum)`.
 */
export const ballotWeight = (
  amount: string,
  durationBlocks: bigint,
  policy: ReferendumPolicy,
): bigint | null => {
  const units = toSmallestUnits(amount, policy.asset_scale);
  if (units === null) return null;
  const weight =
    integerSqrt(units) * convictionMultiplier(durationBlocks, policy);
  return weight > U128_MAX ? null : weight;
};

export interface LockOption {
  durationBlocks: bigint;
  multiplier: bigint;
}

/**
 * The locks worth offering: the shortest one the ledger accepts now, then the
 * shortest lock for every higher multiplier.
 *
 * The ledger names its own minimum, which already covers the end of voting and
 * an existing ballot. A lock is counted from the block that executes the
 * ballot, so a delay only makes it end later.
 */
export const lockOptions = (
  minimumDurationBlocks: string,
  policy: ReferendumPolicy,
): LockOption[] => {
  const step = BigInt(policy.conviction_step_blocks);
  const maximum = BigInt(policy.max_conviction);
  const shortest = BigInt(minimumDurationBlocks);
  const first = {
    durationBlocks: shortest,
    multiplier: convictionMultiplier(shortest, policy),
  };
  const options = [first];
  // A policy may allow thousands of steps; seven choices stay readable.
  const stride = (maximum - first.multiplier) / 6n || 1n;
  for (
    let multiplier = first.multiplier + stride;
    multiplier <= maximum && options.length < 7;
    multiplier += stride
  ) {
    options.push({ durationBlocks: (multiplier - 1n) * step, multiplier });
  }
  const last = options[options.length - 1];
  if (last.multiplier < maximum) {
    const longest = {
      durationBlocks: (maximum - 1n) * step,
      multiplier: maximum,
    };
    if (options.length < 7) options.push(longest);
    else options[options.length - 1] = longest;
  }
  return options;
};

export interface TallySummary {
  turnout: bigint;
  /** Basis points of the turnout, for bar widths. */
  ayeShare: number;
  nayShare: number;
  abstainShare: number;
  /** Basis points of Aye among Aye and Nay, or null with no decisive vote. */
  approvalShare: number | null;
  turnoutReached: boolean;
  thresholdReached: boolean;
}

const basisPoints = (part: bigint, whole: bigint): number =>
  whole === 0n ? 0 : Number((part * 10_000n) / whole);

/** Judge a tally by the same frozen threshold and turnout the ledger uses. */
export const summarizeTally = (
  tally: ReferendumCounts,
  policy: ReferendumPolicy,
): TallySummary => {
  const aye = BigInt(tally.approve);
  const nay = BigInt(tally.reject);
  const abstain = BigInt(tally.abstain);
  const decisive = aye + nay;
  const turnout = decisive + abstain;
  return {
    turnout,
    ayeShare: basisPoints(aye, turnout),
    nayShare: basisPoints(nay, turnout),
    abstainShare: basisPoints(abstain, turnout),
    approvalShare: decisive === 0n ? null : basisPoints(aye, decisive),
    turnoutReached: turnout >= BigInt(policy.minimum_turnout),
    thresholdReached:
      decisive !== 0n &&
      aye * BigInt(policy.approval_threshold_denominator) >=
        decisive * BigInt(policy.approval_threshold_numerator),
  };
};

/** Estimated wall-clock time of a block height, or null for an absurd one. */
export const estimateHeightTimeMs = (
  height: string,
  clock: LedgerClock,
): number | null => {
  const blocks = BigInt(height) - BigInt(clock.current_height);
  const offset = blocks * BigInt(clock.target_block_time_ms);
  const limit = 100n * 365n * 86_400_000n;
  if (offset > limit || offset < -limit) return null;
  return Number(BigInt(clock.current_block_timestamp_ms) + offset);
};

export type DurationUnit = "minute" | "hour" | "day";

/** The largest unit that still describes a wait without false precision. */
export const describeDuration = (
  milliseconds: number,
): { value: number; unit: DurationUnit } => {
  const minutes = Math.max(1, Math.round(milliseconds / 60_000));
  if (minutes < 90) return { value: minutes, unit: "minute" };
  const hours = Math.round(minutes / 60);
  if (hours < 48) return { value: hours, unit: "hour" };
  return { value: Math.round(hours / 24), unit: "day" };
};
