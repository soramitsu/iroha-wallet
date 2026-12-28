import { createHash } from "node:crypto";
import {
  normalizeCryptoAlgorithm,
  publicKeyFromPrivate,
  sign,
} from "@iroha/iroha-js/crypto";
import { normalizeNetworkIdLiteral } from "../src/utils/networkId";
import {
  IROHA_CONNECT_MAX_FRAME_BYTES,
  connectPairingDigestHex,
  parseConnectApprovePreimage,
} from "../src/utils/soraswapConnectWire";
import type { IrohaConnectConfirmation } from "./irohaConnectBoundary";
import {
  normalizeCanonicalAccountIdLiteral,
  requireAccountIdBoundToPublicKey,
} from "./accountAddress";
import { requireExactIpcObject } from "./ipcExactObject";
import {
  OffchainSigningRefusal,
  isOffchainSigningRefusal,
  signConnectRawRequestV1,
  walletOffchainSigningPublicKeyHexV1,
  type OffchainSigningRefusalCode,
} from "./offchainSigningKey";

/**
 * IrohaConnect key operations, run in the Electron main process.
 *
 * The vault decrypts account secrets in main. For IrohaConnect the secret
 * never leaves it: the preload sends a key operation and receives only a
 * public key, a signature, or a stable refusal. The controller seed therefore
 * never crosses IPC into the renderer process for Connect, unlike the generic
 * `vault:getAccountSecretMaterial` read other features still use.
 *
 * Cancellation: the preload sends {@link IROHA_CONNECT_KEY_OPERATION_CANCEL_CHANNEL}
 * as soon as the session or pairing the operation belongs to is closed, reset
 * or replaced. IPC from one renderer reaches main in order, so the cancel
 * arrives while the operation awaits the vault read, and the operation stops
 * immediately before the synchronous key use. A cancel that arrives after the
 * vault read completed is too late to stop the signature that immediately
 * follows; the preload re-checks its session guard and discards that result,
 * so no reply carries it. Main also yields one macrotask after the vault read,
 * so a cancellation already queued behind a cached, synchronous vault read is
 * handled before the key is used, and it revokes everything when the wallet
 * window navigates, crashes or closes.
 *
 * Approvals: every controller signature and every off-chain raw signature
 * consumes one single-use approval that main recorded when the user pressed
 * Approve in the native dialog. A transaction hash must equal the reviewed
 * `payloadHashHex` the user approved; a pairing preimage must parse exactly,
 * match the approved pairing digest and name the key its account ID commits
 * to; a raw request must match the approved domain tag, complete payload and
 * registered key. The account's public key, which the pairing preimage needs,
 * may be read once per approved pairing. A preload fault can therefore not
 * obtain a controller signature over anything the user did not approve.
 *
 * Copies that remain (documented, not controlled here):
 * - The vault returns the secret as a JavaScript hex string in main
 *   (`SecureVault.getAccountSecretMaterial`). Strings are immutable and are
 *   reclaimed only by garbage collection.
 * - The `@iroha/iroha-js` SDK (not modified by the wallet) copies the seed it
 *   is given: `extractSeed` returns `Buffer.from(seed)`, `privateKeyFromSeed`
 *   concatenates a PKCS#8 DER (`Buffer.concat([prefix, seed])`) for
 *   `crypto.createPrivateKey`, and `loadKeyPair` returns a further seed copy.
 *   The wallet wipes the copies it receives (`loadKeyPair().privateKey`, the
 *   HKDF output, its own decoded buffer); the SDK's internal temporaries and
 *   the OpenSSL key object live until garbage collection. With a native
 *   binding, `publicKeyFromPrivate` passes the seed to Rust, whose zeroization
 *   the wallet does not control either.
 */

export const IROHA_CONNECT_KEY_OPERATION_CHANNEL =
  "iroha-connect:key-operation-v1";
export const IROHA_CONNECT_KEY_OPERATION_CANCEL_CHANNEL =
  "iroha-connect:key-operation-cancel-v1";

