// @vitest-environment node
import { beforeAll, describe, expect, it, vi } from "vitest";

const ACCOUNT_ID =
  "testQｺ6cﾌn8ﾋjagKｼヱﾄｸEﾒﾍCaｳ4ﾕiX9dﾆhiﾗcﾏn4CxKcnP7ﾋ8ﾚｻ9ｵtｿﾅｸYﾏtK1ｼEDA664";
const XOR_ASSET_DEFINITION_ID = "6TEAJqbb8oEPmLncoNiMRbLEK6tw";
const XOR_ASSET_ID = `${XOR_ASSET_DEFINITION_ID}#${ACCOUNT_ID}`;

// Load the same SDK graph that the preload will use. The SDK memoizes a failed
// first admission for the lifetime of that graph, including verifier timeouts.
const openPreload = async () => {
  const sdk = await import("@iroha/iroha-js/browser");
  sdk.decodeI105AccountAddress(ACCOUNT_ID, { expectDiscriminant: 369 });
  return import("../electron/preload-utils");
};

describe("current preload response boundary", () => {
  let preload: Awaited<ReturnType<typeof openPreload>>;

  beforeAll(async () => {
    try {
      preload = await openPreload();
    } catch (error) {
      if (
        !(error instanceof Error) ||
        !("code" in error) ||
        error.code !== "ERR_IROHA_NATIVE_BINDING" ||
        !("sourceVerification" in error) ||
        (error.sourceVerification as { kind?: string } | null)?.kind !==
          "timeout"
      ) {
        throw error;
      }
      // A fresh graph must pass the complete SDK check before any assertion runs.
      vi.resetModules();
      preload = await openPreload();
    }
  }, 150_000);

  it("normalizes Torii base URLs", () => {
    expect(preload.normalizeBaseUrl(" https://torii.example/ ")).toBe(
      "https://torii.example",
    );
    expect(() => preload.normalizeBaseUrl("127.0.0.1:8080")).toThrow(
      "Torii URL must include http or https scheme",
    );
  });

  it("normalizes fetch headers without mutating the input", () => {
    const source = { Accept: "application/json", "x-sequence": 7 };
    expect(preload.sanitizeFetchHeaders(source)).toEqual({
      Accept: "application/json",
      "x-sequence": "7",
    });
    expect(source).toEqual({ Accept: "application/json", "x-sequence": 7 });

    const init: RequestInit = {
      method: "GET",
      headers: { Accept: "application/json", "x-sequence": "7" },
    };
    const sanitized = preload.sanitizeFetchInit(init)!;
    expect(sanitized).toMatchObject({
      method: "GET",
      headers: { Accept: "application/json", "x-sequence": "7" },
    });
    expect(init.headers).not.toBe(sanitized.headers);
  });

  it("reads structured and plain-text Torii errors", async () => {
    await expect(
      preload.readApiErrorDetail(
        new Response(JSON.stringify({ message: "request rejected" }), {
          status: 400,
          headers: { "content-type": "application/json" },
        }),
      ),
    ).resolves.toBe("request rejected");
    await expect(
      preload.readApiErrorDetail(
        new Response("gateway unavailable", {
          status: 503,
          headers: { "content-type": "text/plain" },
        }),
      ),
    ).resolves.toBe("gateway unavailable");
  });

  it("normalizes the exact explorer account QR response", () => {
    const qr = preload.normalizeExplorerAccountQrPayload({
      canonicalId: ACCOUNT_ID,
      literal: ACCOUNT_ID,
      networkPrefix: 369,
      errorCorrection: "M",
      modules: 192,
      qrVersion: 3,
      svg: "<svg></svg>",
    });
    expect(qr).toEqual({
      canonicalId: ACCOUNT_ID,
      literal: ACCOUNT_ID,
      networkPrefix: 369,
      errorCorrection: "M",
      modules: 192,
      qrVersion: 3,
      svg: "<svg></svg>",
    });
    expect(() =>
      preload.assertExplorerAccountQrMatchesRequestedAccount(
        { ...qr },
        "testuBob",
      ),
    ).toThrow("did not match the requested account");
    expect(() =>
      preload.normalizeExplorerAccountQrPayload({
        canonical_id: "testuAlice",
        literal: "testuAlice",
        network_prefix: 369,
        error_correction: "M",
        modules: 29,
        qr_version: 3,
        svg: "<svg></svg>",
      }),
    ).toThrow("must contain exactly");
  });

  it("reports the original native startup error when validating a QR account", async () => {
    const sdk = await import("@iroha/iroha-js/browser");
    const failure = Object.assign(
      new Error("Native source verification failed"),
      {
        code: "ERR_IROHA_NATIVE_BINDING",
      },
    );
    vi.spyOn(sdk, "decodeI105AccountAddress").mockImplementationOnce(() => {
      throw failure;
    });
    expect(() =>
      preload.normalizeExplorerAccountQrPayload({
        canonicalId: ACCOUNT_ID,
        literal: ACCOUNT_ID,
        networkPrefix: 369,
        errorCorrection: "M",
        modules: 192,
        qrVersion: 3,
        svg: "<svg></svg>",
      }),
    ).toThrow(
      expect.objectContaining({ code: failure.code, message: failure.message }),
    );
  });

  const collection = (row: object) => ({ lane_id: 4, total: 1, items: [row] });
  const otherAccountId =
    "testQｺUS3ｷaaｶヰﾛRkﾃgyYﾚMQｱFQ3ｶﾚﾁbPKﾔﾁﾕuﾕ98FJFｾzｽﾍﾙr4jWNKヰHｦfAﾒvgDDU8SJ";
  const validator = {
    lane_id: 4,
    validator: ACCOUNT_ID,
    peer_id: "peer:validator",
    stake_account: ACCOUNT_ID,
    total_stake: "1000",
    self_stake: "250",
    status: { type: "Active" },
    activation_height: 120,
    deactivation_height: null,
    election_exit_height: null,
    authority_source: "staking",
    metadata: {
      operator_commission_bps: 525,
    },
  };
  const unbond = {
    request_id: "ab".repeat(32),
    amount: "1.25",
    lots: [{ liability_start_height: 120, amount: "1.25" }],
    release_at_ms: 1_800_000_000_000,
    slashable_through_height: 400,
    liability_release_height: 420,
  };
  const share = {
    lane_id: 4,
    validator: ACCOUNT_ID,
    staker: ACCOUNT_ID,
    bonded: "42",
    lots: [
      { liability_start_height: 120, amount: "41.999999999" },
      { liability_start_height: 125, amount: "0.000000001" },
    ],
    metadata: {},
    pending_unbonds: [unbond],
  };
  const reward = {
    lane_id: 4,
    account: ACCOUNT_ID,
    asset: XOR_ASSET_ID,
    beneficiary_id: ACCOUNT_ID,
    beneficiary_revision: 1,
    expected_claim_sequence: 2,
    lifecycle_seal: "a5".repeat(32),
    claimable: false,
    amount: "0.000000001",
  };
  const readLaneJson = (body: string) =>
    preload.readPublicLaneResponse(
      new Response(body, { headers: { "Content-Type": "application/json" } }),
      "Validators",
    );

  it("preserves validator terms, stake lots, withdrawal liability and unclaimable dust", () => {
    expect(
      preload.normalizePublicLaneValidatorsPayload(collection(validator), 4),
    ).toEqual(collection(validator));
    expect(
      preload.normalizePublicLaneStakePayload(collection(share), 4, ACCOUNT_ID),
    ).toEqual(collection(share));
    expect(
      preload.normalizePublicLaneRewardsPayload(
        collection(reward),
        4,
        ACCOUNT_ID,
        XOR_ASSET_ID,
      ),
    ).toEqual(collection(reward));
  });

  it("accepts at most one pending entitlement backed by global XOR custody", () => {
    const empty = { lane_id: 4, total: 0, items: [] };
    const pool = otherAccountId;
    const funded = collection({
      ...reward,
      asset: `${XOR_ASSET_DEFINITION_ID}#${pool}`,
    });
    const decode = (payload: Record<string, unknown>) =>
      preload.normalizePublicLaneRewardsPayload(payload, 4, ACCOUNT_ID);
    expect(decode(empty)).toEqual(empty);
    expect(decode(funded)).toEqual(funded);
    expect(() =>
      decode({ lane_id: 4, total: 2, items: [reward, reward] }),
    ).toThrow("at most one pending reward");
    for (const asset of [
      `62Fk4FPcMuLvW5QjDGNF2a4jAmjM#${pool}`,
      `${XOR_ASSET_ID}#dataspace:0`,
    ]) {
      expect(() => decode(collection({ ...reward, asset }))).toThrow(
        "global XOR holding",
      );
    }
  });

  it("preserves commission alone, including explicit zero", async () => {
    for (const operator_commission_bps of [0, 525, 9999, 10_000]) {
      const metadata = { operator_commission_bps };
      const parsed = await readLaneJson(
        JSON.stringify(collection({ ...validator, metadata })),
      );
      const [row] = preload.normalizePublicLaneValidatorsPayload(
        parsed,
        4,
      ).items;
      expect(row.metadata).toEqual(metadata);
    }
  });

  it("requires the accepted commission on nomination shares", () => {
    const decode = (metadata: Record<string, unknown>) =>
      preload.normalizePublicLaneStakePayload(
        collection({ ...share, staker: otherAccountId, metadata }),
        4,
      );
    const terms = { operator_commission_bps: 0 };
    expect(decode(terms).items[0].metadata).toEqual(terms);
    expect(() => decode({})).toThrow(/metadata/);
    expect(() => decode({ ...terms, delegation_limit_xor_minor: 1 })).toThrow(
      /metadata/,
    );
  });

  it("rejects retired delegation limits and malformed commissions", () => {
    for (const metadata of [
      { delegation_limit_xor_minor: 1 },
      { delegation_limit_xor_minor: 1, operator_commission_bps: 0 },
      { delegation_limit_xor_minor: null, operator_commission_bps: 1 },
      { operator_commission_bps: "0" },
      { operator_commission_bps: 10_001 },
      { operator_commission_bps: -1 },
      { operator_commission_bps: null },
      { operator_commission_bps: 1.25 },
    ]) {
      expect(() =>
        preload.normalizePublicLaneValidatorsPayload(
          collection({ ...validator, metadata }),
          4,
        ),
      ).toThrow(/metadata/);
    }
    expect(
      preload.normalizePublicLaneValidatorsPayload(
        collection({ ...validator, metadata: {} }),
        4,
      ).items[0].metadata,
    ).toEqual({});
  });

  it("distinguishes open staking tenure from manifest-only authority", () => {
    const manifest = {
      ...validator,
      authority_source: "manifest",
      activation_height: null,
      total_stake: "0",
      self_stake: "0",
      metadata: {},
    };
    expect(
      preload.normalizePublicLaneValidatorsPayload(collection(manifest), 4),
    ).toEqual(collection(manifest));
    for (const invalid of [
      { ...manifest, metadata: validator.metadata },
      { ...manifest, activation_height: 120 },
      { ...manifest, total_stake: "5" },
      { ...validator, activation_height: null },
      { ...validator, deactivation_height: 10 },
      {
        ...validator,
        status: { type: "PendingActivation", activates_at_height: 121 },
      },
    ]) {
      expect(() =>
        preload.normalizePublicLaneValidatorsPayload(collection(invalid), 4),
      ).toThrow();
    }
  });

  it("checks the exact payload for each current validator status", () => {
    for (const status of [
      { type: "PendingActivation", activates_at_height: 120 },
      { type: "AwaitingReadiness", missed_target_epoch: 10 },
      { type: "Active" },
      { type: "Exiting", releases_at_ms: 1_800_000_000_000 },
      { type: "Exited" },
      { type: "Slashed", slash_id: "slash" },
    ]) {
      const payload = collection({ ...validator, status });
      expect(preload.normalizePublicLaneValidatorsPayload(payload, 4)).toEqual(
        payload,
      );
    }
    for (const status of [
      { type: "Jailed", reason: "old" },
      { type: "PendingActivation", activates_at_epoch: 120 },
      { type: "Active", reason: null },
      { type: "AwaitingReadiness" },
    ]) {
      expect(() =>
        preload.normalizePublicLaneValidatorsPayload(
          collection({ ...validator, status }),
          4,
        ),
      ).toThrow();
    }
  });

  it("checks requested lane, validator, recipient and custody filters", () => {
    expect(() =>
      preload.normalizePublicLaneValidatorsPayload(collection(validator), 7),
    ).toThrow("requested lane");
    expect(() =>
      preload.normalizePublicLaneValidatorsPayload(
        collection({ ...validator, lane_id: 1 }),
        4,
      ),
    ).toThrow("requested lane");
    expect(() =>
      preload.normalizePublicLaneStakePayload(collection(share), 4, "other"),
    ).toThrow("requested validator");
    expect(() =>
      preload.normalizePublicLaneRewardsPayload(collection(reward), 4, "other"),
    ).toThrow("requested account");
    expect(() =>
      preload.normalizePublicLaneRewardsPayload(
        collection(reward),
        4,
        ACCOUNT_ID,
        "other",
      ),
    ).toThrow("requested account or asset");
    expect(() =>
      preload.normalizePublicLaneValidatorsPayload(
        { lane_id: 4, total: 2, items: [validator, validator] },
        4,
      ),
    ).toThrow("duplicates a validator");
  });

  it("rejects retired shapes, noncanonical identifiers and coerced numeric fields", () => {
    expect(() =>
      preload.normalizePublicLaneValidatorsPayload(
        collection({ ...validator, validator: "validator@wonderland" }),
        4,
      ),
    ).toThrow("canonical I105 account");
    expect(() =>
      preload.normalizePublicLaneValidatorsPayload(
        collection({ ...validator, activation_epoch: 1 }),
        4,
      ),
    ).toThrow("must contain exactly");
    expect(() =>
      preload.normalizePublicLaneStakePayload(
        collection({ ...share, bonded: "01" }),
        4,
      ),
    ).toThrow("canonical Quantity");
    expect(() =>
      preload.normalizePublicLaneRewardsPayload(
        { lane_id: "4", total: 0, items: [] },
        4,
        ACCOUNT_ID,
      ),
    ).toThrow("non-negative integer number");
    expect(() =>
      preload.normalizePublicLaneRewardsPayload(
        collection({ ...reward, asset: "xor#wonderland" }),
        4,
        ACCOUNT_ID,
      ),
    ).toThrow("canonical internal AssetId literal");
    for (const invalid of [
      { ...reward, pending_through_epoch: 12 },
      { ...reward, claimable: "true" },
      { ...reward, lifecycle_seal: "ad" },
      { ...reward, expected_claim_sequence: "1" },
    ]) {
      expect(() =>
        preload.normalizePublicLaneRewardsPayload(
          collection(invalid),
          4,
          ACCOUNT_ID,
        ),
      ).toThrow();
    }
  });

  it("reconciles stake lots with principal and the retained withdrawal amounts", () => {
    for (const invalid of [
      { ...share, bonded: "42.000000001" },
      { ...share, lots: [...share.lots].reverse() },
      { ...share, pending_unbonds: [{ ...unbond, request_id: "not a hash" }] },
      { ...share, pending_unbonds: [{ ...unbond, lots: [] }] },
      { ...share, pending_unbonds: [unbond, unbond] },
    ]) {
      expect(() =>
        preload.normalizePublicLaneStakePayload(collection(invalid), 4),
      ).toThrow();
    }
  });
});

