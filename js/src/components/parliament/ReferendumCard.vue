<template>
  <article
    :id="`referendum-${referendum.referendum_id}`"
    class="referendum card"
    :data-status="referendum.status"
    tabindex="-1"
    :aria-labelledby="`referendum-${referendum.referendum_id}-title`"
  >
    <header class="referendum-head">
      <StatusBadge :tone="status.tone" :dot="referendum.status === 'OPEN'">
        {{ status.label }}
      </StatusBadge>
      <BlockTime
        class="referendum-time"
        :height="timing.height"
        :clock="clock"
        :fact="timing.fact"
        :about="timing.about"
      />
    </header>
    <div class="referendum-ask">
      <h3 :id="`referendum-${referendum.referendum_id}-title`" dir="auto">
        {{ title }}
      </h3>
      <p v-if="question" dir="auto" :class="{ folded: long && !unfolded }">
        {{ question }}
      </p>
      <button
        v-if="long"
        type="button"
        class="referendum-more"
        :aria-expanded="unfolded"
        @click="unfolded = !unfolded"
      >
        {{ unfolded ? t("Show less") : t("Read the whole question") }}
      </button>
    </div>

    <template v-if="summary">
      <VoteBar
        v-if="referendum.status !== 'PROPOSED' && summary.turnout > 0n"
        :summary="summary"
      />
      <p v-if="standing" class="referendum-standing" :class="standing.tone">
        <strong>{{ standing.label }}</strong>
        <span v-if="support">{{ support }}</span>
      </p>
    </template>
    <p v-else class="referendum-note">
      {{
        t(
          "This referendum uses private ballots. This wallet can show it but cannot vote in it.",
        )
      }}
    </p>

    <footer v-if="own || canVote || refusal" class="referendum-foot">
      <div v-if="own" class="referendum-own">
        <p>
          {{ t("Your vote") }}
          <strong :class="own.direction.toLowerCase()">{{
            choiceLabel(own.direction)
          }}</strong>
        </p>
        <p>{{ ownLock }}</p>
      </div>
      <p v-if="refusal" class="referendum-note">{{ refusal }}</p>
      <AppButton
        v-if="canVote"
        :variant="own ? 'secondary' : 'primary'"
        :disabled="Boolean(blockedReason)"
        data-testid="referendum-vote"
        @click="$emit('vote')"
      >
        {{ own ? t("Strengthen your vote") : t("Vote") }}
      </AppButton>
    </footer>

    <details class="referendum-details">
      <summary>{{ t("Rules and details") }}</summary>
      <MetricList :items="details" compact />
      <p v-if="referendum.status === 'CLOSED'" class="referendum-note">
        {{
          t(
            "The ledger keeps this result. It does not change anything by itself.",
          )
        }}
      </p>
    </details>
  </article>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import BlockTime from "@/components/civic/BlockTime.vue";
import VoteBar from "@/components/civic/VoteBar.vue";
import { AppButton, MetricList, StatusBadge } from "@/components/ui";
import type { MetricItem } from "@/components/ui/MetricList.vue";
import { useBallotRefusal } from "@/composables/useBallotRefusal";
import { useCivicActionCopy } from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type { LedgerClock, Referendum } from "@/types/parliament";
import { summarizeTally } from "@/utils/convictionVoting";

const props = defineProps<{
  referendum: Referendum;
  clock: LedgerClock;
  blockedReason: string;
  /** This wallet is a citizen whose bond no longer covers the required amount. */
  bondTooLow?: boolean;
}>();
defineEmits<{ vote: [] }>();

const { t, amount, count, percent, blocksDuration, aboutHeight, shortId } =
  useCivicContext();
const { choiceLabel, referendumStatus } = useCivicActionCopy();
const ballotRefusal = useBallotRefusal();