const ED25519 = "ed25519";
const ED25519_SIGNATURE_BYTES = 64;
const ED25519_SEED_BYTES = 32;
const ED25519_KEYPAIR_BYTES = 64;
const TRANSACTION_PAYLOAD_HASH_BYTES = 32;
/**
 * Upper bound of a wallet-built approval preimage: a 1,184-byte app key, a
 * 1,088-byte ciphertext, an account ID and small fixed fields.
 */
const APPROVE_PREIMAGE_MAX_BYTES = 4_096;
const CONNECT_RAW_DOMAIN_TAG_MAX_BYTES = 256;
const UINT32_MAX = 0xffff_ffff;
const MAX_IN_FLIGHT_KEY_OPERATIONS = 4;
const OPERATION_ID = /^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$/u;
const LOWER_HEX_PUBLIC_KEY = /^[0-9a-f]{64}$/u;
const LOWER_HEX_SIGNATURE = /^[0-9a-f]{128}$/u;
const REFUSAL_MESSAGE_MAX_BYTES = 1_024;

type KeyOperationAccount = Readonly<{
  /** Exact 32-byte base64url token naming this operation for cancellation. */
  operationId: string;
  /** The Connect session ID whose native approval this operation consumes. */
  sid: string;
  /** Canonical I105 account literal for `networkPrefix`. */
  accountId: string;
  networkPrefix: number;
}>;

/** Public half of the account's controller key, for the pairing preimage. */
export type IrohaConnectControllerPublicKeyRequest = KeyOperationAccount & {
  kind: "controller_public_key";
};

/**
 * Sign with the account's controller (transaction) key. Only a wallet-built
 * Connect approval preimage or a 32-byte message is accepted, so an off-chain
 * envelope (at least 71 bytes), a canonical request or other longer bytes
 * never reach the controller key. Main cannot tell a reviewed
 * `HashOf<TransactionPayload>` from other 32 bytes by shape; it signs one only
 * when it equals the hash recorded with the user's approval.
 */
export type IrohaConnectControllerSignatureRequest = KeyOperationAccount & {
  kind: "controller_signature";
  message: Uint8Array;
};

/** Public half of the wallet's off-chain signing key for the account. */
export type IrohaConnectOffchainPublicKeyRequest = KeyOperationAccount & {
  kind: "offchain_public_key";
};

/**
 * Sign a Connect raw request with the off-chain signing key over the SDK
 * off-chain envelope, for the registered key read from committed state.
 */
export type IrohaConnectOffchainSignatureRequest = KeyOperationAccount & {
  kind: "offchain_signature";
  networkId: string;
  signingKeyPublicKeyHex: string;
  signingKeyGeneration: number;
  domainTag: string;
  bytes: Uint8Array;
};

export type IrohaConnectKeyOperationRequest =
  | IrohaConnectControllerPublicKeyRequest
  | IrohaConnectControllerSignatureRequest
  | IrohaConnectOffchainPublicKeyRequest
  | IrohaConnectOffchainSignatureRequest;

export type IrohaConnectKeyOperationResult =
  | Readonly<{ kind: "signature"; signatureHex: string }>
  | Readonly<{ kind: "public_key"; publicKeyHex: string }>
  | Readonly<{
      kind: "refusal";
      code: OffchainSigningRefusalCode;
      message: string;
    }>;

export type IrohaConnectAccountSecret = Readonly<{
  privateKeyHex: string;
  signingAlgorithm: string;
}>;

const requireOperationId = (value: unknown): string => {
  if (typeof value !== "string" || !OPERATION_ID.test(value)) {
    throw new Error(
      "IrohaConnect key operation ID must be an exact 32-byte base64url token.",
    );
  }
  return value;
};

const requireSessionId = (value: unknown): string => {
  if (typeof value !== "string" || !OPERATION_ID.test(value)) {
    throw new Error(
      "IrohaConnect session ID must be an exact 32-byte base64url token.",
    );
  }
  return value;
};

