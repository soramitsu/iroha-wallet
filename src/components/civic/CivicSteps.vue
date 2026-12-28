<template>
  <div class="civic-steps-frame" :class="{ stacked }">
    <ol class="civic-steps" :aria-label="label">
      <li
        v-for="step in steps"
        :key="step.label"
        :class="step.state"
        :aria-current="step.state === 'now' ? 'step' : undefined"
      >
        <span class="civic-step-mark" aria-hidden="true"></span>
        <span class="civic-step-label">{{ step.label }}</span>
        <span v-if="step.detail" class="civic-step-detail">{{
          step.detail
        }}</span>
        <span v-if="step.state === 'done'" class="sr-only">{{
          t("Finished")
        }}</span>
      </li>
    </ol>
  </div>
</template>

<script setup lang="ts">
import { useCivicContext } from "@/composables/useCivicContext";

/** `stopped` is a step that ended without the result it was there for. */
export interface CivicStep {
  label: string;
  detail?: string;
  state: "done" | "now" | "later" | "stopped";
}

defineProps<{
  steps: readonly CivicStep[];
  label: string;
  /** Keep one step per row, whatever the width. */
  stacked?: boolean;
}>();
const { t } = useCivicContext();
</script>

<style scoped>
/* The same steps stand in a half-width card and in a full-width one, so their
   own width decides the direction, not the window. */
.civic-steps-frame {
  container-type: inline-size;
}

.civic-steps {
  margin: 0;
  padding: 0;
  display: grid;
  list-style: none;
}

.civic-steps li {
  --step: var(--color-border-strong);

  position: relative;
  min-width: 0;
  padding-block-end: var(--space-3);
  display: grid;
  grid-template-columns: 11px minmax(min-content, 1fr) minmax(0, auto);
  align-items: baseline;
  column-gap: var(--space-3);
  font-size: 0.85rem;
}

.civic-steps li:last-child {
  padding-block-end: 0;
}

/* The line runs from one mark to the next one. */
.civic-steps li:not(:last-child)::after {
  content: "";
  position: absolute;
  inset-block: 1.1em -0.3em;
  inset-inline-start: 5px;
  width: 1px;
  background: var(--step);
}

.civic-step-mark {
  width: 11px;
  height: 11px;
  align-self: start;
  margin-block-start: 0.3em;
  border: 1.5px solid var(--step);
  border-radius: 50%;
}

.civic-steps .done {
  --step: var(--color-success);
}

.civic-steps .now {
  --step: var(--color-accent);
}

.civic-steps .stopped {
  --step: var(--color-danger);
}

.civic-steps li.now:not(:last-child)::after {
  background: var(--color-border-strong);
}

.civic-steps .done .civic-step-mark,
.civic-steps .stopped .civic-step-mark {
  background: var(--step);
}

.civic-steps .now .civic-step-mark {
  box-shadow: 0 0 0 4px var(--color-accent-soft);
}

/* A label keeps its longest word whole; the detail beside it gives way. */
.civic-step-label {
  color: var(--color-text);
  overflow-wrap: break-word;
}

.civic-steps .now .civic-step-label {
  color: var(--color-text-strong);
  font-weight: 700;
}

.civic-steps .later .civic-step-label,
.civic-step-detail {
  color: var(--color-text-muted);
}

.civic-step-detail {
  max-width: 20ch;
  font-size: 0.78rem;
  text-align: end;
}

@container (min-width: 620px) {
  .civic-steps-frame:not(.stacked) .civic-steps {
    grid-auto-flow: column;
    grid-auto-columns: minmax(0, 1fr);
  }

  .civic-steps-frame:not(.stacked) .civic-steps li {
    padding: 0;
    padding-inline-end: var(--space-4);
    grid-template-columns: minmax(0, 1fr);
    align-content: start;
    row-gap: 2px;
  }

  .civic-steps-frame:not(.stacked) .civic-step-mark {
    margin-block: 0 var(--space-2);
  }

  .civic-steps-frame:not(.stacked) .civic-steps li:not(:last-child)::after {
    inset-block: 5px auto;
    inset-inline: 17px 6px;
    width: auto;
    height: 1px;
  }

  .civic-steps-frame:not(.stacked) .civic-step-detail {
    max-width: none;
    text-align: start;
  }
}
</style>
