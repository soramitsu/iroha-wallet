// @vitest-environment node

import { describe, expect, it, vi } from "vitest";
import { ed25519 } from "@noble/curves/ed25519";
import type {
  IrohaConnectSigningGuard,
  IrohaConnectWalletContext,
} from "../electron/irohaConnectBoundary";
import {
  createIrohaConnectSigners,
  type IrohaConnectSignerDependencies,
} from "../electron/irohaConnectSigners";
import type { IrohaConnectKeyOperationRequest } from "../electron/irohaConnectKeyOperations";
import { isOffchainSigningRefusal } from "../electron/offchainSigningKey";
import { deriveAccountAddressView } from "../electron/accountAddress";
import {
  TEST_PREVIOUS_TAIRA_NETWORK_ID,
  TEST_TAIRA_NETWORK_ID,
} from "./helpers/networkIdentityFixture";

const ACCOUNT_ID = deriveAccountAddressView({
  publicKeyHex: Buffer.from(
    ed25519.getPublicKey(Buffer.alloc(32, 0x41)),
  ).toString("hex"),
  networkPrefix: 369,
}).accountId;

const CONTEXT: IrohaConnectWalletContext = {
  toriiUrl: "https://taira.sora.org",
  chainId: "fc56984b-2be7-431d-840e-21514d1883f0",
  networkPrefix: 369,
  networkId: TEST_TAIRA_NETWORK_ID,
  accountId: ACCOUNT_ID,
};
const OPERATION_ID = Buffer.alloc(32, 8).toString("base64url");
const SID = Buffer.alloc(32, 6).toString("base64url");
const SIGNATURE_HEX = "5a".repeat(64);
const REGISTERED = { publicKeyHex: "ab".repeat(32), generation: 3 };

/** A guard whose session the test can close. */
const sessionGuard = () => {
  const controller = new AbortController();
  let current = true;
  const guard: IrohaConnectSigningGuard = {
    sid: SID,
    signal: controller.signal,
    assertCurrent: () => {
      if (!current) throw new Error("IrohaConnect session is closed or stale.");
    },
  };
  return {
    guard,
    close: () => {
      current = false;
      controller.abort();
    },
  };
};

const createDependencies = (
  overrides: Partial<IrohaConnectSignerDependencies> = {},
) => {
  const dependencies = {
    assertContext: vi.fn(
      overrides.assertContext ??
        (async (context: IrohaConnectWalletContext) => ({ ...context })),
    ),
    invokeKeyOperation: vi.fn(
      overrides.invokeKeyOperation ??
        (async (request: IrohaConnectKeyOperationRequest): Promise<unknown> =>
          request.kind === "offchain_public_key" ||
          request.kind === "controller_public_key"
            ? { kind: "public_key", publicKeyHex: REGISTERED.publicKeyHex }
            : { kind: "signature", signatureHex: SIGNATURE_HEX }),
    ),
    cancelKeyOperation: vi.fn(overrides.cancelKeyOperation ?? (() => {})),
    fetchAccountSigningKey: vi.fn(
      overrides.fetchAccountSigningKey ?? (async () => ({ ...REGISTERED })),
    ),
    randomOperationId: () => OPERATION_ID,
  };
  return { dependencies, signers: createIrohaConnectSigners(dependencies) };
};

describe("IrohaConnect context reads", () => {
  it("uses no key to verify a context", async () => {
    const { dependencies, signers } = createDependencies();

    await expect(signers.assertContext({ ...CONTEXT })).resolves.toEqual(
      CONTEXT,
    );

    expect(dependencies.assertContext).toHaveBeenCalledTimes(1);
    expect(dependencies.invokeKeyOperation).not.toHaveBeenCalled();
    expect(dependencies.fetchAccountSigningKey).not.toHaveBeenCalled();
  });

  it("reads the registered signing key publicly on the verified context", async () => {
    const { dependencies, signers } = createDependencies();

    await expect(signers.resolveAccountSigningKey(CONTEXT)).resolves.toEqual(
      REGISTERED,
    );
    expect(dependencies.fetchAccountSigningKey).toHaveBeenCalledWith({
      toriiUrl: CONTEXT.toriiUrl,
      accountId: ACCOUNT_ID,
    });
    expect(dependencies.assertContext).not.toHaveBeenCalled();
    expect(dependencies.invokeKeyOperation).not.toHaveBeenCalled();
  });
});

