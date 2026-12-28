import type { ToriiClient } from "@iroha/iroha-js";
import {
  NumericV1,
  decodeI105AccountAddress,
  normalizeAssetDefinitionId,
  normalizeAssetHoldingId,
} from "@iroha/iroha-js/browser";
import type {
  NexusLifecycleIncarnationView,
  NexusLifecycleLaneView,
  NexusLifecycleView,
  PublicLanePendingRewardView,
  PublicLaneRewardsResponseView,
  PublicLaneStakeLotView,
  PublicLaneStakeResponseView,
  PublicLaneStakeShareView,
  PublicLaneUnbondingView,
  PublicLaneValidatorRecordView,
  PublicLaneValidatorStatusView,
  PublicLaneValidatorsResponseView,
} from "../src/types/iroha";
import {
  MAX_TORII_JSON_RESPONSE_BYTES,
  readBoundedJsonResponse,
} from "./boundedJsonResponse";
import { parseStrictJson } from "./secureBoundedJson";
import { SORA_XOR_ASSET_DEFINITION_ID } from "../src/utils/assetId";
import { sanitizeErrorMessage } from "../src/utils/errorMessage";
import { delegationTerms, xorMinor } from "../src/utils/staking";

export type {
  NexusLifecycleView,
  PublicLaneRewardsResponseView,
  PublicLaneStakeResponseView,
  PublicLaneValidatorsResponseView,
} from "../src/types/iroha";

export type ExplorerAccountQrResponse = Awaited<
  ReturnType<ToriiClient["getExplorerAccountQr"]>
>;

const toRecord = (value: unknown, label: string): Record<string, unknown> => {
  if (!value || typeof value !== "object" || Array.isArray(value)) {
    throw new Error(`${label} must be an object.`);
  }
  return value as Record<string, unknown>;
};

const assertExactObjectKeys = (
  record: Record<string, unknown>,
  expectedKeys: readonly string[],
  label: string,
): void => {
  const actual = Object.keys(record).sort();
  const expected = [...expectedKeys].sort();
  if (
    actual.length !== expected.length ||
    actual.some((key, index) => key !== expected[index])
  ) {
    throw new Error(`${label} must contain exactly ${expected.join(", ")}.`);
  }
};

const requireExactU64 = (value: unknown, label: string): number | bigint => {
  if (typeof value === "bigint") {
    if (value >= 0n && value <= 0xffff_ffff_ffff_ffffn) return value;
    throw new Error(`${label} must fit an unsigned 64-bit integer.`);
  }
  return requireExactNonNegativeInteger(value, label);
};

const toStringValue = (value: unknown, label: string) => {
  if (typeof value !== "string" || !value.trim()) {
    throw new Error(`${label} must be a non-empty string.`);
  }
  return value;
};

const toNullableExactString = (
  value: unknown,
  label: string,
): string | null => {
  if (value === null) return null;
  if (typeof value !== "string") {
    throw new Error(`${label} must be a string or null.`);
  }
  return value;
};

const CANONICAL_HASH_LITERAL_PATTERN = /^hash:[0-9A-F]{64}#[0-9A-F]{4}$/u;
const toCanonicalHashLiteral = (value: unknown, label: string): string => {
  const literal = toStringValue(value, label);
  if (!CANONICAL_HASH_LITERAL_PATTERN.test(literal)) {
    throw new Error(`${label} must be a canonical hash literal.`);
  }
  return literal;
};

const toStringMetadataRecord = (
  value: unknown,
  label: string,
): Record<string, string> => {
  const record = toRecord(value, label);
  for (const [key, entry] of Object.entries(record)) {
    if (typeof entry !== "string") {
      throw new Error(`${label}.${key} must be a string.`);
    }
  }
  return record as Record<string, string>;
};

const toArray = (value: unknown, label: string): unknown[] => {
  if (!Array.isArray(value)) {
    throw new Error(`${label} must be an array.`);
  }
  return value;
};

const requireExactNonEmptyString = (value: unknown, label: string): string => {
  if (typeof value !== "string" || !value.trim() || value !== value.trim()) {
    throw new Error(`${label} must be a non-empty string.`);
  }
  return value;
};

const rethrowNativeBindingError = (error: unknown) => {
  if (
    typeof error === "object" &&
    error !== null &&
    "code" in error &&
    error.code === "ERR_IROHA_NATIVE_BINDING"
  ) {
    throw error;
  }
};

const requireExactCanonicalI105Account = (
  value: unknown,
  label: string,
  expectedNetworkPrefix?: number,
): string => {
  const literal = requireExactNonEmptyString(value, label);
  try {
    decodeI105AccountAddress(
      literal,
      expectedNetworkPrefix === undefined
        ? undefined
        : { expectDiscriminant: expectedNetworkPrefix },
    );
  } catch (error) {
    rethrowNativeBindingError(error);
    throw new Error(`${label} must be an exact canonical I105 account.`);
  }
  return literal;
};

