<template>
  <article class="case card" :data-status="escrow.status">
    <header class="case-head">
      <p class="case-role">{{ roleLabel }}</p>
      <StatusBadge :tone="status.tone" :dot="!finished">
        {{ status.label }}
      </StatusBadge>
      <h3 :style="{ '--digits': total.length }">{{ total }}</h3>
    </header>

    <div v-if="guidance" class="case-turn" :class="{ mine: guidance.mine }">
      <strong>{{
        guidance.mine ? t("Your move") : t("Nothing needs you right now")
      }}</strong>
      <p>{{ guidance.text }}</p>
      <CaseCode v-if="handOver" :code="escrow.escrow_id" full />
    </div>
    <p v-else-if="!marketplace" class="case-lock-note">{{ lockNote }}</p>

    <CivicSteps
      v-if="marketplace"
      :label="t('How far this sale is')"
      :steps="steps"
    />
    <dl v-if="facts.length" class="case-facts">
      <div v-for="fact in facts" :key="fact.label">
        <dt>{{ fact.label }}</dt>
        <dd :class="{ mono: fact.account }">{{ fact.value }}</dd>
      </div>
    </dl>

    <div v-if="escrow.resolution" class="case-ruling">
      <p>{{ t("Decision of the court") }}</p>
      <dl>
        <div>
          <dt>{{ t("Buyer receives") }}</dt>
          <dd>
            {{
              amount(escrow.resolution.buyer_amount, escrow.asset_definition_id)
            }}
          </dd>
        </div>
        <div>
          <dt>{{ t("Seller receives") }}</dt>
          <dd>
            {{
              amount(
                escrow.resolution.seller_amount,
                escrow.asset_definition_id,
              )
            }}
          </dd>
        </div>
      </dl>
    </div>

    <InlineAlert v-if="ownDispute" tone="warning">
      <p>
        {{
          t(
            "You are part of this case. Let another court member decide it to keep the court fair.",
          )
        }}
      </p>
    </InlineAlert>

    <footer v-if="orderedActions.length" class="case-actions">
      <AppButton
        v-for="kind in orderedActions"
        :key="kind"
        size="sm"
        :variant="kind === primaryAction ? 'primary' : 'secondary'"
        :disabled="Boolean(blockedReason)"
        :data-testid="`case-${kind.toLowerCase().replaceAll('_', '-')}`"
        @click="$emit('act', kind)"
      >
        {{ actionLabel(kind) }}
      </AppButton>
    </footer>

    <details class="case-details">
      <summary>{{ t("Case details") }}</summary>
      <div class="case-details-body">
        <CaseCode v-if="!handOver" :code="escrow.escrow_id" full />
        <dl class="case-parties">
          <div>
            <dt>{{ t("Seller") }}</dt>
            <dd class="mono">{{ party(escrow.seller) }}</dd>
          </div>
          <div>
            <dt>{{ t("Buyer") }}</dt>
            <dd class="mono">
              {{ escrow.buyer ? party(escrow.buyer) : t("Nobody yet") }}
            </dd>
          </div>
        </dl>
        <template v-if="evidence.length">
          <p class="case-evidence-title">
            {{
              t("Evidence files on record: {count}", { count: evidence.length })
            }}
          </p>
          <EvidencePicker
            v-model="checked"
            :label="t('Check a file against this case')"
            :limit="1"
          />
          <p
            v-if="checked[0]"
            class="case-match"
            :class="matches ? 'good' : 'bad'"
            role="status"
            data-testid="evidence-match"
          >
            {{
              matches
                ? t("This is exactly one of the files on record.")
                : t("This file is not on record. Even a small change counts.")
            }}
          </p>
        </template>
      </div>
    </details>
  </article>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import EvidencePicker from "@/components/civic/EvidencePicker.vue";
