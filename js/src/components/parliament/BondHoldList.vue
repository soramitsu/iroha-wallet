<template>
  <ul class="bond-holds">
    <li v-for="hold in holds" :key="hold.key">
      <strong>{{ hold.title }}</strong>
      <span>{{ hold.until }}</span>
      <button
        v-if="hold.referendumId"
        type="button"
        data-testid="bond-hold-show"
        :aria-label="`${t('Show this vote')}: ${hold.title}`"
        @click="$emit('show', hold.referendumId)"
      >
        {{ t("Show this vote") }}
      </button>
    </li>
  </ul>
</template>

<script lang="ts">
export interface BondHoldItem {
  key: string;
  title: string;
  /** When this one lets go of the bond. */
  until: string;
  /** The vote the page can show, or "" when there is none. */
  referendumId: string;
}
</script>

<script setup lang="ts">
import { useCivicContext } from "@/composables/useCivicContext";

defineProps<{ holds: readonly BondHoldItem[] }>();
defineEmits<{ show: [referendumId: string] }>();
const { t } = useCivicContext();
</script>

<style scoped>
.bond-holds {
  margin: 0;
  padding: 0;
  display: grid;
  gap: var(--space-2);
  list-style: none;
}

.bond-holds li {
  padding-inline-start: var(--space-3);
  display: grid;
  justify-items: start;
  border-inline-start: 2px solid var(--color-border-strong);
  font-size: 0.85rem;
  overflow-wrap: anywhere;
}

.bond-holds strong {
  color: var(--color-text);
}

.bond-holds span {
  color: var(--color-text-muted);
  font-size: 0.8rem;
}

.bond-holds button {
  padding: var(--space-1) 0;
  border: 0;
  color: var(--color-text);
  background: none;
  font: inherit;
  font-size: 0.8rem;
  font-weight: 650;
  text-decoration: underline;
  text-underline-offset: 3px;
  cursor: pointer;
}
</style>