const requireExactCanonicalAssetDefinitionId = (
  value: unknown,
  label: string,
): string => {
  const literal = requireExactNonEmptyString(value, label);
  try {
    if (normalizeAssetDefinitionId(literal, label) !== literal) {
      throw new Error("non-canonical asset definition ID");
    }
  } catch {
    throw new Error(
      `${label} must be an exact canonical Base58 asset definition ID.`,
    );
  }
  return literal;
};

const requireExactCanonicalAssetHoldingId = (
  value: unknown,
  label: string,
): string => {
  const literal = requireExactNonEmptyString(value, label);
  try {
    if (normalizeAssetHoldingId(literal, label) !== literal) {
      throw new Error("non-canonical asset holding ID");
    }
    const [assetDefinitionId, accountId, scope] = literal.split("#");
    requireExactCanonicalAssetDefinitionId(
      assetDefinitionId,
      `${label}.assetDefinitionId`,
    );
    requireExactCanonicalI105Account(accountId, `${label}.accountId`);
    if (scope !== undefined) {
      const match = /^dataspace:(0|[1-9]\d*)$/u.exec(scope);
      if (!match || BigInt(match[1]) > 0xffff_ffff_ffff_ffffn) {
        throw new Error("non-canonical dataspace scope");
      }
    }
  } catch (error) {
    rethrowNativeBindingError(error);
    throw new Error(
      `${label} must be an exact canonical internal AssetId literal.`,
    );
  }
  return literal;
};

const requireExactCanonicalQuantity = (
  value: unknown,
  label: string,
): string => {
  const literal = requireExactNonEmptyString(value, label);
  try {
    if (NumericV1.decodeQuantityJson(literal).toString() !== literal) {
      throw new Error("non-canonical quantity");
    }
  } catch {
    throw new Error(`${label} must be an exact canonical Quantity.`);
  }
  return literal;
};

const requireExactNonNegativeInteger = (
  value: unknown,
  label: string,
): number => {
  if (typeof value !== "number" || !Number.isSafeInteger(value) || value < 0) {
    throw new Error(`${label} must be a non-negative integer number.`);
  }
  return value;
};

const requireExactU32 = (value: unknown, label: string): number => {
  const normalized = requireExactNonNegativeInteger(value, label);
  if (normalized > 0xffff_ffff) {
    throw new Error(`${label} must fit the current u32 contract.`);
  }
  return normalized;
};

const requireExactPositiveU32 = (value: unknown, label: string): number => {
  const normalized = requireExactU32(value, label);
  if (normalized === 0) {
    throw new Error(`${label} must be a positive u32 integer.`);
  }
  return normalized;
};

const requireExactPositiveInteger = (value: unknown, label: string): number => {
  const normalized = requireExactNonNegativeInteger(value, label);
  if (normalized === 0) {
    throw new Error(`${label} must be a positive integer number.`);
  }
  return normalized;
};

const requireExactNullableInteger = (
  value: unknown,
  label: string,
): number | null =>
  value === null ? null : requireExactNonNegativeInteger(value, label);

const requireExactEnum = <T extends string>(
  value: unknown,
  label: string,
  allowed: readonly T[],
): T => {
  const literal = requireExactNonEmptyString(value, label);
  if (!allowed.includes(literal as T)) {
    throw new Error(`${label} must be one of ${allowed.join(", ")}.`);
  }
  return literal as T;
};

const requireExactNullablePositiveInteger = (
  value: unknown,
  label: string,
): number | null =>
  value === null ? null : requireExactPositiveInteger(value, label);

const normalizeLifecycleConfidentialCompute = (
  value: unknown,
  label: string,
): NexusLifecycleLaneView["confidential_compute"] => {
  if (value === null) return null;
  const record = toRecord(value, label);
  assertExactObjectKeys(
    record,
    ["mechanism", "key_version", "allowed_audiences"],
    label,
  );
  return {
    mechanism: requireExactEnum(record.mechanism, `${label}.mechanism`, [
      "encryption",
      "secret_sharing",
    ] as const),
    key_version: requireExactPositiveU32(
      record.key_version,
      `${label}.key_version`,
    ),
    allowed_audiences: toArray(
      record.allowed_audiences,
      `${label}.allowed_audiences`,
    ).map((entry, index) =>
      requireExactNonEmptyString(entry, `${label}.allowed_audiences[${index}]`),
    ),
  };
};

const normalizeLifecycleScheduler = (
  value: unknown,
  label: string,
): NexusLifecycleLaneView["scheduler"] => {
  if (value === null) return null;
  const record = toRecord(value, label);
  assertExactObjectKeys(
    record,
    ["teu_capacity", "starvation_bound_slots"],
    label,
  );
  return {
    teu_capacity: requireExactNullablePositiveInteger(
      record.teu_capacity,
      `${label}.teu_capacity`,
    ),
    starvation_bound_slots: requireExactNullablePositiveInteger(
      record.starvation_bound_slots,
      `${label}.starvation_bound_slots`,
    ),
  };
};

