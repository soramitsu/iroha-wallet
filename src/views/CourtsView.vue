<template>
  <div class="courts">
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
      data-testid="courts-gate"
    >
      <p>{{ gate }}</p>
    </InlineAlert>
    <CivicReadError
      v-if="!explained"
      :resources="resources"
      data-testid="courts-error"
      @retry="refresh"
    />

    <NewAccountCard
      v-if="newAccount"
      data-testid="courts-new-account"
      :detail="
        t(
          'After that you can start a protected sale, or open a case code from a seller.',
        )
      "
      :checking="loading"
      @check="refresh"
    />
    <section class="courts-hero card" aria-labelledby="courts-heading">
      <div class="courts-hero-copy">
        <h2 id="courts-heading">
          {{ t("Trade with someone you do not know yet") }}
        </h2>
        <p>
          {{
            t(
              "The ledger holds the goods until both sides are done. If you disagree, a court member decides from the evidence and the ledger pays out at once.",
            )
          }}
        </p>
        <div class="courts-hero-actions">
          <AppButton
            data-testid="escrow-start"
            :disabled="Boolean(gate) || newAccount"
            @click="opening = true"
          >
            {{ t("Start a protected sale") }}
          </AppButton>
        </div>
      </div>
      <form class="courts-lookup" novalidate @submit.prevent="find">
        <FieldGroup
          :for-id="lookupId"
          :label="t('Have a case code?')"
          :description="
            t('Paste the code the seller sent you. It starts with {start}', {
              start: 'hash:',
            })
          "
          :error="lookupError"
        >
          <template #default="{ describedby }">
            <input
              :id="lookupId"
              v-model.trim="lookup"
              type="text"
              class="mono"
              autocomplete="off"
              spellcheck="false"
              dir="ltr"
              data-testid="case-lookup"
              :aria-describedby="describedby"
            />
          </template>
        </FieldGroup>
        <AppButton
          type="submit"
          variant="secondary"
          :loading="finding"
          :disabled="!lookup || !supported || newAccount"
          @click="find"
        >
          {{ t("Open case") }}
        </AppButton>
      </form>
    </section>

    <template v-if="supported">
      <section
        v-if="docket.data.value"
        class="courts-section"
        aria-labelledby="docket-heading"
        data-testid="court-docket"
      >
        <header class="courts-section-head">
          <div>
            <h2 id="docket-heading">{{ t("Cases waiting for you") }}</h2>
            <p>{{ t("You are a court member and can decide disputes.") }}</p>
          </div>
          <SegmentedControl
            v-model="docketStatus"
            :label="t('Which disputes to show')"
            :options="[
              { value: 'DISPUTED', label: t('To decide') },
              { value: 'RESOLVED', label: t('Decided') },
            ]"
          />
        </header>
        <div v-if="docket.data.value.rows.length" class="courts-grid">
          <EscrowCaseCard
            v-for="escrow in docket.data.value.rows"
            :key="escrow.escrow_id"
            :escrow="escrow"
            :blocked-reason="gate"
            docket
            @act="(kind) => act(escrow, kind)"
          />
        </div>
        <p v-else class="courts-empty">
          <strong>{{
            docketStatus === "DISPUTED"
              ? t("No open disputes")
              : t("No decisions yet")
          }}</strong>
          {{
            docketStatus === "DISPUTED"
              ? t("A case appears here when a buyer or a seller goes to court.")
              : t("Decisions of every court member are kept here.")
          }}
        </p>
        <p v-if="!docket.data.value.complete" class="courts-note">
          {{ t("There are more cases than this page can show.") }}
        </p>
      </section>

      <section class="courts-section" aria-labelledby="cases-heading">
        <header class="courts-section-head">
          <h2 id="cases-heading">
            {{ newAccount ? t("How a protected sale works") : t("Your cases") }}
          </h2>
          <SegmentedControl
            v-if="finished.length"
            v-model="filter"
            :label="t('Which cases to show')"
            :options="[
              { value: 'active', label: t('Active') },
              { value: 'finished', label: t('Finished') },
            ]"
          />
        </header>
        <div v-if="found || shown.length" class="courts-grid">
          <EscrowCaseCard
            v-if="found"
            :key="`found:${found.escrow_id}`"
            :escrow="found"
            :blocked-reason="gate"
            data-testid="found-case"
            @act="(kind) => act(found!, kind)"
          />
          <EscrowCaseCard
            v-for="escrow in shown"
            :key="escrow.escrow_id"
            :escrow="escrow"
            :blocked-reason="gate"
            @act="(kind) => act(escrow, kind)"
          />
        </div>
        <div
          v-else-if="cases.loaded.value || newAccount"
          class="courts-start card"
        >
          <div v-if="!newAccount" class="courts-empty">
            <strong>{{ t("No cases yet") }}</strong>
            {{
              t("Start a protected sale, or open a case code from a seller.")
            }}
          </div>
          <CivicSteps
            :label="t('How a protected sale works')"
            :steps="saleSteps"
          />
        </div>
        <CivicPlaceholder v-else :loading="cases.loading.value" />
        <p
          v-if="cases.data.value && !cases.data.value.complete"
          class="courts-note"
        >
          {{ t("There are more cases than this page can show.") }}
        </p>
      </section>
    </template>

    <EscrowOpenDialog
      :open="opening"
      :assets="assets"
      :blocked-reason="gate"
      @close="opening = false"
    />
    <CaseActionDialog
      v-if="acting"
      :key="`${acting.kind}:${acting.escrow.escrow_id}`"
      :escrow="acting.escrow"
      :kind="acting.kind"
      :blocked-reason="gate"
      @close="acting = null"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";
