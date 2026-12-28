// IrohaConnect through the real preload, IPC, native-dialog handler and vault.
// The linked SDK's app session is the dApp: it resolves an approval or a
// signature only after its own verifier accepted it. The relay is in memory.
import assert from "node:assert/strict";
import { hkdfSync, randomBytes } from "node:crypto";
import { join } from "node:path";
import { pathToFileURL } from "node:url";
import { mnemonicToSeedSync } from "@scure/bip39";
import { resolveCurrentIrohaSdkRoot } from "../iroha-sdk-current.mjs";
import { configureCurrentWalletNative } from "../current-wallet-native.mjs";
import {
  TAIRA_CHAIN_ID,
  TAIRA_TORII_URL,
} from "./current-read-api-fixture.mjs";

const NETWORK_PREFIX = 369;
const RAW_DOMAIN = "wallet-smoke:raw:v1";
const ASSET = "6TEAJqbb8oEPmLncoNiMRbLEK6tw";
const SIGNING_KEY_DERIVATION_TAG = "iroha:wallet:offchain-signing-key:v1";

/** The dApp's relay socket: records what it sends, delivers what we pass. */
class MemoryRelaySocket {
  static OPEN = 1;
  static CLOSED = 3;
  static latest;
  sent = [];
  readyState = 0;
  #listeners = new Map();
  constructor() {
    MemoryRelaySocket.latest = this;
  }
  addEventListener(type, listener) {
    this.#listeners.set(type, [...(this.#listeners.get(type) ?? []), listener]);
  }
  removeEventListener() {}
  send(data) {
    this.sent.push(Buffer.from(data));
  }
  open() {
    this.readyState = MemoryRelaySocket.OPEN;
    this.#emit(new Event("open"));
  }
  deliver(frameBase64) {
    const data = Uint8Array.from(Buffer.from(frameBase64, "base64"));
    this.#emit(new MessageEvent("message", { data }));
  }
  close() {
    this.readyState = MemoryRelaySocket.CLOSED;
    this.#emit(new Event("close"));
  }
  #emit(event) {
    for (const listener of this.#listeners.get(event.type) ?? [])
      listener(event);
  }
}

/**
 * @param registerSigningKey makes the local Torii serve this signing-key
 *   record for the account; until then the account has none.
 */
