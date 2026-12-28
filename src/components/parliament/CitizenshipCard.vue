<template>
  <section class="citizenship card" aria-labelledby="citizenship-heading">
    <div class="citizenship-main">
      <StatusBadge v-if="badge" :tone="badge.tone" dot>
        {{ badge.label }}
      </StatusBadge>
      <h2 id="citizenship-heading">{{ heading }}</h2>
      <p class="citizenship-lead">{{ lead }}</p>
    </div>

    <dl class="citizenship-facts">
      <div>
        <dt>{{ hasBond ? t("Your bond") : t("Citizenship bond") }}</dt>
        <dd>
          {{
            amount(
              hasBond ? bonded : capabilities.citizenshipBondAmount,
              capabilities.citizenshipAssetId,
            )
          }}
        </dd>
        <dd class="citizenship-fact-note">
          {{ t("Returned in full when you leave") }}
        </dd>
      </div>
      <div>
        <dt>{{ t("Your balance") }}</dt>
        <dd>
          {{
            balance === null
              ? t("—")
              : amount(balance, capabilities.citizenshipAssetId)
          }}
        </dd>
      </div>
    </dl>

    <div v-if="step" class="citizenship-next" data-testid="next-step">
      <div class="citizenship-next-copy">
        <p class="citizenship-next-label">{{ t("Your next step") }}</p>
        <p class="citizenship-next-title">{{ step.title }}</p>
        <p
          v-if="step.detail"
          class="citizenship-next-detail"
          :data-testid="!isCitizen ? 'citizenship-blocked' : undefined"
        >
          {{ step.detail }}
        </p>
      </div>
      <div class="citizenship-next-actions">
        <template v-if="!isCitizen">
          <AppButton
            v-if="lacking && !blockedReason"
            variant="secondary"
            to="/receive"
          >
            {{ t("Receive") }}
          </AppButton>
          <AppButton
            data-testid="citizenship-join"
            :disabled="Boolean(joinBlockedReason)"
            @click="dialog = 'join'"
          >
            {{ hasBond ? t("Add to your bond") : t("Become a citizen") }}
          </AppButton>
        </template>
        <AppButton
          v-else-if="step.button"
          :variant="next?.kind === 'propose' ? 'secondary' : 'primary'"
          :disabled="Boolean(blockedReason) && next?.kind !== 'duty'"
          data-testid="next-step-open"
          @click="$emit('next')"
        >
          {{ step.button }}
        </AppButton>
      </div>
    </div>

    <CivicSteps
      class="citizenship-steps"
      :label="t('Your way through Parliament')"
      :steps="steps"
    />

    <div v-if="hasBond && release" class="citizenship-leave">
      <BondHold
        v-if="release.blockers.length"
        :release="release"
        :referenda="referenda"
        :attempts="attempts"
        @show="(id) => $emit('show-vote', id)"
      />
      <p v-else>
        {{
          release.releasable
            ? t("Nothing holds your bond. You can leave whenever you want.")
            : t("Your bond cannot be released right now. Try again later.")
        }}
      </p>
      <AppButton
        size="sm"
        variant="secondary"
        data-testid="citizenship-leave"
        :disabled="Boolean(blockedReason) || !release.releasable"
        @click="dialog = 'leave'"
      >
        {{ t("Leave Parliament") }}
      </AppButton>
    </div>

    <CivicActionDialog
      :open="dialog === 'join'"
      :title="hasBond ? t('Add to your bond') : t('Become a citizen')"
      :action="joinAction"
      :confirm-label="hasBond ? t('Add to your bond') : t('Become a citizen')"
      :blocked-reason="joinBlockedReason"
      immediate
      @close="dialog = null"
    />
    <CivicActionDialog
      :open="dialog === 'leave'"
      :title="t('Leave Parliament')"
      :action="{ kind: 'citizenship_release' }"
      :confirm-label="t('Leave and return my bond')"
      :context="[
        {
          label: t('Returned to you'),
          value: amount(bonded, capabilities.citizenshipAssetId),
        },
      ]"
      :blocked-reason="blockedReason"
      immediate
      @close="dialog = null"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import CivicActionDialog from "@/components/civic/CivicActionDialog.vue";
