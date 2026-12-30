<template>
  <div class="wallet-layout">
    <RouteHeaderAction
      ><AppButton variant="secondary" :loading="loading" @click="refresh">{{
        t("Refresh")
      }}</AppButton></RouteHeaderAction
    >
    <section class="wallet-summary">
      <DawnStage>
        <header class="wallet-stage">
          <p class="wallet-stage-label">{{ t("Available balance") }}</p>
          <div class="wallet-balance">
            <h2 data-testid="wallet-primary-balance">
              <span
                v-for="(part, index) in primaryQuantityParts"
                :key="index"
                :class="{ 'wallet-balance-fraction': index === 1 }"
                ><span
                  v-for="(run, at) in part.split(/(\P{Nd}+)/u)"
                  :key="at"
                  :class="{ 'wallet-balance-mark': at % 2 === 1 }"
                  >{{ run }}</span
                ></span
              >
            </h2>
            <p class="wallet-balance-unit" :title="primaryAsset?.asset">
              <KamonCrest
                v-if="primaryAsset"
                :id="extractAssetDefinitionId(primaryAsset.asset)"
                size="sm"
              />
              {{ primaryLabel }}
            </p>
          </div>
          <div class="wallet-quick-actions">
            <AppButton :to="sendDestination" :disabled="!canSend" size="lg"
              ><template #icon><AppIcon name="send" /></template
              >{{ t("Send") }}</AppButton
            >
            <AppButton to="/receive" variant="secondary" size="lg"
              ><template #icon><AppIcon name="receive" /></template
              >{{ t("Receive") }}</AppButton
            >
          </div>
        </header>
      </DawnStage>
      <div
        v-if="nextStep"
        class="wallet-next"
        data-testid="wallet-next"
        aria-live="polite"
      >
        <div>
          <p class="section-label">{{ t("Your next step") }}</p>
          <strong>{{ nextStep.title }}</strong>
          <p v-if="nextStep.detail" class="helper">{{ nextStep.detail }}</p>
        </div>
        <AppButton :key="nextStep.to" :to="nextStep.to">{{
          nextStep.label
        }}</AppButton>
      </div>
      <InlineAlert v-if="error" tone="danger" :title="t('Balances unavailable')"
        ><p>{{ error }}</p></InlineAlert
      >
      <p
        v-if="state === 'loading'"
        data-testid="wallet-assets-loading"
        role="status"
      >
        {{ t("Refreshing…") }}
      </p>
      <section
        v-if="assets.length"
        class="wallet-assets"
        :aria-label="t('Assets')"
      >
        <h3>{{ t("Assets") }}</h3>
        <ul class="wallet-asset-list">
          <li v-for="asset in visibleAssets" :key="holdingIdentity(asset)">
            <KamonCrest :id="extractAssetDefinitionId(asset.asset)" />
            <button
              class="wallet-asset-name"
              :aria-label="`${t('Copy asset ID')}: ${asset.asset}`"
              :title="asset.asset"
              @click="copyAsset(asset.asset)"
            >
              <strong>{{ formatAssetDisplayLabel(asset.asset) }}</strong>
              <span v-if="asset.scope !== 'global'">{{ asset.scope }}</span>
              <span
                v-if="
                  formatAssetDisplayLabel(asset.asset) !==
                  compactIdentifier(extractAssetDefinitionId(asset.asset))
                "
                >{{
                  compactIdentifier(extractAssetDefinitionId(asset.asset))
                }}</span
              >
            </button>
            <strong class="wallet-asset-quantity">{{
              formatDisplayQuantity(asset.quantity, localeStore.current)
            }}</strong>
            <AppButton
              :to="assetSendDestination(asset.asset)"
              :disabled="
                asset.scope !== 'global' || !hasBalance(asset.quantity)
              "
              variant="ghost"
              >{{ t("Send") }}</AppButton
            >
          </li>
        </ul>
        <AppButton
          v-if="visibleAssets.length < totalAssets"
          variant="secondary"
          :loading="loading"
          @click="visibleAssetCount += 50"
          >{{ t("Load more assets") }}</AppButton
        >
        <p v-if="copyMessage" role="status" class="helper">{{ copyMessage }}</p>
      </section>
      <TechnicalDisclosure :summary="t('Wallet details')">
        <p class="helper">{{ t("Account ID") }}</p>
        <p class="mono wallet-account-id">{{ session.activeAccountId }}</p>
        <AppButton
          variant="ghost"
          @click="copyAsset(session.activeAccountId || '')"
          >{{ t("Copy address") }}</AppButton
        >
      </TechnicalDisclosure>
    </section>
    <WalletActivity compact :refresh-key="refreshKey" />
  </div>
