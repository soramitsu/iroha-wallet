<template>
  <header class="flow-heading">
    <div>
      <p class="section-label">{{ t("Flow") }}</p>
      <h2 id="stats-flow-heading">{{ t("Velocity and issuance") }}</h2>
    </div>
    <SegmentedControl
      v-if="options.length"
      v-model="windowKey"
      :label="t('Window')"
      :options="options"
    />
  </header>
  <div class="flow-summary" aria-live="polite">
    <section>
      <h3>{{ t("Velocity") }}</h3>
      <template v-if="velocity">
        <strong>{{ amount(velocity.amount) }}</strong>
        <p>
          {{
            t(
              "{transfers} transfers · {senders} senders · {receivers} receivers",
              {
                transfers: n(velocity.transfers),
                senders: n(velocity.uniqueSenders),
                receivers: n(velocity.uniqueReceivers),
              },
            )
          }}
        </p>
      </template>
      <p v-else>{{ t("Unavailable") }}</p>
    </section>
    <section>
      <h3>{{ t("Net issuance") }}</h3>
      <template v-if="issuance">
        <strong>{{ amount(issuance.net) }}</strong>
        <p>{{ breakdown(issuance) }}</p>
      </template>
      <p v-else>{{ t("Unavailable") }}</p>
    </section>
  </div>
  <section
    v-if="selected"
    class="series"
    aria-labelledby="stats-series-heading"
  >
    <div class="flow-heading">
      <h3 id="stats-series-heading">{{ t("Daily net issuance") }}</h3>
      <SegmentedControl
        v-if="points.length > 7"
        v-model="days"
        :label="t('Daily net issuance')"
        :options="[
          { value: '7', label: periodLabel(7) },
          { value: '30', label: periodLabel(30) },
        ]"
      />
    </div>
    <ChartCursor
      v-model="dayIndex"
      bars
      :count="bars.length"
      :label="
        t('Daily net issuance chart for the visible econometrics window.')
      "
      :description="
        selectedPeriod +
        ' · ' +
        amount(selected.net) +
        ' · ' +
        breakdown(selected)
      "
    >
      <div class="series-chart" aria-hidden="true">
        <div
          v-for="(bar, index) in bars"
          :key="bar.key"
          class="series-day"
          :class="[bar.tone, { selected: dayIndex === index }]"
        >
          <span
            class="minted"
            :style="{ height: bar.positiveHeight + '%' }"
          ></span>
          <span
            class="burned"
            :style="{ height: bar.negativeHeight + '%' }"
          ></span>
        </div>
      </div>
    </ChartCursor>
    <div v-if="bars.length > 1" class="axis" dir="ltr">
      <span>{{ dayLabel(bars[0].bucketStartMs) }}</span>
      <span>{{ dayLabel(bars[bars.length - 1].bucketStartMs) }}</span>
    </div>
    <div class="selection" data-testid="stats-issuance-detail">
      <div>
        <p>{{ selectedPeriod }}</p>
        <strong>{{ amount(selected.net) }}</strong>
      </div>
      <div>
        <p>{{ breakdown(selected) }}</p>
        <p>{{ explanation }}</p>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { SegmentedControl } from "@/components/ui";
import ChartCursor from "@/components/stats/ChartCursor.vue";
import { useAppI18n } from "@/composables/useAppI18n";
import type { ExplorerAssetDefinitionEconometricsResponse } from "@/types/iroha";
import { buildDivergingSeriesBars } from "@/utils/networkStatsVisuals";
import { formatDisplayQuantity } from "@/utils/quantity";

const props = defineProps<{
  data: ExplorerAssetDefinitionEconometricsResponse | null;
  asset: string;
}>();
const { d, n, t, localeStore } = useAppI18n();
const amount = (value: string) =>
  t("{amount} {asset}", {
    amount:
      (value.startsWith("-") ? "−" : "") +
      formatDisplayQuantity(value.replace(/^-/, ""), localeStore.current),
    asset: props.asset,
  });
const breakdown = (item: { minted: string; burned: string }) =>
  t("Minted {minted} · burned {burned}", {
    minted: amount(item.minted),
    burned: amount(item.burned),
  });

