// @vitest-environment node

import { createHash } from "node:crypto";
import { describe, expect, it, vi } from "vitest";
import { ed25519 } from "@noble/curves/ed25519";
import { NetworkId } from "@iroha/iroha-js";
import {
  OffchainSignaturePurposeV1,
  TORII_CANONICAL_REQUEST_DOMAIN_TAG,
  buildOffchainSigningMessageV1,
  verifyOffchainSignatureV1,
} from "@iroha/iroha-js/connect-browser";
import { sign as sdkSign } from "@iroha/iroha-js/crypto";
import {
  IROHA_CONNECT_KEY_APPROVAL_TTL_MS,
  IrohaConnectKeyOperations,
  parseIrohaConnectKeyOperationRequest,
  performIrohaConnectKeyOperation,
  readIrohaConnectKeyOperationResult,
  type IrohaConnectAccountSecret,
} from "../electron/irohaConnectKeyOperations";
import {
  isOffchainSigningRefusal,
  walletOffchainSigningPublicKeyHexV1,
} from "../electron/offchainSigningKey";
import {
  deriveAccountAddressView,
  parseAccountAddressLiteral,
} from "../electron/accountAddress";
import {
  buildApprovePreimage,
  bytesToHex,
  connectPairingDigestHex,
  connectRelayAuthHex,
  parseConnectApprovePreimage,
} from "@/utils/soraswapConnectWire";
import type { IrohaConnectConfirmation } from "../electron/irohaConnectBoundary";
import { TEST_TAIRA_NETWORK_ID } from "./helpers/networkIdentityFixture";
import { generateConnectAppKeyPair } from "./helpers/irohaConnectSession";
import {
  registeredWalletSigningKey,
  signingKeyResponseBody,
} from "./helpers/irohaConnectRawSigning";

const ACCOUNT_PRIVATE_KEY = Buffer.alloc(32, 0x41);
const ACCOUNT_PUBLIC_KEY = Buffer.from(
  ed25519.getPublicKey(ACCOUNT_PRIVATE_KEY),
);
const ACCOUNT_ID = deriveAccountAddressView({
  publicKeyHex: ACCOUNT_PUBLIC_KEY.toString("hex"),
  networkPrefix: 369,
}).accountId;
const OTHER_ACCOUNT_ID = deriveAccountAddressView({
  publicKeyHex: Buffer.from(
    ed25519.getPublicKey(Buffer.alloc(32, 0x42)),
  ).toString("hex"),
  networkPrefix: 369,
}).accountId;
const SECRET: IrohaConnectAccountSecret = {
  privateKeyHex: ACCOUNT_PRIVATE_KEY.toString("hex"),
  signingAlgorithm: "ed25519",
};
const REGISTERED = registeredWalletSigningKey(ACCOUNT_PRIVATE_KEY, 7);
const operationId = (byte = 1) => Buffer.alloc(32, byte).toString("base64url");

const SID = Buffer.alloc(32, 7).toString("base64url");
const APP_PUBLIC_KEY_HEX = generateConnectAppKeyPair().publicKeyHex;
const WALLET_CIPHERTEXT_HEX = "22".repeat(1088);

const approvePreimage = (
  overrides: Partial<Parameters<typeof buildApprovePreimage>[0]> = {},
) =>
  buildApprovePreimage({
    sid: SID,
    networkId: TEST_TAIRA_NETWORK_ID,
    appPublicKeyHex: APP_PUBLIC_KEY_HEX,
    walletCiphertextHex: WALLET_CIPHERTEXT_HEX,
    accountId: ACCOUNT_ID,
    accountPublicKeyHex: ACCOUNT_PUBLIC_KEY.toString("hex"),
    relayToken: "relay-secret",
    ...overrides,
  });

const isExactPreimage = (message: Uint8Array) => {
  try {
    parseConnectApprovePreimage(message);
    return true;
  } catch {
    return false;
  }
};

const controllerRequest = (message: Uint8Array, byte = 1) => ({
  kind: "controller_signature",
  operationId: operationId(byte),
  sid: SID,
  accountId: ACCOUNT_ID,
  networkPrefix: 369,
  message,
});