</template>
<script setup lang="ts">
import { useWalletNextStep } from "@/composables/useWalletNextStep";
import { holdingIdentity, readWalletHoldings } from "@/utils/walletHoldings";
import { computed, onBeforeUnmount, ref, watch } from "vue";
import {
  AppButton,
  InlineAlert,
  RouteHeaderAction,
  TechnicalDisclosure,
} from "@/components/ui";
import AppIcon from "@/components/AppIcon.vue";
import DawnStage from "@/components/DawnStage.vue";
import KamonCrest from "@/components/KamonCrest.vue";
import WalletActivity from "@/components/WalletActivity.vue";
import { useAppI18n } from "@/composables/useAppI18n";
import { fetchAccountAssets } from "@/services/iroha";
import { useSessionStore } from "@/stores/session";
import type { AccountAssetItem } from "@/types/iroha";
import {
  compactIdentifier,
  extractAssetDefinitionId,
  formatAssetDisplayLabel,
  resolveWalletAsset,
} from "@/utils/assetId";
import {
  formatDisplayQuantity,
  parseCanonicalQuantity,
} from "@/utils/quantity";
import { toUserFacingErrorMessage } from "@/utils/errorMessage";
const session = useSessionStore();
const { localeStore, t } = useAppI18n();
const assets = ref<AccountAssetItem[]>([]);
const totalAssets = ref(0);
const state = ref<"unknown" | "loading" | "ready" | "error">("unknown");
const loading = ref(false);
const error = ref("");
const copyMessage = ref("");
const refreshKey = ref(0);
let generation = 0;
const visibleAssetCount = ref(50);
const visibleAssets = computed(() =>
  assets.value.slice(0, visibleAssetCount.value),
);
const primaryAsset = computed(() =>
  resolveWalletAsset(assets.value, session.connection.assetDefinitionId),
);
const primaryLabel = computed(() =>
  state.value === "loading"
    ? t("Loading…")
    : state.value === "error"
      ? t("Unavailable")
      : primaryAsset.value
        ? formatAssetDisplayLabel(primaryAsset.value.asset)
        : t("No holding"),
);
const primaryQuantity = computed(() => {
  if (state.value === "loading") return t("—");
  if (state.value === "error") return t("Unavailable");
  return primaryAsset.value
    ? formatDisplayQuantity(primaryAsset.value.quantity, localeStore.current)
    : t("—");
});
/** The whole part and the rest, so the decimals can sit back a little. */
const primaryQuantityParts = computed(() => {
  const text = primaryQuantity.value;
  const match = /^(\P{Nd}*\p{Nd}.*)([.,٫]\p{Nd}+)$/u.exec(text);
  return match && primaryAsset.value ? [match[1], match[2]] : [text, ""];
});
const hasBalance = (quantity: string) => {
  try {
    return parseCanonicalQuantity(quantity).mantissa > 0n;
  } catch {
    return false;
  }
};
const nextStep = useWalletNextStep(
  refreshKey,
  computed(() => state.value === "ready" && !assets.value.length),
);
const canSend = computed(() =>
  Boolean(
    primaryAsset.value &&
      state.value === "ready" &&
      hasBalance(primaryAsset.value.quantity),
  ),
);
const assetSendDestination = (assetId: string) =>
  `/send?asset=${encodeURIComponent(extractAssetDefinitionId(assetId))}`;
