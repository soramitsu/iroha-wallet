<template>
  <div class="validator-directory">
    <header>
      <h2 id="validators-heading">
        {{ directory ? t("Nominated proof of stake") : t("Validators") }}
      </h2>
      <small v-if="directory">{{
        t("NPoS · Lane #{lane}", { lane: 0 })
      }}</small>
      <AppButton
        v-if="available && validators.length > 1"
        size="sm"
        variant="secondary"
        data-testid="compare-validators"
        :disabled="disabled"
        :aria-expanded="comparing"
        @click="toggleComparison"
      >
        {{ comparing ? t("Close comparison") : t("Compare validators") }}
      </AppButton>
    </header>
    <div v-if="comparing" class="comparison">
      <p id="comparison-hint" class="helper">
        {{ t("Compare two validators without changing your stake selection.") }}
      </p>
      <table
        v-if="compared.length === 2"
        ref="comparison"
        tabindex="-1"
        data-testid="validator-comparison"
        :aria-label="t('Compare validators')"
      >
        <thead>
          <tr>
            <th scope="col">{{ t("Validator") }}</th>
            <th v-for="entry in compared" :key="entry.validator" scope="col">
              <bdi class="mono">{{ entry.validator }}</bdi>
              <AppButton
                variant="ghost"
                size="sm"
                :aria-label="t('Remove {name}', { name: entry.validator })"
                @click="removePin(entry.validator)"
                >{{ t("Remove") }}</AppButton
              >
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in comparisonRows" :key="row.label">
            <th scope="row">{{ row.label }}</th>
            <td v-for="entry in compared" :key="entry.validator">
              {{ row.value(entry) }}
            </td>
          </tr>
        </tbody>
      </table>
      <AppButton
        v-else-if="compared.length"
        variant="ghost"
        size="sm"
        :title="compared[0].validator"
        @click="removePin(compared[0].validator)"
      >
        {{
          t("Remove {name}", { name: compactIdentifier(compared[0].validator) })
        }}
      </AppButton>
    </div>
    <template v-if="validators.length && compared.length < 2">
      <div class="filters">
        <input
          ref="search"
          v-model.trim="query"
          type="search"
          :aria-label="t('Search')"
          :placeholder="t('Validator account') + ' / ' + t('Peer ID')"
        />
        <label
          ><input v-model="openOnly" type="checkbox" />{{
            t("Accepting stake")
          }}</label
        >
      </div>
      <div class="counts" aria-live="polite">
        <span
          >{{ t("Validators") }} · {{ matches.length }} /
          {{ validators.length }}</span
        >
        <span>{{ t("Active validators") }} · {{ activeCount }}</span>
      </div>
      <div
        v-if="matches.length"
        id="staking-validator-list"
        class="validator-list"
        role="listbox"
        aria-labelledby="validators-heading"
        :aria-multiselectable="comparing"
        :aria-describedby="comparing ? 'comparison-hint' : undefined"
      >
        <button
          v-for="entry in visible"
          :key="entry.validator"
          type="button"
          class="validator-row"
          role="option"
          :aria-selected="
            comparing
              ? pins.includes(entry.validator)
              : entry.validator === selected
          "
          :disabled="disabled"
          @keydown.down.prevent="focusAdjacent($event, 1)"
          @keydown.up.prevent="focusAdjacent($event, -1)"
          @click="choose(entry.validator)"
        >
          <span class="identity">
            <strong class="mono" :title="entry.validator">{{
              directory
                ? compactIdentifier(entry.validator, 10)
                : entry.validator
            }}</strong>
            <small class="mono" :title="entry.peer_id">{{
              compactIdentifier(entry.peer_id)
            }}</small>
          </span>
          <span
            class="status-pill"
            :class="{
              ok: entry.status.type === 'Active',
              error: entry.status.type === 'Slashed',
            }"
            >{{ statusLabel(entry) }}</span
          >
          <span class="row-facts">
            <span
              ><small>{{ t("Total stake") }}</small
              >{{
                t("{amount} {asset}", {
                  amount: entry.total_stake,
                  asset: "XOR",
                })
              }}</span
            >
            <span
              ><small>{{ t("Commission") }}</small
              >{{ commissionLabel(entry) }}</span
            >
            <span v-if="!isOpen(entry)" class="unavailable">{{
              t("Not accepting stake")
            }}</span>
            <span v-else-if="entry.validator === accountId"
              ><small>{{ t("Self stake") }}</small
              >{{
                t("{amount} {asset}", {
                  amount: entry.self_stake,
                  asset: "XOR",
                })
              }}</span
            >
            <span v-if="positions.size"
              ><small>{{ t("Your stake") }}</small
              >{{ positionLabel(entry) }}</span
            >
          </span>
        </button>
      </div>
      <p v-else class="empty">{{ t("No matching validators.") }}</p>
      <AppButton
        v-if="visible.length < matches.length"
        variant="secondary"
        data-testid="load-more-validators"
        aria-controls="staking-validator-list"
        @click="limit += PAGE_SIZE"
        >{{ t("Load more") }}</AppButton
      >
    </template>
    <p v-else-if="!validators.length" class="empty">
      {{
        loading
          ? t("Refreshing…")
          : available
            ? t("No validators found for this lane.")
            : t("Unavailable")
      }}
    </p>
  </div>
