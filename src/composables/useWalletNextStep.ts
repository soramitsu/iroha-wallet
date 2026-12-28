import { computed, shallowRef, watch, type Ref } from "vue";
import { useCivicContext } from "@/composables/useCivicContext";
import { useNextDuty } from "@/composables/useParliamentNextStep";
import {
  getNexusLifecycle,
  getNexusPublicLaneRewards,
  getPendingAssetTransfer,
  listParliamentAttempts,
} from "@/services/iroha";
import type { PreparedAssetTransfer } from "@/types/assetTransfer";
import type { ParliamentAttemptsPage } from "@/types/parliament";
import { readCivicPages } from "@/utils/civicPages";
import {
  collectDataspaceOptions,
  hasClaimableRewards,
  sumXor,
} from "@/utils/staking";
import { SORA_XOR_ASSET_DEFINITION_ID } from "@/utils/assetId";

export const useWalletNextStep = (
  refresh: Ref<number>,
  needsFunds: Ref<boolean>,
) => {
  const { t, amount, session, reviewContext, endpoint, canRead } =
    useCivicContext();
  const nextDuty = useNextDuty();
  const payment = shallowRef<PreparedAssetTransfer["transfer"] | null>(null);
  const duties = shallowRef<Pick<
    ParliamentAttemptsPage,
    "clock" | "attempts"
  > | null>(null);
  const rewards = shallowRef("");
  const verified = computed(() => {
    const inspection = endpoint.inspection;
    const context = reviewContext.value;
    return inspection?.identityStatus === "matched" &&
      inspection.toriiUrl === context.toriiUrl &&
      inspection.observed?.networkId === context.networkId &&
      inspection.observed.networkPrefix === context.networkPrefix
      ? inspection.features
      : null;
  });

  watch(
    [reviewContext, canRead, refresh],
    async ([context, enabled], _, onCleanup) => {
      let active = true;
      onCleanup(() => {
        active = false;
      });
      payment.value = null;
      if (!enabled) return;
      // Recovery lives in preload and works independently of all network reads.
      try {
        const pending = await getPendingAssetTransfer({ ...context });
        if (active && pending) payment.value = pending.review.transfer;
      } catch {
        // Send owns recovery failures and blocks new payments until it can check.
      }
    },
    { immediate: true },
  );

  watch(
    [reviewContext, canRead, verified, refresh],
    ([context, enabled, features], _, onCleanup) => {
      let active = true;
      onCleanup(() => {
        active = false;
      });
      duties.value = null;
      rewards.value = "";
      if (!enabled || !features) return;
      const { toriiUrl, networkId, networkPrefix, accountId } = context;
      // Optional hints can fail independently. Never infer a negative verdict.
      const readDuties = async () => {
        const page = await readCivicPages(
          async (cursor) => {
            if (!active) throw new Error("Wallet changed");
            return listParliamentAttempts({
              toriiUrl,
              networkId,
              networkPrefix,
              accountId,
              cursor,
            });
          },
          (result) => result.attempts,
        );
        if (active)
          duties.value = { clock: page.first.clock, attempts: page.rows };
      };
      const readRewards = async () => {
        const catalog = await getNexusLifecycle(toriiUrl);
        if (!active) return;
        const lanes = collectDataspaceOptions(catalog).flatMap(
          (group) => group.lanes,
        );
        // Match the lane Staking opens, preferring the global public lane.
        const lane = lanes.find((row) => row.laneId === 0) ?? lanes[0];
        if (!lane) return;
        const { items } = await getNexusPublicLaneRewards({
          toriiUrl,
          laneId: lane.laneId,
          account: accountId,
        });
        if (active && hasClaimableRewards(items)) {
          rewards.value = sumXor(
            items.filter((item) => item.claimable).map((item) => item.amount),
          );
        }
      };
      void Promise.allSettled([
        features.governanceWrites.supported && readDuties(),
        features.stakingWrites.supported && readRewards(),
      ]);
    },
    { immediate: true },
  );

  return computed(() => {
    const transfer = payment.value;
    if (transfer)
      return {
        title: t("Payment submitted"),
        detail: amount(transfer.quantity, transfer.assetDefinitionId),
        to: "/send",
        label: t("Check payment status"),
      };
    const duty =
      duties.value && nextDuty(duties.value.attempts, duties.value.clock);
    if (duty)
      return {
        title: duty.title,
        detail: duty.detail,
        to: `/governance?duty=${encodeURIComponent(duty.subject)}`,
        label: t("Open this duty"),
      };
    if (rewards.value)
      return {
        title: t("Claimable amount"),
        detail: amount(rewards.value, SORA_XOR_ASSET_DEFINITION_ID),
        to: "/staking#staking-rewards",
        label: t("Reward details"),
      };
    if (needsFunds.value || session.activeAccount?.localOnly)
      return {
        title: t("Receive funds"),
        detail: session.activeAccount?.localOnly
          ? t("Your account joins the network")
          : t("No assets yet. Receive funds to get started."),
        to: "/receive",
        label: t("Receive"),
      };
    return null;
  });
};
