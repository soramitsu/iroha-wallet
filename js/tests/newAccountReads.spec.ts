import { Buffer } from "node:buffer";
import { NetworkId } from "@iroha/iroha-js";
import { describe, expect, it, vi } from "vitest";
import accounts from "../../design/account-vectors.json";
import { readAccountActivity } from "../electron/accountActivity";
import { fetchCanonicalExplorerJson } from "../electron/canonicalExplorerRead";
import { isAccountNotOnLedger } from "@/utils/ledgerAccount";

const [account] = accounts;
const toriiUrl = "https://taira.sora.org";
const auth = () => ({
  networkId: NetworkId.fromBytes(new Uint8Array(32).fill(0x17)).literal,
  networkPrefix: 369,
  accountId: account.taira,
  privateKey: Buffer.from(account.seedHex, "hex"),
});
/** What TAIRA answered to this never used account on December 31, 2026. */
const refusing = (status: number, code: string) =>
  vi.fn<typeof fetch>().mockResolvedValue(
    new Response(
      JSON.stringify({
        code,
        message: "canonical request account is not registered",
      }),
      { status },
    ),
  );

describe("a signed read for an account the ledger does not hold", () => {
  const history = (fetchImpl: typeof fetch) =>
    readAccountActivity(
      { ...auth(), toriiUrl, limit: 25 } as never,
      auth(),
      fetchImpl,
    );
  const metrics = (fetchImpl: typeof fetch) =>
    fetchCanonicalExplorerJson({
      toriiUrl,
      path: "/v1/explorer/metrics",
      label: "Explorer metrics",
      auth: auth(),
      fetchImpl,
    });

  it("shows an empty history", async () => {
    await expect(
      history(refusing(401, "canonical_account_not_registered")),
    ).resolves.toEqual({ items: [], nextCursor: null });
  });

  it("says so for the explorer", async () => {
    const error = await metrics(
      refusing(401, "canonical_account_not_registered"),
    ).catch((cause: unknown) => cause);
    expect(isAccountNotOnLedger(error)).toBe(true);
  });

  it("keeps a refused signature a failure", async () => {
    const refused = () => refusing(401, "canonical_authentication_invalid");
    await expect(history(refused())).rejects.toThrow("HTTP 401");
    await expect(metrics(refused())).rejects.toThrow("HTTP 401");
  });
});