const normalizeLifecycleSettlementBuffer = (
  value: unknown,
  label: string,
): NexusLifecycleLaneView["settlement_buffer"] => {
  if (value === null) return null;
  const record = toRecord(value, label);
  assertExactObjectKeys(
    record,
    ["account_id", "asset_definition_id", "capacity"],
    label,
  );
  return {
    account_id: requireExactCanonicalI105Account(
      record.account_id,
      `${label}.account_id`,
    ),
    asset_definition_id: requireExactCanonicalAssetDefinitionId(
      record.asset_definition_id,
      `${label}.asset_definition_id`,
    ),
    capacity: requireExactCanonicalQuantity(
      record.capacity,
      `${label}.capacity`,
    ),
  };
};

export const normalizeBaseUrl = (url: string) => {
  const trimmed = url.trim().replace(/\/$/, "");
  if (!trimmed.startsWith("http")) {
    throw new Error("Torii URL must include http or https scheme");
  }
  return trimmed;
};

const BINARY_API_ERROR_CONTENT_TYPES = ["application/x-norito"];
const BINARY_API_ERROR_DETAIL_KEYWORDS =
  /\b(account|invalid|missing|unsupported|expected|forbidden|bad request|internal server error|too many requests|not found|already|failed|failure|timed out|timeout|unavailable|disabled|denied|required|must|rejected|malformed|unknown|ERR_[A-Z0-9_]+)\b/i;

const readResponseHeader = (
  response: Pick<Response, "headers">,
  name: string,
): string => {
  if (!response.headers || typeof response.headers.get !== "function") {
    return "";
  }
  return response.headers.get(name)?.trim() ?? "";
};

const isBinaryApiErrorContentType = (contentType: string) => {
  const normalized = contentType.trim().toLowerCase();
  if (!normalized) {
    return false;
  }
  return BINARY_API_ERROR_CONTENT_TYPES.some((candidate) =>
    normalized.includes(candidate),
  );
};

const isBinaryApiErrorSegmentSeparator = (character: string): boolean => {
  const code = character.charCodeAt(0);
  return (
    character === "\ufffd" ||
    (code >= 0 && code <= 8) ||
    (code >= 14 && code <= 31) ||
    (code >= 127 && code <= 159)
  );
};

const splitBinaryApiErrorSegments = (text: string): string[] => {
  const segments: string[] = [];
  let current = "";
  for (const character of text) {
    if (isBinaryApiErrorSegmentSeparator(character)) {
      if (current) {
        segments.push(current);
        current = "";
      }
      continue;
    }
    current += character;
  }
  if (current) {
    segments.push(current);
  }
  return segments;
};

const extractBinaryApiErrorDetail = (text: string): string => {
  const candidates = splitBinaryApiErrorSegments(text)
    .map((segment) => sanitizeErrorMessage(segment))
    .filter(
      (segment) =>
        segment.length >= 4 && BINARY_API_ERROR_DETAIL_KEYWORDS.test(segment),
    );
  return candidates.sort((left, right) => right.length - left.length)[0] ?? "";
};

const GENERIC_API_ERROR_DETAILS = new Set([
  "request failed",
  "forbidden",
  "bad request",
  "internal server error",
  "too many requests",
]);

const normalizeApiErrorDetail = (value: string): string =>
  value.trim().replace(/\.+$/, "").toLowerCase();

const isGenericApiErrorDetail = (value: string): boolean =>
  GENERIC_API_ERROR_DETAILS.has(normalizeApiErrorDetail(value));

const collectApiErrorDetails = (payload: unknown): string[] => {
  if (typeof payload === "string") {
    const detail = payload.trim();
    return detail ? [detail] : [];
  }
  if (typeof payload === "number" || typeof payload === "boolean") {
    return [String(payload)];
  }
  if (Array.isArray(payload)) {
    return payload.flatMap((item) => collectApiErrorDetails(item));
  }
  if (!payload || typeof payload !== "object") {
    return [];
  }

  const record = payload as Record<string, unknown>;
  const priorityKeys = [
    "detail",
    "details",
    "message",
    "error",
    "errors",
    "reason",
    "cause",
  ];
  const details: string[] = [];

  for (const key of priorityKeys) {
    details.push(...collectApiErrorDetails(record[key]));
  }

  for (const [key, value] of Object.entries(record)) {
    if (priorityKeys.includes(key)) {
      continue;
    }
    details.push(...collectApiErrorDetails(value));
  }

  return details;
};

export const extractApiErrorDetail = (payload: unknown): string => {
  const details = collectApiErrorDetails(payload)
    .map((detail) => sanitizeErrorMessage(detail))
    .filter(Boolean);
  return (
    details.find((detail) => !isGenericApiErrorDetail(detail)) ??
    details[0] ??
    ""
  );
};

