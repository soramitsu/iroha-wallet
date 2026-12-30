<template>
  <table
    v-for="asset in amounts"
    :key="asset.id"
    class="transfer-amounts"
    data-testid="transfer-amounts"
  >
    <thead>
      <tr>
        <th scope="col">
          <bdi>{{ formatAssetDefinitionLabel(asset.id) }}</bdi>
        </th>
        <th v-if="previous" scope="col">{{ t("Previous quote") }}</th>
        <th scope="col">{{ previous ? t("Updated") : t("Amount") }}</th>
      </tr>
    </thead>
    <tbody>
      <tr v-if="balances && asset.current !== undefined">
        <th scope="row">{{ t("Available balance") }}</th>
        <td :colspan="previous ? 2 : 1">{{ display(asset.balance) }}</td>
      </tr>
      <tr
        v-for="row in asset.rows"
        :key="row.key"
        :class="{ total: row.key === 'total' }"
      >
        <th scope="row">{{ row.label }}</th>
        <td v-if="previous">{{ display(row.before) }}</td>
        <td :class="{ changed: previous && row.before !== row.after }">
          <bdi>{{ display(row.after) }}</bdi>
          <small v-if="row.key === 'total' && asset.delta">
            <bdi dir="ltr">{{ asset.delta }}</bdi>
          </small>
        </td>
      </tr>
      <tr v-if="balances && asset.current !== undefined" class="remaining">
        <th scope="row">{{ t("Estimated balance after maximum debit") }}</th>
        <td :colspan="previous ? 2 : 1" data-testid="transfer-remaining">
          <span v-if="asset.remaining === null" class="shortfall">{{
            t("This is more than your balance.")
          }}</span>
          <template v-else>{{ display(asset.remaining) }}</template>
        </td>
      </tr>
    </tbody>
  </table>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useAppI18n } from "@/composables/useAppI18n";
import type { PreparedAssetTransfer } from "@/types/assetTransfer";
import type { AccountAssetItem } from "@/types/iroha";
import {
  extractAssetDefinitionId,
  formatAssetDefinitionLabel,
} from "@/utils/assetId";
import {
  formatDisplayQuantity,
  subtractCanonicalQuantities,
} from "@/utils/quantity";

type Quote = Pick<PreparedAssetTransfer, "feeLines" | "maximumDebits">;
const props = defineProps<{
  review: PreparedAssetTransfer;
  previous: Quote | null;
  balances: AccountAssetItem[] | null;
}>();
const { t, localeStore } = useAppI18n();
const display = (value?: string) =>
  value === undefined
    ? t("—")
    : formatDisplayQuantity(value, localeStore.current);
// A projected debit sums several validated quantities. Its mantissa can
// exceed a single wire quantity, so keep these display-only sums unbounded.
const decimal = (literal: string) => {
  const [whole, fraction = ""] = literal.split(".");
  return {
    literal,
    mantissa: BigInt(whole + fraction),
    scale: fraction.length,
  };
};
const difference = (after: string, before: string) =>
  subtractCanonicalQuantities(decimal(after), decimal(before));

const change = (after = "0", before = "0") => {
  const increase = difference(after, before);
  if (increase === null) return `−${display(difference(before, after)!)}`;
  return increase === "0" ? "" : `+${display(increase)}`;
};

const amounts = computed(() => {
  const { review, previous, balances } = props;
  // An updated quote can add or remove an entire fee asset.
  const ids = new Set(
    [...review.maximumDebits, ...(previous?.maximumDebits ?? [])].map(
      (line) => line.assetDefinitionId,
    ),
  );
  return [...ids].map((id) => {
    const matches = (line: { assetDefinitionId: string }) =>
      line.assetDefinitionId === id;
    const current = review.maximumDebits.find(matches)?.maximumAmount;
    const old = previous?.maximumDebits.find(matches)?.maximumAmount;
    const balance = balances?.find(
      (holding) =>
        holding.scope === "global" &&
        holding.account_id === review.context.accountId &&
        extractAssetDefinitionId(holding.asset) === id,
    )?.quantity;
    const rows: {
      key: string;
      label: string;
      before?: string;
      after?: string;
    }[] = [];
    if (id === review.transfer.assetDefinitionId) {
      rows.push({
        key: "amount",
        label: t("Amount"),
        before: review.transfer.quantity,
        after: review.transfer.quantity,
      });
    }
    for (const kind of ["nexus", "pipeline_gas"] as const) {
      const fees = (quote?: Quote | null) =>
        quote?.feeLines.filter((line) => matches(line) && line.kind === kind) ??
        [];
      const before = fees(previous);
      const after = fees(review);
      for (let i = 0; i < Math.max(before.length, after.length); i++) {
        rows.push({
          key: `${kind}-${i}`,
          label:
            kind === "nexus"
              ? t("Maximum network fee")
              : `${t("Maximum network fee")} · ${t("Execution")}`,
          before: before[i]?.maximumAmount,
          after: after[i]?.maximumAmount,
        });
      }
    }
    if (
      id === review.transfer.assetDefinitionId &&
      (!review.feeLines.length || previous?.feeLines.length === 0)
    ) {
      rows.push({
        key: "zero",
        label: t("Maximum network fee"),
        before: previous?.feeLines.length === 0 ? "0" : undefined,
        after: review.feeLines.length ? undefined : "0",
      });
    }
    rows.push({
      key: "total",
      label: t("Maximum total debit"),
      before: old,
      after: current,
    });
    return {
      id,
      rows,
      balance,
      current,
      remaining:
        balance !== undefined && current !== undefined
          ? difference(balance, current)
          : undefined,
      delta: previous ? change(current, old) : "",
    };
  });
});
</script>

<style scoped>
.transfer-amounts {
  width: 100%;
  table-layout: fixed;
  border-collapse: collapse;
  font-variant-numeric: tabular-nums;
}
.transfer-amounts :is(th, td) {
  padding: var(--space-2) var(--space-1);
  overflow-wrap: anywhere;
  text-align: end;
}
.transfer-amounts th:first-child {
  text-align: start;
  width: 42%;
  padding-inline-start: 0;
}
.transfer-amounts thead,
.total {
  border-bottom: 1px solid var(--color-border);
}
.transfer-amounts tbody th {
  color: var(--color-text-muted);
  font-weight: 400;
}
.transfer-amounts .total > *,
.remaining td {
  font-weight: 600;
  color: var(--color-text-strong);
}
.transfer-amounts .changed {
  background: var(--color-warning-soft);
  color: var(--color-warning);
  font-weight: 600;
}
.changed small {
  display: block;
}
.shortfall {
  color: var(--color-danger);
}
</style>