import CivicSteps, { type CivicStep } from "@/components/civic/CivicSteps.vue";
import CaseCode from "@/components/courts/CaseCode.vue";
import { AppButton, InlineAlert, StatusBadge } from "@/components/ui";
import { useCivicActionCopy } from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type { EscrowActionKind, EscrowCase } from "@/types/parliament";
import type { EvidenceFile } from "@/utils/evidenceFiles";

const props = defineProps<{
  escrow: EscrowCase;
  blockedReason: string;
  /** Shown to a court member who decides, not to a buyer or a seller. */
  docket?: boolean;
}>();
defineEmits<{ act: [kind: EscrowActionKind] }>();

const { t, amount, count, dateTime, ledgerTime, shortId, accountId } =
  useCivicContext();
const { escrowStatus } = useCivicActionCopy();
const checked = ref<EvidenceFile[]>([]);

const FINISHED: ReadonlySet<EscrowCase["status"]> = new Set([
  "RELEASED",
  "CANCELLED",
  "RESOLVED",
  "DRAWN_DOWN",
  "EXPIRED",
]);
const marketplace = computed(() => props.escrow.kind === "MARKETPLACE");
const finished = computed(() => FINISHED.has(props.escrow.status));
const status = computed(() => escrowStatus(props.escrow.status));
const total = computed(() =>
  amount(props.escrow.amount, props.escrow.asset_definition_id),
);
const roleLabel = computed(() => {
  if (!marketplace.value) return t("Locked funds");
  switch (props.escrow.caller_role) {
    case "SELLER":
      return t("You are selling");
    case "BUYER":
      return t("You are buying");
    default:
      return props.escrow.status === "OPEN" ? t("For sale") : t("Dispute");
  }
});
const party = (account: string) =>
  account === accountId.value ? t("You") : shortId(account);

const decides = computed(() =>
  props.escrow.actions.includes("RESOLVE_ESCROW_DISPUTE"),
);

/** A step that has happened reads as a fact; one still to come, as a task. */
const steps = computed<CivicStep[]>(() => {
  const {
    status: state,
    created_at_ms,
    accepted_at_ms,
    payment_sent_at_ms,
    disputed_at_ms,
    closed_at_ms,
  } = props.escrow;
  const step = (done: string, todo: string, time: string | null) => ({
    label: time ? done : todo,
    time,
  });
  const joined = step(t("Buyer joined"), t("Buyer accepts"), accepted_at_ms);
  const paid = step(t("Payment sent"), t("Buyer pays"), payment_sent_at_ms);
  const list = [step(t("Funds locked"), t("Funds locked"), created_at_ms)];
  if (state === "CANCELLED") {
    if (accepted_at_ms) list.push(joined);
    list.push(step(t("Cancelled"), t("Cancelled"), closed_at_ms));
  } else if (disputed_at_ms) {
    list.push(joined);
    // A dispute can open before the buyer pays; that step never happens then.
    if (payment_sent_at_ms) list.push(paid);
    list.push(
      step(t("Sent to court"), t("Sent to court"), disputed_at_ms),
      step(t("Decided"), t("Court decides"), closed_at_ms),
    );
  } else {
    list.push(
      joined,
      paid,
      step(t("Funds released"), t("Seller releases the funds"), closed_at_ms),
    );
  }
  const next = list.findIndex(({ time }) => !time);
  return list.map(({ label, time }, index) => ({
    label,
    detail: time ? ledgerTime(time) : "",
    state: time
      ? state === "CANCELLED" && index === list.length - 1
        ? "stopped"
        : "done"
      : index === next
        ? "now"
        : "later",
  }));
});

