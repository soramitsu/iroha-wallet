<template>
  <CivicActionDialog
    open
    :title="copy.title"
    :description="copy.description"
    :action="action"
    :confirm-label="copy.confirm"
    :blocked-reason="blockedReason"
    :immediate="!needsForm"
    :context="context"
    @close="$emit('close')"
  >
    <template v-if="kind === 'RESOLVE_ESCROW_DISPUTE'">
      <InlineAlert v-if="escrow.caller_role" tone="danger">
        <p>
          {{
            t(
              "You are part of this case. Let another court member decide it to keep the court fair.",
            )
          }}
        </p>
      </InlineAlert>
      <p class="ruling-total">
        {{
          t("{amount} to divide", {
            amount: amount(escrow.amount, escrow.asset_definition_id),
          })
        }}
      </p>
      <div class="ruling-presets">
        <AppButton
          size="sm"
          variant="secondary"
          @click="buyerAmount = escrow.amount"
        >
          {{ t("All to the buyer") }}
        </AppButton>
        <AppButton
          v-if="even"
          size="sm"
          variant="secondary"
          @click="buyerAmount = even.buyerAmount"
        >
          {{ t("Half each") }}
        </AppButton>
        <AppButton size="sm" variant="secondary" @click="buyerAmount = '0'">
          {{ t("All to the seller") }}
        </AppButton>
      </div>
      <div class="ruling-split">
        <FieldGroup
          :for-id="amountId"
          :label="t('Buyer receives')"
          :error="
            buyerAmount && !split
              ? t('Enter an amount from zero to the full total.')
              : ''
          "
        >
          <template #default="{ describedby }">
            <input
              :id="amountId"
              v-model.trim="buyerAmount"
              type="text"
              inputmode="decimal"
              autocomplete="off"
              data-testid="ruling-buyer"
              :aria-describedby="describedby"
            />
          </template>
        </FieldGroup>
        <div class="ruling-rest" aria-live="polite">
          <span>{{ t("Seller receives") }}</span>
          <strong data-testid="ruling-seller">{{
            split
              ? amount(split.sellerAmount, escrow.asset_definition_id)
              : t("—")
          }}</strong>
        </div>
      </div>
      <div class="ruling-bar" aria-hidden="true">
        <span :style="{ inlineSize: `${buyerShare}%` }"></span>
      </div>
    </template>
    <EvidencePicker
      v-if="needsForm"
      v-model="evidence"
      :label="
        kind === 'RESOLVE_ESCROW_DISPUTE'
          ? t('Files behind your decision (optional)')
          : t('Evidence (optional)')
      "
      :limit="evidenceLimit"
    />
  </CivicActionDialog>
</template>

<script setup lang="ts">
import { computed, ref, useId } from "vue";
import CivicActionDialog from "@/components/civic/CivicActionDialog.vue";
import EvidencePicker from "@/components/civic/EvidencePicker.vue";
import { AppButton, FieldGroup, InlineAlert } from "@/components/ui";
import type { CivicReviewLine } from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type {
  CivicAction,
  EscrowActionKind,
  EscrowCase,
} from "@/types/parliament";
import { evenSplit, splitForBuyer } from "@/utils/disputeSplit";
import { MAX_EVIDENCE_FILES, type EvidenceFile } from "@/utils/evidenceFiles";

const props = defineProps<{
  escrow: EscrowCase;
  kind: EscrowActionKind;
  blockedReason: string;
}>();
defineEmits<{ close: [] }>();

const { t, amount, shortId, accountId } = useCivicContext();
const amountId = `ruling-${useId().replace(/[^a-zA-Z0-9_-]/gu, "")}`;
const evidence = ref<EvidenceFile[]>([]);
const buyerAmount = ref("");
const evidenceLimit = MAX_EVIDENCE_FILES;

