<template>
  <div class="parliament">
    <RouteHeaderAction>
      <AppButton variant="secondary" :disabled="loading" @click="refresh">
        {{ loading ? t("Refreshing…") : t("Refresh") }}
      </AppButton>
    </RouteHeaderAction>

    <CivicPendingNotice />
    <InlineAlert
      v-if="gate"
      tone="warning"
      :title="t('You can look around, but not sign yet')"
      data-testid="parliament-gate"
    >
      <p>{{ gate }}</p>
    </InlineAlert>
    <CivicReadError
      v-if="!explained"
      :resources="resources"
      data-testid="parliament-error"
      @retry="refresh"
    />

    <NewAccountCard
      v-if="newAccount"
      data-testid="parliament-new-account"
      :detail="
        t(
          'To join Parliament you also need the citizenship bond. You get it back when you leave.',
        )
      "
      :checking="loading"
      :steps="firstSteps"
      :steps-label="t('Your way through Parliament')"
      @check="refresh"
    />
    <CitizenshipCard
      v-else-if="capabilities.data.value"
      :capabilities="capabilities.data.value"
      :release="citizenship.data.value"
      :balance="balance.balanceOf(capabilities.data.value.citizenshipAssetId)"
      :blocked-reason="gate"
      :next="next"
      :referenda="referenda.data.value?.rows ?? []"
      :attempts="attempts.data.value?.rows ?? []"
      @next="openNext"
      @show-vote="showVote"
    />
    <div
      v-else-if="capabilities.loading.value"
      class="parliament-skeleton card"
      role="status"
    >
      <span class="ui-progress-spinner" aria-hidden="true"></span>
      <span>{{ t("Loading Parliament…") }}</span>
    </div>

    <template v-if="supported && !newAccount">
      <section class="parliament-section" aria-labelledby="referenda-heading">
        <header class="parliament-section-head">
          <div>
            <h2 id="referenda-heading">{{ t("Public votes") }}</h2>
            <p>{{ t("Questions put to every citizen.") }}</p>
          </div>
          <AppButton
            v-if="creation"
            variant="secondary"
            data-testid="referendum-propose"
            :disabled="Boolean(creationBlockedReason)"
            :aria-describedby="
              creationBlockedReason && !gate ? 'creation-blocked' : undefined
            "
            @click="creating = true"
          >
            {{ t("Propose a question") }}
          </AppButton>
        </header>
        <p
          v-if="creation && creationBlockedReason && !gate"
          id="creation-blocked"
          class="parliament-note"
        >
          {{ creationBlockedReason }}
        </p>
        <SegmentedControl
          v-if="closed.length"
          v-model="filter"
          :label="t('Which votes to show')"
          :options="[
            { value: 'current', label: t('Current') },
            { value: 'closed', label: t('Finished') },
          ]"
        />
        <div v-if="shown.length" class="parliament-grid">
          <ReferendumCard
            v-for="referendum in shown"
            :key="referendum.referendum_id"
            :referendum="referendum"
            :clock="clock!"
            :blocked-reason="gate"
            :bond-too-low="bondTooLow"
            @vote="votingId = referendum.referendum_id"
          />
        </div>
        <p v-else-if="referenda.loaded.value" class="parliament-empty">
          <strong>{{ t("Nothing to vote on right now") }}</strong>
          {{
            t("New questions appear here as soon as a citizen proposes one.")
          }}
        </p>
        <CivicPlaceholder v-else :loading="referenda.loading.value" />
        <p
          v-if="referenda.data.value && !referenda.data.value.complete"
          class="parliament-note"
        >
          {{ t("There are more votes than this page can show.") }}
        </p>
      </section>

      <section class="parliament-section" aria-labelledby="duties-heading">
        <header class="parliament-section-head">
          <div>
            <h2 id="duties-heading">{{ t("Your duties") }}</h2>
            <p>{{ t("Seats and invitations for this wallet.") }}</p>
          </div>
        </header>
        <ParliamentDuties
          v-if="attempts.data.value"
          :attempts="attempts.data.value.rows"
          :clock="attempts.data.value.first.clock"
          :blocked-reason="gate"
        />
        <CivicPlaceholder v-else :rows="1" :loading="attempts.loading.value" />
        <p
          v-if="attempts.data.value && !attempts.data.value.complete"
          class="parliament-note"
        >
          {{ t("There are more decisions than this page can show.") }}
        </p>
      </section>
    </template>

    <ParliamentTechnical
      v-if="capabilities.data.value"
      :capabilities="capabilities.data.value"
    />

    <ReferendumCreateDialog
      v-if="creation && clock"
      :open="creating"
      :creation="creation"
      :clock="clock"
      :blocked-reason="creationBlockedReason"
      @close="creating = false"
    />
    <BallotDialog
      v-if="voting && clock"
      open
      :referendum="voting"
      :clock="clock"
      :balance="balance.balanceOf(voting.policy?.asset_definition_id ?? '')"
      :blocked-reason="gate"
      :bond-too-low="bondTooLow"
      @close="votingId = ''"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from "vue";