const sendDestination = computed(() =>
  primaryAsset.value ? assetSendDestination(primaryAsset.value.asset) : "/send",
);
const loadAssets = async () => {
  const request = ++generation;
  error.value = "";
  loading.value = true;
  assets.value = [];
  totalAssets.value = 0;
  visibleAssetCount.value = 50;
  state.value = "loading";
  if (!session.hasAccount) {
    loading.value = false;
    state.value = "unknown";
    return;
  }
  try {
    const response = await readWalletHoldings(
      (page) =>
        fetchAccountAssets({
          toriiUrl: session.connection.toriiUrl,
          networkId: session.connection.networkId,
          accountId: session.activeAccountId || "",
          networkPrefix: session.connection.networkPrefix,
          ...page,
        }),
      () => request === generation,
    );
    if (request !== generation) return;
    assets.value = response;
    totalAssets.value = response.length;
    state.value = "ready";
    if (assets.value.length && session.activeAccount?.localOnly)
      session.updateActiveAccount({ localOnly: false });
  } catch (cause) {
    if (request !== generation) return;
    state.value = "error";
    error.value = t(
      toUserFacingErrorMessage(cause, t("Unable to load wallet balances.")),
    );
  } finally {
    if (request === generation) loading.value = false;
  }
};
const refresh = () => {
  refreshKey.value++;
  void loadAssets();
};
const copyAsset = async (text: string) => {
  try {
    await window.iroha.copyTextToClipboard({ text });
    copyMessage.value = t("Copied.");
  } catch {
    copyMessage.value = t("Copy failed. Try again.");
  }
};
watch(
  () =>
    JSON.stringify([
      session.connection,
      session.activeAccountId,
      session.hasAccount,
    ]),
  () => {
    copyMessage.value = "";
    void loadAssets();
  },
  { immediate: true },
);
onBeforeUnmount(() => {
  generation++;
});
</script>
<style scoped>
.wallet-layout {
  display: grid;
  gap: 32px;
  max-width: 1120px;
  margin-inline: auto;
}
.wallet-summary {
  display: grid;
  gap: 24px;
}
.wallet-stage {
  min-height: 300px;
  padding: 28px 30px 84px;
  display: grid;
  align-content: start;
  gap: 10px;
}
.wallet-stage p {
  margin: 0;
}
.wallet-stage-label {
  color: var(--color-text-muted);
  font-size: 0.86rem;
  font-weight: 600;
}
.wallet-balance {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px 14px;
}
.wallet-balance h2 {
  min-width: 0;
  margin: 0;
  color: var(--color-text-strong);
  font-size: clamp(2.3rem, 6.2cqi, 3.7rem);
  font-weight: 800;
  line-height: 1.1;
  letter-spacing: -0.03em;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}
/* Large digits stand close together, but the marks between them need room. */
.wallet-balance-mark {
  margin-left: 0.03em;
  letter-spacing: 0;
}
.wallet-balance-fraction {
  color: var(--color-text-muted);
  font-weight: 600;
}
.wallet-balance-unit {
  display: inline-flex;
  align-items: center;
  align-self: center;
  gap: 8px;
  color: var(--color-text-strong);
  font-weight: 700;
}
.wallet-quick-actions {
  margin-top: 14px;
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.wallet-quick-actions .ui-button {
  min-width: 148px;
}
.wallet-assets h3 {
  margin: 0 0 12px;
}
.wallet-asset-list {
  list-style: none;
  padding: 0;
  margin: 0 0 12px;
}
.wallet-asset-list li {
  display: grid;
  grid-template-columns: auto minmax(130px, 1fr) minmax(0, 2fr) auto;
  gap: 14px;
  align-items: center;
  min-height: 76px;
  border-bottom: 1px solid var(--color-border);
}
.wallet-asset-list li:last-child {
  border-bottom: 0;
}
.wallet-asset-name {
  display: grid;
  justify-content: start;
  justify-items: start;
  gap: 4px;
  min-width: 0;
  min-height: 52px;
  padding: 4px 0;
  border: 0;
  background: transparent;
  color: var(--color-text);
  text-align: start;
  box-shadow: none;
}
.wallet-asset-name span {
  color: var(--color-text-muted);
  font-size: 0.75rem;
}
.wallet-asset-quantity {
  color: var(--color-text-strong);
  font-size: 1.05rem;
  text-align: end;
  overflow-wrap: anywhere;
  font-variant-numeric: tabular-nums;
}
.wallet-account-id {
  overflow-wrap: anywhere;
}
.wallet-next {
  display: flex;
  gap: var(--space-3);
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  padding: var(--space-4) var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-panel);
  background: var(--color-surface-raised);
  overflow-wrap: anywhere;
}
.wallet-next p {
  margin: 0;
}
.wallet-next strong {
  display: block;
  margin-block: var(--space-1);
}
@container (max-width: 580px) {
  /* The buttons rest on the waves, so the sun shows between them and the balance. */
  .wallet-stage {
    min-height: 330px;
    padding: 22px 20px 20px;
    grid-template-rows: auto auto 1fr;
  }
  .wallet-quick-actions {
    align-self: end;
  }
  .wallet-quick-actions .ui-button {
    min-width: 0;
    flex: 1 1 130px;
    padding-inline: var(--space-3);
    white-space: nowrap;
  }
  .wallet-asset-list li {
    grid-template-columns: auto minmax(0, 1fr) auto;
    gap: 4px 12px;
    padding-block: 12px;
  }
  .wallet-asset-list li > .ui-button {
    grid-column: 2 / -1;
    justify-self: start;
    padding-inline-start: 0;
  }
}
</style>
