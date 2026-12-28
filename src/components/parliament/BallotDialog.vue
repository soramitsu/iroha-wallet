<template>
  <CivicActionDialog
    :open="open"
    :title="raising ? t('Strengthen your vote') : t('Cast your vote')"
    :description="quoted(title)"
    :action="action"
    :confirm-label="raising ? t('Strengthen my vote') : t('Cast my vote')"
    :blocked-reason="blockedReason || notOffered"
    :context="context"
    :clock="clock"
    @close="$emit('close')"
  >
    <p v-if="question" class="ballot-question" dir="auto">{{ question }}</p>
    <p v-if="own" class="ballot-own">
      {{ t("Your vote") }} <strong>{{ choiceLabel(own.direction) }}</strong>
      <span>{{ t("Your side stays the same.") }}</span>
    </p>
    <fieldset v-else>
      <legend>{{ t("Your vote") }}</legend>
      <div class="ballot-choices">
        <label
          v-for="option in CHOICES"
          :key="option"
          class="ballot-choice"
          :class="[option.toLowerCase(), { selected: choice === option }]"
        >
          <input
            v-model="choice"
            type="radio"
            name="ballot-choice"
            class="sr-only"
            :value="option"
            :data-testid="`ballot-${option.toLowerCase()}`"
          />
          <strong>{{ choiceLabel(option) }}</strong>
          <span>{{ choiceHint(option) }}</span>
        </label>
      </div>
    </fieldset>

    <FieldGroup
      :for-id="amountId"
      :label="raising ? t('New total to lock') : t('Amount to lock')"
      :description="amountHint"
      :error="amountTouched ? amountProblem : ''"
    >
      <template #default="{ describedby }">
        <div class="ballot-amount">
          <input
            :id="amountId"
            v-model.trim="quantity"
            type="text"
            inputmode="decimal"
            autocomplete="off"
            data-testid="ballot-amount"
            :aria-describedby="describedby"
            :aria-invalid="amountTouched && amountProblem ? 'true' : undefined"
            @blur="amountTouched = true"
          />
          <span>{{ assetLabel }}</span>
        </div>
      </template>
    </FieldGroup>

    <fieldset class="ballot-locks">
      <legend>{{ t("How long to lock it") }}</legend>
      <p>
        {{ t("A longer lock makes the same amount count for more.") }}
      </p>
      <div class="ballot-lock-options">
        <label
          v-for="option in locks"
          :key="String(option.multiplier)"
          class="ballot-lock"
          :class="{ selected: lock?.multiplier === option.multiplier }"
        >
          <input
            v-model="multiplier"
            type="radio"
            name="ballot-lock"
            class="sr-only"
            :value="String(option.multiplier)"
            :data-testid="`ballot-lock-${option.multiplier}`"
          />
          <strong>×{{ count(option.multiplier) }}</strong>
          <span>{{ blocksDuration(option.durationBlocks, clock) }}</span>
        </label>
      </div>
    </fieldset>

    <dl v-if="share !== null" class="ballot-preview" aria-live="polite">
      <div>
        <dt>{{ t("Your share of all votes so far") }}</dt>
        <dd data-testid="ballot-share">{{ percent(share) }}</dd>
      </div>
      <div>
        <dt>{{ t("You get the full amount back") }}</dt>
        <dd>{{ t("About {date}", { date: unlockDate }) }}</dd>
      </div>
    </dl>
  </CivicActionDialog>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";
import CivicActionDialog from "@/components/civic/CivicActionDialog.vue";
import { FieldGroup } from "@/components/ui";
import { useBallotRefusal } from "@/composables/useBallotRefusal";
import {
  useCivicActionCopy,
  type CivicReviewLine,
} from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type {
  BallotChoice,
  CivicAction,
  LedgerClock,
  Referendum,
} from "@/types/parliament";
import { formatAssetDefinitionLabel } from "@/utils/assetId";
import {
  ballotWeight,
  ballotReleaseHeight,
  lockOptions,
  toSmallestUnits,
} from "@/utils/convictionVoting";
import {
  compareCanonicalQuantities,
  parseCanonicalQuantity,
  subtractCanonicalQuantities,
} from "@/utils/quantity";

const CHOICES: readonly BallotChoice[] = ["AYE", "NAY", "ABSTAIN"];

const props = defineProps<{
  open: boolean;
  referendum: Referendum;
  clock: LedgerClock;
  /** Spendable voting asset, or null while unknown. */
  balance: string | null;
  blockedReason: string;
  /** This wallet is a citizen whose bond no longer covers the required amount. */
  bondTooLow?: boolean;
}>();
defineEmits<{ close: [] }>();