const requireNetworkPrefix = (value: unknown): number => {
  if (
    typeof value !== "number" ||
    !Number.isSafeInteger(value) ||
    Object.is(value, -0) ||
    value < 0 ||
    value > 16_383
  ) {
    throw new Error("networkPrefix must be an integer between 0 and 16383.");
  }
  return value;
};

const requireCanonicalAccountId = (
  value: unknown,
  networkPrefix: number,
): string => {
  if (
    typeof value !== "string" ||
    normalizeCanonicalAccountIdLiteral(value, "accountId", networkPrefix) !==
      value
  ) {
    throw new Error("accountId must be the canonical I105 account literal.");
  }
  return value;
};

const requireBytes = (
  value: unknown,
  label: string,
  maximumBytes: number,
): Uint8Array => {
  if (!(value instanceof Uint8Array) || value.length > maximumBytes) {
    throw new Error(`${label} must be at most ${maximumBytes} bytes.`);
  }
  return Uint8Array.from(value);
};

const isConnectApprovePreimage = (message: Uint8Array): boolean => {
  try {
    parseConnectApprovePreimage(message);
    return true;
  } catch {
    return false;
  }
};

const requireControllerMessage = (value: unknown): Uint8Array => {
  const message = requireBytes(
    value,
    "IrohaConnect controller message",
    APPROVE_PREIMAGE_MAX_BYTES,
  );
  if (
    message.length !== TRANSACTION_PAYLOAD_HASH_BYTES &&
    !isConnectApprovePreimage(message)
  ) {
    message.fill(0);
    throw new Error(
      "The controller key signs only an IrohaConnect approval preimage or a 32-byte transaction payload hash.",
    );
  }
  return message;
};

const COMMON_FIELDS = [
  "kind",
  "operationId",
  "sid",
  "accountId",
  "networkPrefix",
];

/** Validate one exact key-operation request that crossed IPC into main. */
export const parseIrohaConnectKeyOperationRequest = (
  input: unknown,
): IrohaConnectKeyOperationRequest => {
  const kind = requireExactIpcObject<{ kind: unknown }>(input, {
    label: "IrohaConnect key operation",
    required: ["kind"],
    optional: [
      "operationId",
      "sid",
      "accountId",
      "networkPrefix",
      "message",
      "networkId",
      "signingKeyPublicKeyHex",
      "signingKeyGeneration",
      "domainTag",
      "bytes",
    ],
  }).kind;
  const fields =
    kind === "controller_signature"
      ? [...COMMON_FIELDS, "message"]
      : kind === "controller_public_key" || kind === "offchain_public_key"
        ? COMMON_FIELDS
        : kind === "offchain_signature"
          ? [
              ...COMMON_FIELDS,
              "networkId",
              "signingKeyPublicKeyHex",
              "signingKeyGeneration",
              "domainTag",
              "bytes",
            ]
          : null;
  if (!fields) {
    throw new Error("IrohaConnect key operation kind is not supported.");
  }
  const value = requireExactIpcObject<Record<string, unknown>>(input, {
    label: "IrohaConnect key operation",
    required: fields,
  });
  const operationId = requireOperationId(value.operationId);
  const sid = requireSessionId(value.sid);
  const networkPrefix = requireNetworkPrefix(value.networkPrefix);
  const accountId = requireCanonicalAccountId(value.accountId, networkPrefix);
  if (kind === "controller_signature") {
    return {
      kind,
      operationId,
      sid,
      accountId,
      networkPrefix,
      message: requireControllerMessage(value.message),
    };
  }
  if (kind === "controller_public_key" || kind === "offchain_public_key") {
    return { kind, operationId, sid, accountId, networkPrefix };
  }
  if (
    typeof value.networkId !== "string" ||
    normalizeNetworkIdLiteral(value.networkId) !== value.networkId
  ) {
    throw new Error("networkId must be a canonical NetworkId literal.");
  }
  if (
    typeof value.signingKeyPublicKeyHex !== "string" ||
    !LOWER_HEX_PUBLIC_KEY.test(value.signingKeyPublicKeyHex)
  ) {
    throw new Error(
      "The registered signing key must be a 32-byte lowercase-hex Ed25519 public key.",
    );
  }
  if (
    typeof value.signingKeyGeneration !== "number" ||
    !Number.isSafeInteger(value.signingKeyGeneration) ||
    value.signingKeyGeneration < 1 ||
    value.signingKeyGeneration > UINT32_MAX
  ) {
    throw new Error(
      "The registered signing key generation must be an integer between 1 and 4294967295.",
    );
  }
  if (
    typeof value.domainTag !== "string" ||
    Buffer.byteLength(value.domainTag, "utf8") >
      CONNECT_RAW_DOMAIN_TAG_MAX_BYTES
  ) {
    throw new Error("The raw request domain tag must be bounded text.");
  }
  return {
    kind: "offchain_signature",
    operationId,
    sid,
    accountId,
    networkPrefix,
    networkId: value.networkId,
    signingKeyPublicKeyHex: value.signingKeyPublicKeyHex,
    signingKeyGeneration: value.signingKeyGeneration,
    domainTag: value.domainTag,
    // An empty payload is signable: the envelope binds its zero length.
    bytes: requireBytes(
      value.bytes,
      "IrohaConnect raw request",
      IROHA_CONNECT_MAX_FRAME_BYTES,
    ),
  };
};

