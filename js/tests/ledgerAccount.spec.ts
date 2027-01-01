import { ToriiHttpError } from "@iroha/iroha-js";
import { describe, expect, it } from "vitest";
import {
  emptyUntilRegistered,
  isAccountNotRegistered,
  isAccountNotRegisteredResponse,
  namingNewAccount,
} from "../electron/ledgerAccount";
import { toUserFacingErrorMessage } from "@/utils/errorMessage";
import {
  accountNotOnLedgerError,
  isAccountNotOnLedger,
} from "@/utils/ledgerAccount";

describe("an account the ledger does not hold yet", () => {
  // TAIRA answers account and explorer reads with 401, civic reads with 403.
  it.each([401, 403])("is known by its code with %i", async (status) => {
    const code = "canonical_account_not_registered";
    expect(isAccountNotRegistered({ status, code })).toBe(true);
    const response = new Response(JSON.stringify({ code }), { status });
    expect(await isAccountNotRegisteredResponse(response)).toBe(true);
    // Whoever reads the refusal next still finds its body.
    expect(await response.json()).toEqual({ code });
  });

  it("holds nothing and has no history", async () => {
    const refusal = (status: number, code: string) => async () => {
      throw new ToriiHttpError({ status, code } as never);
    };
    await expect(
      emptyUntilRegistered(refusal(401, "canonical_account_not_registered")),
    ).resolves.toEqual({ items: [], nextCursor: null, total: 0 });
    await expect(
      emptyUntilRegistered(refusal(401, "canonical_authentication_invalid")),
    ).rejects.toBeInstanceOf(ToriiHttpError);
    await expect(
      emptyUntilRegistered(async () => {
        throw new Error("canonical_account_not_registered");
      }),
    ).rejects.toThrow();
  });

  it("keeps its name on the way to the page", async () => {
    const refusal = (status: number, code: string) => async () => {
      throw new ToriiHttpError({ status, code } as never);
    };
    const named = await namingNewAccount(
      refusal(401, "canonical_account_not_registered"),
    ).catch((error: unknown) => error);
    expect(isAccountNotOnLedger(named)).toBe(true);
    const other = await namingNewAccount(
      refusal(401, "canonical_authentication_invalid"),
    ).catch((error: unknown) => error);
    expect(other).toBeInstanceOf(ToriiHttpError);
    await expect(namingNewAccount(async () => 7)).resolves.toBe(7);
  });

  it("is told in plain words, without a code", () => {
    expect(toUserFacingErrorMessage(accountNotOnLedgerError())).toBe(
      "Your account is not on this network yet",
    );
  });

  it.each([
    ["a refused signature", 403, "query_validation_failed"],
    ["a wallet outside the court", 403, "court_permission_required"],
    ["an unsigned request", 401, "canonical_authentication_required"],
    ["the code with another status", 500, "canonical_account_not_registered"],
    ["no code", 403, null],
  ])("is not mistaken for %s", (_label, status, code) => {
    expect(
      isAccountNotRegistered({
        status,
        code,
        // An older host says it only in words, which nothing here reads.
        ...{ errorMessage: "canonical request account is not registered" },
      }),
    ).toBe(false);
  });

  it("is still recognized after the bridge kept only the message", () => {
    const crossed = new Error(accountNotOnLedgerError().message);
    expect(isAccountNotOnLedger(crossed)).toBe(true);
    expect(
      isAccountNotOnLedger(
        new Error("canonical request account is not registered"),
      ),
    ).toBe(false);
    expect(isAccountNotOnLedger("ERR_ACCOUNT_NOT_ON_LEDGER:")).toBe(false);
  });
});