const title = computed(
  () => props.referendum.proposal?.title ?? props.referendum.referendum_id,
);
const question = computed(() => props.referendum.proposal?.question ?? "");
/** One long question must not push every other vote off the screen. */
const long = computed(
  () => question.value.length > 220 || question.value.split("\n").length > 3,
);
const unfolded = ref(false);
/** A closed vote is read for its result, so the result is its status. */
const status = computed(() => {
  const { decision } = props.referendum;
  if (!decision) return referendumStatus(props.referendum.status);
  return decision.approved
    ? { label: t("Approved"), tone: "success" as const }
    : { label: t("Not approved"), tone: "danger" as const };
});
const own = computed(() => props.referendum.own_ballot);
const canVote = computed(() => Boolean(props.referendum.ballot?.action));
/** The locked amount, and the block that gives it back. */
const ownLock = computed(() => {
  const ballot = own.value;
  const { policy } = props.referendum;
  if (!ballot || !policy) return "";
  const locked = amount(ballot.amount, policy.asset_definition_id);
  const releaseHeight = BigInt(ballot.expiry_height) + 1n;
  return releaseHeight <= BigInt(props.clock.current_height)
    ? t("The lock has ended. {amount} returns to you by itself.", {
        amount: locked,
      })
    : [
        t("{amount} locked until block {height}", {
          amount: locked,
          height: count(String(releaseHeight)),
        }),
        aboutHeight(String(releaseHeight), props.clock),
      ]
        .filter(Boolean)
        .join(" · ");
});
const summary = computed(() =>
  props.referendum.policy
    ? summarizeTally(
        props.referendum.decision ?? props.referendum.tally,
        props.referendum.policy,
      )
    : null,
);

const timing = computed(() => {
  const { start_height, end_height } = props.referendum;
  const current = BigInt(props.clock.current_height);
  switch (props.referendum.status) {
    case "PROPOSED":
      return {
        height: start_height,
        fact: t("Opens at block {height}", { height: count(start_height) }),
        about: t("In about {time}", {
          time: blocksDuration(BigInt(start_height) - current, props.clock),
        }),
      };
    case "OPEN":
      return {
        height: end_height,
        fact: t("Closes at block {height}", { height: count(end_height) }),
        about: t("About {time} left", {
          time: blocksDuration(BigInt(end_height) - current, props.clock),
        }),
      };
    default:
      return {
        height: end_height,
        fact: t("Closed at block {height}", { height: count(end_height) }),
        about: "",
      };
  }
});

/** The result so far, judged by the same rules the ledger applies at the end. */
const standing = computed<{ label: string; tone: string } | null>(() => {
  const { decision, status: state, policy } = props.referendum;
  const tally = summary.value;
  if (!tally || !policy || state === "PROPOSED") return null;
  if (decision) {
    return decision.approved
      ? { label: t("Approved"), tone: "good" }
      : tally.turnoutReached
        ? { label: t("Not approved"), tone: "bad" }
        : { label: t("Not approved: too few votes"), tone: "bad" };
  }
  if (state === "CLOSED") return { label: t("Counting the result"), tone: "" };
  if (tally.turnout === 0n) {
    // The ledger can be full of other questions' votes; then nobody can be first.
    return props.referendum.ballot?.refusal === "BALLOT_CAPACITY_REACHED"
      ? null
      : { label: t("No votes yet. Be the first."), tone: "" };
  }
  if (!tally.turnoutReached) {
    return { label: t("More votes are needed to decide"), tone: "" };
  }
  return tally.thresholdReached
    ? { label: t("On track to be approved"), tone: "good" }
    : { label: t("Short of the support it needs"), tone: "bad" };
});
const neededSupport = computed(() => {
  const { policy } = props.referendum;
  return policy
    ? percent(
        Number(
          (BigInt(policy.approval_threshold_numerator) * 10_000n) /
            BigInt(policy.approval_threshold_denominator),
        ),
      )
    : "";
});
const support = computed(() =>
  summary.value?.approvalShare == null
    ? ""
    : t("{share} of Aye and Nay votes are Aye. It needs {needed}.", {
        share: percent(summary.value.approvalShare),
        needed: neededSupport.value,
      }),
);