const decodeEd25519AccountSecret = (
  secret: IrohaConnectAccountSecret,
): Buffer => {
  if (
    !secret ||
    typeof secret.privateKeyHex !== "string" ||
    typeof secret.signingAlgorithm !== "string"
  ) {
    throw new Error("The secure vault returned malformed account material.");
  }
  if (normalizeCryptoAlgorithm(secret.signingAlgorithm) !== ED25519) {
    throw new Error(
      "IrohaConnect current v1 wallet signatures require Ed25519.",
    );
  }
  const hex = secret.privateKeyHex;
  if (
    (hex.length !== ED25519_SEED_BYTES * 2 &&
      hex.length !== ED25519_KEYPAIR_BYTES * 2) ||
    !/^[0-9a-f]+$/u.test(hex)
  ) {
    throw new Error(
      "The secure vault Ed25519 secret must be canonical lowercase hex.",
    );
  }
  return Buffer.from(hex, "hex");
};

const signatureResult = (signature: Uint8Array) => {
  const signatureHex = Buffer.from(signature).toString("hex");
  if (!LOWER_HEX_SIGNATURE.test(signatureHex)) {
    throw new Error("The IrohaConnect Ed25519 signature must be 64 bytes.");
  }
  return { kind: "signature", signatureHex } as const;
};

/**
 * Perform one validated key operation with a vault secret, synchronously, and
 * wipe the wallet's decoded copy. Only public material, a signature or a
 * stable refusal is returned.
 */