describe("IrohaConnect signers", () => {
  it("signs with the controller key in main after the approved context is verified again", async () => {
    const { dependencies, signers } = createDependencies();
    const { guard } = sessionGuard();
    const hash = new Uint8Array(32).fill(4);

    await expect(signers.sign(CONTEXT, hash, guard)).resolves.toEqual({
      algorithmCode: 0,
      algorithmLabel: "Ed25519",
      signatureHex: SIGNATURE_HEX,
      signatureBase64: Buffer.from(SIGNATURE_HEX, "hex").toString("base64"),
    });
    expect(dependencies.invokeKeyOperation).toHaveBeenCalledWith({
      kind: "controller_signature",
      operationId: OPERATION_ID,
      sid: SID,
      accountId: ACCOUNT_ID,
      networkPrefix: 369,
      message: hash,
    });
    expect(dependencies.assertContext.mock.invocationCallOrder[0]).toBeLessThan(
      dependencies.invokeKeyOperation.mock.invocationCallOrder[0]!,
    );
  });

  it("refuses an empty controller message before any endpoint read", async () => {
    const { dependencies, signers } = createDependencies();
    await expect(
      signers.sign(CONTEXT, new Uint8Array(), sessionGuard().guard),
    ).rejects.toThrow("empty");
    expect(dependencies.assertContext).not.toHaveBeenCalled();
  });

  it("refuses before any key use when the verified context is not the approved one", async () => {
    const { dependencies, signers } = createDependencies({
      assertContext: async (context) => ({
        ...context,
        networkId: TEST_PREVIOUS_TAIRA_NETWORK_ID,
      }),
    });

    await expect(
      signers.signRaw(
        CONTEXT,
        {
          domainTag: "example.test",
          bytes: Uint8Array.of(1),
          signingKey: REGISTERED,
        },
        sessionGuard().guard,
      ),
    ).rejects.toThrow("no longer matches the approved session (networkId)");
    expect(dependencies.invokeKeyOperation).not.toHaveBeenCalled();
  });

  it("checks the guard after the endpoint read and never reaches main for a closed session", async () => {
    const session = sessionGuard();
    const { dependencies, signers } = createDependencies({
      assertContext: async (context) => {
        // The session closes while the final endpoint read is in flight.
        session.close();
        return { ...context };
      },
    });

    await expect(
      signers.sign(CONTEXT, new Uint8Array(32), session.guard),
    ).rejects.toThrow("closed or stale");
    await expect(
      signers.walletSigningPublicKey(CONTEXT, session.guard),
    ).rejects.toThrow("closed or stale");
    await expect(
      signers.accountPublicKey(CONTEXT, session.guard),
    ).rejects.toThrow("closed or stale");
    expect(dependencies.invokeKeyOperation).not.toHaveBeenCalled();
    expect(dependencies.cancelKeyOperation).not.toHaveBeenCalled();
  });

  it("cancels the main-process operation on close and discards a late signature", async () => {
    const session = sessionGuard();
    let answer!: (value: unknown) => void;
    const { dependencies, signers } = createDependencies({
      invokeKeyOperation: () =>
        new Promise((resolve) => {
          answer = resolve;
        }),
    });

    const signing = signers.signRaw(
      CONTEXT,
      {
        domainTag: "example.test",
        bytes: Uint8Array.of(1),
        signingKey: REGISTERED,
      },
      session.guard,
    );
    await vi.waitFor(() =>
      expect(dependencies.invokeKeyOperation).toHaveBeenCalledTimes(1),
    );
    session.close();
    expect(dependencies.cancelKeyOperation).toHaveBeenCalledWith(OPERATION_ID);
    answer({ kind: "signature", signatureHex: SIGNATURE_HEX });

    await expect(signing).rejects.toThrow("closed or stale");
  });

  it("reports why a cancelled main-process operation failed", async () => {
    const session = sessionGuard();
    let fail!: (error: Error) => void;
    const { dependencies, signers } = createDependencies({
      invokeKeyOperation: () =>
        new Promise((_resolve, reject) => {
          fail = reject;
        }),
    });

    const signing = signers.sign(CONTEXT, new Uint8Array(32), session.guard);
    await vi.waitFor(() =>
      expect(dependencies.invokeKeyOperation).toHaveBeenCalledTimes(1),
    );
    session.close();
    fail(new Error("The IrohaConnect key operation was cancelled."));

    await expect(signing).rejects.toThrow("closed or stale");
  });

  it("stops listening for cancellation once the operation finished", async () => {
    const session = sessionGuard();
    const { dependencies, signers } = createDependencies();

    await signers.sign(CONTEXT, new Uint8Array(32), session.guard);
    session.close();

    expect(dependencies.cancelKeyOperation).not.toHaveBeenCalled();
  });

  it("sends main the approved context, the registered record and the exact bytes", async () => {
    const { dependencies, signers } = createDependencies();
    const { guard } = sessionGuard();

    await expect(signers.walletSigningPublicKey(CONTEXT, guard)).resolves.toBe(
      REGISTERED.publicKeyHex,
    );
    await expect(signers.accountPublicKey(CONTEXT, guard)).resolves.toBe(
      REGISTERED.publicKeyHex,
    );
    const signature = await signers.signRaw(
      CONTEXT,
      {
        domainTag: "example.test",
        bytes: new Uint8Array(),
        signingKey: REGISTERED,
      },
      guard,
    );

    expect(signature.signatureHex).toBe(SIGNATURE_HEX);
    expect(dependencies.invokeKeyOperation.mock.calls[0]?.[0]).toEqual({
      kind: "offchain_public_key",
      operationId: OPERATION_ID,
      sid: SID,
      accountId: ACCOUNT_ID,
      networkPrefix: 369,
    });
    expect(dependencies.invokeKeyOperation.mock.calls[1]?.[0]).toEqual({
      kind: "controller_public_key",
      operationId: OPERATION_ID,
      sid: SID,
      accountId: ACCOUNT_ID,
      networkPrefix: 369,
    });
    expect(dependencies.invokeKeyOperation.mock.calls[2]?.[0]).toEqual({
      kind: "offchain_signature",
      operationId: OPERATION_ID,
      sid: SID,
      accountId: ACCOUNT_ID,
      networkPrefix: 369,
      networkId: TEST_TAIRA_NETWORK_ID,
      signingKeyPublicKeyHex: REGISTERED.publicKeyHex,
      signingKeyGeneration: REGISTERED.generation,
      domainTag: "example.test",
      bytes: new Uint8Array(),
    });
  });

  it("passes a refusal from main to the dApp with its stable code", async () => {
    const { signers } = createDependencies({
      invokeKeyOperation: async () => ({
        kind: "refusal",
        code: "SIGNING_KEY_MISMATCH",
        message:
          "The account's registered off-chain signing key is not this wallet's signing key.",
      }),
    });

    let thrown: unknown;
    try {
      await signers.signRaw(
        CONTEXT,
        {
          domainTag: "example.test",
          bytes: Uint8Array.of(1),
          signingKey: REGISTERED,
        },
        sessionGuard().guard,
      );
    } catch (error) {
      thrown = error;
    }
    expect(isOffchainSigningRefusal(thrown)).toBe(true);
    expect(thrown).toMatchObject({ code: "SIGNING_KEY_MISMATCH" });
  });
});
