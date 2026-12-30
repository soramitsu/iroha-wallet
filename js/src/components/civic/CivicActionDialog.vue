<template>
  <!-- Every dialog shares one action, so only the open one may exist. -->
  <AppDialog
    v-if="open"
    open
    :title="heading"
    :description="subtitle"
    :close-label="t('Close')"
    :busy="store.busy"
    :close-on-backdrop="false"
    initial-focus-selector=".civic-form :is(input, select, textarea)"
    data-testid="civic-action-dialog"
    @close="close"
  >
    <!-- Each step replaces the last one, so focus moves here with it. -->
    <div ref="panel" class="civic-panel" tabindex="-1">
      <form
        v-if="phase === 'idle'"
        :id="formId"
        class="civic-form"
        novalidate
        @submit.prevent="review"
      >
        <slot />
        <InlineAlert v-if="blockedReason" tone="warning">
          <p>{{ blockedReason }}</p>
        </InlineAlert>
      </form>

      <div
        v-else-if="phase === 'preparing' || phase === 'confirming'"
        class="civic-wait"
        role="status"
      >
        <span class="ui-progress-spinner" aria-hidden="true"></span>
        <p>
          {{
            phase === "preparing"
              ? t("Checking the details and network fee…")
              : t("Signing and waiting for the network to confirm…")
          }}
        </p>
      </div>

      <div v-else-if="phase === 'review' && store.review" class="civic-form">
        <InlineAlert v-if="store.expired" tone="warning">
          <p>{{ t("This review timed out. Go back and check it again.") }}</p>
        </InlineAlert>
        <InlineAlert v-else-if="store.feeChanged" tone="warning">
          <p>
            {{
              t("The network fee changed. Check the new total before signing.")
            }}
          </p>
        </InlineAlert>
        <dl v-if="lines.length" class="civic-lines" data-testid="civic-lines">
          <div
            v-for="line in lines"
            :key="line.label"
            :class="{ 'civic-line-long': line.long }"
          >
            <dt>{{ line.label }}</dt>
            <dd
              :class="{ mono: line.monospace }"
              :dir="line.long ? 'auto' : undefined"
            >
              {{ line.value }}
            </dd>
            <dd v-if="line.detail" class="civic-line-detail">
              {{ line.detail }}
            </dd>
          </div>
        </dl>
        <dl class="civic-totals">
          <div v-for="line in store.review.feeLines" :key="feeKey(line)">
            <dt>{{ t("Maximum network fee") }}</dt>
            <dd>{{ amount(line.maximumAmount, line.assetDefinitionId) }}</dd>
          </div>
          <div v-if="!store.review.feeLines.length">
            <dt>{{ t("Maximum network fee") }}</dt>
            <dd>{{ count("0") }}</dd>
          </div>
          <div
            v-for="line in store.review.maximumDebits"
            :key="line.assetDefinitionId"
            class="civic-total"
          >
            <dt>{{ t("Most that can leave this wallet") }}</dt>
            <dd>{{ amount(line.maximumAmount, line.assetDefinitionId) }}</dd>
          </div>
        </dl>
        <InlineAlert
          v-if="weight === 'plain'"
          tone="neutral"
          data-testid="civic-consequence"
        >
          <p>{{ consequence(store.review.action) }}</p>
        </InlineAlert>
        <InlineAlert
          v-else
          tone="warning"
          :title="
            weight === 'final'
              ? t('You cannot take this back')
              : t('You give something up')
          "
          data-testid="civic-consequence"
        >
          <p>{{ consequence(store.review.action) }}</p>
        </InlineAlert>
        <TechnicalDisclosure :summary="t('Transaction details')">
          <dl class="civic-lines" data-testid="civic-identifiers">
            <div
              v-for="line in identifiers"
              :key="line.label"
              class="civic-line-long"
            >
              <dt>{{ line.label }}</dt>
              <dd class="mono" dir="ltr">{{ line.value }}</dd>
            </div>
          </dl>
        </TechnicalDisclosure>
      </div>

      <div v-else-if="phase === 'pending'" class="civic-form">
        <InlineAlert tone="warning" :title="t('Waiting for confirmation')">
          <p>
            {{
              t(
                "It was sent, but the network has not confirmed it yet. Checking again will not send it twice.",
              )
            }}
          </p>
        </InlineAlert>
        <TechnicalDisclosure :summary="t('Transaction details')">
          <p class="civic-hash mono">{{ store.transactionHash }}</p>
        </TechnicalDisclosure>
      </div>

      <div v-else-if="phase === 'finalized'" class="civic-form">
        <InlineAlert tone="success" :title="t('Confirmed by the network')">
          <p>
            {{
              t("Recorded in block {height}.", {
                height: count(String(store.result?.finality.blockHeight ?? "")),
              })
            }}
          </p>
        </InlineAlert>
        <p v-if="store.review" class="civic-next">
          {{ nextStep(store.review.action) }}
        </p>
        <slot name="done" :created-id="store.review?.createdId ?? ''" />
        <TechnicalDisclosure :summary="t('Transaction details')">
          <p class="civic-hash mono">{{ store.transactionHash }}</p>
        </TechnicalDisclosure>
      </div>

      <div v-else class="civic-form">
        <InlineAlert
          tone="danger"
          :title="
            phase === 'rejected'
              ? t('The network rejected this')
              : t('Nothing was sent')
          "
        >
          <p>
            {{
              explainFailure(
                store.error,
                phase === "rejected" ? "rejected" : "failed",
              )
            }}
          </p>
        </InlineAlert>
        <TechnicalDisclosure
          v-if="store.error || store.transactionHash"
          :summary="t('Technical details')"
        >
          <p v-if="store.error" class="civic-hash mono">{{ store.error }}</p>
          <p v-if="store.transactionHash" class="civic-hash mono">
            {{ store.transactionHash }}
          </p>
        </TechnicalDisclosure>
      </div>
    </div>

    <template #actions>
      <template v-if="phase === 'idle'">
        <AppButton variant="secondary" @click="close">
          {{ t("Cancel") }}
        </AppButton>
        <AppButton
          type="submit"
          :form="formId"
          :disabled="!action || Boolean(blockedReason)"
          data-testid="civic-review"
          @click="review"
        >
          {{ t("Review") }}
        </AppButton>
      </template>
      <template v-else-if="phase === 'review'">
        <AppButton variant="secondary" @click="back">
          {{ t("Back") }}
        </AppButton>
        <AppButton
          :variant="weight === 'gives-up' ? 'danger' : 'primary'"
          :disabled="store.expired"
          data-testid="civic-confirm"
          @click="store.confirm(reviewContext)"
        >
          {{ confirmLabel }}
        </AppButton>
      </template>
      <template v-else-if="phase === 'pending'">
        <AppButton variant="secondary" @click="close">
          {{ t("Close") }}
        </AppButton>
        <AppButton
          data-testid="civic-check-again"
          @click="store.confirm(reviewContext)"
        >
          {{ t("Check again") }}
        </AppButton>
      </template>
      <template v-else-if="phase === 'finalized'">
        <AppButton data-testid="civic-done" @click="close">
          {{ t("Done") }}
        </AppButton>
      </template>
      <template v-else-if="phase === 'failed' || phase === 'rejected'">
        <AppButton variant="secondary" @click="close">
          {{ t("Close") }}
        </AppButton>
        <AppButton data-testid="civic-back" @click="back">
          {{ t("Back") }}
        </AppButton>
      </template>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, useId, watch } from "vue";