export const performIrohaConnectKeyOperation = (
  request: IrohaConnectKeyOperationRequest,
  secret: IrohaConnectAccountSecret,
): IrohaConnectKeyOperationResult => {
  const privateKey = decodeEd25519AccountSecret(secret);
  try {
    // The vault entry must be this account's controller key.
    const controllerPublicKeyHex = Buffer.from(
      publicKeyFromPrivate(privateKey, { algorithm: ED25519 }),
    ).toString("hex");
    requireAccountIdBoundToPublicKey({
      accountId: request.accountId,
      publicKeyHex: controllerPublicKeyHex,
      networkPrefix: request.networkPrefix,
      signingAlgorithm: ED25519,
    });
    switch (request.kind) {
      case "controller_public_key":
        return { kind: "public_key", publicKeyHex: controllerPublicKeyHex };
      case "controller_signature": {
        // A view, not a copy: `request.message` is wiped in `finally`.
        const signature = Buffer.from(
          sign(
            Buffer.from(
              request.message.buffer,
              request.message.byteOffset,
              request.message.byteLength,
            ),
            privateKey,
            { algorithm: ED25519 },
          ),
        );
        if (signature.length !== ED25519_SIGNATURE_BYTES) {
          throw new Error(
            "The IrohaConnect Ed25519 signature must be 64 bytes.",
          );
        }
        return signatureResult(signature);
      }
      case "offchain_public_key":
        return {
          kind: "public_key",
          publicKeyHex: walletOffchainSigningPublicKeyHexV1({
            accountPrivateKey: privateKey,
            signingAlgorithm: ED25519,
          }),
        };
      case "offchain_signature":
        try {
          return signatureResult(
            signConnectRawRequestV1({
              accountPrivateKey: privateKey,
              signingAlgorithm: ED25519,
              networkId: request.networkId,
              networkPrefix: request.networkPrefix,
              accountId: request.accountId,
              signingKey: {
                publicKeyHex: request.signingKeyPublicKeyHex,
                generation: request.signingKeyGeneration,
              },
              domainTag: request.domainTag,
              bytes: request.bytes,
            }),
          );
        } catch (error) {
          if (!isOffchainSigningRefusal(error)) throw error;
          return { kind: "refusal", code: error.code, message: error.message };
        }
    }
  } finally {
    privateKey.fill(0);
    if (request.kind === "controller_signature") request.message.fill(0);
    if (request.kind === "offchain_signature") request.bytes.fill(0);
  }
};

export type IrohaConnectKeyOperationsDependencies = {
  /** The vault read; `null` when the account has no stored secret. */
  readAccountSecret(
    accountId: string,
  ): Promise<IrohaConnectAccountSecret | null>;
  now?: () => number;
  /** Local diagnostics for failures whose detail never reaches the dApp. */
  reportFailure?: (error: unknown) => void;
};

/**
 * How long a native approval stays usable for its one key operation. Between
 * Approve and the signature the wallet inspects the endpoint twice, and each
 * inspection may take 15 s in main, 15 s for identity and 45 s for OpenAPI
 * before it times out: a slow endpoint that still answers must not outlast
 * the approval.
 */
export const IROHA_CONNECT_KEY_APPROVAL_TTL_MS = 3 * 60_000;
const MAX_OUTSTANDING_APPROVALS = 8;

type RecordedApproval = Readonly<
  | {
      kind: "session";
      sid: string;
      accountId: string;
      pairingDigestHex: string;
      /** The session was granted `sign_raw`, so its key may be read once. */
      grantsOffchainPublicKey: boolean;
      expiresAtMs: number;
    }
  | {
      kind: "transaction";
      sid: string;
      accountId: string;
      payloadHashHex: string;
      expiresAtMs: number;
    }
  | {
      kind: "raw";
      sid: string;
      accountId: string;
      networkId: string;
      domainTag: string;
      byteLength: number;
      payloadSha256Hex: string;
      signingKeyPublicKeyHex: string;
      signingKeyGeneration: number;
      expiresAtMs: number;
    }
  | {
      /** One read of the account's public key to build the approved pairing. */
      kind: "session_account_key";
      sid: string;
      accountId: string;
      expiresAtMs: number;
    }
  | {
      /** One public-key read after its `sign_raw` pairing was signed. */
      kind: "session_public_key";
      sid: string;
      accountId: string;
      expiresAtMs: number;
    }
>;

/** A failure whose message is safe to show the requesting dApp. */
class PublicKeyOperationError extends Error {}

const NOT_APPROVED_MESSAGE =
  "This IrohaConnect key use was not approved in the wallet dialog.";
const GENERIC_FAILURE_MESSAGE =
  "The wallet could not complete this IrohaConnect key operation.";

const bytesHex = (bytes: Uint8Array) => Buffer.from(bytes).toString("hex");
const sha256Hex = (bytes: Uint8Array) =>
  createHash("sha256").update(bytes).digest("hex");
/** Canonical spelling of a base64url session ID, compared by its bytes. */
const canonicalSid = (sid: string) =>
  Buffer.from(sid, "base64url").toString("base64url");