import CivicPendingNotice from "@/components/civic/CivicPendingNotice.vue";
import CivicPlaceholder from "@/components/civic/CivicPlaceholder.vue";
import CivicReadError from "@/components/civic/CivicReadError.vue";
import CivicSteps, { type CivicStep } from "@/components/civic/CivicSteps.vue";
import NewAccountCard from "@/components/civic/NewAccountCard.vue";
import CaseActionDialog from "@/components/courts/CaseActionDialog.vue";
import EscrowCaseCard from "@/components/courts/EscrowCaseCard.vue";
import EscrowOpenDialog from "@/components/courts/EscrowOpenDialog.vue";
import {
  AppButton,
  FieldGroup,
  InlineAlert,
  RouteHeaderAction,
  SegmentedControl,
} from "@/components/ui";
import { readCivicPages } from "@/utils/civicPages";
import { useCivicBalance } from "@/composables/useCivicBalance";
import { useCivicContext } from "@/composables/useCivicContext";
import {
  useCivicRefresh,
  useCivicResource,
} from "@/composables/useCivicResource";
import { getEscrow, listCourtDisputes, listEscrows } from "@/services/iroha";
import { useCivicActionStore } from "@/stores/civicAction";
import type {
  CourtDocketPage,
  DocketStatus,
  EscrowActionKind,
  EscrowCase,
} from "@/types/parliament";
import {
  extractAssetDefinitionId,
  formatAssetDisplayLabel,
} from "@/utils/assetId";
import { isHashLiteral } from "@/utils/irohaHash";

const { t, supports, blockedReason, readContext } = useCivicContext();
const actions = useCivicActionStore();
const lookupId = `case-${useId().replace(/[^a-zA-Z0-9_-]/gu, "")}`;

const supported = computed(() => supports("courtWrites"));
const gate = computed(() => blockedReason("courtWrites"));
const failure = () => t("Court data could not be loaded. Try again.");

const cases = useCivicResource(
  (context) =>
    readCivicPages(
      (cursor) => listEscrows({ ...context, cursor }),
      (page) => page.escrows,
    ),
  { enabled: supported, failure },
);

const docketStatus = ref<string>("DISPUTED");
/** Read the docket, or null for a wallet that is not a court member. */
const NOT_A_MEMBER = Symbol("not a court member");
const docket = useCivicResource(
  async (context) => {
    try {
      return await readCivicPages<CourtDocketPage, EscrowCase>(
        async (cursor) => {
          const page = await listCourtDisputes({
            ...context,
            status: docketStatus.value as DocketStatus,
            cursor,
          });
          if (!page) throw NOT_A_MEMBER;
          return page;
        },
        (page) => page.disputes,
      );
    } catch (cause) {
      if (cause === NOT_A_MEMBER) return null;
      throw cause;
    }
  },
  { enabled: supported, key: docketStatus, failure },
);
const balance = useCivicBalance();
const resources = [cases, docket, balance];
useCivicRefresh(resources);
const loading = computed(() =>
  resources.some((resource) => resource.loading.value),
);
const assets = computed(() =>
  (balance.data.value ?? [])
    .filter((item) => item.scope === "global" && item.quantity !== "0")
    .map((item) => ({
      id: extractAssetDefinitionId(item.asset),
      label: formatAssetDisplayLabel(item.asset),
      quantity: item.quantity,
    })),
);

const saleSteps = computed<CivicStep[]>(() =>
  [
    [t("Seller locks the funds"), t("The ledger holds them")],
    [t("Buyer accepts"), t("With the case code")],
    [t("Buyer pays"), t("Directly to the seller")],
    [t("Seller releases the funds"), t("Or either side goes to court")],
  ].map(([label, detail]) => ({ label, detail, state: "later" })),
);

const isFinished = (escrow: EscrowCase) => escrow.closed_at_ms !== null;
const newestFirst = (left: EscrowCase, right: EscrowCase) =>
  Number(BigInt(right.created_at_ms) - BigInt(left.created_at_ms));
