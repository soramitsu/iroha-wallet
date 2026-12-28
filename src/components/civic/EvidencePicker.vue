<template>
  <div class="evidence">
    <p class="evidence-label">{{ label }}</p>
    <p class="evidence-hint">
      {{
        t(
          "Files stay on this device. Only a fingerprint of each file goes on the ledger, so keep the originals.",
        )
      }}
    </p>
    <ul v-if="modelValue.length" class="evidence-files">
      <li v-for="file in modelValue" :key="file.hash">
        <span class="evidence-name" dir="auto" :title="file.name">{{
          file.name
        }}</span>
        <span class="evidence-hash mono">{{ shortId(file.hash) }}</span>
        <button
          type="button"
          class="evidence-remove"
          :aria-label="t('Remove {name}', { name: file.name })"
          @click="remove(file.hash)"
        >
          <span aria-hidden="true">×</span>
        </button>
      </li>
    </ul>
    <p v-if="error" class="evidence-error" role="alert">{{ error }}</p>
    <div>
      <AppButton
        variant="secondary"
        size="sm"
        :loading="hashing"
        :disabled="hashing || modelValue.length >= limit"
        @click="input?.click()"
      >
        {{ limit === 1 ? t("Choose file") : t("Add files") }}
      </AppButton>
      <input
        ref="input"
        type="file"
        class="sr-only"
        tabindex="-1"
        :multiple="limit > 1"
        :aria-label="label"
        data-testid="evidence-input"
        @change="add"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { AppButton } from "@/components/ui";
import { useCivicContext } from "@/composables/useCivicContext";
import {
  hashEvidenceFile,
  MAX_EVIDENCE_FILE_BYTES,
  MAX_EVIDENCE_FILES,
  type EvidenceFile,
} from "@/utils/evidenceFiles";

const props = withDefaults(
  defineProps<{
    modelValue: readonly EvidenceFile[];
    label: string;
    limit?: number;
  }>(),
  { limit: MAX_EVIDENCE_FILES },
);
const emit = defineEmits<{ "update:modelValue": [files: EvidenceFile[]] }>();

const { t, shortId } = useCivicContext();
const input = ref<HTMLInputElement | null>(null);
const hashing = ref(false);
const error = ref("");

const add = async (event: Event) => {
  const target = event.target as HTMLInputElement;
  const selected = Array.from(target.files ?? []);
  // The same file can be chosen again only after the input is cleared.
  target.value = "";
  if (!selected.length || hashing.value) return;
  error.value = "";
  hashing.value = true;
  const files = props.limit === 1 ? [] : [...props.modelValue];
  try {
    for (const file of selected) {
      if (files.length >= props.limit) break;
      const hashed = await hashEvidenceFile(file);
      if (!files.some((existing) => existing.hash === hashed.hash)) {
        files.push(hashed);
      }
    }
  } catch (cause) {
    error.value =
      cause instanceof RangeError
        ? t("Choose files smaller than {size} MB.", {
            size: MAX_EVIDENCE_FILE_BYTES / 1024 / 1024,
          })
        : t("This file could not be read. Try choosing it again.");
  } finally {
    hashing.value = false;
    emit("update:modelValue", files);
  }
};
const remove = (hash: string) =>
  emit(
    "update:modelValue",
    props.modelValue.filter((file) => file.hash !== hash),
  );
</script>

<style scoped>
.evidence {
  display: grid;
  gap: var(--space-2);
}

.evidence p {
  margin: 0;
}

.evidence-label {
  font-size: 0.82rem;
  font-weight: 650;
}

.evidence-hint {
  color: var(--color-text-muted);
  font-size: 0.78rem;
}

.evidence-error {
  color: var(--color-danger);
  font-size: 0.78rem;
}

.evidence-files {
  margin: 0;
  padding: 0;
  display: grid;
  gap: var(--space-1);
  list-style: none;
}

.evidence-files li {
  padding: var(--space-2) var(--space-3);
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto;
  align-items: center;
  gap: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-control);
  background: var(--color-surface-soft);
}

.evidence-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.evidence-hash {
  color: var(--color-text-muted);
  font-size: 0.72rem;
}

.evidence-remove {
  width: 32px;
  min-height: 32px;
  padding: 0;
  border: 0;
  border-radius: var(--radius-control);
  color: var(--color-text-muted);
  background: transparent;
  box-shadow: none;
  font-size: 1.1rem;
}

.evidence-remove:hover {
  color: var(--color-danger);
  background: var(--color-danger-soft);
}
</style>
