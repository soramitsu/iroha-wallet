<template>
  <AppDialog
    open
    :title="t('Review')"
    :eyebrow="actionLabel"
    :close-label="t('Cancel')"
    :busy="busy"
    @close="$emit('cancel')"
  >
    <dl>
      <div>
        <dt>{{ t("Amount") }}</dt>
        <dd>
          {{ t("{amount} {asset}", { amount: review.amount, asset: "XOR" }) }}
        </dd>
      </div>
      <div>
        <dt>{{ t("Signer") }}</dt>
        <dd class="mono">{{ context.accountId }}</dd>
      </div>
      <div v-if="'validator' in action">
        <dt>{{ t("Validator") }}</dt>
        <dd class="mono">{{ action.validator }}</dd>
      </div>
      <div v-if="'peerId' in action">
        <dt>{{ t("Peer ID") }}</dt>
        <dd class="mono">{{ action.peerId }}</dd>
      </div>
      <div v-if="action.kind === 'registration' && action.endpoint">
        <dt>{{ t("Validator endpoint") }}</dt>
        <dd>{{ action.endpoint }}</dd>
      </div>
      <div v-if="action.kind === 'finalize_unbond'">
        <dt>{{ t("Unstake request") }}</dt>
        <dd class="mono">{{ action.requestId }}</dd>
      </div>
      <div v-if="'delegation' in action && action.delegation">
        <dt>{{ t("Commission") }}</dt>
        <dd>{{ action.delegation.commissionBps / 100 }}%</dd>
      </div>
      <div v-else-if="action.kind === 'registration'">
        <dt>{{ t("Commission") }}</dt>
        <dd>{{ t("Not accepting stake") }}</dd>
      </div>
      <div>
        <dt>{{ t("Lane") }}</dt>
        <dd>#{{ context.laneId }}</dd>
      </div>
      <div>
        <dt>{{ t("Network ID") }}</dt>
        <dd class="mono">{{ context.networkId }}</dd>
      </div>
      <div>
        <dt>{{ t("Expires at") }}</dt>
        <dd>{{ t("Block height") }} {{ review.validUntilHeight }}</dd>
      </div>
      <div v-if="!review.fees.length">
        <dt>{{ t("Maximum network fee") }}</dt>
        <dd>{{ t("{amount} {asset}", { amount: 0, asset: "XOR" }) }}</dd>
      </div>
      <div v-for="(fee, i) of review.fees" :key="i">
        <dt>
          {{ t("Maximum network fee") }} ({{
            fee.kind === "nexus" ? t("Network") : t("Execution")
          }})
        </dt>
        <dd>{{ fee.maximumAmount }} {{ asset(fee.assetDefinitionId) }}</dd>
      </div>
      <div v-for="debit of review.maximumDebits" :key="debit.assetDefinitionId">
        <dt>{{ t("Maximum total debit") }}</dt>
        <dd>{{ debit.maximumAmount }} {{ asset(debit.assetDefinitionId) }}</dd>
      </div>
    </dl>
    <p v-if="'amount' in action">
      {{
        t(
          "Unstaking is not available yet because the network has not published its unstaking rules.",
        )
      }}
    </p>
    <template #actions>
      <AppButton
        variant="secondary"
        :disabled="busy"
        @click="$emit('cancel')"
        >{{ t("Cancel") }}</AppButton
      >
      <AppButton
        data-testid="staking-confirm"
        :loading="busy"
        @click="$emit('confirm')"
        >{{ busy ? t("Submitting…") : actionLabel }}</AppButton
      >
    </template>
  </AppDialog>
</template>
<script setup lang="ts">
import type { StakingReview } from "@/types/staking";
import { AppButton, AppDialog } from "@/components/ui";
import { useAppI18n } from "@/composables/useAppI18n";
import { SORA_XOR_ASSET_DEFINITION_ID } from "@/utils/assetId";
const props = defineProps<{ review: StakingReview; busy: boolean }>();
defineEmits<{ cancel: []; confirm: [] }>();
const { t } = useAppI18n();
const { context, action } = props.review;
const actionLabel = {
  bond: t("Stake XOR"),
  registration: t("Join consensus"),
  finalize_unbond: t("Withdraw"),
  claim_rewards: t("Claim Rewards"),
}[action.kind];
const asset = (definition: string) =>
  definition === SORA_XOR_ASSET_DEFINITION_ID ? "XOR" : definition;
</script>
<style scoped>
dl {
  display: grid;
  gap: 10px;
  margin: 0;
}
dl > div {
  display: flex;
  justify-content: space-between;
  gap: 16px;
}
dt,
p {
  font-size: 0.85rem;
  color: var(--iroha-muted);
}
dd {
  max-width: 65%;
  text-align: end;
  margin: 0;
  overflow-wrap: anywhere;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
.mono {
  font:
    0.78rem ui-monospace,
    monospace;
  unicode-bidi: plaintext;
}
</style>