const { t, amount, count, percent, blocksDuration, heightDate, quoted } =
  useCivicContext();
const { choiceLabel } = useCivicActionCopy();
const ballotRefusal = useBallotRefusal();
const amountId = `ballot-amount-${useId().replace(/[^a-zA-Z0-9_-]/gu, "")}`;
const choice = ref<BallotChoice | null>(null);
const quantity = ref("");
const multiplier = ref("");
const amountTouched = ref(false);

const policy = computed(() => props.referendum.policy);
const rules = computed(() => props.referendum.ballot);
const own = computed(() => props.referendum.own_ballot);
const raising = computed(
  () => rules.value?.action === "UPDATE_PLAIN_CONVICTION",
);
/**
 * A refresh can withdraw the offer while the dialog is open. The minimums of
 * such an answer belong to no ballot, so nothing is built from them.
 */
const notOffered = computed(() =>
  rules.value?.action
    ? ""
    : ballotRefusal(props.referendum, props.bondTooLow) ||
      t("Voting on this question is not open now."),
);
const title = computed(
  () => props.referendum.proposal?.title ?? props.referendum.referendum_id,
);
const question = computed(() => props.referendum.proposal?.question);
/** What the signed lines leave out: the question and, for a raise, the side. */
const context = computed<CivicReviewLine[]>(() => [
  { label: t("Title"), value: title.value, long: true },
  ...(question.value
    ? [{ label: t("Question"), value: question.value, long: true }]
    : []),
  ...(own.value
    ? [{ label: t("Your vote"), value: choiceLabel(own.value.direction) }]
    : []),
]);
const assetLabel = computed(() =>
  formatAssetDefinitionLabel(policy.value?.asset_definition_id),
);
const locks = computed(() =>
  policy.value && rules.value
    ? lockOptions(rules.value.minimum_duration_blocks, policy.value)
    : [],
);

/** A refresh can move the blocks behind a choice, so the choice is its strength. */
const lock = computed(
  () =>
    locks.value.find(
      (option) => String(option.multiplier) === multiplier.value,
    ) ?? locks.value[0],
);
const duration = computed(() =>
  lock.value ? String(lock.value.durationBlocks) : "",
);

const choiceHint = (option: BallotChoice) =>
  ({
    AYE: t("Support it"),
    NAY: t("Oppose it"),
    ABSTAIN: t("Count toward turnout only"),
  })[option];

const amountHint = computed(() => {
  if (!policy.value || !rules.value) return "";
  const asset = policy.value.asset_definition_id;
  const minimum = amount(rules.value.minimum_amount, asset);
  return props.balance === null
    ? t("At least {minimum}.", { minimum })
    : t("At least {minimum}. You have {balance}.", {
        minimum,
        balance: amount(props.balance, asset),
      });
});

const amountProblem = computed(() => {
  if (!policy.value || !rules.value) return "";
  const units = toSmallestUnits(quantity.value, policy.value.asset_scale);
  if (units === null) return t("Enter an amount such as 150 or 150.5.");
  const wanted = parseCanonicalQuantity(quantity.value);
  if (
    compareCanonicalQuantities(
      wanted,
      parseCanonicalQuantity(rules.value.minimum_amount),
    ) < 0
  ) {
    return t("Lock at least {minimum}.", {
      minimum: amount(
        rules.value.minimum_amount,
        policy.value.asset_definition_id,
      ),
    });
  }
  const added = subtractCanonicalQuantities(
    wanted,
    parseCanonicalQuantity(own.value?.amount ?? "0"),
  );
  if (added === null) return t("A vote can only get stronger, not weaker.");
  if (
    props.balance !== null &&
    compareCanonicalQuantities(
      parseCanonicalQuantity(added),
      parseCanonicalQuantity(props.balance),
    ) > 0
  ) {
    return t("This is more than your balance.");
  }
  return "";
});

const weight = computed(() =>
  policy.value && duration.value && !amountProblem.value
    ? ballotWeight(quantity.value, BigInt(duration.value), policy.value)
    : null,
);
/** This vote among all weight cast, in basis points, after it is counted. */
const share = computed(() => {
  if (weight.value === null) return null;
  const { approve, reject, abstain } = props.referendum.tally;
  const others =
    BigInt(approve) +
    BigInt(reject) +
    BigInt(abstain) -
    BigInt(own.value?.weight ?? "0");
  const total = others + weight.value;
  return total === 0n ? null : Number((weight.value * 10_000n) / total);
});
const unlockDate = computed(() =>
  duration.value
    ? heightDate(
        ballotReleaseHeight(
          BigInt(props.clock.current_height) + 1n,
          duration.value,
        ),
        props.clock,
      )
    : "",
);

