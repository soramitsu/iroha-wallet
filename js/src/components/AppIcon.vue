<template>
  <svg
    class="app-icon"
    viewBox="0 0 24 24"
    fill="none"
    xmlns="http://www.w3.org/2000/svg"
    aria-hidden="true"
    focusable="false"
  >
    <path
      v-for="path in iconPaths"
      :key="path"
      :d="path"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linecap="round"
      stroke-linejoin="round"
      vector-effect="non-scaling-stroke"
    />
  </svg>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { ICON_PATHS } from "@/design/icons";
import type { AppIconName } from "@/types/navigation";

const props = defineProps<{
  name: AppIconName;
}>();

const iconPaths = computed(() => ICON_PATHS[props.name]);
</script>