const publicKeyRequest = (
  kind: "controller_public_key" | "offchain_public_key",
  byte: number,
) => ({
  kind,
  operationId: operationId(byte),
  sid: SID,
  accountId: ACCOUNT_ID,
  networkPrefix: 369,
});

const sha256Hex = (bytes: Uint8Array) =>
  createHash("sha256").update(bytes).digest("hex");

const CONFIRMATION_CONTEXT = {
  sid: SID,
  accountId: ACCOUNT_ID,
  toriiUrl: "https://taira.sora.org",
  chainId: "taira",
  networkPrefix: 369,
  networkId: TEST_TAIRA_NETWORK_ID,
};

/** What main records when the user approves a transaction in the dialog. */
const transactionApproval = (payloadHash: Uint8Array) =>
  ({
    kind: "sign_request_tx",
    ...CONFIRMATION_CONTEXT,
    review: { payloadHashHex: Buffer.from(payloadHash).toString("hex") },
  }) as unknown as IrohaConnectConfirmation;

const sessionApproval = (
  overrides: Partial<typeof CONFIRMATION_CONTEXT> = {},
  options: { signRaw?: boolean } = {},
): IrohaConnectConfirmation => ({
  kind: "session",
  ...CONFIRMATION_CONTEXT,
  ...overrides,
  permissions: options.signRaw
    ? { methods: ["sign_raw"], events: [], resources: ["example.test"] }
    : null,
  // As the boundary builds it, before the account's public key is read.
  pairingDigestHex: connectPairingDigestHex({
    networkId: overrides.networkId ?? TEST_TAIRA_NETWORK_ID,
    sid: overrides.sid ?? SID,
    appPublicKeyHex: APP_PUBLIC_KEY_HEX,
    walletCiphertextHex: WALLET_CIPHERTEXT_HEX,
    accountId: overrides.accountId ?? ACCOUNT_ID,
    relayAuthHex: connectRelayAuthHex(overrides.sid ?? SID, "relay-secret"),
  }),
});

const rawApproval = (domainTag: string, bytes: Uint8Array) =>
  ({
    kind: "sign_request_raw",
    ...CONFIRMATION_CONTEXT,
    domainTag,
    byteLength: bytes.length,
    payloadPreviewHex: Buffer.from(bytes.subarray(0, 96)).toString("hex"),
    payloadSha256Hex: sha256Hex(bytes),
    signingKeyPublicKeyHex: REGISTERED.publicKeyHex,
    signingKeyGeneration: REGISTERED.generation,
  }) satisfies IrohaConnectConfirmation;

/** As main does: record with the epoch read before the dialog opened. */
const record = (
  operations: IrohaConnectKeyOperations,
  confirmation: IrohaConnectConfirmation,
) => operations.recordApproval(confirmation, operations.approvalEpoch);

const offchainRequest = (
  overrides: Record<string, unknown> = {},
): Record<string, unknown> => ({
  kind: "offchain_signature",
  operationId: operationId(3),
  sid: SID,
  accountId: ACCOUNT_ID,
  networkPrefix: 369,
  networkId: TEST_TAIRA_NETWORK_ID,
  signingKeyPublicKeyHex: REGISTERED.publicKeyHex,
  signingKeyGeneration: REGISTERED.generation,
  domainTag: "example.test",
  bytes: Uint8Array.of(1, 2, 3),
  ...overrides,
});

const sdkVerifies = (input: {
  signatureHex: string;
  domainTag: string;
  bytes: Uint8Array;
}) =>
  verifyOffchainSignatureV1({
    signingKey: signingKeyResponseBody(REGISTERED),
    purpose: OffchainSignaturePurposeV1.CONNECT_RAW,
    networkId: NetworkId.parse(TEST_TAIRA_NETWORK_ID),
    accountId: ACCOUNT_ID,
    domainTag: input.domainTag,
    bytes: input.bytes,
    signature: Buffer.from(input.signatureHex, "hex"),
  });