import { useRoute } from "vue-router";
import CivicPendingNotice from "@/components/civic/CivicPendingNotice.vue";
import CivicPlaceholder from "@/components/civic/CivicPlaceholder.vue";
import CivicReadError from "@/components/civic/CivicReadError.vue";
import type { CivicStep } from "@/components/civic/CivicSteps.vue";
import NewAccountCard from "@/components/civic/NewAccountCard.vue";
import BallotDialog from "@/components/parliament/BallotDialog.vue";
import CitizenshipCard from "@/components/parliament/CitizenshipCard.vue";
import ParliamentDuties from "@/components/parliament/ParliamentDuties.vue";
import ParliamentTechnical from "@/components/parliament/ParliamentTechnical.vue";
import ReferendumCard from "@/components/parliament/ReferendumCard.vue";
import ReferendumCreateDialog from "@/components/parliament/ReferendumCreateDialog.vue";
import {
  AppButton,
  InlineAlert,
  RouteHeaderAction,
  SegmentedControl,
} from "@/components/ui";
import { readCivicPages } from "@/utils/civicPages";
import { useCivicBalance } from "@/composables/useCivicBalance";
import { useCivicContext } from "@/composables/useCivicContext";
import {
  CivicReadRefusal,
  useCivicRefresh,
  useCivicResource,
} from "@/composables/useCivicResource";
import { useParliamentNextStep } from "@/composables/useParliamentNextStep";
import {
  getCitizenshipRelease,
  getGovernanceCapabilities,
  listParliamentAttempts,
  listReferenda,
} from "@/services/iroha";
import type { ReferendumStatus } from "@/types/parliament";

const { t, count, aboutHeight, quoted, supports, blockedReason } =
  useCivicContext();

const supported = computed(() => supports("governanceWrites"));
const gate = computed(() => blockedReason("governanceWrites"));

const capabilities = useCivicResource(
  async (context) => {
    const next = await getGovernanceCapabilities(context);
    if (context.networkId && next.networkId !== context.networkId) {
      throw new CivicReadRefusal(
        t("Governance NetworkId does not match the active wallet connection."),
      );
    }
    if (next.networkPrefix !== context.networkPrefix) {
      throw new CivicReadRefusal(t("Active session context mismatch"));
    }
    return next;
  },
  {
    enabled: true,
    failure: () => t("Governance capabilities are unavailable."),
  },
);
const failure = () => t("Parliament data could not be loaded. Try again.");
const citizenship = useCivicResource(getCitizenshipRelease, {
  enabled: supported,
  failure,
});
const referenda = useCivicResource(
  (context) =>
    readCivicPages(
      (cursor) => listReferenda({ ...context, cursor }),
      (page) => page.referenda,
    ),
  { enabled: supported, failure },
);
const attempts = useCivicResource(
  (context) =>
    readCivicPages(
      (cursor) => listParliamentAttempts({ ...context, cursor }),
      (page) => page.attempts,
    ),
  { enabled: supported, failure },
);
const balance = useCivicBalance();
const resources = [capabilities, citizenship, referenda, attempts, balance];
useCivicRefresh(resources);
const loading = computed(() =>
  resources.some((resource) => resource.loading.value),
);
const refresh = () => resources.forEach((resource) => void resource.reload());
const newAccount = computed(() =>
  resources.some((resource) => resource.newAccount.value),
);
/**
 * A new account fails every read for one reason, which the first card explains.
 * Until the release read has answered, the other failures may be that reason.
 */
const explained = computed(
  () =>
    newAccount.value ||
    (citizenship.loading.value && !citizenship.loaded.value),
);
const firstSteps = computed<CivicStep[]>(() => [
  {
    label: t("Receive funds"),
    detail: t("Your account joins the network"),
    state: "now",
  },
  {
    label: t("Become a citizen"),
    detail: t("Lock a bond that you get back"),
    state: "later",
  },
  {
    label: t("Take part"),
    detail: t("Vote, propose, serve if chosen"),
    state: "later",
  },
]);

