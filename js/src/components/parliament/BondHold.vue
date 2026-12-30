<template>
  <div class="bond-hold">
    <p>{{ t("You can leave when these are finished:") }}</p>
    <BondHoldList :holds="first" @show="(id) => $emit('show', id)" />
    <details v-if="rest.length || release.blockers_truncated">
      <summary>
        {{ t("Show {count} more", { count: count(String(rest.length)) }) }}
      </summary>
      <BondHoldList :holds="rest" @show="(id) => $emit('show', id)" />
      <p v-if="release.blockers_truncated">
        {{ t("There are more than this list can show.") }}
      </p>
    </details>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import BondHoldList, {
  type BondHoldItem,
} from "@/components/parliament/BondHoldList.vue";
import { useCivicActionCopy } from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type {
  CitizenshipRelease,
  ParliamentAttempt,
  Referendum,
} from "@/types/parliament";

/** What still holds a citizenship bond, and when each of them lets go. */
const props = defineProps<{
  release: CitizenshipRelease;
  referenda: readonly Referendum[];
  attempts: readonly ParliamentAttempt[];
}>();
/** Asks the page to show one referendum. */
defineEmits<{ show: [referendumId: string] }>();

const SHOWN = 3;
const { t, count, shortId, aboutHeight, quoted } = useCivicContext();
const { proposalKind } = useCivicActionCopy();

const holds = computed(() =>
  props.release.blockers.map((blocker): BondHoldItem => {
    if (
      blocker.code === "OPEN_REFERENDUM_PROPOSAL" ||
      blocker.code === "OPEN_REFERENDUM_BALLOT"
    ) {
      const id = blocker.referendum_id ?? "";
      const row = props.referenda.find((item) => item.referendum_id === id);
      const title = quoted(row?.proposal?.title ?? shortId(id));
      return {
        key: `${blocker.code}:${id}`,
        title:
          blocker.code === "OPEN_REFERENDUM_PROPOSAL"
            ? t("Your question: {title}", { title })
            : t("Your vote: {title}", { title }),
        until: row
          ? [
              t("Closes at block {height}", { height: count(row.end_height) }),
              aboutHeight(row.end_height, props.release.clock),
            ]
              .filter(Boolean)
              .join(" · ")
          : t("Until voting closes"),
        // A vote that this page did not load has no card to go to.
        referendumId: row ? id : "",
      };
    }
    const id = blocker.governance_attempt_id ?? "";
    const attempt = props.attempts.find(
      (item) => item.governance_attempt_id === id,
    );
    return {
      key: `attempt:${id}`,
      title: attempt
        ? t("Your part in: {title}", {
            title: proposalKind(attempt.proposal_kind),
          })
        : blocker.code === "ANONYMOUS_PARLIAMENT_ATTEMPT"
          ? t("Your part in a private Parliament decision ({id})", {
              id: shortId(id),
            })
          : t("Your part in a Parliament decision ({id})", { id: shortId(id) }),
      until: t("Until the decision takes effect or is rejected"),
      referendumId: "",
    };
  }),
);
const first = computed(() => holds.value.slice(0, SHOWN));
const rest = computed(() => holds.value.slice(SHOWN));
</script>

<style scoped>
.bond-hold {
  display: grid;
  gap: var(--space-2);
}

.bond-hold p {
  margin: 0;
}

.bond-hold details {
  color: var(--color-text-muted);
  font-size: 0.8rem;
}

.bond-hold summary {
  cursor: pointer;
}

.bond-hold details > :not(summary) {
  margin-block-start: var(--space-3);
}
</style>