describe("IrohaConnect key-operation requests", () => {
  it("accepts exactly the four operations with canonical fields", () => {
    expect(
      parseIrohaConnectKeyOperationRequest(
        controllerRequest(new Uint8Array(32).fill(9)),
      ),
    ).toMatchObject({ kind: "controller_signature", accountId: ACCOUNT_ID });
    expect(
      parseIrohaConnectKeyOperationRequest(controllerRequest(approvePreimage()))
        .kind,
    ).toBe("controller_signature");
    for (const kind of [
      "controller_public_key",
      "offchain_public_key",
    ] as const) {
      expect(
        parseIrohaConnectKeyOperationRequest(publicKeyRequest(kind, 2)).kind,
      ).toBe(kind);
    }
    // An empty raw payload is a valid request: the envelope binds its length.
    expect(
      parseIrohaConnectKeyOperationRequest(
        offchainRequest({ bytes: new Uint8Array() }),
      ),
    ).toMatchObject({ kind: "offchain_signature", bytes: new Uint8Array() });
  });

  it("recognizes only an exact wallet-built approval preimage", () => {
    const preimage = approvePreimage();
    // Each field: u16 tag length, tag, u64 value length, value.
    const field = (tag: string, valueLength: number) =>
      2 + tag.length + 8 + valueLength;
    const prefixLength = field("domain", 24);
    expect(parseConnectApprovePreimage(preimage)).toEqual({
      networkId: TEST_TAIRA_NETWORK_ID,
      sid: SID,
      appPublicKeyHex: APP_PUBLIC_KEY_HEX,
      walletCiphertextHex: WALLET_CIPHERTEXT_HEX,
      accountId: ACCOUNT_ID,
      accountPublicKeyHex: ACCOUNT_PUBLIC_KEY.toString("hex"),
      relayAuthHex: bytesToHex(preimage.slice(-32)),
    });
    // The parser reads the message, not the buffer it is a view of.
    const padded = new Uint8Array(preimage.length + 10);
    padded.set(preimage, 5);
    expect(isExactPreimage(padded.subarray(5, 5 + preimage.length))).toBe(true);
    // A matching domain prefix alone, a truncated record, a trailing byte
    // or a constraints commitment for another network is not a preimage.
    for (const candidate of [
      preimage.slice(0, prefixLength),
      preimage.slice(0, prefixLength + 1),
      preimage.slice(0, preimage.length - 1),
      Uint8Array.from([...preimage, 0]),
      new Uint8Array(32),
    ]) {
      expect(isExactPreimage(candidate)).toBe(false);
    }
    const altered = Uint8Array.from(preimage);
    altered[prefixLength - 1] ^= 1;
    expect(isExactPreimage(altered)).toBe(false);
    const constraintsAt =
      prefixLength +
      field("kem", 10) +
      field("network_id", 32) +
      field("constraints", 0);
    const wrongConstraints = Uint8Array.from(preimage);
    wrongConstraints[constraintsAt] ^= 1;
    expect(isExactPreimage(wrongConstraints)).toBe(false);
    // The account key frame carries a checksum, so an altered key byte, which
    // sits just before the last field, does not re-encode to the same frame.
    const wrongAccountKey = Uint8Array.from(preimage);
    wrongAccountKey[preimage.length - field("relay_auth", 32) - 1] ^= 1;
    expect(isExactPreimage(wrongAccountKey)).toBe(false);
  });

  it("lets the controller sign only an approval preimage or a 32-byte hash", () => {
    const envelope = buildOffchainSigningMessageV1({
      purpose: OffchainSignaturePurposeV1.CONNECT_RAW,
      networkId: NetworkId.parse(TEST_TAIRA_NETWORK_ID),
      accountCanonicalBytes: parseAccountAddressLiteral(
        ACCOUNT_ID,
        "accountId",
        369,
      ).canonicalBytes(),
      generation: 1,
      domainTag: "example.test",
      bytes: Uint8Array.of(1),
    });
    for (const message of [
      new Uint8Array(),
      new Uint8Array(31),
      new Uint8Array(33),
      envelope,
      new TextEncoder().encode(`${TORII_CANONICAL_REQUEST_DOMAIN_TAG}\n`),
      approvePreimage().slice(0, 20),
    ]) {
      expect(() =>
        parseIrohaConnectKeyOperationRequest(controllerRequest(message)),
      ).toThrow(/approval preimage or a 32-byte transaction payload hash/u);
    }
  });

  it("rejects unknown kinds, extra fields and non-canonical values", () => {
    const invalid: unknown[] = [
      null,
      { ...controllerRequest(new Uint8Array(32)), kind: "sign_anything" },
      { ...controllerRequest(new Uint8Array(32)), extra: true },
      { ...controllerRequest(new Uint8Array(32)), operationId: "short" },
      { ...controllerRequest(new Uint8Array(32)), networkPrefix: 369.5 },
      { ...controllerRequest(new Uint8Array(32)), accountId: "alice" },
      { ...controllerRequest(new Uint8Array(32)), message: "00".repeat(32) },
      offchainRequest({ networkId: TEST_TAIRA_NETWORK_ID.toLowerCase() }),
      offchainRequest({
        signingKeyPublicKeyHex: REGISTERED.publicKeyHex.toUpperCase(),
      }),
      offchainRequest({ signingKeyGeneration: 0 }),
      offchainRequest({ signingKeyGeneration: 2 ** 32 }),
      offchainRequest({ domainTag: "x".repeat(257) }),
      offchainRequest({ bytes: [1, 2, 3] }),
      offchainRequest({ message: new Uint8Array(32) }),
    ];
    for (const input of invalid) {
      expect(() => parseIrohaConnectKeyOperationRequest(input)).toThrow();
    }
  });
});