/** The instruction names only the case, so the review adds who and how much. */
const context = computed<CivicReviewLine[]>(() => {
  const { escrow } = props;
  const party = (label: string, account: string | null) =>
    account && account !== accountId.value
      ? [{ label, value: shortId(account), monospace: true }]
      : [];
  return [
    {
      label: t("Locked amount"),
      value: amount(escrow.amount, escrow.asset_definition_id),
    },
    ...party(t("Seller"), escrow.seller),
    ...party(t("Buyer"), escrow.buyer),
  ];
});
const needsForm = computed(
  () =>
    props.kind === "OPEN_ESCROW_DISPUTE" ||
    props.kind === "RESOLVE_ESCROW_DISPUTE",
);
const even = computed(() => evenSplit(props.escrow.amount));
const split = computed(() =>
  splitForBuyer(props.escrow.amount, buyerAmount.value),
);

/** The bar only shows the proportion; the signed amounts stay exact. */
const buyerShare = computed(() =>
  split.value
    ? Math.min(
        100,
        (Number(split.value.buyerAmount) / Number(props.escrow.amount)) * 100,
      )
    : 0,
);

const copyFor = (
  kind: EscrowActionKind,
): { title: string; description: string; confirm: string } => {
  switch (kind) {
    case "ACCEPT_ASSET_ESCROW":
      return {
        title: t("Accept as buyer"),
        description: "",
        confirm: t("Accept as buyer"),
      };
    case "MARK_ESCROW_PAYMENT_SENT":
      return {
        title: t("Mark payment as sent"),
        description: "",
        confirm: t("I have paid"),
      };
    case "RELEASE_ASSET_ESCROW":
      return {
        title: t("Release funds to buyer"),
        description: "",
        confirm: t("Release funds"),
      };
    case "CANCEL_ASSET_ESCROW":
      return {
        title: t("Cancel sale"),
        description: "",
        confirm: t("Cancel sale"),
      };
    case "OPEN_ESCROW_DISPUTE":
      return {
        title: t("Go to court"),
        description: t(
          "The funds are frozen until a court member decides. Add anything that shows what happened.",
        ),
        confirm: t("Go to court"),
      };
    case "RESOLVE_ESCROW_DISPUTE":
      return {
        title: t("Decide this case"),
        description: t(
          "Divide the locked funds between both sides. The two parts always add up to the total.",
        ),
        confirm: t("Record decision"),
      };
  }
};
const copy = computed(() => copyFor(props.kind));

const actionFor = (kind: EscrowActionKind): CivicAction | null => {
  const escrowId = props.escrow.escrow_id;
  const evidenceHashes = evidence.value.map((file) => file.hash);
  switch (kind) {
    case "ACCEPT_ASSET_ESCROW":
      return { kind: "escrow_accept", escrowId };
    case "MARK_ESCROW_PAYMENT_SENT":
      return { kind: "escrow_payment_sent", escrowId };
    case "RELEASE_ASSET_ESCROW":
      return { kind: "escrow_release", escrowId };
    case "CANCEL_ASSET_ESCROW":
      return { kind: "escrow_cancel", escrowId };
    case "OPEN_ESCROW_DISPUTE":
      return { kind: "dispute_open", escrowId, evidenceHashes };
    case "RESOLVE_ESCROW_DISPUTE":
      return split.value
        ? {
            kind: "dispute_rule",
            escrowId,
            assetDefinitionId: props.escrow.asset_definition_id,
            ...split.value,
            evidenceHashes,
          }
        : null;
  }
};
const action = computed(() => actionFor(props.kind));
</script>

<style scoped>
.ruling-total {
  margin: 0;
  color: var(--color-text-strong);
  font-size: 1.15rem;
  font-weight: 700;
}

.ruling-presets {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.ruling-split {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  align-items: end;
  gap: var(--space-4);
}

.ruling-rest {
  min-height: 44px;
  display: grid;
  align-content: center;
}

.ruling-bar {
  height: 10px;
  overflow: hidden;
  border-radius: var(--radius-round);
  background: color-mix(
    in srgb,
    var(--color-text-muted) 45%,
    var(--color-surface)
  );
}

.ruling-bar span {
  height: 100%;
  display: block;
  background: var(--color-accent);
  transition: inline-size var(--duration-route) var(--ease-standard);
}

.ruling-rest strong {
  color: var(--color-text-strong);
  overflow-wrap: anywhere;
}

.ruling-rest span {
  color: var(--color-text-muted);
  font-size: 0.82rem;
}
</style>
