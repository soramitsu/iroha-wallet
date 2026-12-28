import type { DelegationTerms } from "../types/staking";
import { parseCanonicalQuantity } from "./quantity";
import type {
  NexusLifecycleView,
  PublicLanePendingRewardView,
  PublicLaneValidatorRecordView,
} from "@/types/iroha";

export type DataspaceLaneOption = {
  dataspaceId: string;
  laneId: number;
  alias: string;
};

export type DataspaceOption = {
  dataspaceId: string;
  lanes: DataspaceLaneOption[];
};

const DECIMAL_PATTERN = /^\d+(\.\d+)?$/;

export const collectDataspaceOptions = (
  lifecycle: NexusLifecycleView | null | undefined,
): DataspaceOption[] => {
  const lanesByDataspace = new Map<string, Map<number, DataspaceLaneOption>>();

  for (const lane of lifecycle?.lanes ?? []) {
    if (lane.visibility !== "public") continue;
    const byLane = lanesByDataspace.get(lane.dataspace_id) ?? new Map();
    byLane.set(lane.id, {
      dataspaceId: lane.dataspace_id,
      laneId: lane.id,
      alias: lane.alias,
    });
    lanesByDataspace.set(lane.dataspace_id, byLane);
  }

  return [...lanesByDataspace.entries()]
    .sort(([left], [right]) => {
      const lengthOrder = left.length - right.length;
      return lengthOrder || left.localeCompare(right);
    })
    .map(([dataspaceId, lanesById]): DataspaceOption => {
      const orderedLanes = [...lanesById.values()].sort(
        (left, right) => left.laneId - right.laneId,
      );
      return {
        dataspaceId,
        lanes: orderedLanes,
      };
    });
};

export const chooseDefaultDataspaceId = (
  options: DataspaceOption[],
  preferredDataspaceId: string | null,
): string | null => {
  if (
    preferredDataspaceId !== null &&
    options.some((option) => option.dataspaceId === preferredDataspaceId)
  ) {
    return preferredDataspaceId;
  }
  return options[0]?.dataspaceId ?? null;
};

export const resolveLaneForDataspace = (
  options: DataspaceOption[],
  dataspaceId: string | null,
  laneId: number | null = null,
): DataspaceLaneOption | null => {
  if (dataspaceId === null) return null;
  const dataspace = options.find(
    (option) => option.dataspaceId === dataspaceId,
  );
  if (!dataspace) return null;
  return (
    dataspace.lanes.find((lane) => lane.laneId === laneId) ??
    dataspace.lanes[0] ??
    null
  );
};

export const pickDefaultValidator = (
  validators: PublicLaneValidatorRecordView[],
  currentValidator: string,
  accountId: string,
): string => {
  if (currentValidator) {
    const currentExists = validators.some(
      (validator) => validator.validator === currentValidator,
    );
    if (currentExists) {
      return currentValidator;
    }
  }

  const eligible = validators.filter((entry) => acceptsStake(entry, accountId));
  const firstActive = eligible.find(
    (validator) => validator.status.type === "Active",
  );
  return (
    firstActive?.validator ??
    eligible[0]?.validator ??
    validators[0]?.validator ??
    ""
  );
};

const normalizeDecimalString = (value: string, label: string) => {
  const normalized = value.trim();
  if (!DECIMAL_PATTERN.test(normalized)) {
    throw new Error(`${label} must be a decimal numeric string.`);
  }
  const [rawInteger, rawFraction = ""] = normalized.split(".");
  const integer = rawInteger.replace(/^0+(?=\d)/, "");
  const fraction = rawFraction.replace(/0+$/, "");
  return {
    integer: integer || "0",
    fraction,
  };
};

export const compareDecimalStrings = (left: string, right: string): number => {
  const leftValue = normalizeDecimalString(left, "left");
  const rightValue = normalizeDecimalString(right, "right");

  if (leftValue.integer.length !== rightValue.integer.length) {
    return leftValue.integer.length > rightValue.integer.length ? 1 : -1;
  }
  if (leftValue.integer !== rightValue.integer) {
    return leftValue.integer > rightValue.integer ? 1 : -1;
  }

  const scale = Math.max(leftValue.fraction.length, rightValue.fraction.length);
  if (scale === 0) {
    return 0;
  }
  const leftFraction = leftValue.fraction.padEnd(scale, "0");
  const rightFraction = rightValue.fraction.padEnd(scale, "0");
  if (leftFraction === rightFraction) {
    return 0;
  }
  return leftFraction > rightFraction ? 1 : -1;
};

export const readValidatorEndpoint = (
  metadata: Record<string, unknown> | null | undefined,
): string => {
  if (!metadata) {
    return "";
  }
  const endpoint = metadata.endpoint;
  if (
    typeof endpoint === "string" &&
    endpoint.length > 0 &&
    endpoint.trim() === endpoint
  ) {
    return endpoint;
  }
  return "";
};

// XOR amounts have up to nine decimal places. Keep all arithmetic exact.
export const xorMinor = (literal: string): bigint => {
  const { mantissa, scale } = parseCanonicalQuantity(literal);
  if (scale > 9 || mantissa < 0n) throw new Error("Invalid XOR amount.");
  return mantissa * 10n ** BigInt(9 - scale);
};

export const xorLiteral = (minor: bigint): string => {
  const digits = minor.toString().padStart(10, "0");
  return `${digits.slice(0, -9)}.${digits.slice(-9)}`.replace(/\.?0+$/u, "");
};

export const sumXor = (amounts: string[]) =>
  xorLiteral(amounts.reduce((sum, amount) => sum + xorMinor(amount), 0n));

// Convert user-entered percentages to whole basis points without rounding.
export const commissionFromPercent = (
  input: string,
): DelegationTerms | null => {
  const match = /^(\d{1,3})(?:[.,](\d{1,2}))?$/u.exec(input);
  if (!match) return null;
  const [, whole, fraction = ""] = match;
  const commissionBps = Number(whole) * 100 + Number(fraction.padEnd(2, "0"));
  return commissionBps <= 10_000 ? { commissionBps } : null;
};

export const delegationTerms = (
  metadata: Record<string, unknown>,
): DelegationTerms | null => {
  const commission = metadata.operator_commission_bps;
  if (
    Object.hasOwn(metadata, "delegation_limit_xor_minor") ||
    typeof commission !== "number" ||
    !Number.isInteger(commission) ||
    commission < 0 ||
    commission > 10_000
  )
    return null;
  return { commissionBps: commission };
};

export const acceptsStake = (
  validator: PublicLaneValidatorRecordView,
  accountId: string,
) =>
  validator.authority_source === "staking" &&
  ["Active", "PendingActivation"].includes(validator.status.type) &&
  (validator.validator === accountId ||
    delegationTerms(validator.metadata) !== null);

export const hasClaimableRewards = (rewards: PublicLanePendingRewardView[]) =>
  rewards.some((reward) => reward.claimable && xorMinor(reward.amount) > 0n);