describe("IrohaConnect key operations with a vault secret", () => {
  it("signs a reviewed hash and an approval preimage with the controller key", () => {
    for (const message of [new Uint8Array(32).fill(5), approvePreimage()]) {
      const result = performIrohaConnectKeyOperation(
        parseIrohaConnectKeyOperationRequest(
          controllerRequest(Uint8Array.from(message)),
        ),
        SECRET,
      );
      expect(result.kind).toBe("signature");
      if (result.kind !== "signature") return;
      const signature = Buffer.from(result.signatureHex, "hex");
      expect(ed25519.verify(signature, message, ACCOUNT_PUBLIC_KEY)).toBe(true);
      expect(result.signatureHex).toBe(
        Buffer.from(
          sdkSign(Buffer.from(message), ACCOUNT_PRIVATE_KEY, {
            algorithm: "ed25519",
          }),
        ).toString("hex"),
      );
    }
  });

  it("returns only the public halves of the controller and off-chain keys", () => {
    expect(
      performIrohaConnectKeyOperation(
        parseIrohaConnectKeyOperationRequest(
          publicKeyRequest("controller_public_key", 2),
        ),
        SECRET,
      ),
    ).toEqual({
      kind: "public_key",
      publicKeyHex: ACCOUNT_PUBLIC_KEY.toString("hex"),
    });
    const result = performIrohaConnectKeyOperation(
      parseIrohaConnectKeyOperationRequest(
        publicKeyRequest("offchain_public_key", 2),
      ),
      SECRET,
    );
    expect(result).toEqual({
      kind: "public_key",
      publicKeyHex: walletOffchainSigningPublicKeyHexV1({
        accountPrivateKey: ACCOUNT_PRIVATE_KEY,
        signingAlgorithm: "ed25519",
      }),
    });
    expect(Object.keys(result)).toEqual(["kind", "publicKeyHex"]);
  });

  it("signs raw requests, including an empty one, over the verified envelope", () => {
    for (const bytes of [Uint8Array.of(1, 2, 3), new Uint8Array()]) {
      const result = performIrohaConnectKeyOperation(
        parseIrohaConnectKeyOperationRequest(
          offchainRequest({ bytes: Uint8Array.from(bytes) }),
        ),
        SECRET,
      );
      expect(result.kind).toBe("signature");
      if (result.kind !== "signature") return;
      expect(
        sdkVerifies({
          signatureHex: result.signatureHex,
          domainTag: "example.test",
          bytes,
        }),
      ).toBe(true);
      // Never a controller signature over the bare bytes.
      expect(
        ed25519.verify(
          Buffer.from(result.signatureHex, "hex"),
          bytes,
          ACCOUNT_PUBLIC_KEY,
        ),
      ).toBe(false);
    }
  });

  it("answers reserved tags and foreign registered keys with stable refusals", () => {
    expect(
      performIrohaConnectKeyOperation(
        parseIrohaConnectKeyOperationRequest(
          offchainRequest({ domainTag: TORII_CANONICAL_REQUEST_DOMAIN_TAG }),
        ),
        SECRET,
      ),
    ).toMatchObject({ kind: "refusal", code: "UNSUPPORTED_DOMAIN_TAG" });
    expect(
      performIrohaConnectKeyOperation(
        parseIrohaConnectKeyOperationRequest(
          offchainRequest({
            signingKeyPublicKeyHex: registeredWalletSigningKey(
              Buffer.alloc(32, 0x42),
            ).publicKeyHex,
          }),
        ),
        SECRET,
      ),
    ).toMatchObject({ kind: "refusal", code: "SIGNING_KEY_MISMATCH" });
  });

  it("refuses a vault secret that is not the account's Ed25519 controller", () => {
    const request = parseIrohaConnectKeyOperationRequest({
      ...controllerRequest(new Uint8Array(32)),
      accountId: OTHER_ACCOUNT_ID,
    });
    expect(() => performIrohaConnectKeyOperation(request, SECRET)).toThrow(
      /does not match the supplied signing key/u,
    );
    expect(() =>
      performIrohaConnectKeyOperation(
        parseIrohaConnectKeyOperationRequest(
          controllerRequest(new Uint8Array(32)),
        ),
        { ...SECRET, signingAlgorithm: "secp256k1" },
      ),
    ).toThrow(/require Ed25519/u);
    expect(() =>
      performIrohaConnectKeyOperation(
        parseIrohaConnectKeyOperationRequest(
          controllerRequest(new Uint8Array(32)),
        ),
        { ...SECRET, privateKeyHex: `4A${SECRET.privateKeyHex.slice(2)}` },
      ),
    ).toThrow(/canonical lowercase hex/u);
  });
});