// Use the union of published windows: a missing companion is unknown, never 0.
const options = computed(() =>
  Array.from(
    new Set([
      ...(props.data?.velocityWindows ?? []).map((item) => item.key),
      ...(props.data?.issuanceWindows ?? []).map((item) => item.key),
    ]),
    (value) => ({ value, label: value.toUpperCase() }),
  ),
);
const windowKey = ref("24h");
watch(
  options,
  (items) => {
    if (items.length && !items.some((item) => item.value === windowKey.value))
      windowKey.value = items[0].value;
  },
  { immediate: true },
);
const velocity = computed(() =>
  props.data?.velocityWindows.find((item) => item.key === windowKey.value),
);
const issuance = computed(() =>
  props.data?.issuanceWindows.find((item) => item.key === windowKey.value),
);

// Torii's series is a separate set of rolling 24-hour buckets, not calendar
// days. Select by age so a refresh preserves the same relative position.
const days = ref("30");
const periodLabel = (count: number) =>
  n(count, { style: "unit", unit: "day", unitDisplay: "long" });
const points = computed(() => props.data?.issuanceSeries ?? []);
const visible = computed(() => points.value.slice(-Number(days.value)));
const bars = computed(() =>
  buildDivergingSeriesBars(visible.value, visible.value.length),
);
const age = ref(0);
const dayIndex = computed({
  get: () => Math.max(0, visible.value.length - 1 - age.value),
  set: (index: number) => {
    age.value = visible.value.length - 1 - index;
  },
});
watch(visible, (items) => {
  if (age.value >= items.length) age.value = 0;
});
const selected = computed(() => visible.value[dayIndex.value]);
const dayLabel = (value: number) =>
  d(value, { month: "short", day: "numeric" });
const dateTime = (value: number) =>
  d(value, { dateStyle: "medium", timeStyle: "short" });
const selectedPeriod = computed(() => {
  const start = selected.value?.bucketStartMs;
  if (start === undefined) return "";
  return dateTime(start) + " – " + dateTime(start + 86_400_000);
});
const explanation = computed(() => {
  const net = selected.value?.net;
  if (!net) return "";
  if (/^0(?:\.0+)?$/u.test(net)) return t("Minting and burning were equal.");
  return net.startsWith("-")
    ? t("More XOR was burned than minted.")
    : t("More XOR was minted than burned.");
});
</script>

<style scoped>
.flow-heading,
.axis {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
}
.flow-heading :deep(.ui-segmented) {
  max-width: 100%;
  grid-auto-columns: minmax(0, 1fr);
}
h2,
h3,
p {
  margin: 0;
}
h2 {
  font-size: 1.2rem;
}
h3 {
  font-size: 0.94rem;
}
.flow-summary,
.selection {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(220px, 100%), 1fr));
  gap: var(--space-4);
  align-items: baseline;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}
.flow-summary p,
.selection p,
.axis {
  color: var(--color-text-muted);
  font-size: 0.8rem;
}
strong {
  display: block;
  color: var(--color-text-strong);
  font-size: 1.25rem;
  margin-block: 4px;
}
.series {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-3);
  padding-block-start: var(--space-4);
  border-block-start: 1px solid var(--color-border);
}
.series-chart {
  position: relative;
  display: grid;
  grid-auto-flow: column;
  grid-auto-columns: minmax(0, 1fr);
  height: 148px;
}
.series-chart::before {
  content: "";
  position: absolute;
  inset-inline: 0;
  top: 50%;
  border-top: 1px solid var(--color-border-strong);
}
.series-day {
  position: relative;
  display: grid;
  grid-template-rows: 1fr 1fr;
  justify-items: center;
  padding-block: 8px;
  border-radius: 6px;
}
.series-day.selected {
  background: var(--color-accent-soft);
  box-shadow: inset 0 0 0 1px var(--color-accent);
}
.series-day.selected:not(:only-child)::before {
  content: "";
  position: absolute;
  bottom: -3px;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--color-accent);
}
.series-day span {
  width: min(65%, 32px);
  border-radius: 3px;
}
.minted {
  align-self: end;
  background: var(--color-success);
}
.burned {
  align-self: start;
  background: var(--color-danger);
}
.flat::after {
  content: "";
  position: absolute;
  top: 50%;
  width: min(65%, 32px);
  height: 2px;
  background: var(--color-text-muted);
}
</style>
