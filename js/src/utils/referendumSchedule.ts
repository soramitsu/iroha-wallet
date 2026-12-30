import type { LedgerClock, ReferendumCreation } from "@/types/parliament";

const MINUTE = 60_000n;
const HOUR = 60n * MINUTE;
const DAY = 24n * HOUR;

/**
 * Time to read the review, sign and reach a block. A start height chosen now is
 * judged only when the transaction executes, so it needs this much slack.
 */
const SIGNING_MARGIN_MS = 5n * MINUTE;

const VOTING_LENGTHS_MS = [
  10n * MINUTE,
  30n * MINUTE,
  HOUR,
  6n * HOUR,
  DAY,
  3n * DAY,
  7n * DAY,
  14n * DAY,
  30n * DAY,
];
const START_DELAYS_MS = [HOUR, 6n * HOUR, DAY, 3n * DAY, 7n * DAY];

const blocksFor = (milliseconds: bigint, clock: LedgerClock): bigint => {
  const blockTime = BigInt(clock.target_block_time_ms);
  return blockTime === 0n ? 0n : (milliseconds + blockTime - 1n) / blockTime;
};

const ascending = (values: bigint[]): bigint[] =>
  [...new Set(values)].sort((left, right) => (left < right ? -1 : 1));

/** Voting lengths in blocks, always including the longest one allowed. */
export const votingLengthOptions = (
  creation: ReferendumCreation,
  clock: LedgerClock,
): bigint[] => {
  const minimum = BigInt(creation.minimum_window_blocks);
  const maximum = BigInt(creation.maximum_window_blocks);
  const offered = VOTING_LENGTHS_MS.map((length) =>
    blocksFor(length, clock),
  ).filter((blocks) => blocks >= minimum && blocks < maximum);
  return ascending([...offered, maximum]);
};

/** Start heights the ledger will still accept after a normal signing delay. */
export const startHeightOptions = (
  creation: ReferendumCreation,
  clock: LedgerClock,
): bigint[] => {
  const earliest = BigInt(creation.earliest_start_height);
  const latest = BigInt(creation.latest_start_height);
  const current = BigInt(clock.current_height);
  const withMargin = earliest + blocksFor(SIGNING_MARGIN_MS, clock);
  // A network with a very short range still gets the middle of that range.
  const soonest =
    withMargin <= latest ? withMargin : earliest + (latest - earliest) / 2n;
  const later = START_DELAYS_MS.map(
    (delay) => current + blocksFor(delay, clock),
  ).filter((height) => height > soonest && height <= latest);
  return ascending([soonest, ...later]);
};

/** A voting window counts both its first and its last block. */
export const closingHeight = (startHeight: bigint, blocks: bigint): bigint =>
  startHeight + blocks - 1n;

/** Control, separator and text-direction characters, except a line break. */
const isForbiddenCharacter = (character: string): boolean => {
  const code = character.codePointAt(0) ?? 0;
  return (
    (code < 0x20 && code !== 0x0a) ||
    (code >= 0x7f && code <= 0x9f) ||
    code === 0x061c ||
    code === 0x200e ||
    code === 0x200f ||
    code === 0x2028 ||
    code === 0x2029 ||
    (code >= 0x202a && code <= 0x202e) ||
    (code >= 0x2066 && code <= 0x2069)
  );
};

export type ReferendumTextProblem = "empty" | "too_long" | "characters";

/** Judge a title or question by the rules the ledger applies to it. */
export const referendumTextProblem = (
  text: string,
  maximumBytes: number,
  multiline: boolean,
): ReferendumTextProblem | null => {
  if (!text) return "empty";
  if (new TextEncoder().encode(text).length > maximumBytes) return "too_long";
  if (
    Array.from(text).some(isForbiddenCharacter) ||
    (!multiline && text.includes("\n"))
  ) {
    return "characters";
  }
  return null;
};