describe("IrohaConnect key-operation owner in main", () => {
  it("reads the vault for the canonical account and returns only the result", async () => {
    const readAccountSecret = vi.fn(async () => ({ ...SECRET }));
    const operations = new IrohaConnectKeyOperations({ readAccountSecret });
    record(operations, transactionApproval(new Uint8Array(32).fill(1)));

    const result = await operations.run(
      controllerRequest(new Uint8Array(32).fill(1)),
    );

    expect(readAccountSecret).toHaveBeenCalledWith(ACCOUNT_ID);
    expect(result.kind).toBe("signature");
    expect(JSON.stringify(result)).not.toContain(SECRET.privateKeyHex);
  });

  it("stops before the key is used when cancelled during the vault read", async () => {
    let releaseVault!: () => void;
    let secretRead = false;
    const operations = new IrohaConnectKeyOperations({
      readAccountSecret: () =>
        new Promise((resolve) => {
          releaseVault = () =>
            resolve({
              get privateKeyHex() {
                secretRead = true;
                return SECRET.privateKeyHex;
              },
              signingAlgorithm: "ed25519",
            });
        }),
    });

    record(operations, transactionApproval(new Uint8Array(32).fill(1)));
    const running = operations.run(
      controllerRequest(new Uint8Array(32).fill(1), 9),
    );
    expect(operations.cancel({ operationId: operationId(9) })).toBe(true);
    releaseVault();

    await expect(running).rejects.toThrow("cancelled");
    expect(secretRead).toBe(false);
    // Finished operations are forgotten.
    expect(operations.cancel({ operationId: operationId(9) })).toBe(false);
  });

  it("refuses duplicate IDs, a missing secret and malformed cancellations", async () => {
    let releaseVault!: (value: IrohaConnectAccountSecret | null) => void;
    const operations = new IrohaConnectKeyOperations({
      readAccountSecret: () =>
        new Promise((resolve) => {
          releaseVault = resolve;
        }),
    });
    record(operations, transactionApproval(new Uint8Array(32)));
    record(operations, transactionApproval(new Uint8Array(32)));
    const first = operations.run(controllerRequest(new Uint8Array(32), 4));
    await expect(
      operations.run(controllerRequest(new Uint8Array(32), 4)),
    ).rejects.toThrow("already running");
    releaseVault(null);
    await expect(first).rejects.toThrow("requires a stored wallet secret");
    expect(() => operations.cancel({ operationId: "short" })).toThrow(
      "32-byte base64url",
    );
    expect(() =>
      operations.cancel({ operationId: operationId(), x: 1 }),
    ).toThrow("unsupported shape");
  });
});