export const readApiErrorDetail = async (
  response: Pick<Response, "headers" | "text">,
): Promise<string> => {
  const rejectCode = sanitizeErrorMessage(
    readResponseHeader(response, "x-iroha-reject-code"),
  );
  if (rejectCode) {
    return rejectCode;
  }

  const contentType = readResponseHeader(response, "content-type");
  if (isBinaryApiErrorContentType(contentType)) {
    return extractBinaryApiErrorDetail(await response.text().catch(() => ""));
  }

  const text = (await response.text().catch(() => "")).trim();
  if (!text) {
    return "";
  }

  try {
    return sanitizeErrorMessage(
      extractApiErrorDetail(JSON.parse(text)) || text,
    );
  } catch {
    return sanitizeErrorMessage(text);
  }
};

export const formatOnboardingError = (input: {
  status: number;
  statusText: string;
  detail?: string;
}) => {
  const detail = String(input.detail ?? "").trim();
  if (input.status === 403) {
    const guidance =
      "UAID alias registration is disabled on this Torii endpoint. Save the wallet locally instead, or use authority registration if you need the account on-chain.";
    return detail
      ? `Alias registration failed with status ${input.status} (${input.statusText}): ${guidance} Detail: ${detail}`
      : `Alias registration failed with status ${input.status} (${input.statusText}): ${guidance}`;
  }
  return detail
    ? `Alias registration failed with status ${input.status} (${input.statusText}): ${detail}`
    : `Alias registration failed with status ${input.status} (${input.statusText})`;
};

export const normalizeExplorerAccountQrPayload = (
  payload: Record<string, unknown>,
): ExplorerAccountQrResponse => {
  assertExactObjectKeys(
    payload,
    [
      "canonicalId",
      "literal",
      "networkPrefix",
      "errorCorrection",
      "modules",
      "qrVersion",
      "svg",
    ],
    "explorer account QR response",
  );
  const networkPrefix = requireExactPositiveInteger(
    payload.networkPrefix,
    "explorer account QR networkPrefix",
  );
  if (networkPrefix > 0xffff) {
    throw new Error(
      "explorer account QR networkPrefix must fit the current u16 contract.",
    );
  }
  const canonicalId = requireExactCanonicalI105Account(
    payload.canonicalId,
    "explorer account QR canonicalId",
    networkPrefix,
  );
  const literal = requireExactCanonicalI105Account(
    payload.literal,
    "explorer account QR literal",
    networkPrefix,
  );
  if (canonicalId !== literal) {
    throw new Error(
      "explorer account QR canonicalId and literal must be identical.",
    );
  }
  if (payload.errorCorrection !== "M") {
    throw new Error("explorer account QR errorCorrection must be M.");
  }
  if (payload.modules !== 192) {
    throw new Error("explorer account QR modules must be 192.");
  }

  return {
    canonicalId,
    literal,
    networkPrefix,
    errorCorrection: "M",
    modules: 192,
    qrVersion: requireExactPositiveInteger(
      payload.qrVersion,
      "explorer account QR qrVersion",
    ),
    svg: requireExactNonEmptyString(payload.svg, "explorer account QR svg"),
  };
};

export const assertExplorerAccountQrMatchesRequestedAccount = (
  payload: Record<string, unknown>,
  expectedAccountId: string,
): ExplorerAccountQrResponse => {
  const normalized = normalizeExplorerAccountQrPayload(payload);
  if (normalized.literal !== expectedAccountId) {
    throw new Error(
      "Explorer QR response account did not match the requested account.",
    );
  }
  return normalized;
};

// These JSON integers are restated when selecting a dataspace or signing a
// staking operation. Recover each u64 from its original token before rounding.
const laneIntegerFields = new Set([
  "dataspace_id",
  "operator_commission_bps",
  "beneficiary_revision",
  "expected_claim_sequence",
]);

const exactLaneInteger = (
  key: string,
  value: unknown,
  context?: { source?: string },
): unknown => {
  if (typeof value !== "number" || !laneIntegerFields.has(key)) return value;
  const token = context?.source;
  if (!token || !/^(?:0|[1-9][0-9]{0,19})$/u.test(token)) {
    throw new Error(`${key} must be an unsigned integer JSON token.`);
  }
  return Number.isSafeInteger(value)
    ? value
    : requireExactU64(BigInt(token), key);
};

export const readPublicLaneResponse = async (
  response: Response,
  label: string,
): Promise<Record<string, unknown>> =>
  toRecord(
    await readBoundedJsonResponse(response, {
      label,
      maximumBytes: MAX_TORII_JSON_RESPONSE_BYTES,
      requireApplicationJson: true,
      reviver: exactLaneInteger,
    }),
    label,
  );

const normalizeLaneCollection = <T>(
  payload: Record<string, unknown>,
  laneId: number,
  name: string,
  rowKeys: readonly string[],
  decode: (row: Record<string, unknown>, label: string) => T,
) => {
  assertExactObjectKeys(
    payload,
    ["lane_id", "total", "items"],
    `${name} response`,
  );
  if (requireExactU32(payload.lane_id, `${name}.lane_id`) !== laneId) {
    throw new Error(`${name}.lane_id did not match the requested lane.`);
  }
  const total = requireExactNonNegativeInteger(payload.total, `${name}.total`);
  const rawItems = toArray(payload.items, `${name}.items`);
  if (total !== rawItems.length) {
    throw new Error(`${name}.total must equal ${name}.items.length.`);
  }
  const items = rawItems.map((raw, index) => {
    const label = `${name}.items[${index}]`;
    const row = toRecord(raw, label);
    assertExactObjectKeys(row, ["lane_id", ...rowKeys], label);
    if (row.lane_id !== laneId) {
      throw new Error(`${label}.lane_id did not match the requested lane.`);
    }
    return decode(row, label);
  });
  return { lane_id: laneId, total, items };
};