import CivicSteps, { type CivicStep } from "@/components/civic/CivicSteps.vue";
import BondHold from "@/components/parliament/BondHold.vue";
import { AppButton, StatusBadge } from "@/components/ui";
import { useCivicContext } from "@/composables/useCivicContext";
import type { ParliamentNextStep } from "@/composables/useParliamentNextStep";
import type { GovernanceCapabilitiesV1 } from "@/types/iroha";
import type {
  CitizenshipRelease,
  CivicAction,
  ParliamentAttempt,
  Referendum,
} from "@/types/parliament";
import type { UiTone } from "@/types/ui";
import {
  compareCanonicalQuantities,
  parseCanonicalQuantity,
  subtractCanonicalQuantities,
} from "@/utils/quantity";

const props = defineProps<{
  capabilities: GovernanceCapabilitiesV1;
  release: CitizenshipRelease | null;
  /** Spendable bond asset, or null while unknown. */
  balance: string | null;
  blockedReason: string;
  /** What a citizen can do next; null while that is not known. */
  next: ParliamentNextStep | null;
  referenda: readonly Referendum[];
  attempts: readonly ParliamentAttempt[];
}>();
defineEmits<{ next: []; "show-vote": [referendumId: string] }>();

const { t, amount } = useCivicContext();
const dialog = ref<"join" | "leave" | null>(null);

const isCitizen = computed(() => props.release?.is_citizen === true);
// A raised threshold removes voting rights but leaves the existing record
// available for top-up or release according to the ledger's blockers.
const hasBond = computed(() => props.release?.bonded_amount != null);
const bonded = computed(() => props.release?.bonded_amount ?? "0");
/** What is still missing from the bond the network requires now. */
const missing = computed(
  () =>
    subtractCanonicalQuantities(
      parseCanonicalQuantity(props.capabilities.citizenshipBondAmount),
      parseCanonicalQuantity(bonded.value),
    ) ?? "0",
);
const shortBond = computed(() => hasBond.value && !isCitizen.value);

/** An unread citizenship is neither yes nor no, so it is never shown as one. */
const badge = computed<{ label: string; tone: UiTone } | null>(() => {
  if (!props.release) {
    return props.blockedReason
      ? null
      : { label: t("Loading your citizenship…"), tone: "neutral" };
  }
  if (shortBond.value) return { label: t("Bond too low"), tone: "warning" };
  if (isCitizen.value) return { label: t("Citizen"), tone: "success" };
  return { label: t("Not a citizen yet"), tone: "neutral" };
});
const heading = computed(() => {
  if (shortBond.value) return t("Your bond needs a top-up");
  return isCitizen.value
    ? t("You have a voice in Parliament")
    : t("Have a say in how this network is run");
});
const lead = computed(() => {
  if (shortBond.value) {
    return t(
      "The network now asks for a larger bond. Add the difference to keep voting.",
    );
  }
  return isCitizen.value
    ? t(
        "You can vote, propose questions and be chosen by lot to serve on a body.",
      )
    : t(
        "Citizens vote on public questions, propose their own and can be chosen by lot to serve. You join by locking a refundable bond.",
      );
});

const joinAction = computed<CivicAction>(() => ({
  kind: "citizenship_bond",
  assetDefinitionId: props.capabilities.citizenshipAssetId,
  amount: props.capabilities.citizenshipBondAmount,
  currentAmount: bonded.value,
}));
/** How much more this wallet needs before it can lock the bond. */
const lacking = computed(() => {
  if (props.balance === null) return "";
  const balance = parseCanonicalQuantity(props.balance);
  const wanted = parseCanonicalQuantity(missing.value);
  return compareCanonicalQuantities(balance, wanted) < 0
    ? (subtractCanonicalQuantities(wanted, balance) ?? "")
    : "";
});
const joinBlockedReason = computed(() => {
  if (props.blockedReason) return props.blockedReason;
  return lacking.value
    ? t("This wallet needs {amount} for the bond, plus a small network fee.", {
        amount: amount(missing.value, props.capabilities.citizenshipAssetId),
      })
    : "";
});

