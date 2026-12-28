import { useCivicResource } from "@/composables/useCivicResource";
import { useCivicContext } from "@/composables/useCivicContext";
import { fetchAccountAssets } from "@/services/iroha";
import { extractAssetDefinitionId } from "@/utils/assetId";
import { readWalletHoldings } from "@/utils/walletHoldings";

/** What this wallet can spend, by asset definition. */
export const useCivicBalance = () => {
  const { t } = useCivicContext();
  const holdings = useCivicResource(
    (context) =>
      readWalletHoldings((page) => fetchAccountAssets({ ...context, ...page })),
    { enabled: true, failure: () => t("Your balance could not be loaded.") },
  );
  /** Null until the balance is known; "0" when the wallet holds none. */
  const balanceOf = (assetDefinitionId: string): string | null => {
    if (!holdings.data.value) return null;
    return (
      holdings.data.value.find(
        (item) =>
          item.scope === "global" &&
          extractAssetDefinitionId(item.asset) === assetDefinitionId,
      )?.quantity ?? "0"
    );
  };
  return { ...holdings, balanceOf };
};
