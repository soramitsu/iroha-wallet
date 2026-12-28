import type { FeeQuoteResponse } from "@iroha/iroha-js";
import type {
  PreparedAssetTransfer,
  PrepareAssetTransferInput,
} from "../src/types/assetTransfer";
import {
  projectReviewFees,
  TransactionRejectedError,
  TransactionReviewBoundary,
  type PreparedTransactionDraft,
  type TransactionReviewDependencies,
} from "./transactionReview";

type AssetTransferBody = Pick<PreparedAssetTransfer, "transfer">;

export type PreparedTransferDraft = PreparedTransactionDraft<AssetTransferBody>;
export type AssetTransferReviewDependencies = TransactionReviewDependencies<
  PrepareAssetTransferInput,
  AssetTransferBody
>;
export { TransactionRejectedError as AssetTransferRejectedError };

const PAYER_MESSAGE = "This transfer requires an authority-paid fee quote.";

const transferPrincipal = ({ transfer }: AssetTransferBody) => [
  {
    assetDefinitionId: transfer.assetDefinitionId,
    quantity: transfer.quantity,
  },
];

export const projectTransferFees = (
  transfer: Pick<
    PreparedAssetTransfer["transfer"],
    "assetDefinitionId" | "quantity"
  >,
  quote: FeeQuoteResponse,
  decode: AssetTransferReviewDependencies["decodeQuantity"],
) => projectReviewFees([transfer], quote, decode, PAYER_MESSAGE);

/** The transaction review boundary, worded for a payment. */
export class AssetTransferReviewBoundary extends TransactionReviewBoundary<
  PrepareAssetTransferInput,
  AssetTransferBody
> {
  constructor(dependencies: AssetTransferReviewDependencies) {
    super(dependencies, transferPrincipal, {
      tooManyPending:
        "Check pending transfers before preparing another payment.",
      unsupportedFields: "Payment confirmation contains unsupported fields.",
      missing: "Review this payment again before sending.",
      contextChanged:
        "The wallet or network changed. Review this payment again.",
      expired: "Review timed out. Review this payment again.",
      cancelled: "Payment review was cancelled.",
      finalityMismatch:
        "Finality evidence does not match the submitted payment.",
      payer: PAYER_MESSAGE,
    });
  }
}
