import type {
  CancelTransactionReviewInput,
  ConfirmTransactionReviewInput,
  PendingTransactionReview,
  TransactionReview,
  TransactionReviewAmount,
  TransactionReviewConfirmation,
  TransactionReviewContext,
} from "./transactionReview";

export type AssetTransferContext = TransactionReviewContext;
export type AssetTransferAmount = TransactionReviewAmount;

export interface PrepareAssetTransferInput extends AssetTransferContext {
  assetDefinitionId: string;
  destinationAccountId: string;
  quantity: string;
  memo?: string;
}

type AssetTransferBody = {
  transfer: {
    destinationAccountId: string;
    assetDefinitionId: string;
    quantity: string;
    memo: string | null;
  };
};

export type PreparedAssetTransfer = TransactionReview<AssetTransferBody>;
export type ConfirmAssetTransferInput = ConfirmTransactionReviewInput;
export type AssetTransferConfirmation =
  TransactionReviewConfirmation<AssetTransferBody>;
export type CancelAssetTransferInput = CancelTransactionReviewInput;
export type PendingAssetTransfer = PendingTransactionReview<AssetTransferBody>;
