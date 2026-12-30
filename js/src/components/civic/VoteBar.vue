<template>
  <div class="vote-bar">
    <div class="vote-bar-track" aria-hidden="true">
      <span
        v-for="part in parts"
        :key="part.name"
        :class="`vote-bar-${part.name}`"
        :style="{ inlineSize: `${part.share / 100}%` }"
      />
    </div>
    <dl class="vote-bar-legend">
      <div class="vote-bar-key aye">
        <dt>{{ t("Aye") }}</dt>
        <dd>{{ percent(summary.ayeShare) }}</dd>
      </div>
      <div class="vote-bar-key nay">
        <dt>{{ t("Nay") }}</dt>
        <dd>{{ percent(summary.nayShare) }}</dd>
      </div>
      <div class="vote-bar-key abstain">
        <dt>{{ t("Abstain") }}</dt>
        <dd>{{ percent(summary.abstainShare) }}</dd>
      </div>
    </dl>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useCivicContext } from "@/composables/useCivicContext";
import type { TallySummary } from "@/utils/convictionVoting";

const props = defineProps<{ summary: TallySummary }>();
const { t, percent } = useCivicContext();
/** Empty parts are left out, so a unanimous vote fills the bar. */
const parts = computed(() =>
  [
    { name: "aye", share: props.summary.ayeShare },
    { name: "nay", share: props.summary.nayShare },
    { name: "abstain", share: props.summary.abstainShare },
  ].filter((part) => part.share > 0),
);
</script>

<style scoped>
.vote-bar {
  display: grid;
  gap: var(--space-3);
}

.vote-bar-track {
  height: 10px;
  display: flex;
  gap: 2px;
  overflow: hidden;
  border-radius: var(--radius-round);
  background: var(--color-surface-inset);
  box-shadow: var(--shadow-inset);
}

.vote-bar-track > span {
  min-width: 0;
  transition: inline-size 360ms var(--ease-standard);
}

.vote-bar-aye {
  background: var(--color-success);
}

.vote-bar-nay {
  background: var(--color-danger);
}

.vote-bar-abstain {
  background: var(--color-text-muted);
}

.vote-bar-legend {
  margin: 0;
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-5);
  font-size: 0.82rem;
}

.vote-bar-key {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
}

.vote-bar-key::before {
  content: "";
  width: 9px;
  height: 9px;
  border-radius: 3px;
}

.vote-bar-key.aye::before {
  background: var(--color-success);
}

.vote-bar-key.nay::before {
  background: var(--color-danger);
}

.vote-bar-key.abstain::before {
  background: var(--color-text-muted);
}

.vote-bar-key dt {
  color: var(--color-text-muted);
}

.vote-bar-key dd {
  margin: 0;
  color: var(--color-text-strong);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

@media (prefers-reduced-motion: reduce) {
  .vote-bar-track > span {
    transition: none;
  }
}
</style>