/** Main-process owner of IrohaConnect approvals and in-flight key operations. */
export class IrohaConnectKeyOperations {
  readonly #readAccountSecret: IrohaConnectKeyOperationsDependencies["readAccountSecret"];
  readonly #now: () => number;
  readonly #reportFailure: (error: unknown) => void;
  readonly #inFlight = new Map<string, { cancelled: boolean }>();
  #approvals: RecordedApproval[] = [];
  #epoch = 0;

  constructor(dependencies: IrohaConnectKeyOperationsDependencies) {
    this.#readAccountSecret = dependencies.readAccountSecret;
    this.#now = dependencies.now ?? Date.now;
    this.#reportFailure = dependencies.reportFailure ?? (() => undefined);
  }

  /**
   * The current approval epoch. Read it before opening the native dialog and
   * pass it to {@link recordApproval}: a dialog answered after the window
   * navigated, crashed or closed records nothing.
   */
  get approvalEpoch(): number {
    return this.#epoch;
  }

  /**
   * Record what the user just approved in the native dialog. Call only with
   * a confirmation `isIrohaConnectConfirmation` accepted, after Approve.
   */
  recordApproval(confirmation: IrohaConnectConfirmation, epoch: number): void {
    if (epoch !== this.#epoch) return;
    const base = {
      sid: canonicalSid(confirmation.sid),
      accountId: confirmation.accountId,
      expiresAtMs: this.#now() + IROHA_CONNECT_KEY_APPROVAL_TTL_MS,
    };
    const approvals: RecordedApproval[] =
      confirmation.kind === "session"
        ? [
            { kind: "session_account_key", ...base },
            {
              kind: "session",
              ...base,
              pairingDigestHex: confirmation.pairingDigestHex,
              grantsOffchainPublicKey: Boolean(
                confirmation.permissions?.methods.includes("sign_raw"),
              ),
            },
          ]
        : confirmation.kind === "sign_request_tx"
          ? [
              {
                kind: "transaction",
                ...base,
                payloadHashHex: confirmation.review.payloadHashHex,
              },
            ]
          : [
              {
                kind: "raw",
                ...base,
                networkId: confirmation.networkId,
                domainTag: confirmation.domainTag,
                byteLength: confirmation.byteLength,
                payloadSha256Hex: confirmation.payloadSha256Hex,
                signingKeyPublicKeyHex: confirmation.signingKeyPublicKeyHex,
                signingKeyGeneration: confirmation.signingKeyGeneration,
              },
            ];
    this.#pruneApprovals();
    this.#approvals.push(...approvals);
    if (this.#approvals.length > MAX_OUTSTANDING_APPROVALS) {
      this.#approvals = this.#approvals.slice(-MAX_OUTSTANDING_APPROVALS);
    }
  }

  /**
   * Cancel every in-flight operation and forget every approval, including
   * any a still-open dialog would record: the wallet window navigated,
   * crashed or closed.
   */
  revokeAll(): void {
    this.#epoch += 1;
    this.#approvals = [];
    this.#inFlight.forEach((state) => {
      state.cancelled = true;
    });
  }

  async run(input: unknown): Promise<IrohaConnectKeyOperationResult> {
    let request: IrohaConnectKeyOperationRequest | null = null;
    try {
      request = parseIrohaConnectKeyOperationRequest(input);
      return await this.#run(request);
    } catch (error) {
      if (error instanceof PublicKeyOperationError) throw error;
      // Vault, platform and validation detail stays in the wallet.
      this.#reportFailure(error);
      throw new Error(GENERIC_FAILURE_MESSAGE);
    } finally {
      if (request?.kind === "controller_signature") request.message.fill(0);
      if (request?.kind === "offchain_signature") request.bytes.fill(0);
    }
  }

  async #run(
    request: IrohaConnectKeyOperationRequest,
  ): Promise<IrohaConnectKeyOperationResult> {
    if (this.#inFlight.has(request.operationId)) {
      throw new PublicKeyOperationError(
        "Another IrohaConnect key operation with this ID is already running.",
      );
    }
    if (this.#inFlight.size >= MAX_IN_FLIGHT_KEY_OPERATIONS) {
      throw new PublicKeyOperationError(
        "Too many IrohaConnect key operations are running.",
      );
    }
    // No vault read for a key use the user did not approve.
    const grant = this.#consumeApprovalFor(request);
    const state = { cancelled: false };
    this.#inFlight.set(request.operationId, state);
    try {
      const secret = await this.#readAccountSecret(request.accountId);
      // A cancellation already queued behind a cached vault read is
      // dispatched before the key is used.
      await new Promise<void>((resolve) => setImmediate(resolve));
      // The last check before the key is used.
      if (state.cancelled) {
        throw new PublicKeyOperationError(
          "The IrohaConnect key operation was cancelled.",
        );
      }
      if (!secret) {
        throw new PublicKeyOperationError(
          "IrohaConnect signing requires a stored wallet secret. Restore or save this wallet again.",
        );
      }
      const result = performIrohaConnectKeyOperation(request, secret);
      if (grant) {
        // The `sign_raw` pairing was signed: its off-chain public key may be
        // read once for this session.
        this.#approvals.push(grant);
      }
      return result;
    } finally {
      this.#inFlight.delete(request.operationId);
    }
  }

  #pruneApprovals() {
    const now = this.#now();
    this.#approvals = this.#approvals.filter(
      (approval) => approval.expiresAtMs > now,
    );
  }

  #consume(
    predicate: (approval: RecordedApproval) => boolean,
  ): RecordedApproval {
    this.#pruneApprovals();
    const index = this.#approvals.findIndex(predicate);
    if (index < 0) throw new PublicKeyOperationError(NOT_APPROVED_MESSAGE);
    return this.#approvals.splice(index, 1)[0];
  }

  /**
   * Consume the one approval this operation needs. Returns the follow-up
   * grant a signed `sign_raw` pairing earns, if any.
   */
  #consumeApprovalFor(
    request: IrohaConnectKeyOperationRequest,
  ): RecordedApproval | null {
    const sid = canonicalSid(request.sid);
    const forThisSession = (approval: RecordedApproval) =>
      approval.sid === sid && approval.accountId === request.accountId;
    switch (request.kind) {
      case "controller_public_key":
        this.#consume(
          (approval) =>
            approval.kind === "session_account_key" && forThisSession(approval),
        );
        return null;
      case "controller_signature": {
        if (request.message.length === TRANSACTION_PAYLOAD_HASH_BYTES) {
          const payloadHashHex = bytesHex(request.message);
          this.#consume(
            (approval) =>
              approval.kind === "transaction" &&
              forThisSession(approval) &&
              approval.payloadHashHex === payloadHashHex,
          );
          return null;
        }
        const pairing = parseConnectApprovePreimage(request.message);
        if (pairing.accountId !== request.accountId || pairing.sid !== sid) {
          throw new PublicKeyOperationError(NOT_APPROVED_MESSAGE);
        }
        // The one field the user's approval could not cover yet: only the key
        // the approved account ID commits to is accepted.
        requireAccountIdBoundToPublicKey({
          accountId: request.accountId,
          publicKeyHex: pairing.accountPublicKeyHex,
          networkPrefix: request.networkPrefix,
          signingAlgorithm: ED25519,
        });
        const pairingDigestHex = connectPairingDigestHex(pairing);
        const approval = this.#consume(
          (candidate) =>
            candidate.kind === "session" &&
            forThisSession(candidate) &&
            candidate.pairingDigestHex === pairingDigestHex,
        );
        return approval.kind === "session" && approval.grantsOffchainPublicKey
          ? {
              kind: "session_public_key",
              sid,
              accountId: request.accountId,
              expiresAtMs: this.#now() + IROHA_CONNECT_KEY_APPROVAL_TTL_MS,
            }
          : null;
      }
      case "offchain_public_key":
        this.#consume(
          (approval) =>
            approval.kind === "session_public_key" && forThisSession(approval),
        );
        return null;
      case "offchain_signature": {
        const payloadSha256Hex = sha256Hex(request.bytes);
        this.#consume(
          (approval) =>
            approval.kind === "raw" &&
            forThisSession(approval) &&
            approval.networkId === request.networkId &&
            approval.domainTag === request.domainTag &&
            approval.byteLength === request.bytes.length &&
            approval.payloadSha256Hex === payloadSha256Hex &&
            approval.signingKeyPublicKeyHex ===
              request.signingKeyPublicKeyHex &&
            approval.signingKeyGeneration === request.signingKeyGeneration,
        );
        return null;
      }
    }
  }

  /** Cancel an in-flight operation; `false` when it is not running. */
  cancel(input: unknown): boolean {
    const { operationId } = requireExactIpcObject<{
      operationId: unknown;
    }>(input, {
      label: "IrohaConnect key operation cancellation",
      required: ["operationId"],
    });
    const state = this.#inFlight.get(requireOperationId(operationId));
    if (!state) return false;
    state.cancelled = true;
    return true;
  }
}

