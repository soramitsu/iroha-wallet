<template>
  <span class="block-time">
    <span class="block-time-fact">{{ fact || blockLabel(height) }}</span>
    <span v-if="estimate" class="block-time-estimate">{{ estimate }}</span>
  </span>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useCivicContext } from "@/composables/useCivicContext";
import type { LedgerClock } from "@/types/parliament";

/**
 * The ledger counts blocks, not hours. The block is the fact; the time beside
 * it is only an estimate from the usual speed of the network.
 */
const props = defineProps<{
  height: string;
  clock: LedgerClock;
  /** A sentence that already names the block, for example "Closes at block 9". */
  fact?: string;
  /** A friendlier estimate than the date, for example "About 5 minutes left". */
  about?: string;
}>();
const { blockLabel, aboutHeight } = useCivicContext();
const estimate = computed(
  () => props.about || aboutHeight(props.height, props.clock),
);
</script>

<style scoped>
.block-time {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: baseline;
  column-gap: var(--space-2);
}

.block-time-fact {
  color: var(--color-text);
  font-variant-numeric: tabular-nums;
}

.block-time-estimate {
  color: var(--color-text-muted);
}
</style>