/** An update must raise the amount or the expiry, or the ledger refuses it. */
const changesNothing = computed(
  () =>
    raising.value &&
    own.value !== null &&
    quantity.value === own.value.amount &&
    duration.value === rules.value?.minimum_duration_blocks,
);

const action = computed<CivicAction | null>(() => {
  if (
    !policy.value ||
    !rules.value?.action ||
    !duration.value ||
    amountProblem.value ||
    changesNothing.value
  ) {
    return null;
  }
  const common = {
    referendumId: props.referendum.referendum_id,
    assetDefinitionId: policy.value.asset_definition_id,
    amount: quantity.value,
    durationBlocks: duration.value,
  };
  if (raising.value) {
    return {
      kind: "ballot_raise",
      ...common,
      currentAmount: own.value?.amount ?? "0",
    };
  }
  return choice.value
    ? { kind: "ballot_cast", ...common, choice: choice.value }
    : null;
});

watch(
  () => props.open,
  (open) => {
    if (!open) return;
    choice.value = null;
    amountTouched.value = false;
    quantity.value = own.value?.amount ?? rules.value?.minimum_amount ?? "";
    multiplier.value = locks.value[0] ? String(locks.value[0].multiplier) : "";
  },
  { immediate: true },
);
</script>

<style scoped>
.ballot-question {
  margin: 0;
  white-space: pre-line;
  overflow-wrap: anywhere;
}

fieldset {
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

legend {
  margin-block-end: var(--space-2);
  padding: 0;
  font-size: 0.82rem;
  font-weight: 650;
}

.ballot-choices {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
}

.ballot-choice,
.ballot-lock {
  display: grid;
  gap: var(--space-1);
  align-content: start;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-panel);
  background: var(--color-surface-soft);
  cursor: pointer;
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background var(--duration-fast) var(--ease-standard);
}

.ballot-choice {
  --choice: var(--color-text-muted);

  padding: var(--space-4);
}

.ballot-choice.aye {
  --choice: var(--color-success);
}

.ballot-choice.nay {
  --choice: var(--color-danger);
}

.ballot-choice strong {
  color: var(--color-text-strong);
  font-size: 1.05rem;
}

.ballot-choice span,
.ballot-lock span {
  color: var(--color-text-muted);
  font-size: 0.78rem;
}

.ballot-choice:hover,
.ballot-lock:hover {
  border-color: var(--color-border-strong);
}

.ballot-choice.selected {
  border-color: var(--choice);
  background: color-mix(in srgb, var(--choice) 14%, var(--color-surface));
  box-shadow: inset 0 0 0 1px var(--choice);
}

.ballot-choice:has(:focus-visible),
.ballot-lock:has(:focus-visible) {
  outline: 3px solid color-mix(in srgb, var(--color-focus) 60%, transparent);
  outline-offset: 2px;
}

.ballot-amount {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: var(--space-3);
}

.ballot-amount span {
  color: var(--color-text-muted);
  font-weight: 650;
}

.ballot-locks p {
  margin: 0 0 var(--space-3);
  color: var(--color-text-muted);
  font-size: 0.78rem;
}

.ballot-lock-options {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(104px, 1fr));
  gap: var(--space-2);
}

.ballot-lock {
  padding: var(--space-3);
}

.ballot-lock.selected {
  border-color: var(--color-accent);
  background: var(--color-accent-soft);
  box-shadow: inset 0 0 0 1px var(--color-accent);
}

.ballot-own,
.ballot-preview,
.ballot-preview dd {
  margin: 0;
}

.ballot-own {
  color: var(--color-text-muted);
}

.ballot-own strong {
  color: var(--color-text-strong);
}

.ballot-own span {
  display: block;
  font-size: 0.82rem;
}

.ballot-preview {
  padding: var(--space-4);
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: var(--space-3) var(--space-5);
  border-radius: var(--radius-panel);
  background: var(--color-surface-inset);
}

.ballot-preview dt {
  color: var(--color-text-muted);
  font-size: 0.78rem;
}

.ballot-preview dd {
  color: var(--color-text-strong);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

@media (max-width: 520px) {
  .ballot-choices {
    grid-template-columns: minmax(0, 1fr);
    gap: var(--space-2);
  }
}
</style>