import {
  AppButton,
  AppDialog,
  InlineAlert,
  TechnicalDisclosure,
} from "@/components/ui";
import {
  civicActionWeight,
  useCivicActionCopy,
  type CivicReviewLine,
} from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import { useCivicFailure } from "@/composables/useCivicFailure";
import { useCivicActionStore } from "@/stores/civicAction";
import type { CivicAction, LedgerClock } from "@/types/parliament";
import type { TransactionReviewAmount } from "@/types/transactionReview";

const props = withDefaults(
  defineProps<{
    open: boolean;
    title: string;
    description?: string;
    /** The complete action, or null while the form is not valid yet. */
    action: CivicAction | null;
    confirmLabel: string;
    /** Why this cannot be signed now, for example an unsupported network. */
    blockedReason?: string;
    /** What the page knows about the subject, shown above the signed lines. */
    context?: readonly CivicReviewLine[];
    /** Adds estimated times to the exact blocks in the review. */
    clock?: LedgerClock | null;
    /** Skip the form for an action that needs no input. */
    immediate?: boolean;
  }>(),
  {
    description: "",
    blockedReason: "",
    context: () => [],
    clock: null,
    immediate: false,
  },
);
const emit = defineEmits<{ close: [] }>();

const store = useCivicActionStore();
const { t, amount, count, reviewContext, canRead } = useCivicContext();
const { consequence, nextStep, reviewLines } = useCivicActionCopy();
const { explainFailure } = useCivicFailure();
const panel = ref<HTMLElement | null>(null);
const formId = `civic-form-${useId().replace(/[^a-zA-Z0-9_-]/gu, "")}`;
const phase = computed(() => store.phase);

