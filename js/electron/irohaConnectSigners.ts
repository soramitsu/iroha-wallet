import { randomBytes } from "node:crypto";
import { normalizeCanonicalAccountIdLiteral } from "./accountAddress";
import {
  requireSameIrohaConnectWalletContext,
  type IrohaConnectBoundaryDependencies,
  type IrohaConnectSigningGuard,
  type IrohaConnectWalletContext,
} from "./irohaConnectBoundary";
import {
  readIrohaConnectKeyOperationResult,
  type IrohaConnectKeyOperationRequest,
} from "./irohaConnectKeyOperations";
import type { RegisteredAccountSigningKey } from "./offchainSigningKey";
import { normalizeBaseUrl } from "./preload-utils";

export type IrohaConnectSignerDependencies = {
  /**
   * Verify the endpoint for this context from public evidence only. Context
   * checks also run for requests the wallet then refuses, so this must read no
   * vault secret and send no signed request.
   */
  assertContext(
    context: IrohaConnectWalletContext,
  ): Promise<IrohaConnectWalletContext>;
  /** Run one key operation in the main process; resolves to its raw result. */
  invokeKeyOperation(
    request: IrohaConnectKeyOperationRequest,
  ): Promise<unknown>;
  /** Ask the main process to cancel an in-flight key operation. */
  cancelKeyOperation(operationId: string): void;
  /** Public committed-state read of the account's registered signing key. */
  fetchAccountSigningKey(input: {
    toriiUrl: string;
    accountId: string;
  }): Promise<RegisteredAccountSigningKey | null>;
  randomOperationId?: () => string;
};

type DistributiveOmit<T, K extends PropertyKey> = T extends unknown
  ? Omit<T, K>
  : never;

const ED25519_CONNECT_ALGORITHM = {
  algorithmCode: 0,
  algorithmLabel: "Ed25519",
} as const;

const walletSignature = (signatureHex: string) => ({
  ...ED25519_CONNECT_ALGORITHM,
  signatureHex,
  signatureBase64: Buffer.from(signatureHex, "hex").toString("base64"),
});

/**
 * The IrohaConnect signers for {@link IrohaConnectBoundary}: the controller
 * signer, the off-chain raw signer and their public-key reads.
 *
 * Both signers verify the endpoint again, require the result to equal the
 * approved context exactly, check the guard after that asynchronous read,
 * and hand the key use to the main process only while the guard holds. The
 * main process reads the vault and uses the key synchronously; a session
 * that closes meanwhile cancels the operation, and a result that arrives
 * after the session closed is discarded by the guard check that follows it.
 */
export const createIrohaConnectSigners = (
  dependencies: IrohaConnectSignerDependencies,
): Pick<
  IrohaConnectBoundaryDependencies,
  | "assertContext"
  | "accountPublicKey"
  | "sign"
  | "resolveAccountSigningKey"
  | "walletSigningPublicKey"
  | "signRaw"
> => {
  const randomOperationId =
    dependencies.randomOperationId ??
    (() => randomBytes(32).toString("base64url"));

  // A NetworkId, prefix, account or endpoint observed after approval (for
  // example across a network reset) is refused before any key use.
  const assertApprovedContext = async (
    approvedContext: IrohaConnectWalletContext,
    guard: IrohaConnectSigningGuard,
  ): Promise<IrohaConnectWalletContext> => {
    const verified = requireSameIrohaConnectWalletContext(
      approvedContext,
      await dependencies.assertContext(approvedContext),
    );
    guard.assertCurrent();
    return verified;
  };

  const runKeyOperation = async (
    body: DistributiveOmit<
      IrohaConnectKeyOperationRequest,
      "operationId" | "sid"
    >,
    guard: IrohaConnectSigningGuard,
  ): Promise<unknown> => {
    const operationId = randomOperationId();
    // The last check before the key is used. Main then reads the vault and
    // signs synchronously; a cancellation reaching it during the vault read
    // stops the operation before the key is touched.
    guard.assertCurrent();
    const cancel = () => dependencies.cancelKeyOperation(operationId);
    guard.signal.addEventListener("abort", cancel, { once: true });
    try {
      let result: unknown;
      try {
        result = await dependencies.invokeKeyOperation({
          ...body,
          operationId,
          // Main consumes only an approval recorded for this session.
          sid: guard.sid,
        } as IrohaConnectKeyOperationRequest);
      } catch (error) {
        // A cancelled operation reports why it was cancelled.
        guard.assertCurrent();
        throw error;
      }
      // A signature for a session that closed meanwhile is discarded.
      guard.assertCurrent();
      return result;
    } finally {
      guard.signal.removeEventListener("abort", cancel);
    }
  };

  // Public halves only, on a context the boundary has just verified: nothing
  // is signed, so the endpoint is not inspected again for these reads.
  const readPublicKey = async (
    kind: "controller_public_key" | "offchain_public_key",
    verifiedContext: IrohaConnectWalletContext,
    guard: IrohaConnectSigningGuard,
  ): Promise<string> =>
    readIrohaConnectKeyOperationResult(
      await runKeyOperation(
        {
          kind,
          accountId: verifiedContext.accountId,
          networkPrefix: verifiedContext.networkPrefix,
        },
        guard,
      ),
      "public_key",
    ).publicKeyHex;

  return {
    assertContext: (context) => dependencies.assertContext(context),

    accountPublicKey: (context, guard) =>
      readPublicKey("controller_public_key", context, guard),

    async sign(context, message, guard) {
      if (message.length === 0) {
        throw new Error("IrohaConnect signing message is empty.");
      }
      const approved = await assertApprovedContext(context, guard);
      const result = readIrohaConnectKeyOperationResult(
        await runKeyOperation(
          {
            kind: "controller_signature",
            accountId: approved.accountId,
            networkPrefix: approved.networkPrefix,
            message: Uint8Array.from(message),
          },
          guard,
        ),
        "signature",
      );
      return walletSignature(result.signatureHex);
    },

    // The boundary passes a context `assertContext` has just verified, so the
    // endpoint is not inspected a second time for this public read.
    resolveAccountSigningKey: (verifiedContext) =>
      dependencies.fetchAccountSigningKey({
        toriiUrl: normalizeBaseUrl(verifiedContext.toriiUrl),
        accountId: normalizeCanonicalAccountIdLiteral(
          verifiedContext.accountId,
          "accountId",
          verifiedContext.networkPrefix,
        ),
      }),

    walletSigningPublicKey: (context, guard) =>
      readPublicKey("offchain_public_key", context, guard),

    async signRaw(context, request, guard) {
      const approved = await assertApprovedContext(context, guard);
      // The envelope binds the approved session's NetworkId and account,
      // never values observed after approval.
      const result = readIrohaConnectKeyOperationResult(
        await runKeyOperation(
          {
            kind: "offchain_signature",
            accountId: approved.accountId,
            networkPrefix: approved.networkPrefix,
            networkId: approved.networkId,
            signingKeyPublicKeyHex: request.signingKey.publicKeyHex,
            signingKeyGeneration: request.signingKey.generation,
            domainTag: request.domainTag,
            bytes: Uint8Array.from(request.bytes),
          },
          guard,
        ),
        "signature",
      );
      return walletSignature(result.signatureHex);
    },
  };
};