const normalizeStakeMetadata = (
  raw: unknown,
  label: string,
  nomination = false,
) => {
  const metadata = toRecord(raw, label);
  if (Object.hasOwn(metadata, "delegation_limit_xor_minor")) {
    throw new Error(`${label} includes retired delegation_limit_xor_minor.`);
  }
  if (
    (nomination || Object.hasOwn(metadata, "operator_commission_bps")) &&
    delegationTerms(metadata) === null
  ) {
    throw new Error(
      `${label} requires operator_commission_bps from 0 to 10000.`,
    );
  }
  return metadata;
};

const stakeQuantity = (raw: unknown, label: string) => {
  const literal = requireExactNonEmptyString(raw, label);
  try {
    return { literal, minor: xorMinor(literal) };
  } catch {
    throw new Error(`${label} must be an exact canonical Quantity in XOR.`);
  }
};

const normalizeValidatorStatus = (
  raw: unknown,
  label: string,
): PublicLaneValidatorStatusView => {
  const status = toRecord(raw, label);
  const type = status.type;
  switch (type) {
    case "PendingActivation":
      assertExactObjectKeys(status, ["type", "activates_at_height"], label);
      return {
        type,
        activates_at_height: requireExactPositiveInteger(
          status.activates_at_height,
          `${label}.activates_at_height`,
        ),
      };
    case "Active":
    case "Exited":
      assertExactObjectKeys(status, ["type"], label);
      return { type };
    case "AwaitingReadiness":
      assertExactObjectKeys(status, ["type", "missed_target_epoch"], label);
      return {
        type,
        missed_target_epoch: requireExactNonNegativeInteger(
          status.missed_target_epoch,
          `${label}.missed_target_epoch`,
        ),
      };
    case "Exiting":
      assertExactObjectKeys(status, ["type", "releases_at_ms"], label);
      return {
        type,
        releases_at_ms: requireExactNonNegativeInteger(
          status.releases_at_ms,
          `${label}.releases_at_ms`,
        ),
      };
    case "Slashed":
      assertExactObjectKeys(status, ["type", "slash_id"], label);
      return {
        type,
        slash_id: requireExactNonEmptyString(
          status.slash_id,
          `${label}.slash_id`,
        ),
      };
    default:
      throw new Error(`${label}.type is not a current status variant.`);
  }
};

export const normalizePublicLaneValidatorsPayload = (
  payload: Record<string, unknown>,
  laneId: number,
): PublicLaneValidatorsResponseView => {
  const seen = new Set<string>();
  return normalizeLaneCollection<PublicLaneValidatorRecordView>(
    payload,
    laneId,
    "validators",
    [
      "validator",
      "peer_id",
      "stake_account",
      "total_stake",
      "self_stake",
      "status",
      "activation_height",
      "deactivation_height",
      "election_exit_height",
      "metadata",
      "authority_source",
    ],
    (row, label) => {
      const validator = requireExactCanonicalI105Account(
        row.validator,
        `${label}.validator`,
      );
      if (seen.has(validator))
        throw new Error(`${label} duplicates a validator.`);
      seen.add(validator);
      if (row.stake_account !== validator) {
        throw new Error(`${label}.stake_account must match the validator.`);
      }
      const authority = requireExactEnum(
        row.authority_source,
        `${label}.authority_source`,
        ["staking", "manifest"] as const,
      );
      const status = normalizeValidatorStatus(row.status, `${label}.status`);
      const activation = requireExactNullablePositiveInteger(
        row.activation_height,
        `${label}.activation_height`,
      );
      const deactivation = requireExactNullableInteger(
        row.deactivation_height,
        `${label}.deactivation_height`,
      );
      const exit = requireExactNullableInteger(
        row.election_exit_height,
        `${label}.election_exit_height`,
      );
      const metadata = normalizeStakeMetadata(
        row.metadata,
        `${label}.metadata`,
      );
      if (authority === "manifest") {
        if (
          activation !== null ||
          deactivation !== null ||
          exit !== null ||
          row.total_stake !== "0" ||
          row.self_stake !== "0" ||
          status.type !== "Active" ||
          Object.keys(metadata).length !== 0
        ) {
          throw new Error(
            `${label} must be a manifest authority without stake or tenure.`,
          );
        }
      } else if (
        activation === null ||
        (deactivation !== null && deactivation < activation) ||
        (status.type === "PendingActivation" &&
          status.activates_at_height !== activation)
      ) {
        throw new Error(
          `${label} has invalid staking activation or deactivation bounds.`,
        );
      }
      const total = stakeQuantity(row.total_stake, `${label}.total_stake`);
      const self = stakeQuantity(row.self_stake, `${label}.self_stake`);
      if (self.minor > total.minor)
        throw new Error(`${label} self stake exceeds total stake.`);
      return {
        lane_id: laneId,
        validator,
        peer_id: requireExactNonEmptyString(row.peer_id, `${label}.peer_id`),
        stake_account: row.stake_account,
        total_stake: total.literal,
        self_stake: self.literal,
        status,
        activation_height: activation,
        deactivation_height: deactivation,
        election_exit_height: exit,
        authority_source: authority,
        metadata,
      };
    },
  );
};

