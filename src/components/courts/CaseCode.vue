<template>
  <div class="case-code">
    <code dir="ltr" :title="code">{{ full ? code : shortId(code) }}</code>
    <AppButton
      size="sm"
      variant="secondary"
      :aria-label="copied ? t('Copied') : t('Copy case code')"
      data-testid="copy-case-code"
      @click="copy"
    >
      {{ copied ? t("Copied") : t("Copy") }}
    </AppButton>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref } from "vue";
import { AppButton } from "@/components/ui";
import { useCivicContext } from "@/composables/useCivicContext";
import { copyTextToClipboard } from "@/services/iroha";

const props = withDefaults(defineProps<{ code: string; full?: boolean }>(), {
  full: false,
});
const { t, shortId } = useCivicContext();
const copied = ref(false);
let timer: ReturnType<typeof setTimeout> | undefined;

const copy = async () => {
  await copyTextToClipboard(props.code);
  copied.value = true;
  clearTimeout(timer);
  timer = setTimeout(() => (copied.value = false), 2_000);
};
onBeforeUnmount(() => clearTimeout(timer));
</script>

<style scoped>
.case-code {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.case-code code {
  min-width: 0;
  overflow-wrap: anywhere;
  font-size: 0.8rem;
}
</style>
