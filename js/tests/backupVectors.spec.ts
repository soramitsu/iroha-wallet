// @vitest-environment node
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { expect, it } from "vitest";
import {
  EncryptedBackupCodec,
  type WalletBackupContents,
} from "../electron/encryptedBackup";
import accounts from "./fixtures/account-vectors.json";

/**
 * One backup that every app has to open, written by this app's own encoder.
 * `UPDATE_VECTORS=1` writes a new one. Its phrase is the public BIP-39 example.
 */
const path = fileURLToPath(
  new URL("../../design/backup-vectors.json", import.meta.url),
);
const password = "correct horse 電池 ステープル";
const contents: WalletBackupContents = {
  schema: "iroha-wallet-backup/v1",
  mnemonic: accounts[0]!.phrase,
  wordCount: 12,
  signingAlgorithm: "ed25519",
  createdAt: "2026-12-31T00:00:00.000Z",
  displayName: "花のウォレット",
  domain: "default",
};

it("opens the backup that all four apps share", async () => {
  const codec = new EncryptedBackupCodec();
  if (process.env.UPDATE_VECTORS || !existsSync(path)) {
    const file = await codec.encrypt(contents, password);
    const publicKeyHex = accounts[0]!.publicKeyHex;
    writeFileSync(
      path,
      `${JSON.stringify({ password, file, contents, publicKeyHex }, null, 2)}\n`,
    );
  }
  const vector = JSON.parse(readFileSync(path, "utf8"));
  expect(vector.contents).toEqual(contents);
  expect(await codec.decrypt(vector.file, vector.password)).toEqual(contents);
  await expect(
    codec.decrypt(vector.file, `${vector.password}!`),
  ).rejects.toThrow("Unable to unlock this backup");
}, 60_000);