</template>
<script setup lang="ts">
import { computed, nextTick, ref, watch } from "vue";
import { AppButton } from "@/components/ui";
import type { PublicLaneValidatorRecordView as Validator } from "@/types/iroha";
import { useAppI18n } from "@/composables/useAppI18n";
import { compactIdentifier } from "@/utils/assetId";
import { acceptsStake } from "@/utils/staking";

const props = defineProps<{
  validators: Validator[];
  accountId: string;
  selected: string;
  disabled: boolean;
  loading: boolean;
  available: boolean;
  directory: boolean;
  positionsComplete: boolean;
  positions: Map<string, string>;
  statusLabel: (validator: Validator) => string;
  commissionLabel: (validator: Validator) => string;
  laneShareLabel: (validator: Validator) => string;
}>();
const emit = defineEmits<{ select: [id: string] }>();
const { t } = useAppI18n();
const focusAdjacent = (event: KeyboardEvent, direction: number) => {
  const row = event.currentTarget as HTMLElement;
  const target =
    direction > 0 ? row.nextElementSibling : row.previousElementSibling;
  if (target instanceof HTMLButtonElement) target.focus();
};
const PAGE_SIZE = 24;
const limit = ref(PAGE_SIZE);
const query = ref("");
const openOnly = ref(false);
const isOpen = (entry: Validator) => acceptsStake(entry, props.accountId);
const xor = (amount: string) => t("{amount} {asset}", { amount, asset: "XOR" });
const positionLabel = (entry: Validator) => {
  const amount = props.positions.get(entry.validator);
  if (amount === undefined && !props.positionsComplete) return t("Unavailable");
  return xor(amount ?? "0");
};

