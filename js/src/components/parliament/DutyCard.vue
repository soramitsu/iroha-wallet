<template>
  <article
    :id="`duty-${attempt.governance_attempt_id}`"
    class="duty card"
    tabindex="-1"
    :aria-labelledby="`duty-${attempt.governance_attempt_id}-title`"
  >
    <header class="duty-head">
      <div>
        <h3 :id="`duty-${attempt.governance_attempt_id}-title`">
          {{ proposalKind(attempt.proposal_kind) }}
        </h3>
        <p>
          {{ t("Now with: {stage}", { stage: stageLabel(attempt.stage) }) }}
        </p>
      </div>
      <StatusBadge :tone="status.tone">{{ status.label }}</StatusBadge>
    </header>

    <div class="duty-body">
      <div class="duty-part">
        <ul v-if="standing.length" class="duty-standing">
          <li v-for="line in standing" :key="line.body">
            <strong>{{ bodyLabel(line.body) }}</strong>
            <span>{{ line.text }}</span>
          </li>
        </ul>
        <ul v-if="attempt.actions.length" class="duty-actions">
          <li v-for="item in actions" :key="actionKey(item)">
            <strong>{{ actionTitle(item) }}</strong>
            <p v-if="actionHint(item)">{{ actionHint(item) }}</p>
            <BlockTime
              v-if="item.deadline_height"
              :height="item.deadline_height"
              :clock="clock"
              :fact="
                t('Possible until block {height}', {
                  height: count(item.deadline_height),
                })
              "
            />
            <div v-if="offered(item)" class="duty-buttons">
              <template v-if="item.kind === 'RECORD_INVITATION_RESPONSE'">
                <AppButton
                  size="sm"
                  data-testid="invitation-accept"
                  :disabled="Boolean(blockedReason)"
                  @click="$emit('respond', item, 'Accept')"
                >
                  {{ t("Accept seat") }}
                </AppButton>
                <AppButton
                  size="sm"
                  variant="secondary"
                  data-testid="invitation-decline"
                  :disabled="Boolean(blockedReason)"
                  @click="$emit('respond', item, 'Decline')"
                >
                  {{ t("Decline") }}
                </AppButton>
              </template>
              <AppButton
                v-else-if="item.kind === 'RECORD_ATTEMPT_ABSENCE'"
                size="sm"
                variant="secondary"
                data-testid="absence-record"
                :disabled="Boolean(blockedReason)"
                @click="$emit('absence', item)"
              >
                {{ t("I cannot take part") }}
              </AppButton>
              <AppButton
                v-else
                size="sm"
                data-testid="finding-endorse"
                :disabled="Boolean(blockedReason)"
                @click="$emit('endorse', item)"
              >
                {{ t("Endorse finding") }}
              </AppButton>
            </div>
          </li>
        </ul>
      </div>
      <CivicSteps
        class="duty-steps"
        stacked
        :label="t('How far this decision is')"
        :steps="steps"
      />
    </div>
  </article>
</template>

<script setup lang="ts">
import { computed } from "vue";
import BlockTime from "@/components/civic/BlockTime.vue";
import CivicSteps, { type CivicStep } from "@/components/civic/CivicSteps.vue";
import { AppButton, StatusBadge } from "@/components/ui";
import { useCivicActionCopy } from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type {
  LedgerClock,
  ParliamentActionKind,
  ParliamentAttempt,
  ParliamentMemberAction,
} from "@/types/parliament";

/** One Parliament decision: what is asked of this wallet, and how far it is. */
const props = defineProps<{
  attempt: ParliamentAttempt;
  clock: LedgerClock;
  blockedReason: string;
}>();
defineEmits<{
  respond: [item: ParliamentMemberAction, decision: "Accept" | "Decline"];
  absence: [item: ParliamentMemberAction];
  endorse: [item: ParliamentMemberAction];
}>();

const { t, count } = useCivicContext();
const { bodyLabel, bodyStatus, stageLabel, attemptStatus, proposalKind } =
  useCivicActionCopy();
const status = computed(() => attemptStatus(props.attempt.status));

/** What needs an answer comes first; an absence is only for an exception. */
const ORDER: readonly ParliamentActionKind[] = [
  "RECORD_INVITATION_RESPONSE",
  "ENDORSE_PUBLIC_FINDING",
  "REGISTER_BALLOT_PARTICIPANT",
  "RECORD_ATTEMPT_ABSENCE",
  "RECORD_BALLOT_DROPOUT",
];
const actions = computed(() =>
  [...props.attempt.actions].sort(
    (left, right) => ORDER.indexOf(left.kind) - ORDER.indexOf(right.kind),
  ),
);
const actionKey = (item: ParliamentMemberAction) =>
  `${item.kind}:${item.body}:${item.election_attempt_id ?? item.body_instance_id ?? item.ballot_attempt_id}`;
