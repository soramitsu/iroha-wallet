<template>
  <CivicActionDialog
    :open="open"
    :title="t('Start a protected sale')"
    :description="
      t(
        'You lock what you are selling. The buyer pays you directly, and you release it when the money arrives.',
      )
    "
    :action="action"
    :confirm-label="t('Lock funds')"
    :blocked-reason="blockedReason"
    @close="$emit('close')"
  >
    <FieldGroup :for-id="`${id}-asset`" :label="t('What you are selling')">
      <select :id="`${id}-asset`" v-model="asset" data-testid="escrow-asset">
        <option v-for="item in assets" :key="item.id" :value="item.id">
          {{ item.label }}
        </option>
      </select>
    </FieldGroup>
    <FieldGroup
      :for-id="`${id}-amount`"
      :label="t('Amount')"
      :description="
        selected
          ? t('You have {balance}.', {
              balance: amount(selected.quantity, selected.id),
            })
          : ''
      "
      :error="touched ? problem : ''"
    >
      <template #default="{ describedby }">
        <input
          :id="`${id}-amount`"
          v-model.trim="quantity"
          type="text"
          inputmode="decimal"
          autocomplete="off"
          data-testid="escrow-amount"
          :aria-describedby="describedby"
          @blur="touched = true"
        />
      </template>
    </FieldGroup>
    <InlineAlert v-if="!assets.length" tone="neutral">
      <p>{{ t("This wallet has nothing to sell yet.") }}</p>
    </InlineAlert>
    <template #done="{ createdId }">
      <CaseCode v-if="createdId" :code="createdId" full />
    </template>
  </CivicActionDialog>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";
import CivicActionDialog from "@/components/civic/CivicActionDialog.vue";
import CaseCode from "@/components/courts/CaseCode.vue";
import { FieldGroup, InlineAlert } from "@/components/ui";
import { useCivicContext } from "@/composables/useCivicContext";
import type { CivicAction } from "@/types/parliament";
import {
  compareCanonicalQuantities,
  parseCanonicalQuantity,
} from "@/utils/quantity";

const props = defineProps<{
  open: boolean;
  /** Assets this wallet can lock. */
  assets: ReadonlyArray<{ id: string; label: string; quantity: string }>;
  blockedReason: string;
}>();
defineEmits<{ close: [] }>();

const { t, amount } = useCivicContext();
const id = `escrow-${useId().replace(/[^a-zA-Z0-9_-]/gu, "")}`;
const asset = ref("");
const quantity = ref("");
const touched = ref(false);
const selected = computed(
  () => props.assets.find((item) => item.id === asset.value) ?? null,
);
const problem = computed(() => {
  if (!selected.value) return t("Choose what to sell.");
  try {
    const wanted = parseCanonicalQuantity(quantity.value);
    if (wanted.mantissa <= 0n) return t("Enter an amount above zero.");
    return compareCanonicalQuantities(
      wanted,
      parseCanonicalQuantity(selected.value.quantity),
    ) > 0
      ? t("This is more than your balance.")
      : "";
  } catch {
    return t("Enter an amount such as 150 or 150.5.");
  }
});
const action = computed<CivicAction | null>(() =>
  problem.value
    ? null
    : {
        kind: "escrow_open",
        assetDefinitionId: asset.value,
        amount: quantity.value,
      },
);

// The dialog can open before the signed holdings read finishes. Keep an
// explicit choice intact on refresh, even if its balance disappears.
watch(
  () => props.assets,
  (assets) => {
    if (props.open && !asset.value) asset.value = assets[0]?.id ?? "";
  },
);
watch(
  () => props.open,
  (open) => {
    if (!open) return;
    asset.value = props.assets[0]?.id ?? "";
    quantity.value = "";
    touched.value = false;
  },
  { immediate: true },
);
</script>
