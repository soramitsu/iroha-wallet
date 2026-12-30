import { sha256 } from "@noble/hashes/sha2.js";
import {
  encodeAssetDefinitionIdNoritoValue,
  encodeQuantityNoritoValue,
  type assembleSoracloudHfSharedLeaseJoinRequest,
  type buildSoracloudHfSharedLeaseJoinDraft,
} from "@iroha/iroha-js";

type LeaseJoinPayload = ReturnType<
  typeof buildSoracloudHfSharedLeaseJoinDraft
>["payload"];
type LeaseJoinRequest = ReturnType<
  typeof assembleSoracloudHfSharedLeaseJoinRequest
>;

/** Iroha's name for the tuple that `encode_hf_shared_lease_join_provenance_payload` frames. */
const LEASE_JOIN_TYPE =
  "(&str, &str, &str, core::option::Option<&str>, " +
  "iroha_data_model::sorafs::pin_registry::StorageClass, u64, " +
  "iroha_data_model::asset::id::model::AssetDefinitionId, " +
  "iroha_primitives::numeric::Quantity)";
const COMPACT_LENGTHS = 0x02;
const STORAGE_CLASSES = { hot: 0, warm: 1, cold: 2 } as const;
const STORAGE_CLASS_TYPES = { hot: "Hot", warm: "Warm", cold: "Cold" } as const;

const compactLength = (value: number): Buffer => {
  const bytes: number[] = [];
  let remaining = value;
  while (remaining > 0x7f) {
    bytes.push((remaining & 0x7f) | 0x80);
    remaining >>>= 7;
  }
  bytes.push(remaining);
  return Buffer.from(bytes);
};

const field = (bytes: Uint8Array): Buffer =>
  Buffer.concat([compactLength(bytes.length), bytes]);

const text = (value: string): Buffer => field(Buffer.from(value, "utf8"));

const u32 = (value: number): Buffer => {
  const bytes = Buffer.alloc(4);
  bytes.writeUInt32LE(value);
  return bytes;
};

const u64 = (value: bigint): Buffer => {
  const bytes = Buffer.alloc(8);
  bytes.writeBigUInt64LE(value);
  return bytes;
};

/** CRC-64/XZ, the checksum in every Norito frame. */
const crc64 = (bytes: Uint8Array): bigint => {
  const all = 0xffff_ffff_ffff_ffffn;
  let crc = all;
  for (const byte of bytes) {
    crc ^= BigInt(byte);
    for (let bit = 0; bit < 8; bit += 1) {
      crc = crc & 1n ? (crc >> 1n) ^ 0xc96c5795d7870f42n : crc >> 1n;
    }
  }
  return crc ^ all;
};

const frame = (typeName: string, payload: Uint8Array): Buffer =>
  Buffer.concat([
    Buffer.from("NRT0\0\0", "latin1"),
    sha256(Buffer.from(`norito:v1:type-name\0${typeName}`, "utf8")).subarray(
      0,
      16,
    ),
    Buffer.of(0),
    u64(BigInt(payload.length)),
    u64(crc64(payload)),
    Buffer.of(COMPACT_LENGTHS),
    payload,
  ]);

/**
 * The bytes a lease join's own signature covers. Torii and the ledger both
 * verify the whole Norito frame, not only its fields.
 */
export const leaseJoinProvenanceBytes = (payload: LeaseJoinPayload): Buffer => {
  if (
    !Number.isSafeInteger(payload.lease_term_ms) ||
    payload.lease_term_ms <= 0
  ) {
    throw new Error("SoraCloud lease_term_ms must be a positive safe integer.");
  }
  const fields = [
    text(payload.repo_id),
    text(payload.revision),
    text(payload.service_name),
    payload.apartment_name === null
      ? Buffer.of(0)
      : Buffer.concat([Buffer.of(1), field(text(payload.apartment_name))]),
    u32(STORAGE_CLASSES[payload.storage_class]),
    u64(BigInt(payload.lease_term_ms)),
    encodeAssetDefinitionIdNoritoValue(
      payload.lease_asset_definition_id,
      "SoraCloud HF lease asset definition",
    ),
    encodeQuantityNoritoValue(payload.base_fee, "SoraCloud HF lease base fee"),
  ];
  return frame(LEASE_JOIN_TYPE, Buffer.concat(fields.map(field)));
};

/**
 * The join request as Torii reads it. The SDK writes the storage class as the
 * lowercase word that the status query takes, but Torii decodes this body into
 * Iroha's own `StorageClass`, whose JSON is a tagged object.
 */
export const leaseJoinRequestBody = ({
  payload,
  provenance,
}: LeaseJoinRequest) => ({
  payload: {
    ...payload,
    storage_class: {
      type: STORAGE_CLASS_TYPES[payload.storage_class],
      value: null,
    },
  },
  provenance,
});