/** The private ballot needs its own client, so its actions are only explained. */
const offered = (item: ParliamentMemberAction) =>
  item.kind !== "REGISTER_BALLOT_PARTICIPANT" &&
  item.kind !== "RECORD_BALLOT_DROPOUT";
const isAlternate = (item: ParliamentMemberAction) =>
  props.attempt.own_invitations.some(
    (invitation) =>
      invitation.election_attempt_id === item.election_attempt_id &&
      invitation.rank === "ALTERNATE",
  );

const actionTitle = (item: ParliamentMemberAction) => {
  const body = bodyLabel(item.body);
  switch (item.kind) {
    case "RECORD_INVITATION_RESPONSE":
      return isAlternate(item)
        ? t("You are a stand-in for the {body}", { body })
        : t("You were chosen for the {body}", { body });
    case "RECORD_ATTEMPT_ABSENCE":
      return t("Tell the {body} if you cannot take part", { body });
    case "ENDORSE_PUBLIC_FINDING":
      return t("Endorse the finding of the {body}", { body });
    case "REGISTER_BALLOT_PARTICIPANT":
      return t("Register for the private ballot of the {body}", { body });
    case "RECORD_BALLOT_DROPOUT":
      return t("Leave the private ballot of the {body}", { body });
  }
};
const actionHint = (item: ParliamentMemberAction) => {
  switch (item.kind) {
    case "RECORD_INVITATION_RESPONSE":
      return isAlternate(item)
        ? t(
            "You get the seat only if a chosen citizen declines or does not answer.",
          )
        : t("Serving is voluntary. Your bond stays locked while you serve.");
    case "ENDORSE_PUBLIC_FINDING":
      return t("Read the finding that your body agreed on, then confirm it.");
    case "REGISTER_BALLOT_PARTICIPANT":
    case "RECORD_BALLOT_DROPOUT":
      return t(
        "This wallet cannot take part in private ballots yet, so you cannot do this here.",
      );
    default:
      return "";
  }
};

/** Where this wallet stands in each body, once nothing more is asked of it. */
const standing = computed(() => {
  const { own_seats, own_invitations, actions: open } = props.attempt;
  const seats = own_seats.map((seat) => ({
    body: seat.body,
    text: seat.absent
      ? t("You recorded your absence")
      : seat.endorsed_result_root
        ? t("You endorsed a result")
        : t("You have a seat"),
  }));
  const invitations = own_invitations
    .filter(
      (invitation) =>
        !own_seats.some((seat) => seat.body === invitation.body) &&
        !open.some(
          (item) => item.election_attempt_id === invitation.election_attempt_id,
        ),
    )
    .map(({ body, rank, response }) => ({
      body,
      text:
        response === "DECLINED"
          ? t("You declined this seat")
          : response === null
            ? t("You did not answer in time")
            : rank === "ALTERNATE"
              ? t(
                  "You are a stand-in. You get a seat if a chosen citizen does not take it.",
                )
              : t("You accepted. The body forms when the invitations close."),
    }));
  return [...seats, ...invitations];
});

const FAILED: ReadonlySet<string> = new Set([
  "REJECTED",
  "NO_QUORUM",
  "NO_RESULT",
  "SUPERSEDED",
]);
const steps = computed<CivicStep[]>(() =>
  props.attempt.bodies.map(({ body, body_status, deliberation_phase }) => ({
    label: bodyLabel(body),
    detail: bodyStatus(body_status, deliberation_phase),
    state:
      body_status === null
        ? "later"
        : body_status === "APPROVED"
          ? "done"
          : FAILED.has(body_status)
            ? "stopped"
            : "now",
  })),
);
</script>

<style scoped>
.duty {
  padding: var(--space-5);
  display: grid;
  gap: var(--space-4);
  scroll-margin-block: var(--space-5);
}

.duty:focus-visible {
  outline: 3px solid color-mix(in srgb, var(--color-focus) 60%, transparent);
  outline-offset: 2px;
}

.duty-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

.duty h3,
.duty p,
.duty ul {
  margin: 0;
}

.duty h3 {
  font-size: 1.12rem;
  overflow-wrap: anywhere;
}

.duty p,
.duty-standing span {
  color: var(--color-text-muted);
  font-size: 0.85rem;
}

.duty-body {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 300px), 1fr));
  gap: var(--space-4) var(--space-6);
}

.duty-part,
.duty ul {
  display: grid;
  align-content: start;
  gap: var(--space-3);
}

.duty ul {
  padding: 0;
  list-style: none;
}

.duty-actions li {
  padding: var(--space-4);
  display: grid;
  gap: var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-control);
  background: var(--color-surface-soft);
  font-size: 0.85rem;
}

.duty-actions strong {
  color: var(--color-text-strong);
  font-size: 0.95rem;
}

.duty-standing li {
  display: grid;
  gap: 2px;
}

.duty-buttons {
  margin-block-start: var(--space-1);
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.duty-steps {
  align-self: start;
}
</style>