describe("IrohaConnect native approvals in main", () => {
  const vaultOperations = (
    readAccountSecret: () => Promise<IrohaConnectAccountSecret | null> = async () => ({
      ...SECRET,
    }),
    now = () => 1_000,
  ) => {
    const read = vi.fn(readAccountSecret);
    const reportFailure = vi.fn();
    return {
      operations: new IrohaConnectKeyOperations({
        readAccountSecret: read,
        now: () => now(),
        reportFailure,
      }),
      read,
      reportFailure,
    };
  };

  it("signs no transaction hash the user did not approve, before any vault read", async () => {
    const { operations, read } = vaultOperations();
    await expect(
      operations.run(controllerRequest(new Uint8Array(32).fill(1))),
    ).rejects.toThrow("not approved in the wallet dialog");
    record(operations, transactionApproval(new Uint8Array(32).fill(2)));
    await expect(
      operations.run(controllerRequest(new Uint8Array(32).fill(1), 2)),
    ).rejects.toThrow("not approved in the wallet dialog");
    expect(read).not.toHaveBeenCalled();
  });

  it("consumes each approval once, for its own account only", async () => {
    const { operations } = vaultOperations();
    const hash = new Uint8Array(32).fill(1);
    record(operations, {
      ...transactionApproval(hash),
      accountId: OTHER_ACCOUNT_ID,
    } as IrohaConnectConfirmation);
    await expect(
      operations.run(controllerRequest(Uint8Array.from(hash))),
    ).rejects.toThrow("not approved");
    record(operations, transactionApproval(hash));
    await expect(
      operations.run(controllerRequest(Uint8Array.from(hash), 2)),
    ).resolves.toMatchObject({ kind: "signature" });
    await expect(
      operations.run(controllerRequest(Uint8Array.from(hash), 3)),
    ).rejects.toThrow("not approved");
  });

  it("expires approvals after their time-to-live", async () => {
    let now = 1_000;
    const { operations } = vaultOperations(undefined, () => now);
    record(operations, transactionApproval(new Uint8Array(32).fill(1)));
    now += IROHA_CONNECT_KEY_APPROVAL_TTL_MS;
    await expect(
      operations.run(controllerRequest(new Uint8Array(32).fill(1))),
    ).rejects.toThrow("not approved");
  });

  it("signs a pairing only for the approved session, NetworkId and account", async () => {
    const { operations } = vaultOperations();
    record(
      operations,
      sessionApproval({ sid: Buffer.alloc(32, 8).toString("base64url") }),
    );
    record(
      operations,
      sessionApproval({
        networkId: NetworkId.fromBytes(new Uint8Array(32).fill(9)).literal,
      }),
    );
    await expect(
      operations.run(controllerRequest(approvePreimage())),
    ).rejects.toThrow("not approved");
    // Reading the off-chain public key needs a signed pairing first.
    await expect(
      operations.run(publicKeyRequest("offchain_public_key", 5)),
    ).rejects.toThrow("not approved");
    record(operations, sessionApproval({}, { signRaw: true }));
    await expect(
      operations.run(controllerRequest(approvePreimage(), 2)),
    ).resolves.toMatchObject({ kind: "signature" });
    await expect(
      operations.run(publicKeyRequest("offchain_public_key", 6)),
    ).resolves.toMatchObject({ kind: "public_key" });
  });

  it("binds approvals to their session, the full pairing record and sign_raw", async () => {
    const { operations } = vaultOperations();
    // Same account and hash, another session: not consumable.
    record(operations, {
      ...transactionApproval(new Uint8Array(32).fill(1)),
      sid: Buffer.alloc(32, 9).toString("base64url"),
    } as IrohaConnectConfirmation);
    await expect(
      operations.run(controllerRequest(new Uint8Array(32).fill(1))),
    ).rejects.toThrow("not approved");
    // Any other pairing record than the one approved is refused.
    record(operations, sessionApproval());
    for (const other of [
      { walletCiphertextHex: "33".repeat(1088) },
      { appPublicKeyHex: generateConnectAppKeyPair().publicKeyHex },
      { relayToken: "another-relay-token" },
    ]) {
      await expect(
        operations.run(controllerRequest(approvePreimage(other), 2)),
      ).rejects.toThrow("not approved");
    }
    // A pairing without sign_raw earns no off-chain public-key read.
    await expect(
      operations.run(controllerRequest(approvePreimage(), 3)),
    ).resolves.toMatchObject({ kind: "signature" });
    await expect(
      operations.run(publicKeyRequest("offchain_public_key", 4)),
    ).rejects.toThrow("not approved");
  });

  it("reads the account key once, only for an approved pairing", async () => {
    const { operations, read } = vaultOperations();
    const readKey = (byte: number) =>
      operations.run(publicKeyRequest("controller_public_key", byte));
    await expect(readKey(1)).rejects.toThrow("not approved");
    // Approving a transaction or a raw request does not reveal it either.
    record(operations, transactionApproval(new Uint8Array(32).fill(1)));
    record(operations, rawApproval("example.test", Uint8Array.of(1)));
    await expect(readKey(2)).rejects.toThrow("not approved");
    expect(read).not.toHaveBeenCalled();

    record(operations, sessionApproval());
    await expect(readKey(3)).resolves.toEqual({
      kind: "public_key",
      publicKeyHex: ACCOUNT_PUBLIC_KEY.toString("hex"),
    });
    await expect(readKey(4)).rejects.toThrow("not approved");
    // The read leaves the pairing signature available.
    await expect(
      operations.run(controllerRequest(approvePreimage(), 5)),
    ).resolves.toMatchObject({ kind: "signature" });
  });

  it("refuses a pairing record that names another key than the account's", async () => {
    const { operations, read } = vaultOperations();
    record(operations, sessionApproval());
    // Every approved field matches; only the embedded key is foreign.
    const foreignKey = approvePreimage({
      accountPublicKeyHex: Buffer.from(
        ed25519.getPublicKey(Buffer.alloc(32, 0x42)),
      ).toString("hex"),
    });
    await expect(operations.run(controllerRequest(foreignKey))).rejects.toThrow(
      "could not complete",
    );
    expect(read).not.toHaveBeenCalled();
  });

  it("records nothing for a dialog answered after the window was revoked", async () => {
    const { operations } = vaultOperations();
    const epochWhenOpened = operations.approvalEpoch;
    operations.revokeAll();
    operations.recordApproval(
      transactionApproval(new Uint8Array(32).fill(1)),
      epochWhenOpened,
    );
    await expect(
      operations.run(controllerRequest(new Uint8Array(32).fill(1))),
    ).rejects.toThrow("not approved");
  });

  it("refuses raw bytes that differ after the 96-byte preview", async () => {
    const { operations } = vaultOperations();
    const approved = new Uint8Array(200).fill(1);
    const altered = Uint8Array.from(approved);
    altered[150] = 2;
    record(operations, rawApproval("example.test", approved));
    await expect(
      operations.run(offchainRequest({ bytes: altered })),
    ).rejects.toThrow("not approved");
    await expect(
      operations.run(
        offchainRequest({ operationId: operationId(4), bytes: approved }),
      ),
    ).resolves.toMatchObject({ kind: "signature" });
  });

  it("binds a raw signature to the approved tag, length and preview", async () => {
    const { operations } = vaultOperations();
    const bytes = Uint8Array.of(1, 2, 3);
    record(operations, rawApproval("other.test", bytes));
    record(operations, rawApproval("example.test", Uint8Array.of(1, 2)));
    record(operations, rawApproval("example.test", Uint8Array.of(1, 2, 4)));
    await expect(
      operations.run(offchainRequest({ bytes: Uint8Array.from(bytes) })),
    ).rejects.toThrow("not approved");
    record(operations, rawApproval("example.test", bytes));
    await expect(
      operations.run(
        offchainRequest({
          operationId: operationId(4),
          sid: SID,
          bytes: Uint8Array.from(bytes),
        }),
      ),
    ).resolves.toMatchObject({ kind: "signature" });
    record(operations, rawApproval("example.test", new Uint8Array()));
    await expect(
      operations.run(
        offchainRequest({
          operationId: operationId(5),
          sid: SID,
          bytes: new Uint8Array(),
        }),
      ),
    ).resolves.toMatchObject({ kind: "signature" });
  });

  it("stops a key use whose cancellation arrives behind a cached vault read", async () => {
    let secretRead = false;
    const { operations } = vaultOperations(async () => ({
      get privateKeyHex() {
        secretRead = true;
        return SECRET.privateKeyHex;
      },
      signingAlgorithm: "ed25519",
    }));
    record(operations, transactionApproval(new Uint8Array(32).fill(1)));
    const running = operations.run(
      controllerRequest(new Uint8Array(32).fill(1), 7),
    );
    // Cancellation IPC is a separate macrotask after the vault resolved.
    setImmediate(() => operations.cancel({ operationId: operationId(7) }));
    await expect(running).rejects.toThrow("cancelled");
    expect(secretRead).toBe(false);
  });

  it("revokes approvals and in-flight operations when the window goes away", async () => {
    let releaseVault!: () => void;
    const { operations } = vaultOperations(
      () =>
        new Promise((resolve) => {
          releaseVault = () => resolve({ ...SECRET });
        }),
    );
    record(operations, transactionApproval(new Uint8Array(32).fill(1)));
    record(operations, transactionApproval(new Uint8Array(32).fill(2)));
    const running = operations.run(
      controllerRequest(new Uint8Array(32).fill(1), 8),
    );
    operations.revokeAll();
    releaseVault();
    await expect(running).rejects.toThrow("cancelled");
    await expect(
      operations.run(controllerRequest(new Uint8Array(32).fill(2), 9)),
    ).rejects.toThrow("not approved");
  });

  it("keeps vault and validation detail out of the dApp-facing error", async () => {
    const { operations, reportFailure } = vaultOperations(async () => {
      throw new Error("powershell: DPAPI stderr with local detail");
    });
    record(operations, transactionApproval(new Uint8Array(32).fill(1)));
    await expect(
      operations.run(controllerRequest(new Uint8Array(32).fill(1))),
    ).rejects.toThrow(
      /^The wallet could not complete this IrohaConnect key operation\.$/u,
    );
    expect(reportFailure).toHaveBeenCalledTimes(1);
    await expect(operations.run({ kind: "bogus" })).rejects.toThrow(
      /^The wallet could not complete this IrohaConnect key operation\.$/u,
    );
  });
});

