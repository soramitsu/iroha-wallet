<template>
  <div class="dawn-stage">
    <svg
      class="dawn-stage-art"
      :viewBox="`0 0 ${stage.width} ${stage.height}`"
      preserveAspectRatio="xMaxYMax slice"
      aria-hidden="true"
      focusable="false"
    >
      <defs>
        <linearGradient :id="`${id}-sky`" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" class="dawn-sky-1" />
          <stop offset="1" class="dawn-sky-2" />
        </linearGradient>
        <linearGradient :id="`${id}-sun`" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" class="dawn-sun-1" />
          <stop offset="1" class="dawn-sun-2" />
        </linearGradient>
        <radialGradient :id="`${id}-glow`">
          <stop offset="0" class="dawn-glow-1" />
          <stop offset="1" class="dawn-glow-2" />
        </radialGradient>
      </defs>
      <rect
        :width="stage.width"
        :height="stage.height"
        :fill="`url(#${id}-sky)`"
      />
      <g class="dawn-sun">
        <circle
          :cx="stage.sun.cx"
          :cy="stage.sun.cy"
          :r="stage.sun.glow"
          :fill="`url(#${id}-glow)`"
        />
        <circle
          :cx="stage.sun.cx"
          :cy="stage.sun.cy"
          :r="stage.sun.r"
          :fill="`url(#${id}-sun)`"
        />
      </g>
      <g class="dawn-mist">
        <rect
          v-for="bar in stage.mist"
          :key="bar.y"
          :x="bar.x"
          :y="bar.y"
          :width="bar.width"
          :height="bar.height"
          :rx="bar.height / 2"
        />
      </g>
      <g class="dawn-waves">
        <template v-for="[cx, cy] in stage.waves.scales" :key="`${cx}-${cy}`">
          <circle
            v-for="ring in stage.waves.rings"
            :key="ring"
            :cx="cx"
            :cy="cy"
            :r="stage.waves.radius * ring"
          />
        </template>
      </g>
    </svg>
    <svg
      class="dawn-stage-art dawn-stars"
      :viewBox="`0 0 ${stage.width} ${stage.height}`"
      preserveAspectRatio="xMaxYMax slice"
      aria-hidden="true"
      focusable="false"
    >
      <circle
        v-for="[cx, cy, r] in stage.stars"
        :key="cx"
        :cx="cx"
        :cy="cy"
        :r="r"
      />
    </svg>
    <div class="dawn-stage-content"><slot /></div>
  </div>
</template>

<script setup lang="ts">
import { useId } from "vue";
import { DAWN_STAGE as stage } from "@/design/stage";

const id = useId();
</script>
