import {
  NetworkId,
  decodePaymentQrV1,
  encodePaymentQrV1,
} from "@iroha/iroha-js";
import type { PaymentRequest, PaymentRequestNetwork } from "../src/types/iroha";

const contextOf = ({ networkId, networkPrefix }: PaymentRequestNetwork) => ({
  networkId: NetworkId.parse(networkId),
  chainDiscriminant: networkPrefix,
});

/** The digits of the QR code that every Iroha wallet reads as a payment request. */
export const encodePaymentRequest = (
  { accountId, assetDefinitionId, amount, note }: PaymentRequest,
  network: PaymentRequestNetwork,
): string => {
  if (!assetDefinitionId || !amount) {
    throw new Error("A payment request needs an asset and an amount.");
  }
  return encodePaymentQrV1(
    {
      accountId,
      fields: {
        amount,
        assetDefinitionId,
        ...(note ? { description: note } : {}),
      },
    },
    contextOf(network),
  );
};

/** Refuses a damaged code and one made for another network. */
export const decodePaymentRequest = (
  digits: string,
  network: PaymentRequestNetwork,
): PaymentRequest => {
  const { accountId, fields } = decodePaymentQrV1(digits, contextOf(network));
  return {
    accountId,
    assetDefinitionId: fields.assetDefinitionId ?? null,
    amount: ("amount" in fields && fields.amount) || null,
    note: fields.description ?? null,
  };
};
