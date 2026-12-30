import { describe, expect, it } from "vitest";
import { generateKeyPair } from "@iroha/iroha-js";
import { deriveAccountAddressView } from "../electron/accountAddress";
import { mnemonicToPrivateKeyHex } from "@/utils/mnemonic";
import vectors from "./fixtures/account-vectors.json";

/** The macOS, iOS and Android wallets run the same vectors. */
describe("recovery phrases", () => {
  it.each(vectors)("restore $taira in every app", (vector) => {
    const seedHex = mnemonicToPrivateKeyHex(vector.phrase);
    expect(seedHex.toLowerCase()).toBe(vector.seedHex);
    const { publicKey } = generateKeyPair({
      algorithm: "ed25519",
      seed: Buffer.from(seedHex, "hex"),
    });
    const publicKeyHex = Buffer.from(publicKey).toString("hex");
    expect(publicKeyHex).toBe(vector.publicKeyHex);
    for (const [networkPrefix, accountId] of [
      [369, vector.taira],
      [753, vector.minamoto],
    ] as const) {
      expect(
        deriveAccountAddressView({
          publicKeyHex,
          networkPrefix,
          signingAlgorithm: "ed25519",
        }).accountId,
      ).toBe(accountId);
    }
  });
});