const heading = computed(() => {
  if (phase.value === "review") return t("Check before you sign");
  if (phase.value === "finalized") return t("Done");
  return props.title;
});
/** While signing, the title gives way to the check but the action keeps its name. */
const subtitle = computed(() => {
  if (phase.value === "idle") return props.description;
  return heading.value === props.title ? "" : props.title;
});
const weight = computed(() =>
  store.review ? civicActionWeight(store.review.action) : "plain",
);
const lines = computed(() =>
  store.review
    ? [...props.context, ...reviewLines(store.review, props.clock)]
    : [],
);
const identifiers = computed(() => {
  if (!store.review) return [];
  const { action, context, createdId, feeLines } = store.review;
  const result = [
    { label: t("Account ID"), value: context.accountId },
    { label: t("NetworkId"), value: context.networkId },
  ];
  const assets = new Set(feeLines.map((line) => line.assetDefinitionId));
  if ("assetDefinitionId" in action) assets.add(action.assetDefinitionId);
  if (assets.size)
    result.push({ label: t("Asset ID"), value: [...assets].join("\n") });
  if ("escrowId" in action) {
    result.push({ label: t("Case code"), value: action.escrowId });
  } else if (createdId) {
    result.push({
      label:
        action.kind === "escrow_open" ? t("Case code") : t("Vote reference"),
      value: createdId,
    });
  }
  if ("attemptId" in action) {
    const target =
      "electionAttemptId" in action
        ? action.electionAttemptId
        : action.bodyInstanceId;
    result.push({
      label: t("Reference"),
      value: [action.attemptId, target].join("\n"),
    });
  }
  if ("assignmentId" in action)
    result.push({ label: t("Seat"), value: action.assignmentId });
  if ("evidenceHashes" in action && action.evidenceHashes.length) {
    result.push({
      label: t("Evidence files"),
      value: action.evidenceHashes.join("\n"),
    });
  }
  return result;
});
const feeKey = (line: TransactionReviewAmount & { kind: string }) =>
  `${line.kind}:${line.assetDefinitionId}`;

const review = () => {
  if (phase.value !== "idle" || !props.action || props.blockedReason) return;
  void store.prepare({ ...reviewContext.value }, props.action);
};
const back = () => {
  store.reset();
  if (props.immediate) emit("close");
};
const close = () => {
  if (store.busy) return;
  store.reset();
  emit("close");
};

// A dialog belongs to the wallet that opened it, including during a quote
// or confirmation. Dismiss it before the next wallet's data can arrive.
watch(
  [() => JSON.stringify(reviewContext.value), canRead],
  () => {
    if (!props.open) return;
    store.reset();
    emit("close");
  },
  { flush: "sync" },
);
onBeforeUnmount(() => {
  if (props.open && store.active) store.reset();
});

watch(
  () => props.open,
  (open) => {
    if (open && props.immediate) review();
  },
  { immediate: true },
);
watch(phase, async (next) => {
  if (!props.open || next === "idle") return;
  await nextTick();
  panel.value?.focus();
});
</script>

<style scoped>
.civic-panel {
  outline: none;
}

.civic-form {
  display: grid;
  gap: var(--space-4);
}

.civic-wait {
  display: grid;
  justify-items: center;
  gap: var(--space-3);
  padding-block: var(--space-6);
  text-align: center;
}

.civic-wait p,
.civic-next,
.civic-hash {
  margin: 0;
}

.civic-lines {
  display: grid;
  margin: 0;
}

.civic-lines > div {
  display: grid;
  grid-template-columns: minmax(min-content, 2fr) minmax(0, 3fr);
  gap: 0 var(--space-4);
  padding-block: var(--space-3);
}

.civic-lines > div:first-child {
  padding-block-start: 0;
}

.civic-lines > div:last-child {
  padding-block-end: 0;
}

.civic-lines > div + div {
  border-block-start: 1px solid var(--color-border);
}

.civic-lines dt {
  color: var(--color-text-muted);
  overflow-wrap: break-word;
}

.civic-lines dd {
  grid-column: 2;
  margin: 0;
  color: var(--color-text-strong);
  font-weight: 650;
  text-align: end;
  overflow-wrap: anywhere;
}

.civic-lines dd.mono {
  font-size: 0.85rem;
}

.civic-lines .civic-line-detail {
  color: var(--color-text-muted);
  font-size: 0.78rem;
  font-weight: 400;
}

.civic-lines .civic-line-long {
  grid-template-columns: minmax(0, 1fr);
}

.civic-lines .civic-line-long dd {
  grid-column: 1;
  text-align: -webkit-match-parent;
  white-space: pre-line;
}

.civic-totals {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding-block-start: var(--space-3);
  border-block-start: 1px solid var(--color-border);
}

.civic-totals > div {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-1) var(--space-4);
}

.civic-totals dt {
  color: var(--color-text-muted);
}

.civic-totals dd {
  margin: 0;
  text-align: end;
  overflow-wrap: anywhere;
}

.civic-total {
  color: var(--color-text-strong);
  font-weight: 650;
}

.civic-next {
  color: var(--color-text-strong);
}

.civic-hash + .civic-hash {
  margin-block-start: var(--space-3);
}

.civic-hash {
  overflow-wrap: anywhere;
  font-size: 0.78rem;
}
</style>