describe("Nexus wire JSON", () => {
  let preload: typeof import("../electron/preload-utils");
  beforeAll(async () => {
    preload = await import("../electron/preload-utils");
  });

  it("preserves full-width integers and rejects ambiguous delegation metadata", async () => {
    const read = (body: string) =>
      preload.readPublicLaneResponse(
        new Response(body, { headers: { "Content-Type": "application/json" } }),
        "Validators",
      );
    const withCommission = (token: string) =>
      read(`{"metadata":{"operator_commission_bps":${token}}}`);
    for (const invalid of ["18446744073709551616", "1.0", "1e2", "-1"]) {
      await expect(withCommission(invalid)).rejects.toThrow(/integer/);
    }
    await expect(
      withCommission('2,"operator_commission_bps":0'),
    ).rejects.toThrow(/duplicate key/);
    await expect(
      read(
        '{"beneficiary_revision":9007199254740993,"expected_claim_sequence":18446744073709551615}',
      ),
    ).resolves.toEqual({
      beneficiary_revision: 9007199254740993n,
      expected_claim_sequence: 0xffff_ffff_ffff_ffffn,
    });
  });

  it("normalizes the first-release Nexus lifecycle envelope", () => {
    const payload = {
      version: 1,
      // The value is the exclusive lane-id bound; active IDs may be sparse.
      lane_count: 8,
      lanes: [
        {
          id: 7,
          shard_id: null,
          dataspace_id: 0,
          alias: "taira",
          description: "Public lane",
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
        },
      ],
      catalog_hash:
        "hash:59121A39E8EADD78D47F29F8E0DC978971ADA23E08D595D5AE24933768B5EAF1#7396",
      incarnations: [
        {
          lane_id: 7,
          incarnation:
            "hash:B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3#F840",
        },
      ],
      runtime_catalog_hash: null,
      incarnation_root:
        "hash:C2EC402EDAC329D36F7BF97859AE1CFA335439EF0B73354DAB8162CF139CE14D#ED0D",
    };
    const json = JSON.stringify(payload);
    const lifecycle = preload.parseNexusLifecycleJson(
      json.replace('"dataspace_id":0', '"dataspace_id":6647857470246403404'),
    );
    expect(preload.parseNexusLifecycleJson(json).lanes[0].dataspace_id).toBe(
      "0",
    );
    expect(() =>
      preload.parseNexusLifecycleJson(
        json.replace('"dataspace_id":0', '"dataspace_id":"0"'),
      ),
    ).toThrow("integer");
    expect(() =>
      preload.parseNexusLifecycleJson(
        json.replace('"runtime_catalog_hash":null,', ""),
      ),
    ).toThrow("must contain exactly");
    expect(() =>
      preload.parseNexusLifecycleJson(
        json.replace("sorafs_por_blake3", "merkle_sha256"),
      ),
    ).toThrow("proof_scheme");
    expect(
      preload.parseNexusLifecycleJson(
        JSON.stringify({
          ...payload,
          runtime_catalog_hash: payload.catalog_hash,
        }),
      ).runtime_catalog_hash,
    ).toBe(payload.catalog_hash);
    expect(lifecycle.lane_count).toBe(8);
    expect(lifecycle.lanes).toHaveLength(1);
    expect(lifecycle.lanes[0]).toMatchObject({
      id: 7,
      dataspace_id: "6647857470246403404",
      alias: "taira",
    });
  });

  it("preserves exact lifecycle strings while requiring a non-blank alias", () => {
    const payload = {
      version: 1,
      lane_count: 1,
      lanes: [
        {
          id: 0,
          shard_id: null,
          dataspace_id: 0,
          alias: " lane ",
          description: "",
          visibility: "restricted",
          lane_type: " type ",
          governance: "",
          settlement: " settlement ",
          storage: "commitment_only",
          proof_scheme: "sorafs_por_blake3",
          manifest_policy: "audit",
          confidential_compute: null,
          scheduler: null,
          settlement_buffer: null,
          metadata: {},
        },
      ],
      catalog_hash:
        "hash:59121A39E8EADD78D47F29F8E0DC978971ADA23E08D595D5AE24933768B5EAF1#7396",
      incarnations: [
        {
          lane_id: 0,
          incarnation:
            "hash:B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3#F840",
        },
      ],
      runtime_catalog_hash: null,
      incarnation_root:
        "hash:C2EC402EDAC329D36F7BF97859AE1CFA335439EF0B73354DAB8162CF139CE14D#ED0D",
    };

    const lifecycle = preload.normalizeNexusLifecyclePayload(payload);
    expect(lifecycle.lanes[0]).toMatchObject({
      alias: " lane ",
      description: "",
      lane_type: " type ",
      governance: "",
      settlement: " settlement ",
    });
    expect(() =>
      preload.normalizeNexusLifecyclePayload({
        ...payload,
        lanes: [{ ...payload.lanes[0], alias: "   " }],
      }),
    ).toThrow("alias must be a non-empty string");
  });
});
