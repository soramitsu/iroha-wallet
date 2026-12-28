<template>
  <div class="duties">
    <DutyCard
      v-for="attempt in mine"
      :key="attempt.governance_attempt_id"
      :attempt="attempt"
      :clock="clock"
      :blocked-reason="blockedReason"
      @respond="(item, decision) => respond(attempt, item, decision)"
      @absence="(item) => recordAbsence(attempt, item)"
      @endorse="(item) => startEndorsement(attempt, item)"
    />

    <p v-if="!mine.length" class="duties-empty">
      <strong>{{ t("No duties right now") }}</strong>
      {{
        t(
          "Parliament bodies are filled by lot from all citizens. If you are chosen, your invitation appears here.",
        )
      }}
    </p>

    <details v-if="others.length" class="duty-others">
      <summary>
        {{
          t("Other Parliament decisions ({count})", { count: others.length })
        }}
      </summary>
      <ul>
        <li v-for="attempt in others" :key="attempt.governance_attempt_id">
          <span>{{ proposalKind(attempt.proposal_kind) }}</span>
          <span>{{ stageLabel(attempt.stage) }}</span>
          <StatusBadge :tone="attemptStatus(attempt.status).tone">
            {{ attemptStatus(attempt.status).label }}
          </StatusBadge>
        </li>
      </ul>
    </details>

    <CivicActionDialog
      :open="direct !== null"
      :title="directTitle"
      :action="direct"
      :confirm-label="directConfirm"
      :blocked-reason="blockedReason"
      :context="direct?.kind === 'absence_record' ? directBody : []"
      immediate
      @close="direct = null"
    />
    <CivicActionDialog
      :open="endorsing !== null"
      :title="t('Endorse finding')"
      :description="
        t(
          'Your body agreed on one written finding. Choose exactly the same file as the other members.',
        )
      "
      :action="endorsement"
      :confirm-label="t('Endorse')"
      :blocked-reason="blockedReason"
      :context="directBody"
      @close="endorsing = null"
    >
      <EvidencePicker v-model="finding" :label="t('Finding file')" :limit="1" />
      <FieldGroup
        :for-id="referenceId"
        :label="t('Or paste the result reference')"
        :error="
          reference && !endorsement
            ? t('This needs 64 characters from 0 to 9 and a to f.')
            : ''
        "
      >
        <template #default="{ describedby }">
          <input
            :id="referenceId"
            v-model.trim="reference"
            type="text"
            class="mono"
            autocomplete="off"
            spellcheck="false"
            :disabled="finding.length > 0"
            :aria-describedby="describedby"
          />
        </template>
      </FieldGroup>
    </CivicActionDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useId } from "vue";
import CivicActionDialog from "@/components/civic/CivicActionDialog.vue";
import EvidencePicker from "@/components/civic/EvidencePicker.vue";
import DutyCard from "@/components/parliament/DutyCard.vue";
import { FieldGroup, StatusBadge } from "@/components/ui";
import { useCivicActionCopy } from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type {
  CivicAction,
  LedgerClock,
  ParliamentAttempt,
  ParliamentMemberAction,
} from "@/types/parliament";
import type { EvidenceFile } from "@/utils/evidenceFiles";
import { hashLiteralToHex } from "@/utils/irohaHash";

const props = defineProps<{
  attempts: readonly ParliamentAttempt[];
  clock: LedgerClock;
  blockedReason: string;
}>();

const { t } = useCivicContext();
const { bodyLabel, stageLabel, attemptStatus, proposalKind } =
  useCivicActionCopy();
const referenceId = `finding-${useId().replace(/[^a-zA-Z0-9_-]/gu, "")}`;

const isOver = (attempt: ParliamentAttempt) =>
  attempt.status !== "ACTIVE" && attempt.status !== "CERTIFIED";
/** A decision that is over asks nothing more of anyone, so it moves down. */
const concernsMe = (attempt: ParliamentAttempt) =>
  !isOver(attempt) &&
  (attempt.own_seats.length > 0 ||
    attempt.own_invitations.length > 0 ||
    attempt.actions.length > 0);
