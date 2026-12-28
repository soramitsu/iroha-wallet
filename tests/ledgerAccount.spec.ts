import { describe, expect, it } from "vitest";
import { isAccountNotRegistered } from "../electron/ledgerAccount";
import {
  accountNotOnLedgerError,
  isAccountNotOnLedger,
} from "@/utils/ledgerAccount";

describe("an account the ledger does not hold yet", () => {
  it("is known by its status and code", () => {
    expect(
      isAccountNotRegistered({
        status: 403,
        code: "canonical_account_not_registered",
      }),
    ).toBe(true);
  });

  it.each([
    ["a refused signature", 403, "query_validation_failed"],
    ["a wallet outside the court", 403, "court_permission_required"],
    ["an unsigned request", 401, "canonical_authentication_required"],
    ["the code with another status", 401, "canonical_account_not_registered"],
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