/** Whose move it is, in one sentence. */
const guidance = computed<{ mine: boolean; text: string } | null>(() => {
  if (!marketplace.value) return null;
  const { status: state, caller_role: role } = props.escrow;
  switch (state) {
    case "OPEN":
      return role === "SELLER"
        ? {
            mine: true,
            text: t(
              "Send the case code to your buyer. You can cancel until they pay.",
            ),
          }
        : {
            mine: true,
            text: t(
              "Accept to become the buyer. The funds are already locked for you.",
            ),
          };
    case "ACCEPTED":
      return role === "BUYER"
        ? {
            mine: true,
            text: t(
              "Pay the seller as you agreed, then mark the payment as sent.",
            ),
          }
        : {
            mine: false,
            text: t("The buyer now pays you directly, outside this wallet."),
          };
    case "PAYMENT_SENT":
      return role === "SELLER"
        ? {
            mine: true,
            text: t("Check that the payment arrived, then release the funds."),
          }
        : {
            mine: false,
            text: t(
              "The seller checks your payment. If nothing happens, you can go to court.",
            ),
          };
    case "DISPUTED":
      return decides.value && role === null
        ? {
            mine: true,
            text: t(
              "Look at the evidence from both sides, then decide who gets what.",
            ),
          }
        : {
            mine: false,
            text: t("The funds are frozen until a court member decides."),
          };
    default:
      return null;
  }
});
/** The buyer cannot start without the code, so it stands where it is needed. */
const handOver = computed(
  () =>
    marketplace.value &&
    props.escrow.status === "OPEN" &&
    props.escrow.caller_role === "SELLER",
);

const lockNote = computed(() =>
  props.escrow.kind === "CONDITIONAL"
    ? t(
        "These funds are paid out when agreed conditions are met. This wallet shows the lock but cannot change it.",
      )
    : t(
        "These funds are locked under a separate agreement. This wallet shows the lock but cannot change it.",
      ),
);
type Fact = { label: string; value: string; account?: boolean };
const partyFact = (label: string, account: string | null): Fact => ({
  label,
  value: account ? party(account) : "",
  account: account !== accountId.value,
});
const facts = computed<Fact[]>(() => {
  const { escrow } = props;
  if (props.docket) {
    return [
      partyFact(t("Seller"), escrow.seller),
      partyFact(t("Buyer"), escrow.buyer),
      {
        label: t("Evidence files"),
        value: count(String(evidence.value.length)),
      },
    ].filter((fact) => fact.value);
  }
  if (marketplace.value) return [];
  return [
    {
      label: t("Still locked"),
      value: amount(escrow.remaining_amount, escrow.asset_definition_id),
    },
    {
      label: finished.value ? t("Ended") : t("Lock ends"),
      value: finished.value
        ? escrow.closed_at_ms
          ? dateTime(Number(escrow.closed_at_ms))
          : ""
        : escrow.expires_at_ms
          ? dateTime(Number(escrow.expires_at_ms))
          : t("No end date"),
    },
    {
      label: t("Conditions"),
      value: escrow.condition_count
        ? count(String(escrow.condition_count))
        : "",
    },
    partyFact(t("Who can pay out"), escrow.release_authority),
  ].filter((fact) => fact.value);
});

/**
 * The ledger lets a court member rule on their own case. The wallet offers that
 * in the docket only, behind a warning, and never among their own cases.
 */
const ownDispute = computed(
  () => props.docket && decides.value && props.escrow.caller_role !== null,
);
const evidence = computed(() => [
  ...props.escrow.evidence_hashes,
  ...(props.escrow.resolution?.evidence_hashes ?? []),
]);
const matches = computed(
  () =>
    checked.value[0] !== undefined &&
    evidence.value.includes(checked.value[0].hash),
);

