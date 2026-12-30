<template>
  <div v-if="waiting || open">
    <InlineAlert
      v-if="waiting"
      tone="warning"
      :title="t('One action is waiting for confirmation')"
      data-testid="civic-pending-notice"
    >
      <p>
        {{
          t(
            "It was sent, but the network has not confirmed it yet. Checking again will not send it twice.",
          )
        }}
      </p>
      <template #action>
        <AppButton size="sm" variant="secondary" @click="check">
          {{ t("Check again") }}
        </AppButton>
      </template>
    </InlineAlert>
    <CivicActionDialog
      :open="open"
      :title="t('Waiting for confirmation')"
      :action="null"
      :confirm-label="t('Check again')"
      @close="open = false"
    />
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref, shallowRef, watch } from "vue";
import CivicActionDialog from "@/components/civic/CivicActionDialog.vue";
import { AppButton, InlineAlert } from "@/components/ui";
import { useCivicContext } from "@/composables/useCivicContext";
import { getPendingCivicAction } from "@/services/iroha";
import { useCivicActionStore } from "@/stores/civicAction";
import type { PendingCivicAction } from "@/types/parliament";

const { t, reviewContext, canRead } = useCivicContext();
const store = useCivicActionStore();
const waiting = shallowRef<PendingCivicAction | null>(null);
const open = ref(false);
let generation = 0;

/** A submitted transaction outlives its dialog and a page change. */
const look = async () => {
  const request = ++generation;
  waiting.value = null;
  if (!canRead.value || store.active) return;
  try {
    const pending = await getPendingCivicAction({ ...reviewContext.value });
    if (request === generation) waiting.value = pending;
  } catch {
    // The next visit asks again; nothing is lost.
  }
};
const check = async () => {
  if (!waiting.value || store.active) return;
  store.recover(waiting.value);
  open.value = true;
  await store.confirm(reviewContext.value);
};

watch(
  [() => JSON.stringify(reviewContext.value), canRead, () => store.active],
  () => void look(),
  { flush: "sync" },
);
onMounted(() => void look());
</script>