const requireHex32 = (value: unknown, label: string): string => {
  if (typeof value !== "string" || !/^[0-9a-fA-F]{64}$/u.test(value)) {
    throw new Error(`${label} must be 32 hex-encoded bytes.`);
  }
  return value;
};

// The ledger retains at most 64 liability lots, in strictly increasing order.
// Reconcile the rows with their principal using exact decimal arithmetic.
const normalizeStakeLots = (
  raw: unknown,
  label: string,
  principal: bigint,
): PublicLaneStakeLotView[] => {
  const lots = toArray(raw, label);
  if (lots.length > 64) throw new Error(`${label} exceeds 64 stake lots.`);
  let previousHeight = 0;
  let remaining = principal;
  const normalized = lots.map((rawLot, index) => {
    const lotLabel = `${label}[${index}]`;
    const lot = toRecord(rawLot, lotLabel);
    assertExactObjectKeys(lot, ["liability_start_height", "amount"], lotLabel);
    const height = requireExactPositiveInteger(
      lot.liability_start_height,
      `${lotLabel}.liability_start_height`,
    );
    const amount = stakeQuantity(lot.amount, `${lotLabel}.amount`);
    if (height <= previousHeight || amount.minor === 0n) {
      throw new Error(
        `${label} requires increasing heights and positive amounts.`,
      );
    }
    previousHeight = height;
    remaining -= amount.minor;
    return { liability_start_height: height, amount: amount.literal };
  });
  if (remaining !== 0n)
    throw new Error(`${label} must sum to the stated principal.`);
  return normalized;
};

const normalizePendingUnbonds = (
  raw: unknown,
  label: string,
): PublicLaneUnbondingView[] => {
  const seen = new Set<string>();
  return toArray(raw, label).map((rawUnbond, index) => {
    const path = `${label}[${index}]`;
    const row = toRecord(rawUnbond, path);
    assertExactObjectKeys(
      row,
      [
        "request_id",
        "amount",
        "lots",
        "release_at_ms",
        "slashable_through_height",
        "liability_release_height",
      ],
      path,
    );
    const requestId = requireHex32(row.request_id, `${path}.request_id`);
    if (seen.has(requestId.toLowerCase()))
      throw new Error(`${path} duplicates a request.`);
    seen.add(requestId.toLowerCase());
    const amount = stakeQuantity(row.amount, `${path}.amount`);
    if (amount.minor === 0n)
      throw new Error(`${path}.amount must be positive.`);
    return {
      request_id: requestId,
      amount: amount.literal,
      lots: normalizeStakeLots(row.lots, `${path}.lots`, amount.minor),
      release_at_ms: requireExactNonNegativeInteger(
        row.release_at_ms,
        `${path}.release_at_ms`,
      ),
      slashable_through_height: requireExactNonNegativeInteger(
        row.slashable_through_height,
        `${path}.slashable_through_height`,
      ),
      liability_release_height: requireExactNonNegativeInteger(
        row.liability_release_height,
        `${path}.liability_release_height`,
      ),
    };
  });
};

export const normalizePublicLaneStakePayload = (
  payload: Record<string, unknown>,
  laneId: number,
  validatorFilter?: string,
): PublicLaneStakeResponseView => {
  const seen = new Set<string>();
  return normalizeLaneCollection<PublicLaneStakeShareView>(
    payload,
    laneId,
    "stake",
    ["validator", "staker", "bonded", "lots", "metadata", "pending_unbonds"],
    (row, label) => {
      const validator = requireExactCanonicalI105Account(
        row.validator,
        `${label}.validator`,
      );
      if (validatorFilter !== undefined && validator !== validatorFilter) {
        throw new Error(`${label} did not match the requested validator.`);
      }
      const staker = requireExactCanonicalI105Account(
        row.staker,
        `${label}.staker`,
      );
      const key = `${validator}#${staker}`;
      if (seen.has(key)) throw new Error(`${label} duplicates a stake share.`);
      seen.add(key);
      const bonded = stakeQuantity(row.bonded, `${label}.bonded`);
      return {
        lane_id: laneId,
        validator,
        staker,
        bonded: bonded.literal,
        lots: normalizeStakeLots(row.lots, `${label}.lots`, bonded.minor),
        metadata: normalizeStakeMetadata(
          row.metadata,
          `${label}.metadata`,
          staker !== validator,
        ),
        pending_unbonds: normalizePendingUnbonds(
          row.pending_unbonds,
          `${label}.pending_unbonds`,
        ),
      };
    },
  );
};

