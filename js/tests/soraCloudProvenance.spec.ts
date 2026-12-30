// @vitest-environment node

import {
  assembleSoracloudHfSharedLeaseJoinRequest,
  buildSoracloudHfSharedLeaseJoinDraft,
} from "@iroha/iroha-js";
import { describe, expect, it } from "vitest";
import {
  leaseJoinProvenanceBytes,
  leaseJoinRequestBody,
} from "../electron/soraCloudProvenance";
import vectors from "./fixtures/provenance-vectors.json";

const STORAGE_CLASSES = { Hot: "hot", Warm: "warm", Cold: "cold" } as const;

const draftOf = (payload: (typeof vectors.lease_joins)[number]["payload"]) =>
  buildSoracloudHfSharedLeaseJoinDraft({
    repoId: payload.repo_id,
    revision: payload.revision,
    serviceName: payload.service_name,
    apartmentName: payload.apartment_name,
    storageClass:
      STORAGE_CLASSES[payload.storage_class as keyof typeof STORAGE_CLASSES],
    leaseTermMs: payload.lease_term_ms,
    leaseAssetDefinitionId: payload.lease_asset_definition_id,
    baseFee: payload.base_fee,
  });

// `wallet-codec` holds the same vectors to Iroha's own encoder and JSON reader.
describe("SoraCloud lease join request", () => {
  it.each(vectors.lease_joins)(
    "signs the frame Iroha verifies for $payload.service_name",
    ({ payload, payload_hex }) => {
      const bytes = leaseJoinProvenanceBytes(draftOf(payload).payload);
      expect(bytes.toString("hex")).toBe(payload_hex);
    },
  );

  it.each(vectors.lease_joins)(
    "sends the storage class as Torii reads it for $payload.service_name",
    ({ payload }) => {
      const provenance = {
        signer: `ed0120${"FA".repeat(32)}`,
        signature: "AB".repeat(64),
      };
      const body = leaseJoinRequestBody(
        assembleSoracloudHfSharedLeaseJoinRequest(draftOf(payload), {
          join: provenance,
        }),
      );
      expect(body).toEqual({
        payload: {
          ...payload,
          storage_class: { type: payload.storage_class, value: null },
        },
        provenance,
      });
    },
  );
});