const refusal = computed(() =>
  ballotRefusal(props.referendum, props.bondTooLow),
);

const details = computed<MetricItem[]>(() => {
  const { proposal, policy, referendum_id, start_height, end_height, tally } =
    props.referendum;
  const items: MetricItem[] = [
    { label: t("Reference"), value: referendum_id, monospace: true },
    {
      label: t("Voting blocks"),
      value: t("{start} to {end}", {
        start: count(start_height),
        end: count(end_height),
      }),
    },
  ];
  if (proposal) {
    items.push({
      label: t("Proposed by"),
      value: shortId(proposal.proposer),
      monospace: true,
    });
  }
  if (policy) {
    items.push(
      { label: t("Ballots"), value: count(tally.ballots) },
      {
        label: t("Support needed"),
        value: neededSupport.value,
        detail: t("of Aye and Nay votes together"),
      },
      {
        label: t("Smallest vote"),
        value: amount(policy.minimum_bond, policy.asset_definition_id),
      },
    );
  }
  return items;
});
</script>

<style scoped>
.referendum {
  padding: var(--space-5);
  display: grid;
  align-content: start;
  gap: var(--space-4);
}

.referendum:focus-visible {
  outline: 3px solid color-mix(in srgb, var(--color-focus) 60%, transparent);
  outline-offset: 2px;
}

.referendum[data-status="OPEN"] {
  border-color: color-mix(
    in srgb,
    var(--color-accent) 30%,
    var(--color-border)
  );
}

.referendum-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.referendum-time {
  font-size: 0.82rem;
}

.referendum h3 {
  margin: 0;
  font-size: 1.12rem;
  line-height: 1.35;
  overflow-wrap: anywhere;
  text-wrap: balance;
}

.referendum-ask {
  display: grid;
  justify-items: start;
  gap: var(--space-2);
}

/* A citizen's text keeps its own direction and the edge of the card. */
.referendum h3,
.referendum-ask p {
  text-align: -webkit-match-parent;
}

.referendum-ask p {
  margin: 0;
  color: var(--color-text-muted);
  white-space: pre-line;
  overflow-wrap: anywhere;
}

.referendum-ask .folded {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
}

.referendum-more {
  padding: 0;
  border: 0;
  color: var(--color-text);
  background: none;
  font: inherit;
  font-size: 0.85rem;
  font-weight: 650;
  text-decoration: underline;
  text-underline-offset: 3px;
  cursor: pointer;
}

.referendum-standing {
  margin: 0;
  display: grid;
  gap: 2px;
  font-size: 0.82rem;
}

.referendum-standing strong {
  color: var(--color-text);
  font-size: 0.92rem;
}

.referendum-standing span,
.referendum-note {
  color: var(--color-text-muted);
}

.referendum-standing.good strong {
  color: var(--color-success);
}

.referendum-standing.bad strong {
  color: var(--color-danger);
}

.referendum-note {
  margin: 0;
  font-size: 0.85rem;
}

.referendum-foot {
  padding-block-start: var(--space-4);
  display: grid;
  justify-items: start;
  gap: var(--space-3);
  border-block-start: 1px solid var(--color-border);
}

.referendum-own {
  display: grid;
  gap: 2px;
}

.referendum-own p {
  margin: 0;
  color: var(--color-text-muted);
  font-size: 0.85rem;
}

.referendum-own strong {
  color: var(--color-text-strong);
  font-size: 0.95rem;
}

.referendum-own .aye {
  color: var(--color-success);
}

.referendum-own .nay {
  color: var(--color-danger);
}

.referendum-details summary {
  color: var(--color-text-muted);
  cursor: pointer;
  font-size: 0.82rem;
}

.referendum-details[open] > :not(:last-child) {
  margin-block-end: var(--space-3);
}
</style>