export const normalizePublicLaneRewardsPayload = (
  payload: Record<string, unknown>,
  laneId: number,
  account: string,
  assetHoldingId?: string,
): PublicLaneRewardsResponseView => {
  // The automatic payout binding yields a single optional entitlement.
  if (Array.isArray(payload.items) && payload.items.length > 1)
    throw new Error("Expected at most one pending reward for the account.");
  return normalizeLaneCollection<PublicLanePendingRewardView>(
    payload,
    laneId,
    "rewards",
    [
      "account",
      "asset",
      "beneficiary_id",
      "beneficiary_revision",
      "expected_claim_sequence",
      "lifecycle_seal",
      "claimable",
      "amount",
    ],
    (row, label) => {
      const recipient = requireExactCanonicalI105Account(
        row.account,
        `${label}.account`,
      );
      const asset = requireExactCanonicalAssetHoldingId(
        row.asset,
        `${label}.asset`,
      );
      // The reward pool can use a different account from the beneficiary.
      const [definition, , scope] = asset.split("#");
      if (definition !== SORA_XOR_ASSET_DEFINITION_ID || scope !== undefined)
        throw new Error(`${label}.asset must identify a global XOR holding.`);
      if (
        recipient !== account ||
        (assetHoldingId !== undefined && asset !== assetHoldingId)
      ) {
        throw new Error(
          `${label} did not match the requested account or asset.`,
        );
      }
      if (typeof row.claimable !== "boolean")
        throw new Error(`${label}.claimable must be a boolean.`);
      return {
        lane_id: laneId,
        account: recipient,
        asset,
        beneficiary_id: requireExactCanonicalI105Account(
          row.beneficiary_id,
          `${label}.beneficiary_id`,
        ),
        beneficiary_revision: requireExactU64(
          row.beneficiary_revision,
          `${label}.beneficiary_revision`,
        ),
        expected_claim_sequence: requireExactU64(
          row.expected_claim_sequence,
          `${label}.expected_claim_sequence`,
        ),
        lifecycle_seal: requireHex32(
          row.lifecycle_seal,
          `${label}.lifecycle_seal`,
        ),
        claimable: row.claimable,
        amount: stakeQuantity(row.amount, `${label}.amount`).literal,
      };
    },
  );
};