describe("IrohaConnect key-operation results in preload", () => {
  it("accepts exact public results and rethrows refusals with their code", () => {
    expect(
      readIrohaConnectKeyOperationResult(
        { kind: "signature", signatureHex: "ab".repeat(64) },
        "signature",
      ),
    ).toEqual({ kind: "signature", signatureHex: "ab".repeat(64) });
    expect(
      readIrohaConnectKeyOperationResult(
        { kind: "public_key", publicKeyHex: "cd".repeat(32) },
        "public_key",
      ),
    ).toEqual({ kind: "public_key", publicKeyHex: "cd".repeat(32) });

    let thrown: unknown;
    try {
      readIrohaConnectKeyOperationResult(
        {
          kind: "refusal",
          code: "SIGNING_KEY_MISMATCH",
          message: "Not this wallet's key.",
        },
        "signature",
      );
    } catch (error) {
      thrown = error;
    }
    expect(isOffchainSigningRefusal(thrown)).toBe(true);
    expect(thrown).toMatchObject({
      code: "SIGNING_KEY_MISMATCH",
      message: "Not this wallet's key.",
    });
  });

  it("treats every other shape as a wallet fault", () => {
    for (const [value, expected] of [
      [{ kind: "public_key", publicKeyHex: "cd".repeat(32) }, "signature"],
      [{ kind: "signature", signatureHex: "AB".repeat(64) }, "signature"],
      [{ kind: "signature", signatureHex: "ab".repeat(32) }, "signature"],
      [{ kind: "public_key", publicKeyHex: "cd".repeat(33) }, "public_key"],
      [
        { kind: "signature", signatureHex: "ab".repeat(64), privateKeyHex: "" },
        "signature",
      ],
      [{ kind: "refusal", code: "MADE_UP", message: "x" }, "signature"],
      [null, "signature"],
    ] as const) {
      let thrown: unknown;
      try {
        readIrohaConnectKeyOperationResult(value, expected);
      } catch (error) {
        thrown = error;
      }
      expect(thrown).toBeInstanceOf(Error);
      expect(isOffchainSigningRefusal(thrown)).toBe(false);
    }
  });
});