const ACTION_ORDER: readonly EscrowActionKind[] = [
  "OPEN_ESCROW_DISPUTE",
  "CANCEL_ASSET_ESCROW",
  "ACCEPT_ASSET_ESCROW",
  "MARK_ESCROW_PAYMENT_SENT",
  "RELEASE_ASSET_ESCROW",
  "RESOLVE_ESCROW_DISPUTE",
];
const orderedActions = computed(() =>
  ACTION_ORDER.filter(
    (kind) =>
      props.escrow.actions.includes(kind) &&
      (kind !== "RESOLVE_ESCROW_DISPUTE" ||
        props.docket ||
        props.escrow.caller_role === null),
  ),
);
/** The step that moves a normal sale forward; leaving it is never primary. */
const primaryAction = computed(() =>
  ownDispute.value
    ? undefined
    : orderedActions.value.find(
        (kind) =>
          kind !== "OPEN_ESCROW_DISPUTE" && kind !== "CANCEL_ASSET_ESCROW",
      ),
);
const actionLabel = (kind: EscrowActionKind) =>
  ({
    ACCEPT_ASSET_ESCROW: t("Accept as buyer"),
    MARK_ESCROW_PAYMENT_SENT: t("I have paid"),
    RELEASE_ASSET_ESCROW: t("Release funds to buyer"),
    CANCEL_ASSET_ESCROW: t("Cancel sale"),
    OPEN_ESCROW_DISPUTE: t("Go to court"),
    RESOLVE_ESCROW_DISPUTE: t("Decide this case"),
  })[kind];
</script>

<style scoped>
.case {
  padding: var(--space-5);
  display: grid;
  align-content: start;
  gap: var(--space-4);
}

.case[data-status="DISPUTED"] {
  border-color: color-mix(
    in srgb,
    var(--color-warning) 40%,
    var(--color-border)
  );
}

.case-head {
  container-type: inline-size;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2) var(--space-3);
}

.case p,
.case h3,
.case-ruling dl,
.case-facts {
  margin: 0;
}

.case-role,
.case-lock-note {
  color: var(--color-text-muted);
  font-size: 0.85rem;
}

/* An amount is never rounded, so a long one gets smaller instead of breaking. */
.case-head h3 {
  /* The length of the amount; the template sets the real one. */
  --digits: 12;
  flex-basis: 100%;
  font-size: clamp(0.8rem, calc(150cqi / var(--digits)), 1.45rem);
  line-height: 1.3;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.case-turn {
  padding: var(--space-3) var(--space-4);
  display: grid;
  gap: 2px;
  border-inline-start: 3px solid var(--color-border-strong);
  border-radius: var(--radius-control);
  color: var(--color-text-muted);
  background: var(--color-surface-soft);
  font-size: 0.9rem;
}

.case-turn strong {
  font-size: 0.78rem;
}

.case-turn.mine {
  border-color: var(--color-accent);
  color: var(--color-text);
  background: color-mix(
    in srgb,
    var(--color-accent) 7%,
    var(--color-surface-raised)
  );
}

.case-turn.mine strong {
  color: var(--color-accent);
}

.case-ruling {
  padding: var(--space-4);
  display: grid;
  gap: var(--space-3);
  border-radius: var(--radius-panel);
  background: var(--color-surface-inset);
}

.case-ruling p {
  font-weight: 650;
}

.case-ruling dl,
.case-facts,
.case-parties {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(130px, 1fr));
  gap: var(--space-3) var(--space-4);
}

.case-ruling dt,
.case-facts dt,
.case-parties dt {
  color: var(--color-text-muted);
  font-size: 0.78rem;
}

.case-ruling dd,
.case-facts dd,
.case-parties dd {
  margin: 0;
  overflow-wrap: anywhere;
}

.case-ruling dd {
  color: var(--color-text-strong);
  font-weight: 700;
}

.case-facts {
  font-size: 0.88rem;
}

/* A shortened account ID has to stay on one line in the narrowest column. */
.case-facts dd.mono {
  font-size: 0.78rem;
  line-height: 1.9;
}

.case-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
}

.case-details summary {
  color: var(--color-text-muted);
  cursor: pointer;
  font-size: 0.82rem;
}

.case-details-body {
  margin-block-start: var(--space-3);
  display: grid;
  gap: var(--space-4);
}

.case-parties {
  margin: 0;
  font-size: 0.85rem;
}

.case-evidence-title {
  font-weight: 650;
}

.case-match.good {
  color: var(--color-success);
}

.case-match.bad {
  color: var(--color-danger);
}
</style>