export const normalizeNexusLifecyclePayload = (
  payload: Record<string, unknown>,
): NexusLifecycleView => {
  assertExactObjectKeys(
    payload,
    [
      "version",
      "lane_count",
      "lanes",
      "catalog_hash",
      "incarnations",
      "incarnation_root",
      "runtime_catalog_hash",
    ],
    "nexus lifecycle",
  );
  const rawLanes = toArray(payload.lanes, "nexus lifecycle.lanes");
  const lanes = rawLanes.map((rawLane, index): NexusLifecycleLaneView => {
    const lane = toRecord(rawLane, `nexus lifecycle.lanes[${index}]`);
    assertExactObjectKeys(
      lane,
      [
        "id",
        "shard_id",
        "dataspace_id",
        "alias",
        "description",
        "visibility",
        "lane_type",
        "governance",
        "settlement",
        "storage",
        "proof_scheme",
        "manifest_policy",
        "confidential_compute",
        "scheduler",
        "settlement_buffer",
        "metadata",
      ],
      `nexus lifecycle.lanes[${index}]`,
    );
    return {
      id: requireExactU32(lane.id, `nexus lifecycle.lanes[${index}].id`),
      shard_id:
        lane.shard_id === null
          ? null
          : requireExactU32(
              lane.shard_id,
              `nexus lifecycle.lanes[${index}].shard_id`,
            ),
      dataspace_id: requireExactU64(
        lane.dataspace_id,
        `nexus lifecycle.lanes[${index}].dataspace_id`,
      ).toString(),
      alias: toStringValue(lane.alias, `nexus lifecycle.lanes[${index}].alias`),
      description: toNullableExactString(
        lane.description,
        `nexus lifecycle.lanes[${index}].description`,
      ),
      visibility: requireExactEnum(
        lane.visibility,
        `nexus lifecycle.lanes[${index}].visibility`,
        ["public", "restricted"] as const,
      ),
      lane_type: toNullableExactString(
        lane.lane_type,
        `nexus lifecycle.lanes[${index}].lane_type`,
      ),
      governance: toNullableExactString(
        lane.governance,
        `nexus lifecycle.lanes[${index}].governance`,
      ),
      settlement: toNullableExactString(
        lane.settlement,
        `nexus lifecycle.lanes[${index}].settlement`,
      ),
      storage: requireExactEnum(
        lane.storage,
        `nexus lifecycle.lanes[${index}].storage`,
        ["full_replica", "commitment_only", "split_replica"] as const,
      ),
      proof_scheme: requireExactEnum(
        lane.proof_scheme,
        `nexus lifecycle.lanes[${index}].proof_scheme`,
        ["sorafs_por_blake3"] as const,
      ),
      manifest_policy: requireExactEnum(
        lane.manifest_policy,
        `nexus lifecycle.lanes[${index}].manifest_policy`,
        ["strict", "audit"] as const,
      ),
      confidential_compute: normalizeLifecycleConfidentialCompute(
        lane.confidential_compute,
        `nexus lifecycle.lanes[${index}].confidential_compute`,
      ),
      scheduler: normalizeLifecycleScheduler(
        lane.scheduler,
        `nexus lifecycle.lanes[${index}].scheduler`,
      ),
      settlement_buffer: normalizeLifecycleSettlementBuffer(
        lane.settlement_buffer,
        `nexus lifecycle.lanes[${index}].settlement_buffer`,
      ),
      metadata: toStringMetadataRecord(
        lane.metadata,
        `nexus lifecycle.lanes[${index}].metadata`,
      ),
    };
  });
  const laneCount = requireExactU32(
    payload.lane_count,
    "nexus lifecycle.lane_count",
  );
  if (laneCount < 1) {
    throw new Error("nexus lifecycle.lane_count must be greater than zero.");
  }
  if (lanes.length < 1) {
    throw new Error("nexus lifecycle.lanes must not be empty.");
  }
  for (let index = 0; index < lanes.length; index += 1) {
    const lane = lanes[index];
    if (lane.id >= laneCount) {
      throw new Error("nexus lifecycle lane id must be below lane_count.");
    }
    if (index > 0 && lanes[index - 1].id >= lane.id) {
      throw new Error(
        "nexus lifecycle lanes must be ordered by unique lane id.",
      );
    }
  }
  const incarnations = toArray(
    payload.incarnations,
    "nexus lifecycle.incarnations",
  ).map((raw, index): NexusLifecycleIncarnationView => {
    const record = toRecord(raw, `nexus lifecycle.incarnations[${index}]`);
    assertExactObjectKeys(
      record,
      ["lane_id", "incarnation"],
      `nexus lifecycle.incarnations[${index}]`,
    );
    return {
      lane_id: requireExactU32(
        record.lane_id,
        `nexus lifecycle.incarnations[${index}].lane_id`,
      ),
      incarnation: toCanonicalHashLiteral(
        record.incarnation,
        `nexus lifecycle.incarnations[${index}].incarnation`,
      ),
    };
  });
  if (
    incarnations.length !== lanes.length ||
    incarnations.some((entry, index) => entry.lane_id !== lanes[index].id)
  ) {
    throw new Error(
      "nexus lifecycle incarnations must exactly cover the ordered active lanes.",
    );
  }
  const version = requireExactNonNegativeInteger(
    payload.version,
    "nexus lifecycle.version",
  );
  if (version !== 1) {
    throw new Error("nexus lifecycle.version must be 1.");
  }
  return {
    version,
    lane_count: laneCount,
    lanes,
    catalog_hash: toCanonicalHashLiteral(
      payload.catalog_hash,
      "nexus lifecycle.catalog_hash",
    ),
    incarnations,
    incarnation_root: toCanonicalHashLiteral(
      payload.incarnation_root,
      "nexus lifecycle.incarnation_root",
    ),
    runtime_catalog_hash:
      payload.runtime_catalog_hash === null
        ? null
        : toCanonicalHashLiteral(
            payload.runtime_catalog_hash,
            "nexus lifecycle.runtime_catalog_hash",
          ),
  };
};

export const parseNexusLifecycleJson = (text: string): NexusLifecycleView =>
  normalizeNexusLifecyclePayload(
    toRecord(
      parseStrictJson(text, "Nexus lifecycle", exactLaneInteger),
      "nexus lifecycle",
    ),
  );

export const sanitizeFetchHeaders = (
  headers: unknown,
): HeadersInit | undefined => {
  if (!headers) return undefined;

  if (typeof Headers !== "undefined" && headers instanceof Headers) {
    return Array.from(headers.entries());
  }

  if (Array.isArray(headers)) {
    return headers
      .filter(
        (entry): entry is [unknown, unknown] =>
          Array.isArray(entry) && entry.length >= 2,
      )
      .map<[string, string]>(([key, value]) => [String(key), String(value)]);
  }

  if (typeof headers === "object") {
    const normalized: Record<string, string> = {};
    for (const [key, value] of Object.entries(
      headers as Record<string, unknown>,
    )) {
      if (value === undefined || value === null) continue;
      normalized[key] = String(value);
    }
    return normalized;
  }

  return undefined;
};

export const sanitizeFetchInit = (
  init?: Parameters<typeof fetch>[1],
): Parameters<typeof fetch>[1] | undefined => {
  if (!init) return init;
  const headers = sanitizeFetchHeaders((init as { headers?: unknown }).headers);
  if (!headers) return init;
  return {
    ...init,
    headers,
  };
};
