<template>
  <svg
    class="kamon-crest"
    :class="[`kamon-${kamon.tone}`, `kamon-crest-${size}`]"
    viewBox="-32 -32 64 64"
    aria-hidden="true"
    focusable="false"
  >
    <circle class="kamon-field" r="32" />
    <circle
      v-if="kamon.frame !== 'none'"
      class="kamon-line"
      r="28.5"
      :stroke-width="kamon.frame === 'thick' ? 3 : 1.4"
    />
    <path
      v-for="index in kamon.petals"
      :key="index"
      class="kamon-mark"
      :d="petal"
      :transform="`scale(${scale}) rotate(${((index - 1) * 360) / kamon.petals})`"
    />
    <circle v-if="kamon.center === 'dot'" class="kamon-mark" r="3.6" />
    <circle
      v-else-if="kamon.center === 'ring'"
      class="kamon-line"
      r="3"
      stroke-width="1.6"
    />
  </svg>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { kamonFor, kamonPetalPath } from "@/design/kamon";

const props = withDefaults(
  defineProps<{ id: string; size?: "sm" | "md" | "lg" }>(),
  { size: "md" },
);
const kamon = computed(() => kamonFor(props.id));
const petal = computed(() => kamonPetalPath(kamon.value));
const scale = computed(() => (kamon.value.frame === "none" ? 1.08 : 0.94));
</script>