/** The nearest answer first; an attempt that asks nothing has no deadline. */
const urgency = (attempt: ParliamentAttempt): bigint | null => {
  const heights = attempt.actions
    .filter(
      (item) =>
        item.kind === "RECORD_INVITATION_RESPONSE" ||
        item.kind === "ENDORSE_PUBLIC_FINDING",
    )
    .map((item) => BigInt(item.deadline_height ?? "18446744073709551615"));
  return heights.length
    ? heights.reduce((least, height) => (height < least ? height : least))
    : null;
};
const mine = computed(() =>
  props.attempts.filter(concernsMe).sort((left, right) => {
    const [first, second] = [urgency(left), urgency(right)];
    if (first === null || second === null) {
      return (
        Number(first === null) - Number(second === null) ||
        right.actions.length - left.actions.length
      );
    }
    return first < second ? -1 : first > second ? 1 : 0;
  }),
);
const others = computed(() =>
  props.attempts.filter((attempt) => !concernsMe(attempt)),
);

const direct = ref<Extract<
  CivicAction,
  { kind: "invitation_respond" | "absence_record" }
> | null>(null);
const accepting = computed(
  () =>
    direct.value?.kind === "invitation_respond" &&
    direct.value.decision === "Accept",
);
const directTitle = computed(() => {
  if (direct.value?.kind === "absence_record") return t("I cannot take part");
  return accepting.value ? t("Accept seat") : t("Decline seat");
});
const directConfirm = computed(() => {
  if (direct.value?.kind === "absence_record") return t("Record my absence");
  return accepting.value ? t("Accept seat") : t("Decline seat");
});
/** The signed instruction names a seat by its ID; people know it by its body. */
const subjectBody = ref("");
const directBody = computed(() => [
  { label: t("Body"), value: bodyLabel(subjectBody.value) },
]);
const respond = (
  attempt: ParliamentAttempt,
  item: ParliamentMemberAction,
  decision: "Accept" | "Decline",
) => {
  if (!item.election_attempt_id) return;
  direct.value = {
    kind: "invitation_respond",
    attemptId: attempt.governance_attempt_id,
    electionAttemptId: item.election_attempt_id,
    body: item.body,
    decision,
  };
};
const recordAbsence = (
  attempt: ParliamentAttempt,
  item: ParliamentMemberAction,
) => {
  if (!item.body_instance_id || !item.assignment_id) return;
  subjectBody.value = item.body;
  direct.value = {
    kind: "absence_record",
    attemptId: attempt.governance_attempt_id,
    bodyInstanceId: item.body_instance_id,
    assignmentId: item.assignment_id,
  };
};

const endorsing = ref<{ attemptId: string; bodyInstanceId: string } | null>(
  null,
);
const finding = ref<EvidenceFile[]>([]);
const reference = ref("");
const startEndorsement = (
  attempt: ParliamentAttempt,
  item: ParliamentMemberAction,
) => {
  if (!item.body_instance_id) return;
  subjectBody.value = item.body;
  finding.value = [];
  reference.value = "";
  endorsing.value = {
    attemptId: attempt.governance_attempt_id,
    bodyInstanceId: item.body_instance_id,
  };
};
const endorsement = computed<CivicAction | null>(() => {
  if (!endorsing.value) return null;
  const root = finding.value[0]
    ? hashLiteralToHex(finding.value[0].hash)
    : reference.value.toLowerCase();
  // The ledger never accepts an all-zero result.
  if (!/^[0-9a-f]{64}$/u.test(root) || /^0+$/u.test(root)) return null;
  return { kind: "finding_endorse", ...endorsing.value, resultRoot: root };
});
</script>

<style scoped>
.duties {
  display: grid;
  gap: var(--space-4);
}

.duties-empty {
  margin: 0;
  color: var(--color-text-muted);
}

.duties-empty strong {
  display: block;
  color: var(--color-text);
}

.duty-others {
  color: var(--color-text-muted);
  font-size: 0.85rem;
}

.duty-others summary {
  cursor: pointer;
}

.duty-others ul {
  margin: var(--space-3) 0 0;
  padding: 0;
  display: grid;
  list-style: none;
}

.duty-others li {
  padding-block: var(--space-2);
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr) auto;
  align-items: center;
  gap: var(--space-3);
  overflow-wrap: anywhere;
}

.duty-others li + li {
  border-block-start: 1px solid var(--color-border);
}

.duty-others li > :first-child {
  color: var(--color-text);
}
</style>
