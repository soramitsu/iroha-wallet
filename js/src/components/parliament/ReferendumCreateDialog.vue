<template>
  <CivicActionDialog
    :open="open"
    :title="t('Propose a question')"
    :description="
      t('Every citizen can vote on it. The result is recorded on the ledger.')
    "
    :action="action"
    :confirm-label="t('Publish question')"
    :blocked-reason="blockedReason"
    :clock="clock"
    @close="$emit('close')"
  >
    <FieldGroup
      :for-id="`${id}-title`"
      :label="t('Title')"
      :error="touched.title ? problemText(titleProblem) : ''"
    >
      <template #default="{ describedby }">
        <input
          :id="`${id}-title`"
          v-model="title"
          type="text"
          autocomplete="off"
          data-testid="referendum-title"
          :placeholder="t('Keep the park lights on')"
          :aria-describedby="describedby"
          @blur="touched.title = true"
        />
      </template>
    </FieldGroup>
    <FieldGroup
      :for-id="`${id}-question`"
      :label="t('Question')"
      :description="t('Ask one thing that can be answered with Aye or Nay.')"
      :error="touched.question ? problemText(questionProblem) : ''"
    >
      <template #default="{ describedby }">
        <textarea
          :id="`${id}-question`"
          v-model="question"
          rows="4"
          data-testid="referendum-question"
          :aria-describedby="describedby"
          @blur="touched.question = true"
        ></textarea>
      </template>
    </FieldGroup>
    <div class="create-dates">
      <FieldGroup :for-id="`${id}-start`" :label="t('Voting starts')">
        <select :id="`${id}-start`" v-model="startIndex">
          <option v-for="(height, index) in starts" :key="index" :value="index">
            {{
              index === 0
                ? t("Soon, in about {time}", { time: untilHeight(height) })
                : t("In about {time}", { time: untilHeight(height) })
            }}
          </option>
        </select>
      </FieldGroup>
      <FieldGroup :for-id="`${id}-length`" :label="t('Open for')">
        <select :id="`${id}-length`" v-model="length">
          <option v-for="blocks in lengths" :key="blocks" :value="blocks">
            {{ blocksDuration(BigInt(blocks), clock) }}
          </option>
        </select>
      </FieldGroup>
    </div>
    <div v-if="schedule" class="create-schedule">
      <dl>
        <div>
          <dt>{{ t("Voting opens") }}</dt>
          <dd><BlockTime :height="schedule.start" :clock="clock" /></dd>
        </div>
        <div>
          <dt>{{ t("Voting closes") }}</dt>
          <dd><BlockTime :height="schedule.end" :clock="clock" /></dd>
        </div>
      </dl>
      <p>
        {{
          t(
            "The blocks are exact. The times are estimates and move a little with block speed.",
          )
        }}
      </p>
    </div>
  </CivicActionDialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, useId, watch } from "vue";
import BlockTime from "@/components/civic/BlockTime.vue";
import CivicActionDialog from "@/components/civic/CivicActionDialog.vue";
import { FieldGroup } from "@/components/ui";
import { useCivicContext } from "@/composables/useCivicContext";
import type {
  CivicAction,
  LedgerClock,
  ReferendumCreation,
} from "@/types/parliament";
import {
  closingHeight,
  referendumTextProblem,
  startHeightOptions,
  votingLengthOptions,
  type ReferendumTextProblem,
} from "@/utils/referendumSchedule";

const props = defineProps<{
  open: boolean;
  creation: ReferendumCreation;
  clock: LedgerClock;
  blockedReason: string;
}>();
defineEmits<{ close: [] }>();

const { t, blocksDuration } = useCivicContext();
const id = `referendum-${useId().replace(/[^a-zA-Z0-9_-]/gu, "")}`;
const title = ref("");
const question = ref("");
const startIndex = ref(0);
const length = ref("");
const touched = reactive({ title: false, question: false });

const starts = computed(() =>
  startHeightOptions(props.creation, props.clock).map(String),
);
const lengths = computed(() =>
  votingLengthOptions(props.creation, props.clock).map(String),
);
/** The heights move with every refresh, so the choice is a place in the list. */
const start = computed(
  () => starts.value[Math.min(startIndex.value, starts.value.length - 1)] ?? "",
);
const schedule = computed(() =>
  start.value && length.value
    ? {
        start: start.value,
        end: String(closingHeight(BigInt(start.value), BigInt(length.value))),
      }
    : null,
);
const untilHeight = (height: string) =>
  blocksDuration(
    BigInt(height) - BigInt(props.clock.current_height),
    props.clock,
  );

// The ledger refuses edge whitespace, which a person cannot see and does not mean.
const cleanTitle = computed(() => title.value.trim());
const cleanQuestion = computed(() =>
  question.value.replace(/\r\n?/gu, "\n").trim(),
);
const titleProblem = computed(() =>
  referendumTextProblem(
    cleanTitle.value,
    props.creation.title_max_bytes,
    false,
  ),
);
const questionProblem = computed(() =>
  referendumTextProblem(
    cleanQuestion.value,
    props.creation.question_max_bytes,
    true,
  ),
);
const problemText = (problem: ReferendumTextProblem | null) => {
  switch (problem) {
    case "empty":
      return t("Fill this in.");
    case "too_long":
      return t("Make this shorter.");
    case "characters":
      return t("Remove tabs and invisible characters.");
    default:
      return "";
  }
};

const action = computed<Extract<
  CivicAction,
  { kind: "referendum_create" }
> | null>(() => {
  if (titleProblem.value || questionProblem.value || !schedule.value) {
    return null;
  }
  return {
    kind: "referendum_create",
    title: cleanTitle.value,
    question: cleanQuestion.value,
    startHeight: schedule.value.start,
    endHeight: schedule.value.end,
  };
});

watch(
  () => props.open,
  (open) => {
    if (!open) return;
    title.value = "";
    question.value = "";
    touched.title = false;
    touched.question = false;
    startIndex.value = 0;
    length.value = lengths.value.at(-1) ?? "";
  },
  { immediate: true },
);
</script>

<style scoped>
textarea {
  resize: vertical;
}

.create-dates {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: var(--space-4);
}

.create-dates select {
  width: 100%;
  min-width: 0;
  text-overflow: ellipsis;
}

.create-schedule,
.create-schedule dl {
  display: grid;
  gap: var(--space-2);
}

.create-schedule {
  padding: var(--space-4);
  border-radius: var(--radius-panel);
  background: var(--color-surface-inset);
  font-size: 0.88rem;
}

.create-schedule dl > div {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 0 var(--space-4);
}

.create-schedule dt,
.create-schedule p {
  color: var(--color-text-muted);
}

.create-schedule dl,
.create-schedule dd,
.create-schedule p {
  margin: 0;
}

.create-schedule p {
  font-size: 0.78rem;
}
</style>
