<template>
  <section class="new-account card" aria-labelledby="new-account-heading">
    <h2 id="new-account-heading">
      {{ t("Your account is not on this network yet") }}
    </h2>
    <p class="new-account-lead">
      {{
        t(
          "It joins when this wallet receives its first funds. Until then the network does not answer this wallet or accept its signature.",
        )
      }}
    </p>
    <div class="new-account-next">
      <div class="new-account-copy">
        <p class="new-account-label">{{ t("Your next step") }}</p>
        <p class="new-account-title">{{ t("Receive funds") }}</p>
        <p class="new-account-detail">{{ detail }}</p>
      </div>
      <div class="new-account-actions">
        <AppButton
          variant="secondary"
          data-testid="new-account-check"
          :loading="checking"
          @click="$emit('check')"
        >
          {{ t("Check again") }}
        </AppButton>
        <AppButton to="/receive" data-testid="new-account-receive">
          {{ t("Receive") }}
        </AppButton>
      </div>
    </div>
    <CivicSteps v-if="steps.length" :label="stepsLabel" :steps="steps" />
  </section>
</template>

<script setup lang="ts">
import CivicSteps, { type CivicStep } from "@/components/civic/CivicSteps.vue";
import { AppButton } from "@/components/ui";
import { useCivicContext } from "@/composables/useCivicContext";

/** A new wallet: the ledger holds no account to answer or to charge a fee to. */
withDefaults(
  defineProps<{
    /** What the first funds open up on this page. */
    detail: string;
    checking: boolean;
    steps?: readonly CivicStep[];
    stepsLabel?: string;
  }>(),
  { steps: () => [], stepsLabel: "" },
);
defineEmits<{ check: [] }>();

const { t } = useCivicContext();
</script>

<style scoped>
.new-account {
  padding: var(--space-6);
  display: grid;
  gap: var(--space-4);
}

.new-account h2 {
  margin: 0;
  font-size: clamp(1.4rem, 2.4vw, 1.9rem);
  line-height: 1.2;
  text-wrap: balance;
}

.new-account p {
  margin: 0;
}

.new-account-lead {
  max-width: 62ch;
  color: var(--color-text-muted);
}

.new-account-next {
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

.new-account-copy {
  min-width: 0;
  flex: 1 1 280px;
  display: grid;
  gap: 2px;
}

.new-account-label {
  color: var(--color-accent);
  font-size: 0.78rem;
  font-weight: 700;
}

.new-account-title {
  color: var(--color-text-strong);
  font-size: 1.05rem;
  font-weight: 700;
}

.new-account-detail {
  color: var(--color-text-muted);
  font-size: 0.88rem;
}

.new-account-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

@media (max-width: 760px) {
  .new-account {
    padding: var(--space-5);
  }

  .new-account-next {
    padding: var(--space-4);
  }
}
</style>
