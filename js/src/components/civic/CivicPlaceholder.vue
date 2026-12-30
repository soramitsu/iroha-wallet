<template>
  <div v-if="loading" class="civic-placeholder" role="status">
    <span class="sr-only">{{ t("Loading…") }}</span>
    <span v-for="row in rows" :key="row" class="civic-skeleton card"></span>
  </div>
  <p v-else class="civic-placeholder-note">
    {{ t("This part is not here because it could not be loaded.") }}
  </p>
</template>

<script setup lang="ts">
import { useCivicContext } from "@/composables/useCivicContext";

/** Holds the place of a list, so the page does not jump when it arrives. */
withDefaults(defineProps<{ loading: boolean; rows?: number }>(), { rows: 2 });
const { t } = useCivicContext();
</script>

<style scoped>
.civic-placeholder {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 340px), 1fr));
  gap: var(--space-4);
}

.civic-skeleton {
  min-height: 148px;
  opacity: 0.6;
  animation: civic-breathe 1.6s ease-in-out infinite alternate;
}

.civic-placeholder-note {
  margin: 0;
  color: var(--color-text-muted);
  font-size: 0.88rem;
}

@keyframes civic-breathe {
  to {
    opacity: 0.25;
  }
}

@media (prefers-reduced-motion: reduce) {
  .civic-skeleton {
    animation: none;
  }
}
</style>
