import { computed } from "vue";
import { useAppI18n } from "@/composables/useAppI18n";
import { isRtlLocale } from "@/i18n/runtimeMessages";
import { useEndpointStore } from "@/stores/endpoint";
import { useSessionStore } from "@/stores/session";
import type { EndpointFeature } from "@/types/endpointInspection";
import type { CivicReadContext, LedgerClock } from "@/types/parliament";
import type { TransactionReviewContext } from "@/types/transactionReview";
import { getPublicAccountId } from "@/utils/accountId";
import { compactIdentifier, formatAssetDefinitionLabel } from "@/utils/assetId";
import {
  describeDuration,
  estimateHeightTimeMs,
} from "@/utils/convictionVoting";
import { formatDisplayQuantity } from "@/utils/quantity";

/** Hebrew, Arabic and the other scripts written from right to left. */
const RIGHT_TO_LEFT = /[\u0590-\u08ff\ufb1d-\ufdff\ufe70-\ufefc]/u;

/** Wallet, network and formatting shared by the Parliament and Courts pages. */
export const useCivicContext = () => {
  const session = useSessionStore();
  const endpoint = useEndpointStore();
  const { t, n, d, localeStore } = useAppI18n();

  const accountId = computed(() =>
    getPublicAccountId(session.activeAccount, session.connection.networkPrefix),
  );
  const readContext = computed<CivicReadContext>(() => ({
    toriiUrl: session.connection.toriiUrl,
    networkId: session.connection.networkId,
    networkPrefix: session.connection.networkPrefix,
    accountId: accountId.value,
  }));
  const reviewContext = computed<TransactionReviewContext>(() => ({
    ...readContext.value,
    chainId: session.connection.chainId,
  }));
  /** Civic reads are signed, so they need a saved wallet with a stored key. */
  const canRead = computed(
    () => Boolean(accountId.value) && session.hasAccount,
  );

  const supports = (feature: EndpointFeature) =>
    endpoint.inspection?.features[feature]?.supported === true;
  const canWrite = (feature: EndpointFeature) =>
    canRead.value && endpoint.writeAllowed && supports(feature);
  /** Why this network cannot take a signature now; empty when it can. */
  const networkNotice = computed(() => {
    if (endpoint.state === "checking" || endpoint.state === "idle") {
      return t("Checking the network…");
    }
    if (!endpoint.writeAllowed) {
      return (
        endpoint.diagnostic ||
        t("Writes are blocked until the endpoint identity is verified.")
      );
    }
    return "";
  });

  /** Why this wallet cannot sign for a feature now; empty when it can. */
  const blockedReason = (feature: EndpointFeature) => {
    if (!canRead.value) return t("Create or restore a wallet first.");
    if (networkNotice.value) return networkNotice.value;
    return supports(feature)
      ? ""
      : t("This network does not offer this feature yet.");
  };

  const amount = (quantity: string, assetDefinitionId: string) =>
    t("{amount} {asset}", {
      amount: formatDisplayQuantity(quantity, localeStore.current),
      asset: formatAssetDefinitionLabel(assetDefinitionId),
    });
  const count = (value: string | bigint) =>
    formatDisplayQuantity(String(value), localeStore.current);
  const percent = (basisPoints: number) =>
    n(basisPoints / 10_000, { style: "percent", maximumFractionDigits: 1 });
  const dateTime = (value: number) =>
    d(value, { dateStyle: "medium", timeStyle: "short" });
  const duration = (milliseconds: number) => {
    const { value, unit } = describeDuration(milliseconds);
    return n(value, { style: "unit", unit, unitDisplay: "long" });
  };
  const blocksDuration = (blocks: bigint, clock: LedgerClock) =>
    duration(Number(blocks * BigInt(clock.target_block_time_ms)));
  const blockLabel = (height: string) =>
    t("Block {height}", { height: count(height) });
  /** An estimated date for a block height, or the height itself if absurd. */
  const heightDate = (height: string, clock: LedgerClock) => {
    const time = estimateHeightTimeMs(height, clock);
    return time === null ? blockLabel(height) : dateTime(time);
  };
  /** The same date said as an estimate; empty when the block is all we know. */
  const aboutHeight = (height: string, clock: LedgerClock) =>
    estimateHeightTimeMs(height, clock) === null
      ? ""
      : t("About {date}", { date: heightDate(height, clock) });
  /** A ledger time in milliseconds, which arrives as a decimal string. */
  const ledgerTime = (milliseconds: string) =>
    d(Number(milliseconds), {
      month: "short",
      day: "numeric",
      hour: "numeric",
      minute: "2-digit",
    });
  const shortId = (value: string) => compactIdentifier(value);
  /**
   * A citizen's own words inside a translated sentence. Bidirectional marks
   * keep them in one piece when either side is written from right to left.
   */
  const quoted = (words: string) =>
    isRtlLocale(localeStore.current) || RIGHT_TO_LEFT.test(words)
      ? `\u2068${words}\u2069`
      : words;

  return {
    session,
    endpoint,
    t,
    accountId,
    readContext,
    reviewContext,
    canRead,
    supports,
    canWrite,
    networkNotice,
    blockedReason,
    amount,
    count,
    percent,
    dateTime,
    duration,
    blocksDuration,
    blockLabel,
    heightDate,
    aboutHeight,
    ledgerTime,
    shortId,
    quoted,
  };
};
