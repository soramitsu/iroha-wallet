// @vitest-environment node
import { describe, expect, it } from "vitest";
import {
  decodePaymentRequest,
  encodePaymentRequest,
} from "../electron/paymentRequest";
import accounts from "./fixtures/account-vectors.json";

const TAIRA = {
  networkId:
    "hash:4978D0BD15FC32B834672B27BBD8A03653B1DF060A1EEE7E9374D29AF3886D91#6774",
  networkPrefix: 369,
};
const request = {
  accountId: accounts[0]!.taira,
  assetDefinitionId: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
  amount: "150.5",
  note: "お茶代",
};

describe("payment request codes", () => {
  it.each([request, { ...request, note: null }])(
    "reads back what was asked for",
    (asked) => {
      const digits = encodePaymentRequest(asked, TAIRA);
      expect(digits).toMatch(/^[0-9]+$/u);
      expect(decodePaymentRequest(digits, TAIRA)).toEqual(asked);
    },
  );

  it("refuses a damaged code and another network's code", () => {
    const digits = encodePaymentRequest(request, TAIRA);
    const last = digits.at(-1) === "1" ? "2" : "1";
    expect(() =>
      decodePaymentRequest(digits.slice(0, -1) + last, TAIRA),
    ).toThrow();
    expect(() =>
      decodePaymentRequest(digits, {
        ...TAIRA,
        networkId:
          "hash:CC62233AC63EC4131207A35C28B84D5FB22F0C954BD7B2D0F2EDC50541117121#AEBF",
      }),
    ).toThrow();
  });

  it("needs an amount of an asset", () => {
    expect(() =>
      encodePaymentRequest({ ...request, amount: null }, TAIRA),
    ).toThrow("needs an asset and an amount");
  });
});