// A comparison never emits a staking selection. Keep only IDs so a refresh
// updates the terms in both columns, even across search filters.
const comparing = ref(false);
const pins = ref<string[]>([]);
const comparison = ref<HTMLTableElement>();
const search = ref<HTMLInputElement>();
const compared = computed(() =>
  pins.value.flatMap(
    (id) => props.validators.find((v) => v.validator === id) ?? [],
  ),
);
const comparisonRows = computed(() => [
  { label: t("Status"), value: props.statusLabel },
  {
    label: t("Staking"),
    value: (entry: Validator) =>
      isOpen(entry) ? t("Accepting stake") : t("Not accepting stake"),
  },
  { label: t("Commission"), value: props.commissionLabel },
  { label: t("Lane share"), value: props.laneShareLabel },
  { label: t("Your stake"), value: positionLabel },
  {
    label: t("Total stake"),
    value: (entry: Validator) => xor(entry.total_stake),
  },
  {
    label: t("Self stake"),
    value: (entry: Validator) => xor(entry.self_stake),
  },
]);
const toggleComparison = () => {
  comparing.value = !comparing.value;
  pins.value = comparing.value && props.selected ? [props.selected] : [];
};
const removePin = async (id: string) => {
  pins.value = pins.value.filter((pin) => pin !== id);
  await nextTick();
  search.value?.focus();
};
const choose = async (id: string) => {
  if (!comparing.value) return emit("select", id);
  if (pins.value.includes(id)) {
    pins.value = pins.value.filter((pin) => pin !== id);
    return;
  }
  pins.value.push(id);
  await nextTick();
  comparison.value?.focus();
};
watch([() => props.validators, () => props.available], () => {
  if (!props.available || props.validators.length < 2) comparing.value = false;
  pins.value = comparing.value
    ? compared.value.map((entry) => entry.validator)
    : [];
});
const activeCount = computed(
  () => props.validators.filter((v) => v.status.type === "Active").length,
);
const matches = computed(() => {
  const needle = query.value.toLowerCase();
  return props.validators.filter(
    (v) =>
      (!openOnly.value || isOpen(v)) &&
      (!needle ||
        v.validator.toLowerCase().includes(needle) ||
        v.peer_id.toLowerCase().includes(needle)),
  );
});
const visible = computed(() => matches.value.slice(0, limit.value));
watch([query, openOnly], () => {
  limit.value = PAGE_SIZE;
});
</script>
<style scoped>
.validator-directory {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 14px;
  min-width: 0;
}
.comparison {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 8px;
  justify-items: start;
}
.comparison p {
  margin: 0;
}
.comparison table {
  width: 100%;
  table-layout: fixed;
  font-size: 0.84rem;
  font-variant-numeric: tabular-nums;
}
.comparison :is(th, td) {
  padding: 10px 4px;
  text-align: end;
  vertical-align: middle;
  border-bottom: 1px solid var(--panel-border);
  overflow-wrap: anywhere;
}
.comparison th:first-child {
  color: var(--iroha-muted);
  text-align: start;
  font-weight: 500;
}
.comparison bdi {
  display: block;
  margin-bottom: 4px;
}
.comparison :deep(.ui-button) {
  max-width: 100%;
  white-space: normal;
  overflow-wrap: anywhere;
}
header,
.filters,
.counts {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px 14px;
  flex-wrap: wrap;
}
h2 {
  font-size: 1.05rem;
  margin: 0;
}
small,
.counts,
.empty,
.unavailable {
  color: var(--iroha-muted);
  font-size: 0.8rem;
}
.filters input[type="search"] {
  flex: 1 1 12rem;
  min-width: 0;
}
.filters label {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 0.85rem;
  margin: 0;
}
.filters input[type="checkbox"] {
  width: 1rem;
  height: 1rem;
  min-height: 0;
  accent-color: var(--iroha-accent);
}
.validator-list {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  grid-auto-rows: max-content;
  max-height: clamp(18rem, 55vh, 40rem);
  overflow: auto;
  border-block: 1px solid var(--panel-border);
}
.validator-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  min-width: 0;
  padding: 16px;
  border: 0;
  border-radius: 0;
  box-shadow: none;
  background: transparent;
  text-align: start;
  color: inherit;
  font-variant-numeric: tabular-nums;
  transition: background 160ms ease;
}
.validator-row + .validator-row {
  border-top: 1px solid var(--panel-border);
}
.validator-row:hover:not(:disabled),
.validator-row:focus-visible {
  background: var(--surface-soft);
  transform: none;
}
.validator-row:focus-visible {
  outline-offset: -3px;
}
.validator-row[aria-selected="true"] {
  background: color-mix(in srgb, var(--iroha-accent) 9%, transparent);
  box-shadow: inset 3px 0 0 var(--iroha-accent);
}
.identity,
.row-facts > span {
  display: grid;
  min-width: 0;
  gap: 4px;
  overflow-wrap: anywhere;
}
.mono {
  font:
    0.79rem ui-monospace,
    monospace;
  unicode-bidi: plaintext;
}
strong.mono {
  font-weight: 700;
}
.row-facts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(6rem, 100%), 1fr));
  width: 100%;
  gap: 8px;
  font-size: 0.86rem;
}
.row-facts small {
  font-size: 0.73rem;
  font-weight: 500;
}
.empty {
  text-align: center;
}
</style>
