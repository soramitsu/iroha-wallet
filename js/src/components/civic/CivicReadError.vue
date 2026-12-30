<template>
  <InlineAlert v-if="problem" tone="danger">
    <p>{{ problem.error }}</p>
    <details v-if="problem.detail" class="read-error-detail">
      <summary>{{ t("Technical details") }}</summary>
      <p class="mono">{{ problem.detail }}</p>
    </details>
    <template #action>
      <AppButton
        v-if="session.hasAccount"
        size="sm"
        variant="secondary"
        @click="$emit('retry')"
      >
        {{ t("Try again") }}
      </AppButton>
      <AppButton v-else size="sm" variant="secondary" to="/setup">
        {{ t("Set up a wallet") }}
      </AppButton>
    </template>
  </InlineAlert>
</template>

<script setup lang="ts">
import { computed, type Ref } from "vue";
import { AppButton, InlineAlert } from "@/components/ui";
import { useCivicContext } from "@/composables/useCivicContext";

/** One alert for a page, however many of its reads failed for one reason. */
const props = defineProps<{
  resources: ReadonlyArray<{ error: Ref<string>; errorDetail: Ref<string> }>;
}>();
defineEmits<{ retry: [] }>();

const { t, session } = useCivicContext();
const problem = computed(() => {
  if (!session.hasAccount) {
    return { error: t("Create or restore a wallet first."), detail: "" };
  }
  const failed = props.resources.find((resource) => resource.error.value);
  return failed
    ? { error: failed.error.value, detail: failed.errorDetail.value }
    : null;
});
</script>

<style scoped>
.read-error-detail {
  margin-block-start: var(--space-2);
  color: var(--color-text-muted);
  font-size: 0.82rem;
}

.read-error-detail summary {
  cursor: pointer;
}

.read-error-detail p {
  margin: var(--space-2) 0 0;
  overflow-wrap: anywhere;
}
</style>