const active = computed(() =>
  (cases.data.value?.rows ?? [])
    .filter((escrow) => !isFinished(escrow))
    .sort(
      (left, right) =>
        right.actions.length - left.actions.length || newestFirst(left, right),
    ),
);
const finished = computed(() =>
  (cases.data.value?.rows ?? []).filter(isFinished).sort(newestFirst),
);

const lookup = ref("");
const lookupError = ref("");
const finding = ref(false);
const foundCase = ref<EscrowCase | null>(null);
let lookupGeneration = 0;
/** A case that joined this wallet's own list no longer needs its own card. */
const found = computed(() =>
  foundCase.value &&
  !cases.data.value?.rows.some(
    (row) => row.escrow_id === foundCase.value?.escrow_id,
  )
    ? foundCase.value
    : null,
);
/** With no case running, the finished ones are what there is to see. */
const chosenFilter = ref("");
const filter = computed({
  get: () =>
    chosenFilter.value ||
    (!active.value.length && finished.value.length ? "finished" : "active"),
  set: (value) => {
    chosenFilter.value = value;
  },
});
const shown = computed(() =>
  filter.value === "finished" ? finished.value : active.value,
);
const loadCase = async (escrowId: string) => {
  const request = ++lookupGeneration;
  finding.value = true;
  try {
    const result = await getEscrow({ ...readContext.value, escrowId });
    if (request !== lookupGeneration) return;
    foundCase.value = result?.escrow ?? null;
    if (!result) {
      lookupError.value = t(
        "No open case has this code. It may be taken or finished.",
      );
      return;
    }
    if (cases.data.value?.rows.some((row) => row.escrow_id === escrowId)) {
      filter.value = isFinished(result.escrow) ? "finished" : "active";
    }
  } catch {
    if (request === lookupGeneration) {
      lookupError.value = failure();
    }
  } finally {
    if (request === lookupGeneration) finding.value = false;
  }
};
const find = () => {
  if (finding.value || !supported.value) return;
  lookupError.value = "";
  foundCase.value = null;
  if (!isHashLiteral(lookup.value)) {
    lookupError.value = t(
      "This is not a complete case code. Copy it again from the seller.",
    );
    return;
  }
  void loadCase(lookup.value);
};
const refresh = () => resources.forEach((resource) => void resource.reload());
const newAccount = computed(() =>
  resources.some((resource) => resource.newAccount.value),
);
/** The first card explains every failure of a new account at once. */
const explained = computed(
  () => newAccount.value || (cases.loading.value && !cases.loaded.value),
);

const opening = ref(false);
const acting = ref<{ escrow: EscrowCase; kind: EscrowActionKind } | null>(null);
const act = (escrow: EscrowCase, kind: EscrowActionKind) => {
  acting.value = { escrow, kind };
};

watch(
  () => JSON.stringify(readContext.value),
  () => {
    lookupGeneration += 1;
    finding.value = false;
    foundCase.value = null;
    lookup.value = "";
    lookupError.value = "";
    chosenFilter.value = "";
    docketStatus.value = "DISPUTED";
    acting.value = null;
  },
);
watch(
  () => actions.finalizedCount,
  () => {
    if (foundCase.value) void loadCase(foundCase.value.escrow_id);
  },
);
</script>

<style scoped>
.courts,
.courts-section {
  display: grid;
  gap: var(--space-5);
}

.courts {
  gap: var(--space-6);
}

.courts-hero {
  padding: var(--space-6);
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(260px, 1fr);
  align-items: center;
  gap: var(--space-6);
}

.courts-hero-copy,
.courts-lookup {
  display: grid;
  justify-items: start;
  gap: var(--space-3);
}

.courts-lookup {
  padding: var(--space-5);
  justify-items: stretch;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-panel);
  background: var(--color-surface-soft);
}

.courts-lookup input {
  min-inline-size: 0;
  inline-size: 100%;
}

.courts h2,
.courts p {
  margin: 0;
}

.courts-hero h2 {
  font-size: clamp(1.4rem, 2.4vw, 1.9rem);
  line-height: 1.2;
  text-wrap: balance;
}

.courts-hero-copy p {
  max-width: 58ch;
  color: var(--color-text-muted);
}

.courts-hero-actions {
  margin-block-start: var(--space-2);
}

.courts-section-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
}

.courts-section-head h2 {
  font-size: 1.3rem;
}

.courts-section-head p,
.courts-note {
  color: var(--color-text-muted);
  font-size: 0.88rem;
}

.courts-empty {
  color: var(--color-text-muted);
}

.courts-empty strong {
  display: block;
  color: var(--color-text);
}

.courts-start {
  padding: var(--space-5);
  display: grid;
  gap: var(--space-5);
}

.courts-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 420px), 1fr));
  align-items: start;
  gap: var(--space-4);
}

@media (max-width: 860px) {
  .courts-hero {
    padding: var(--space-5);
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