const step = computed(() => {
  if (!props.release) return null;
  if (isCitizen.value) return props.next;
  const asset = props.capabilities.citizenshipAssetId;
  return {
    title: lacking.value
      ? t("Get {amount} more", { amount: amount(lacking.value, asset) })
      : hasBond.value
        ? t("Add {amount} to your bond", {
            amount: amount(missing.value, asset),
          })
        : t("Lock the bond and become a citizen"),
    detail:
      joinBlockedReason.value ||
      t("The bond stays yours. Only the network fee is spent."),
    button: "",
  };
});

const steps = computed<CivicStep[]>(() => {
  const asset = props.capabilities.citizenshipAssetId;
  const unknown = props.release === null;
  return [
    {
      label: shortBond.value
        ? t("Add to your bond")
        : isCitizen.value
          ? t("Citizen")
          : t("Become a citizen"),
      detail: hasBond.value
        ? t("{amount} locked", { amount: amount(bonded.value, asset) })
        : t("Lock {amount}", {
            amount: amount(props.capabilities.citizenshipBondAmount, asset),
          }),
      state: unknown ? "later" : isCitizen.value ? "done" : "now",
    },
    {
      label: t("Take part"),
      detail: t("Vote, propose, serve if chosen"),
      state: isCitizen.value ? "now" : "later",
    },
    {
      label: t("Leave Parliament"),
      detail: t("Your whole bond comes back"),
      state: "later",
    },
  ];
});
</script>

<style scoped>
.citizenship {
  position: relative;
  padding: var(--space-6);
  display: grid;
  grid-template-columns: minmax(0, 1.7fr) minmax(220px, 1fr);
  gap: var(--space-5) var(--space-6);
  overflow: clip;
}

.citizenship::before {
  content: "";
  position: absolute;
  inset-block-start: -40%;
  inset-inline-end: -12%;
  width: 52%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: var(--color-accent-soft);
  filter: blur(56px);
  pointer-events: none;
}

.citizenship > * {
  position: relative;
}

.citizenship-main {
  display: grid;
  justify-items: start;
  align-content: start;
  gap: var(--space-3);
}

.citizenship h2 {
  margin: var(--space-1) 0 0;
  font-size: clamp(1.4rem, 2.4vw, 1.9rem);
  line-height: 1.2;
  text-wrap: balance;
}

.citizenship p {
  margin: 0;
}

.citizenship-lead {
  max-width: 56ch;
  color: var(--color-text-muted);
}

.citizenship-facts {
  margin: 0;
  display: grid;
  align-content: center;
  gap: var(--space-4);
}

.citizenship-facts dt {
  color: var(--color-text-muted);
  font-size: 0.82rem;
}

.citizenship-facts dd {
  margin: 0;
  color: var(--color-text-strong);
  font-size: 1.15rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.citizenship-facts .citizenship-fact-note {
  color: var(--color-text-muted);
  font-size: 0.78rem;
  font-weight: 400;
}

.citizenship-next,
.citizenship-steps,
.citizenship-leave {
  grid-column: 1 / -1;
}

.citizenship-next {
  padding: var(--space-4) var(--space-5);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  border: 1px solid
    color-mix(in srgb, var(--color-accent) 30%, var(--color-border));
  border-radius: var(--radius-panel);
  background: color-mix(
    in srgb,
    var(--color-accent) 5%,
    var(--color-surface-raised)
  );
}

.citizenship-next-copy {
  min-width: 0;
  flex: 1 1 280px;
  display: grid;
  gap: 2px;
}

.citizenship-next-label {
  color: var(--color-accent);
  font-size: 0.78rem;
  font-weight: 700;
}

.citizenship-next-title {
  color: var(--color-text-strong);
  font-size: 1.05rem;
  font-weight: 700;
  overflow-wrap: anywhere;
}

.citizenship-next-detail {
  color: var(--color-text-muted);
  font-size: 0.88rem;
}

.citizenship-next-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.citizenship-leave {
  padding-block-start: var(--space-4);
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  border-block-start: 1px solid var(--color-border);
  color: var(--color-text-muted);
  font-size: 0.88rem;
}

.citizenship-leave > :first-child {
  min-width: 0;
  flex: 1 1 300px;
}

@media (max-width: 760px) {
  .citizenship {
    padding: var(--space-5);
    grid-template-columns: minmax(0, 1fr);
  }

  .citizenship-next {
    padding: var(--space-4);
  }
}
</style>