const isCanonicalRefusalMessage = (value: unknown): value is string =>
  typeof value === "string" &&
  value.length > 0 &&
  Buffer.byteLength(value, "utf8") <= REFUSAL_MESSAGE_MAX_BYTES &&
  value.trim() === value &&
  !/[\p{Cc}\p{Cf}]/u.test(value);

/**
 * Read a key-operation result that crossed IPC back into preload. A refusal
 * is rethrown as the {@link OffchainSigningRefusal} it was in main, so its
 * stable code reaches the dApp; every other shape is a wallet fault.
 */
export const readIrohaConnectKeyOperationResult = <
  K extends "signature" | "public_key",
>(
  value: unknown,
  expected: K,
): Extract<IrohaConnectKeyOperationResult, { kind: K }> => {
  const kind = requireExactIpcObject<{ kind: unknown }>(value, {
    label: "IrohaConnect key operation result",
    required: ["kind"],
    optional: ["signatureHex", "publicKeyHex", "code", "message"],
  }).kind;
  if (kind === "refusal") {
    const refusal = requireExactIpcObject<{
      code: unknown;
      message: unknown;
    }>(value, {
      label: "IrohaConnect key operation refusal",
      required: ["kind", "code", "message"],
    });
    const error = new OffchainSigningRefusal(
      refusal.code as OffchainSigningRefusalCode,
      isCanonicalRefusalMessage(refusal.message)
        ? refusal.message
        : "The wallet refused this IrohaConnect request.",
    );
    if (!isOffchainSigningRefusal(error)) {
      throw new Error(
        "IrohaConnect key operation returned an unknown refusal.",
      );
    }
    throw error;
  }
  if (kind !== expected) {
    throw new Error(
      "IrohaConnect key operation returned an unexpected result.",
    );
  }
  if (kind === "signature") {
    const { signatureHex } = requireExactIpcObject<{
      signatureHex: unknown;
    }>(value, {
      label: "IrohaConnect key operation signature",
      required: ["kind", "signatureHex"],
    });
    if (
      typeof signatureHex !== "string" ||
      !LOWER_HEX_SIGNATURE.test(signatureHex)
    ) {
      throw new Error(
        "IrohaConnect key operation returned a malformed signature.",
      );
    }
    return { kind, signatureHex } as Extract<
      IrohaConnectKeyOperationResult,
      { kind: K }
    >;
  }
  const { publicKeyHex } = requireExactIpcObject<{
    publicKeyHex: unknown;
  }>(value, {
    label: "IrohaConnect key operation public key",
    required: ["kind", "publicKeyHex"],
  });
  if (
    typeof publicKeyHex !== "string" ||
    !LOWER_HEX_PUBLIC_KEY.test(publicKeyHex)
  ) {
    throw new Error(
      "IrohaConnect key operation returned a malformed public key.",
    );
  }
  return { kind, publicKeyHex } as Extract<
    IrohaConnectKeyOperationResult,
    { kind: K }
  >;
};