const clock = computed(() => referenda.data.value?.first.clock ?? null);
const creation = computed(() => referenda.data.value?.first.creation ?? null);
/** A citizen can fall short when the network raises the bond it asks for. */
const bondTooLow = computed(() => {
  const release = citizenship.data.value;
  return release?.bonded_amount != null && !release.is_citizen;
});
/** Why this wallet cannot propose, and what would change that. */
const creationBlockedReason = computed(() => {
  if (gate.value) return gate.value;
  switch (creation.value?.refusal) {
    case "FEATURE_NOT_ACTIVE":
      return t(
        "This network has not switched on citizen questions yet. Parliament has to approve them first.",
      );
    case "PLAIN_VOTING_DISABLED":
      return t(
        "Voting is switched off on this network, so nobody can propose a question now.",
      );
    case "CITIZENSHIP_REQUIRED":
      return bondTooLow.value
        ? t(
            "Your bond is below what the network asks for now. Add to it first.",
          )
        : t("Become a citizen to propose a question.");
    case "ACTIVE_REFERENDUM_EXISTS": {
      const running = referenda.data.value?.rows.find(
        (row) => row.referendum_id === creation.value?.active_referendum_id,
      );
      return running && clock.value
        ? [
            t(
              "You can propose another question when your current one closes: {title}",
              {
                title: quoted(running.proposal?.title ?? running.referendum_id),
              },
            ),
            t("Closes at block {height}", {
              height: count(running.end_height),
            }),
            aboutHeight(running.end_height, clock.value),
          ]
            .filter(Boolean)
            .join(" · ")
        : t("You can propose another question when your current one ends.");
    }
    default:
      return "";
  }
});

const URGENCY: Record<ReferendumStatus, number> = {
  OPEN: 0,
  PROPOSED: 1,
  CLOSED: 2,
};
const byHeight = (left: string, right: string) =>
  BigInt(left) < BigInt(right) ? -1 : BigInt(left) > BigInt(right) ? 1 : 0;
const current = computed(() =>
  (referenda.data.value?.rows ?? [])
    .filter((row) => row.status !== "CLOSED")
    .sort(
      (left, right) =>
        URGENCY[left.status] - URGENCY[right.status] ||
        byHeight(left.end_height, right.end_height),
    ),
);
const closed = computed(() =>
  (referenda.data.value?.rows ?? [])
    .filter((row) => row.status === "CLOSED")
    .sort((left, right) => byHeight(right.end_height, left.end_height)),
);
/** With no vote running, the latest results are what there is to see. */
const chosenFilter = ref("");
const filter = computed({
  get: () =>
    chosenFilter.value ||
    (!current.value.length && closed.value.length ? "closed" : "current"),
  set: (value) => {
    chosenFilter.value = value;
  },
});
const shown = computed(() =>
  filter.value === "closed" ? closed.value : current.value,
);

const creating = ref(false);
const votingId = ref("");
// A refresh replaces the row, so the dialog follows the ID, not the object.
const voting = computed(
  () =>
    referenda.data.value?.rows.find(
      (row) => row.referendum_id === votingId.value,
    ) ?? null,
);

const next = useParliamentNextStep({
  release: citizenship.data,
  attempts: computed(() => attempts.data.value?.rows ?? null),
  referenda: computed(() => referenda.data.value?.rows ?? null),
  creation,
  clock,
});
/** Bring one card into view and hand it the focus, so nobody has to look for it. */
const goTo = (id: string) => {
  const card = document.getElementById(id);
  card?.scrollIntoView?.({ block: "center" });
  card?.focus({ preventScroll: true });
};
// A Wallet link may focus a duty, never open an action. Only a matching
// attempt in the new signed response may supply the target.
const route = useRoute();
let focusedDuty: string | null = null;
watch(
  [() => route.query.duty, attempts.data],
  ([id, page]) => {
    if (typeof id !== "string" || !page || id === focusedDuty) return;
    focusedDuty = id;
    const duty = page.rows.find((row) => row.governance_attempt_id === id);
    if (duty) goTo(`duty-${duty.governance_attempt_id}`);
  },
  { flush: "post" },
);

const showVote = async (referendumId: string) => {
  filter.value = closed.value.some((row) => row.referendum_id === referendumId)
    ? "closed"
    : "current";
  await nextTick();
  goTo(`referendum-${referendumId}`);
};
const openNext = () => {
  switch (next.value?.kind) {
    case "vote":
      votingId.value = next.value.subject;
      return;
    case "propose":
      creating.value = true;
      return;
    case "duty":
      goTo(`duty-${next.value.subject}`);
  }
};
</script>

<style scoped>
.parliament,
.parliament-section {
  display: grid;
  gap: var(--space-5);
}

.parliament {
  gap: var(--space-6);
}

.parliament-section-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
}

.parliament-section-head h2,
.parliament-section-head p,
.parliament-empty,
.parliament-note {
  margin: 0;
}

.parliament-section-head h2 {
  font-size: 1.3rem;
}

.parliament-section-head p,
.parliament-note {
  color: var(--color-text-muted);
  font-size: 0.88rem;
}

.parliament-empty {
  color: var(--color-text-muted);
}

.parliament-empty strong {
  display: block;
  color: var(--color-text);
}

.parliament-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 340px), 1fr));
  align-items: start;
  gap: var(--space-4);
}

.parliament-skeleton {
  min-height: 180px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  color: var(--color-text-muted);
}
</style>
