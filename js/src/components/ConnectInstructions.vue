<template>
  <div class="connect-instructions">
    <InlineAlert
      v-for="(warning, index) in review.warnings"
      :key="index"
      tone="warning"
      :title="t('Warning')"
      ><bdi>{{ warning }}</bdi></InlineAlert
    >
    <section
      v-for="(instruction, index) in instructions"
      :key="index"
      :data-instruction="instruction.kind"
    >
      <h3>
        <bdi>{{ instruction.heading }}</bdi>
      </h3>
      <p v-if="instruction.settlement" class="helper">
        {{ instruction.settlement }}
      </p>
      <dl>
        <div
          v-for="(field, position) in instruction.fields"
          :key="position"
          class="kv"
          :data-field="field.label"
        >
          <dt class="kv-label">
            {{ field.label }}<span v-if="!instruction.settlement">: </span>
          </dt>
          <dd class="kv-value" :class="{ mono: field.monospace }">
            <bdi>{{ field.value }}</bdi>
          </dd>
        </div>
      </dl>
      <p v-if="instruction.json" class="mono">{{ instruction.json }}</p>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useAppI18n } from "@/composables/useAppI18n";
import { InlineAlert } from "@/components/ui";
import type { ConnectTransactionReview } from "@/types/connectTransactionReview";
import { connectInstructionDetails } from "@/utils/connectTransactionReview";

const { t } = useAppI18n();
const props = defineProps<{
  review: Pick<ConnectTransactionReview, "instructions" | "warnings">;
}>();
const instructions = computed(() =>
  props.review.instructions.map(connectInstructionDetails),
);
</script>

<style scoped>
.connect-instructions {
  display: grid;
  min-width: 0;
  gap: var(--space-4);
  overflow-wrap: anywhere;
}
section {
  min-width: 0;
  border-bottom: 1px solid var(--color-border-strong);
  padding-block: var(--space-2);
}
h3,
dl,
p {
  margin: 0;
}
h3 {
  font-size: 1.06rem;
}
.kv {
  grid-template-columns: minmax(0, 1fr) minmax(0, 2fr);
  align-items: baseline;
  gap: var(--space-3);
}
.kv-label {
  text-transform: none;
  font-size: 0.84rem;
  letter-spacing: normal;
}
.kv-value,
.mono {
  margin: 0;
  white-space: pre-wrap;
  font-size: 0.88rem;
  font-weight: 500;
}
[data-instruction="repo"]
  :is([data-field="cash"], [data-field="collateral"])
  .kv-value,
[data-instruction="bond"]
  :is([data-field="amount"], [data-field="maturity date"])
  .kv-value,
[data-instruction="escrow"] [data-field$=" to"] .kv-value,
[data-instruction="transfer"] [data-field="to"] .kv-value,
[data-instruction="grant_permission"] [data-field="to"] .kv-value {
  font-weight: 700;
}
[data-instruction="escrow"] [data-field$=" amount"] .kv-value,
[data-field="quantity"] .kv-value,
[data-instruction="game_settlement"] [data-field="Winning slots"] .kv-value {
  font-size: 1.25rem;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}
[data-instruction="grant_permission"] {
  border-inline-start: 3px solid var(--color-warning);
  padding-inline-start: var(--space-3);
}
[data-instruction="burn"] h3,
[data-instruction="bond"]
  :is([data-field="warning"], [data-field="effect"])
  .kv-value,
[data-instruction="grant_permission"]
  :is(h3, [data-field="permission"] .kv-value) {
  color: var(--color-warning);
  font-weight: 700;
}
[data-instruction="settlement_atomic"] [data-field^="movement "],
[data-instruction="bond"] [data-field^="cash flow #"],
[data-instruction="game_settlement"] .kv:has(.mono),
[data-field="payload"] {
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-1);
}
@media (max-width: 540px) {
  .kv {
    grid-template-columns: minmax(0, 1fr);
    gap: var(--space-1);
  }
}
</style>