export const verifyConnectKeyCustody = async ({
  app,
  page,
  networkId,
  registerSigningKey,
}) => {
  configureCurrentWalletNative();
  const sdk = await import(
    pathToFileURL(join(resolveCurrentIrohaSdkRoot(), "dist/index.js")).href
  );
  const { createConnectAppSession } = await import(
    "@iroha/iroha-js/connect-browser"
  );
  const network = sdk.NetworkId.parse(networkId);

  // One more disposable account. The wallet takes its key from the BIP-39
  // seed, so this check can derive the matching off-chain signing key.
  const { phrase } = sdk.generateRecoveryPhrase();
  const { accountId } = await page.evaluate(
    (recoveryPhrase) =>
      window.iroha.storeAccountFromRecoveryPhrase({
        recoveryPhrase,
        signingAlgorithm: "ed25519",
        networkPrefix: 369,
      }),
    phrase,
  );
  const signingKey = {
    public_key:
      "ed0120" +
      Buffer.from(
        sdk.publicKeyFromPrivate(
          Buffer.from(
            hkdfSync(
              "sha256",
              mnemonicToSeedSync(phrase).subarray(0, 32),
              Buffer.alloc(0),
              SIGNING_KEY_DERIVATION_TAG,
              32,
            ),
          ),
          { algorithm: "ed25519" },
        ),
      )
        .toString("hex")
        .toUpperCase(),
    generation: 1,
  };
  const context = {
    toriiUrl: TAIRA_TORII_URL,
    chainId: TAIRA_CHAIN_ID,
    networkId,
    networkPrefix: NETWORK_PREFIX,
    accountId,
  };

  // Main opens its native dialog for every key use; answer it here.
  await app.evaluate(({ dialog }) => {
    dialog.walletSmokeConnect = { response: 0, details: [] };
    dialog.showMessageBox = async (_owner, options) => {
      dialog.walletSmokeConnect.details.push(options.detail);
      return {
        response: dialog.walletSmokeConnect.response,
        checkboxChecked: false,
      };
    };
  });
  const answerDialogs = (approve) =>
    app.evaluate(({ dialog }, response) => {
      dialog.walletSmokeConnect.response = response;
    }, Number(approve));
  const dialogDetails = () =>
    app.evaluate(({ dialog }) => dialog.walletSmokeConnect.details);

  const pair = async () => {
    const preview = sdk.createConnectSessionPreview({
      networkId: network,
      node: TAIRA_TORII_URL,
    });
    const relayToken = randomBytes(24).toString("base64url");
    const permissions = {
      methods: ["sign_raw", "sign_transaction"],
      events: [],
      resources: [RAW_DOMAIN],
    };
    const session = createConnectAppSession({
      baseUrl: TAIRA_TORII_URL,
      preview,
      session: {
        sid: preview.sidBase64Url,
        token_app: randomBytes(24).toString("base64url"),
        token_relay: relayToken,
      },
      permissions,
      webSocketImpl: MemoryRelaySocket,
      resolveAccountSigningKey: async () => signingKey,
    });
    const relay = MemoryRelaySocket.latest;
    relay.open();
    const outcome = await page.evaluate(
      async ({ context, pairing }) => {
        window.iroha.setIrohaConnectContext(context);
        const prepared = await window.iroha.prepareIrohaConnectSession({
          context,
          ...pairing,
        });
        try {
          return await window.iroha.approveIrohaConnectSession(prepared);
        } catch (error) {
          return { error: error.message };
        }
      },
      {
        context,
        pairing: {
          sid: preview.sidBase64Url,
          appPublicKeyHex: Buffer.from(preview.appKeyPair.publicKey).toString(
            "hex",
          ),
          nonceBase64Url: Buffer.from(preview.nonce).toString("base64url"),
          relayToken,
          requestedNetworkId: networkId,
          permissions,
        },
      },
    );
    return { session, relay, outcome };
  };

  await answerDialogs(false);
  const declined = await pair();
  assert.match(declined.outcome.error, /rejected/u);
  declined.session.close();

  await answerDialogs(true);
  const { session, relay, outcome } = await pair();
  assert.equal(outcome.error, undefined);
  relay.deliver(outcome.frameBase64);
  assert.equal((await session.waitForApproval()).accountId, accountId);

  /** Send one dApp request; approve or decline it in the native dialog. */
  const request = async (sign, approve) => {
    const sent = relay.sent.length;
    const signature = sign().then(
      (value) => ({ value }),
      (error) => ({
        code: error.code,
        refusal: `${error.code}: ${error.message}`,
      }),
    );
    while (relay.sent.length === sent)
      await new Promise((resolve) => setTimeout(resolve, 10));
    await answerDialogs(approve);
    const { processed, result } = await page.evaluate(
      async ({ sessionToken, frameBase64 }) => {
        const processed = await window.iroha.processIrohaConnectFrame({
          sessionToken,
          frameBase64,
        });
        return {
          processed,
          result:
            processed.kind === "request"
              ? await window.iroha.approveIrohaConnectRequest({
                  sessionToken,
                  requestToken: processed.requestToken,
                })
              : processed,
        };
      },
      {
        sessionToken: outcome.sessionToken,
        frameBase64: relay.sent.at(-1).toString("base64"),
      },
    );
    relay.deliver(result.frameBase64);
    return { processed, signed: result.signed, ...(await signature) };
  };

  const { payloadBytes } = sdk.buildTransactionPayload({
    networkId: network,
    authority: accountId,
    creationTimeMs: Date.now(),
    instructions: [
      sdk.buildTransferAssetInstruction({
        sourceAssetHoldingId: `${ASSET}#${accountId}`,
        destinationAccountId: accountId,
        quantity: "7",
      }),
    ],
    feePayment: {
      payer: "authority",
      chargeLimits: [
        { kind: "nexus", assetDefinitionId: ASSET, maxAmount: "2" },
      ],
    },
  });
  const payloadHashHex = Buffer.from(
    sdk.transactionPayloadSigningHash(payloadBytes),
  ).toString("hex");
  const signTransaction = () => session.signTransaction(payloadBytes);
  const refusedTransaction = await request(signTransaction, false);
  assert.equal(refusedTransaction.signed, false);
  assert.equal(refusedTransaction.value, undefined);
  const transaction = await request(signTransaction, true);
  assert.equal(transaction.processed.review.payloadHashHex, payloadHashHex);
  assert.equal(transaction.refusal, undefined);
  assert.equal(transaction.value.length, 64);
  assert.ok((await dialogDetails()).at(-1).includes(payloadHashHex));

  const signRaw = () => session.signRaw(RAW_DOMAIN, Uint8Array.of(1, 2, 3));
  const beforeRefusal = (await dialogDetails()).length;
  const unregistered = await request(signRaw, true);
  assert.equal(unregistered.processed.kind, "response");
  assert.equal(unregistered.code, "SIGNING_KEY_REQUIRED");
  assert.equal((await dialogDetails()).length, beforeRefusal);
  registerSigningKey(accountId, signingKey);
  const raw = await request(signRaw, true);
  assert.equal(raw.refusal, undefined);
  assert.equal(raw.value.length, 64);
  const empty = await request(
    () => session.signRaw(RAW_DOMAIN, new Uint8Array()),
    true,
  );
  assert.equal(empty.refusal, undefined);
  assert.equal(empty.value.length, 64);
  // Two pairings, two transactions and two raw prompts; nothing else.
  assert.equal((await dialogDetails()).length, 6);

  session.close();
  await page.evaluate((sessionToken) => {
    window.iroha.closeIrohaConnectSession({ sessionToken });
    window.iroha.resetIrohaConnectBoundary();
  }, outcome.sessionToken);
};
