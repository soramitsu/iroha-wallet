<template>
  <div class="chart-cursor" dir="ltr">
    <slot />
    <input
      v-if="count > 1"
      v-model.number="index"
      type="range"
      min="0"
      :max="count - 1"
      :aria-label="label"
      :aria-valuetext="description"
      :style="bars ? { '--step-width': 100 / count + '%' } : undefined"
    />
  </div>
</template>

<script setup lang="ts">
defineProps<{
  count: number;
  label: string;
  description: string;
  bars?: boolean;
}>();
const index = defineModel<number>({ required: true });
</script>

<style scoped>
.chart-cursor {
  position: relative;
  min-width: 0;
  border-radius: var(--radius-control);
}
.chart-cursor:has(input:focus-visible) {
  outline: 2px solid var(--color-focus);
  outline-offset: 4px;
}
/* The plot paints the active point. A native slider supplies drag, touch,
   arrow keys and screen-reader operation across the same surface. */
input {
  --step-width: 1px;
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  appearance: none;
  opacity: 0;
  cursor: ew-resize;
  padding: 0;
  border: 0;
}
input::-webkit-slider-thumb {
  appearance: none;
  width: var(--step-width);
  height: 100%;
}
</style>
