<template>
  <div class="staking-shell npos-workspace">
    <RouteHeaderAction v-if="!npos">
      <AppButton
        to="/staking/validators"
        variant="secondary"
        :disabled="isActionBusy"
        >{{ t("NPoS validators") }}</AppButton
      >
    </RouteHeaderAction>
    <RouteHeaderAction>
      <AppButton
        variant="secondary"
        :disabled="loadingBootstrap || isActionBusy"
        @click="refresh"
      >
        {{ loadingBootstrap ? t("Refreshing…") : t("Refresh") }}
      </AppButton>
    </RouteHeaderAction>

    <div class="staking-overview" :class="{ 'directory-layout': npos }">
      <section
        v-if="npos"
        class="staking-command-card directory-panel"
        aria-labelledby="validators-heading"
      >
        <ValidatorList
          v-bind="listProps"
          :key="listKey"
          @select="selectValidator"
        />
      </section>
      <section class="staking-command-card" aria-labelledby="staking-heading">
        <h2 id="staking-heading" tabindex="-1" :class="{ 'sr-only': !npos }">
          {{ t("Stake XOR") }}
        </h2>
        <p
          v-if="!stakingWritesSupported"
          class="message error staking-write-prerequisite"
          data-testid="staking-write-prerequisite"
        >
          {{ stakingWritePrerequisite }}
        </p>

        <div v-if="npos && selectedValidatorRecord" class="selected-identity">
          <div class="staking-section-heading">
            <strong>{{ t("Selected validator") }}</strong>
            <span
              class="status-pill"
              :class="validatorStatusClass(selectedValidatorRecord)"
              >{{ validatorStatusLabel(selectedValidatorRecord) }}</span
            >
          </div>
          <span class="mono">{{ selectedValidator }}</span>
          <details>
            <summary>{{ t("Peer ID") }}</summary>
            <span class="mono">{{ selectedValidatorRecord.peer_id }}</span>
          </details>
        </div>
        <div id="staking-panel-bond" class="stake-form">
          <div class="amount-field-row">
            <label class="stake-amount-field">
              {{ t("Amount (XOR)") }}
              <input
                v-model.trim="bondAmount"
                :disabled="isActionBusy"
                :placeholder="t('0')"
                type="text"
                inputmode="decimal"
                autocomplete="off"
                aria-describedby="staking-available-balance"
                @input="useMaximum = false"
              />
            </label>
            <button
              class="ghost amount-max"
              type="button"
              :disabled="!canBond || isActionBusy"
              @click="fillMaximum"
            >
              {{ t("Max") }}
            </button>
          </div>
          <p
            id="staking-available-balance"
            class="stake-available"
            data-testid="staking-available-balance"
          >
            <span>{{ t("Available to stake") }}</span>
            <strong>{{ stakeTokenBalanceLabel }}</strong>
          </p>
          <dl v-if="selectedTerms" class="terms-line">
            <div>
              <dt>{{ t("Commission") }}</dt>
              <dd>{{ formatValidatorCommission(selectedValidatorRecord!) }}</dd>
            </div>
          </dl>
          <p
            v-if="selectedValidatorRecord && !selectedAcceptsStake"
            class="helper"
            data-testid="staking-closed"
          >
            {{ t("Not accepting stake") }}
          </p>
          <div class="staking-action-footer">
            <span class="helper"
              >{{ t("Lane") }}
              {{ laneId === null ? t("—") : `#${laneId}` }}</span
            >
            <button
              type="button"
              class="stake-submit"
              data-ui-primary-action
              :disabled="!canBond || isActionBusy"
              @click="handleBond"
            >
              {{
                actionBusy === "bond"
                  ? t("Reviewing request...")
                  : t("Stake XOR")
              }}
            </button>
          </div>
        </div>

        <div class="stake-validator">
          <p v-if="!npos" class="stake-validator-line">
            <span
              id="staking-validator-summary"
              class="stake-validator-summary"
              data-testid="staking-validator-summary"
            >
              <span class="stake-validator-label">{{ t("Validator") }}</span>
              <strong
                class="stake-validator-name mono"
                :title="selectedValidator || undefined"
                >{{ selectedValidatorLabel }}</strong
              >
              <span
                v-if="
                  selectedValidatorRecord &&
                  selectedValidatorRecord.status.type !== 'Active'
                "
                class="status-pill mini"
                :class="validatorStatusClass(selectedValidatorRecord)"
                >{{ validatorStatusLabel(selectedValidatorRecord) }}</span
              >
            </span>
            <span class="stake-validator-separator" aria-hidden="true">·</span>
            <button
              type="button"
              class="stake-validator-change"
              data-testid="staking-change-validator"
              aria-controls="staking-validator-chooser"
              :disabled="isActionBusy"
              aria-describedby="staking-validator-summary"
              :aria-expanded="validatorChooserOpen ? 'true' : 'false'"
              @click="validatorChooserOpen = !validatorChooserOpen"
            >
              {{ validatorChooserOpen ? t("Done") : t("Change") }}
            </button>
          </p>

          <div
            v-show="npos || validatorChooserOpen"
            id="staking-validator-chooser"
            class="stake-validator-chooser"
          >
            <div v-if="!npos" class="staking-context-card">
              <div class="staking-context-control">
                <label for="staking-group-select">
                  {{ t("Staking group") }}
                </label>
                <select
                  id="staking-group-select"
                  v-model="selectedDataspaceId"
                  :disabled="
                    loadingBootstrap || isActionBusy || !dataspaceOptions.length
                  "
                  @change="handleDataspaceChange"
                >
                  <option
                    v-for="option in dataspaceOptions"
                    :key="option.dataspaceId"
                    :value="option.dataspaceId"
                  >
                    {{ t("Dataspace {id}", { id: option.dataspaceId }) }}
                  </option>
                </select>
              </div>
              <div class="staking-context-control">
                <label for="staking-lane">{{ t("Lane") }}</label>
                <select
                  id="staking-lane"
                  v-model="selectedLaneId"
                  :disabled="
                    loadingBootstrap || isActionBusy || !laneOptions.length
                  "
                  @change="loadLaneData"
                >
                  <option
                    v-for="lane in laneOptions"
                    :key="lane.laneId"
                    :value="lane.laneId"
                  >
                    #{{ lane.laneId }} · {{ lane.alias }}
                  </option>
                </select>
              </div>
            </div>
            <ValidatorList
              v-if="!npos"
              v-bind="listProps"
              :key="listKey"
              @select="selectValidator"
            />
            <template v-if="selectedValidatorRecord">
              <h4 v-if="!npos" class="validator-inspector-heading">
                {{ t("Selected validator") }}
              </h4>
              <dl
                class="validator-inspector-facts"
                data-testid="staking-selected-validator-facts"
              >
                <div
                  v-if="readValidatorEndpoint(selectedValidatorRecord.metadata)"
                >
                  <dt>{{ t("Validator endpoint") }}</dt>
                  <dd class="mono">
                    {{
                      readValidatorEndpoint(selectedValidatorRecord.metadata)
                    }}
                  </dd>
                </div>
                <div>
                  <dt>{{ t("Staked with this validator") }}</dt>
                  <dd>{{ selectedBondedStakeLabel }}</dd>
                </div>
                <div>
                  <dt>{{ t("Lane share") }}</dt>
                  <dd>
                    {{ validatorStakeShareLabel(selectedValidatorRecord) }}
                  </dd>
                </div>
                <div>
                  <dt>{{ t("Self stake") }}</dt>
                  <dd>
                    {{ selectedValidatorRecord.self_stake }}
                    {{ stakeTokenSymbol }}
                  </dd>
                </div>
                <div>
                  <dt>{{ t("Nominators") }}</dt>
                  <dd>
                    {{
                      validatorNominatorCount(selectedValidatorRecord.validator)
                    }}
                  </dd>
                </div>
              </dl>
            </template>
          </div>
        </div>

        <p class="helper stake-unstake-note">
          {{
            t(
              "Unstaking is not available yet because the network has not published its unstaking rules.",
            )
          }}
        </p>

        <div class="staking-messages" aria-live="polite">
          <p v-if="statusMessage" class="helper staking-status-message">
            {{ statusMessage }}
          </p>
          <p
            v-if="assetBalanceError"
            class="message error"
            data-testid="staking-assets-error"
            role="alert"
          >
            {{ assetBalanceError }}
          </p>
          <p
            v-if="validatorsError"
            class="message error"
            data-testid="staking-validators-error"
            role="alert"
          >
            {{ validatorsError }}
          </p>
          <p
            v-if="errorMessage && !operatorError"
            class="message error"
            role="alert"
          >
            {{ errorMessage }}
          </p>
          <p v-if="actionMessage" class="message success">
            {{ actionMessage }}
          </p>
        </div>
      </section>

      <section
        id="staking-rewards"
        ref="rewardsSection"
        tabindex="-1"
        class="staking-summary-card"
        aria-labelledby="staking-summary-heading"
      >
        <h2 id="staking-summary-heading">{{ t("Your stake") }}</h2>
        <dl class="staking-summary-list">
          <div class="staking-stat">
            <dt>{{ t("Staked") }}</dt>
            <dd>{{ bondedStakeForAccountLabel }}</dd>
          </div>
          <div class="staking-stat">
            <dt>{{ t("Rewards") }}</dt>
            <dd>{{ pendingRewardTotalLabel }}</dd>
          </div>
          <div class="staking-stat">
            <dt>{{ t("Claimable amount") }}</dt>
            <dd>{{ claimableRewardLabel }}</dd>
          </div>
        </dl>
        <p
          v-if="laneStakeError"
          class="message error"
          data-testid="staking-lane-stake-error"
          role="alert"
        >
          {{ laneStakeError }}
        </p>
        <p
          v-if="selectedStakeError"
          class="message error"
          data-testid="staking-selected-stake-error"
          role="alert"
        >
          {{ selectedStakeError }}
        </p>

        <div id="staking-panel-rewards" class="staking-rewards-card">
          <p
            v-if="rewardsError"
            class="message error"
            data-testid="staking-rewards-error"
            role="alert"
          >
            {{ rewardsError }}
          </p>
          <div class="staking-action-footer">
            <button
              type="button"
              class="secondary"
              data-ui-primary-action
              :disabled="
                !stakingWritesSupported ||
                !hasActiveLaneContext ||
                !hasClaimableRewards ||
                isActionBusy
              "
              @click="handleClaimRewards"
            >
              {{
                actionBusy === "claim_rewards"
                  ? t("Reviewing request...")
                  : t("Claim Rewards")
              }}
            </button>
          </div>
          <details class="technical-details compact staking-reward-details">
            <summary>{{ t("Reward details") }}</summary>
            <div class="staking-reward-details-body">
              <div
                v-if="rewardsForAccount.length"
                class="table-wrap rewards-table-wrap"
              >
                <table class="table">
                  <thead>
                    <tr>
                      <th>{{ t("Asset") }}</th>
                      <th>{{ t("Amount") }}</th>
                      <th>{{ t("Status") }}</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr
                      v-for="reward in rewardsForAccount"
                      :key="`${reward.lifecycle_seal}:${reward.beneficiary_id}:${reward.expected_claim_sequence}`"
                    >
                      <td>{{ reward.asset }}</td>
                      <td>{{ reward.amount }}</td>
                      <td>
                        {{ reward.claimable ? t("Ready") : t("Pending") }}
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <p v-else-if="rewardsReadState === 'available'" class="helper">
                {{ t("No pending rewards for this lane/account.") }}
              </p>
              <p v-else class="helper">{{ t("Unavailable") }}</p>
            </div>
          </details>
        </div>

        <section
          v-if="pendingUnbonds.length"
          id="staking-withdraw"
          class="staking-withdraw"
          data-testid="staking-withdraw"
          aria-labelledby="staking-withdraw-heading"
        >
          <h3 id="staking-withdraw-heading">
            {{ t("Withdraw unstaked XOR") }}
          </h3>
          <label class="finalize-select">
            {{ t("Unstake request") }}
            <select
              v-model="selectedFinalizeRequestId"
              :disabled="isActionBusy"
            >
              <option
                v-for="request in pendingUnbonds"
                :key="request.request_id"
                :value="request.request_id"
              >
                {{ request.amount }} {{ stakeTokenSymbol }} ·
                {{ formatDateTime(request.release_at_ms) }} ·
                {{ request.request_id }}
              </option>
            </select>
          </label>
          <div class="staking-action-footer">
            <button
              type="button"
              :disabled="
                !stakingWritesSupported ||
                !canSubmit ||
                !pendingUnbonds.length ||
                !selectedFinalizeRequestId ||
                isActionBusy
              "
              @click="handleFinalizeUnbond"
            >
              {{
                actionBusy === "finalize_unbond"
                  ? t("Reviewing request...")
                  : t("Withdraw")
              }}
            </button>
          </div>
        </section>
      </section>
    </div>

    <details class="staking-advanced technical-details">
      <summary>
        <span>{{ t("Operate a validator") }}</span>
        <small>{{ t("Staking details") }}</small>
      </summary>
      <section
        class="validator-operator-card"
        aria-labelledby="operator-heading"
      >
        <header class="staking-section-heading">
          <div>
            <h2 id="operator-heading">{{ t("Operate a validator") }}</h2>
            <p class="helper tight">
              {{
                t(
                  "Register this wallet as validator authority and stake its own XOR before joining consensus.",
                )
              }}
            </p>
          </div>
          <span
            class="status-pill"
            :class="selfValidatorRecord ? 'ok' : undefined"
          >
            {{
              selfValidatorRecord
                ? validatorStatusLabel(selfValidatorRecord)
                : t("Not registered")
            }}
          </span>
        </header>

        <div v-if="selfValidatorRecord" class="operator-status-grid">
          <div class="kv">
            <span class="kv-label">{{ t("Validator account") }}</span>
            <span class="kv-value mono">{{
              selfValidatorRecord.validator
            }}</span>
          </div>
          <div class="kv">
            <span class="kv-label">{{ t("Peer ID") }}</span>
            <span class="kv-value mono">{{
              selfValidatorRecord.peer_id || t("—")
            }}</span>
          </div>
          <div class="kv">
            <span class="kv-label">{{ t("Total stake") }}</span>
            <span class="kv-value"
              >{{ selfValidatorRecord.total_stake }}
              {{ stakeTokenSymbol }}</span
            >
          </div>
          <div class="kv">
            <span class="kv-label">{{ t("Fees / rewards pending") }}</span>
            <span class="kv-value">{{ pendingRewardTotalLabel }}</span>
          </div>
        </div>

        <div v-if="!selfValidatorRecord" class="operator-detail-grid">
          <div class="operator-form-grid">
            <label>
              {{ t("Consensus peer ID") }}
              <input v-model.trim="operatorPeerId" type="text" />
            </label>
            <label>
              {{ t("Validator endpoint") }}
              <input v-model.trim="operatorEndpoint" type="text" />
            </label>
            <label>
              {{ t("Commission (%)") }}
              <input
                v-model.trim="operatorCommissionPercent"
                :placeholder="t('Not accepting stake')"
                type="text"
                inputmode="decimal"
              />
            </label>
            <label>
              {{ t("Self stake (XOR)") }}
              <input
                v-model.trim="operatorSelfStake"
                type="text"
                inputmode="decimal"
              />
            </label>
          </div>
          <div class="staking-network-details">
            <div class="kv">
              <span class="kv-label">{{ t("Alias") }}</span>
              <span class="kv-value">{{ laneContext?.alias || t("—") }}</span>
            </div>
            <div class="kv">
              <span class="kv-label">{{ t("Signer") }}</span>
              <span class="kv-value mono">{{
                stakerAccountId || t("Not configured")
              }}</span>
            </div>
            <div class="kv">
              <span class="kv-label">{{ t("Endpoint") }}</span>
              <span class="kv-value mono">{{
                session.connection.toriiUrl
              }}</span>
            </div>
          </div>
        </div>

        <div class="operator-actions">
          <button
            class="secondary"
            type="button"
            :disabled="!selfValidatorRecord || isActionBusy"
            @click="selectSelfValidator"
          >
            {{ t("Select my validator") }}
          </button>
          <button
            v-if="!selfValidatorRecord"
            type="button"
            :disabled="
              !stakingWritesSupported || !canRegisterValidator || isActionBusy
            "
            @click="handleRegisterValidator"
          >
            {{
              actionBusy === "registration"
                ? t("Reviewing request...")
                : t("Join consensus")
            }}
          </button>
        </div>
        <p
          v-if="errorMessage && operatorError"
          role="alert"
          class="message error"
        >
          {{ errorMessage }}
        </p>
      </section>
    </details>
    <StakingReviewDialog
      v-if="review"
      :review="review"
      :busy="submitting"
      @cancel="cancelReview"
      @confirm="confirmReview"
    />
  </div>
</template>

<script setup lang="ts">
import { readWalletHoldings } from "@/utils/walletHoldings";
import { computed, onBeforeUnmount, ref, watch } from "vue";
import ValidatorList from "@/components/staking/ValidatorList.vue";
import StakingReviewDialog from "@/components/staking/StakingReviewDialog.vue";
import type {
  StakingAction,
  StakingContext,
  StakingReview,
  DelegationTerms,
} from "@/types/staking";
import { useAppI18n } from "@/composables/useAppI18n";
import { AppButton, RouteHeaderAction } from "@/components/ui";
import {
  prepareStaking,
  confirmStaking,
  cancelStaking,
  fetchAccountAssets,
  getNexusPublicLaneRewards,
  getNexusPublicLaneStake,
  getNexusPublicLaneValidators,
  getNexusLifecycle,
} from "@/services/iroha";
import { useEndpointStore } from "@/stores/endpoint";
import { useSessionStore } from "@/stores/session";
import type {
  PublicLaneRewardsResponseView,
  PublicLaneStakeResponseView,
  PublicLaneValidatorRecordView,
} from "@/types/iroha";
import {
  chooseDefaultDataspaceId,
  compareDecimalStrings,
  collectDataspaceOptions,
  acceptsStake,
  commissionFromPercent,
  delegationTerms,
  hasClaimableRewards as hasClaimableRewardsInList,
  pickDefaultValidator,
  readValidatorEndpoint,
  resolveLaneForDataspace,
  sumXor,
  xorLiteral,
  xorMinor,
  type DataspaceOption,
} from "@/utils/staking";
import {
  compactIdentifier,
  resolveToriiXorAsset,
  SORA_XOR_ASSET_DEFINITION_ID,
} from "@/utils/assetId";
import { toUserFacingErrorMessage } from "@/utils/errorMessage";
import { appendTransactionFee } from "@/utils/transactionFee";
import { assertFinalizedSubmissionResult } from "@/utils/transactionFinality";

const props = defineProps<{ npos?: boolean }>();
const session = useSessionStore();
const endpointStore = useEndpointStore();
const activeAccount = computed(() => session.activeAccount);
const { localeStore, t } = useAppI18n();

const loadingBootstrap = ref(false);
const loadingLaneData = ref(false);
const actionBusy = ref<StakingAction["kind"] | null>(null);
const review = ref<StakingReview | null>(null);
const submitting = ref(false);
const operatorError = ref(false);
let actionGeneration = 0;
const refreshGeneration = ref(0);
const laneRequestGeneration = ref(0);
const suppressValidatorReload = ref(false);

const statusMessage = ref("");
const actionMessage = ref("");
const errorMessage = ref("");

type ReadState = "idle" | "available" | "unavailable";

const dataspaceOptions = ref<DataspaceOption[]>([]);
const selectedDataspaceId = ref<string | null>(null);
const validators = ref<PublicLaneValidatorRecordView[]>([]);
const validatorsComplete = ref(false);
const selectedLaneId = ref<number | null>(null);
const selectedValidator = ref("");
const validatorChooserOpen = ref(false);
const bondAmount = ref("");
const useMaximum = ref(false);
const fillMaximum = () => {
  bondAmount.value = stakeTokenBalance.value;
  useMaximum.value = true;
};
const operatorPeerId = ref("");
const operatorEndpoint = ref("");
const operatorCommissionPercent = ref("");
const operatorSelfStake = ref("");
const selectedFinalizeRequestId = ref("");
const stakeTokenBalance = ref("0");
const stakeTokenSymbol = ref("XOR");

const stakeResponse = ref<PublicLaneStakeResponseView | null>(null);
const laneStakeResponse = ref<PublicLaneStakeResponseView | null>(null);
const rewardsResponse = ref<PublicLaneRewardsResponseView | null>(null);
const assetBalanceReadState = ref<ReadState>("idle");
const validatorsReadState = ref<ReadState>("idle");
const selectedStakeReadState = ref<ReadState>("idle");
const laneStakeReadState = ref<ReadState>("idle");
const rewardsReadState = ref<ReadState>("idle");
const assetBalanceError = ref("");
const validatorsError = ref("");
const selectedStakeError = ref("");
const laneStakeError = ref("");
const rewardsError = ref("");
const bootstrapContextKey = ref("");
const laneDataContextKey = ref("");

const stakerAccountId = computed(() => activeAccount.value?.accountId ?? "");
const laneContext = computed(() =>
  resolveLaneForDataspace(
    dataspaceOptions.value,
    selectedDataspaceId.value,
    selectedLaneId.value,
  ),
);
const laneOptions = computed(
  () =>
    dataspaceOptions.value.find(
      (option) => option.dataspaceId === selectedDataspaceId.value,
    )?.lanes ?? [],
);
const laneId = computed(() => laneContext.value?.laneId ?? null);
const selfValidatorRecord = computed(() =>
  validators.value.find((entry) => entry.validator === stakerAccountId.value),
);
const selectedValidatorRecord = computed(() =>
  validators.value.find((entry) => entry.validator === selectedValidator.value),
);
const selectedValidatorLabel = computed(() => {
  if (selectedValidator.value) {
    return compactIdentifier(selectedValidator.value);
  }
  if (validatorsReadState.value === "available") {
    return t("None");
  }
  return validatorsReadState.value === "unavailable"
    ? t("Unavailable")
    : t("—");
});

const selectedStakeShare = computed(() => {
  if (
    !stakeResponse.value ||
    !stakerAccountId.value ||
    !selectedValidator.value
  ) {
    return null;
  }
  return (
    stakeResponse.value.items.find(
      (entry) =>
        entry.staker === stakerAccountId.value &&
        entry.validator === selectedValidator.value,
    ) ?? null
  );
});

const accountStakeShares = computed(() => {
  if (!laneStakeResponse.value || !stakerAccountId.value) {
    return [];
  }
  return laneStakeResponse.value.items.filter(
    (entry) => entry.staker === stakerAccountId.value,
  );
});

const pendingUnbonds = computed(() =>
  selectedStakeReadState.value === "available"
    ? (selectedStakeShare.value?.pending_unbonds ?? [])
    : [],
);
const rewardsForAccount = computed(() =>
  rewardsReadState.value === "available"
    ? (rewardsResponse.value?.items ?? [])
    : [],
);
const hasClaimableRewards = computed(() =>
  hasClaimableRewardsInList(rewardsForAccount.value),
);
const hasActiveLaneContext = computed(() =>
  Boolean(
    session.connection.toriiUrl &&
      session.connection.networkId &&
      stakerAccountId.value &&
      laneId.value !== null &&
      !loadingBootstrap.value &&
      !loadingLaneData.value,
  ),
);
const canSubmit = computed(
  () =>
    hasActiveLaneContext.value &&
    validatorsReadState.value === "available" &&
    Boolean(selectedValidatorRecord.value),
);

const inspectedConnection = computed(() => {
  const inspection = endpointStore.inspection;
  const { toriiUrl, chainId, networkId, networkPrefix } = session.connection;
  return (
    inspection?.toriiUrl === toriiUrl &&
    inspection.expected.networkId === networkId &&
    inspection.expected.chainId === chainId &&
    inspection.expected.networkPrefix === networkPrefix
  );
});
const stakingWritesSupported = computed(
  () =>
    inspectedConnection.value &&
    endpointStore.writeAllowed &&
    endpointStore.inspection?.features.stakingWrites.supported === true,
);

const stakingWritePrerequisite = computed(() => {
  if (endpointStore.state === "checking" || !inspectedConnection.value) {
    return t("Wait for endpoint capability inspection to finish.");
  }
  if (!endpointStore.writeAllowed) {
    return (
      endpointStore.diagnostic ||
      t("Writes are blocked until the endpoint identity is verified.")
    );
  }
  return t(
    "This endpoint does not advertise the required staking write operations.",
  );
});

const isActionBusy = computed(() => actionBusy.value !== null);

const hasBondableBalance = computed(() => {
  if (assetBalanceReadState.value !== "available") {
    return false;
  }
  try {
    return compareDecimalStrings(stakeTokenBalance.value, "0") > 0;
  } catch (_error) {
    return false;
  }
});

const canRegisterValidator = computed(
  () =>
    hasActiveLaneContext.value &&
    validatorsReadState.value === "available" &&
    !selfValidatorRecord.value &&
    Boolean(operatorPeerId.value && operatorSelfStake.value) &&
    hasBondableBalance.value,
);
const selectedTerms = computed(() =>
  selectedValidatorRecord.value &&
  selectedValidator.value !== stakerAccountId.value
    ? delegationTerms(selectedValidatorRecord.value.metadata)
    : null,
);
const selectedAcceptsStake = computed(
  () =>
    selectedValidatorRecord.value &&
    acceptsStake(selectedValidatorRecord.value, stakerAccountId.value),
);
const canBond = computed(
  () =>
    stakingWritesSupported.value &&
    canSubmit.value &&
    selectedAcceptsStake.value &&
    hasBondableBalance.value,
);
const formatDateTime = (value: number) =>
  new Intl.DateTimeFormat(localeStore.current, {
    dateStyle: "medium",
    timeStyle: "short",
  }).format(new Date(value));
const formatPercent = (value: number) =>
  new Intl.NumberFormat(localeStore.current, {
    maximumFractionDigits: 2,
  }).format(value);
const stakeTokenBalanceLabel = computed(() =>
  assetBalanceReadState.value === "available"
    ? `${stakeTokenBalance.value} XOR`
    : t("Unavailable"),
);
const bondedStakeForAccountLabel = computed(() =>
  laneStakeReadState.value === "available"
    ? sumXor(accountStakeShares.value.map((v) => v.bonded)) + " XOR"
    : t("Unavailable"),
);
const rewardLabel = (claimableOnly: boolean) =>
  rewardsReadState.value === "available"
    ? sumXor(
        rewardsForAccount.value
          .filter((item) => !claimableOnly || item.claimable)
          .map((item) => item.amount),
      ) + " XOR"
    : t("Unavailable");
const pendingRewardTotalLabel = computed(() => rewardLabel(false));
const claimableRewardLabel = computed(() => rewardLabel(true));

const selectedBondedStakeLabel = computed(() =>
  selectedStakeReadState.value === "available"
    ? `${selectedStakeShare.value?.bonded ?? t("0")} ${stakeTokenSymbol.value}`
    : t("Unavailable"),
);

const formatValidatorCommission = (
  validator: PublicLaneValidatorRecordView,
) => {
  const commissionBps =
    delegationTerms(validator.metadata)?.commissionBps ?? null;
  if (commissionBps === null) {
    return t("—");
  }
  return t("{value}%", { value: formatPercent(commissionBps / 100) });
};

const validatorStatusClass = (validator: PublicLaneValidatorRecordView) => {
  if (validator.status.type === "Active") return "ok";
  if (validator.status.type === "Slashed") return "error";
  return "";
};

const validatorStatusLabel = (validator: PublicLaneValidatorRecordView) => {
  switch (validator.status.type) {
    case "Active":
      return t("Active");
    case "PendingActivation":
      return t("Pending activation");
    case "AwaitingReadiness":
      return t("Awaiting readiness");
    case "Exiting":
      return t("Exiting");
    case "Exited":
      return t("Exited");
    case "Slashed":
      return t("Slashed");
  }
};

const listKey = computed(() =>
  [
    session.connection.networkId,
    session.connection.toriiUrl,
    session.connection.networkPrefix,
    stakerAccountId.value,
    laneId.value,
  ].join("|"),
);
const listProps = computed(() => ({
  validators: validators.value,
  accountId: stakerAccountId.value,
  selected: selectedValidator.value,
  loading: loadingBootstrap.value || loadingLaneData.value,
  disabled:
    isActionBusy.value || loadingBootstrap.value || loadingLaneData.value,
  available: validatorsReadState.value === "available",
  directory: Boolean(props.npos),
  positionsComplete:
    laneStakeReadState.value === "available" &&
    laneStakeResponse.value?.items.length === laneStakeResponse.value?.total,
  positions: new Map(
    laneStakeReadState.value === "available"
      ? accountStakeShares.value.map((row) => [row.validator, row.bonded])
      : [],
  ),
  statusLabel: validatorStatusLabel,
  commissionLabel: formatValidatorCommission,
  laneShareLabel: validatorStakeShareLabel,
}));

const validatorNominatorCount = (validator: string) => {
  if (laneStakeReadState.value !== "available" || !laneStakeResponse.value) {
    return t("Unavailable");
  }
  return laneStakeResponse.value.items.filter((entry) => {
    if (entry.validator !== validator || entry.staker === validator) {
      return false;
    }
    try {
      return compareDecimalStrings(entry.bonded, "0") > 0;
    } catch (_error) {
      return false;
    }
  }).length;
};

const validatorStakeShareLabel = (validator: PublicLaneValidatorRecordView) => {
  if (!validatorsComplete.value || validatorsReadState.value !== "available")
    return t("Unavailable");
  const total = validators.value.reduce(
    (sum, v) => sum + xorMinor(v.total_stake),
    0n,
  );
  return total > 0n
    ? t("{value}%", {
        value: formatPercent(
          Number(
            (xorMinor(validator.total_stake) * 10000n + total / 2n) / total,
          ) / 100,
        ),
      })
    : t("—");
};

const selectValidator = (validator: string) => {
  if (isActionBusy.value) return;
  if (validator !== selectedValidator.value && useMaximum.value)
    bondAmount.value = "";
  useMaximum.value = false;
  selectedValidator.value = validator;
  if (props.npos && window.matchMedia?.("(max-width: 1120px)").matches) {
    document.getElementById("staking-heading")?.focus();
  }
  errorMessage.value = "";
};

const selectSelfValidator = () => {
  if (selfValidatorRecord.value) {
    selectValidator(selfValidatorRecord.value.validator);
  }
};

const operatorDelegation = computed<DelegationTerms | null>(() =>
  commissionFromPercent(operatorCommissionPercent.value),
);

const toPositiveAmount = (value: string, label: string) => {
  const input = value.trim();
  if (!/^\d+(\.\d+)?$/u.test(input) || /^0+(\.0+)?$/u.test(input)) {
    throw new Error(t("{label} must be greater than zero.", { label }));
  }
  const [whole, decimal = ""] = input.split(".");
  const fraction = decimal.replace(/0+$/u, "");
  if (fraction.length > 9) throw new Error(t("Use up to 9 decimal places."));
  const normalized =
    whole.replace(/^0+(?=\d)/u, "") + (fraction ? "." + fraction : "");
  xorMinor(normalized);
  return normalized;
};

const enforceAmountWithinLimit = (
  amount: string,
  maxAmount: string,
  maxAmountLabel: string,
) => {
  if (compareDecimalStrings(amount, maxAmount) > 0) {
    throw new Error(
      t("Amount exceeds available {label} ({amount} {symbol}).", {
        label: maxAmountLabel,
        amount: maxAmount,
        symbol: stakeTokenSymbol.value,
      }),
    );
  }
};

const resetLaneState = () => {
  bondAmount.value = "";
  useMaximum.value = false;
  operatorPeerId.value = "";
  operatorCommissionPercent.value = "";
  operatorSelfStake.value = "";
  operatorEndpoint.value = "";
  validators.value = [];
  validatorsComplete.value = false;
  selectedValidator.value = "";
  stakeResponse.value = null;
  laneStakeResponse.value = null;
  rewardsResponse.value = null;
  validatorsReadState.value = "idle";
  selectedStakeReadState.value = "idle";
  laneStakeReadState.value = "idle";
  rewardsReadState.value = "idle";
  validatorsError.value = "";
  selectedStakeError.value = "";
  laneStakeError.value = "";
  rewardsError.value = "";
  laneDataContextKey.value = "";
  selectedFinalizeRequestId.value = "";
};

const resetBootstrapState = () => {
  dataspaceOptions.value = [];
  selectedDataspaceId.value = null;
  selectedLaneId.value = null;
  stakeTokenBalance.value = "0";
  stakeTokenSymbol.value = "XOR";
  assetBalanceReadState.value = "idle";
  assetBalanceError.value = "";
  suppressValidatorReload.value = false;
  loadingLaneData.value = false;
  resetLaneState();
};

const loadLaneData = async () => {
  const toriiUrl = session.connection.toriiUrl;
  const accountId = stakerAccountId.value;
  const currentLaneId = laneId.value;
  if (!toriiUrl || !accountId || currentLaneId === null) {
    laneRequestGeneration.value += 1;
    resetLaneState();
    return;
  }

  const currentLaneContextKey = [
    toriiUrl,
    session.connection.networkId,
    session.connection.networkPrefix,
    accountId,
    currentLaneId,
  ].join("|");
  if (laneDataContextKey.value !== currentLaneContextKey) {
    resetLaneState();
    laneDataContextKey.value = currentLaneContextKey;
  }

  const requestGeneration = laneRequestGeneration.value + 1;
  laneRequestGeneration.value = requestGeneration;
  loadingLaneData.value = true;

  try {
    const [validatorsResult, rewardsResult, laneStakeResult] =
      await Promise.allSettled([
        getNexusPublicLaneValidators({
          toriiUrl,
          laneId: currentLaneId,
        }),
        getNexusPublicLaneRewards({
          toriiUrl,
          laneId: currentLaneId,
          account: accountId,
        }),
        getNexusPublicLaneStake({ toriiUrl, laneId: currentLaneId }),
      ]);
    if (
      requestGeneration !== laneRequestGeneration.value ||
      session.connection.toriiUrl !== toriiUrl ||
      stakerAccountId.value !== accountId ||
      laneId.value !== currentLaneId
    ) {
      return;
    }

    if (validatorsResult.status === "fulfilled") {
      validators.value = validatorsResult.value.items;
      validatorsComplete.value =
        validators.value.length === validatorsResult.value.total;
      validatorsReadState.value = "available";
      validatorsError.value = "";
    } else {
      validatorsReadState.value = "unavailable";
      validatorsError.value = toUserFacingErrorMessage(
        validatorsResult.reason,
        t("Failed to load lane validators."),
      );
    }

    if (rewardsResult.status === "fulfilled") {
      rewardsResponse.value = rewardsResult.value;
      rewardsReadState.value = "available";
      rewardsError.value = "";
    } else {
      rewardsReadState.value = "unavailable";
      rewardsError.value = toUserFacingErrorMessage(
        rewardsResult.reason,
        t("Failed to load pending rewards."),
      );
    }

    if (laneStakeResult.status === "fulfilled") {
      laneStakeResponse.value = laneStakeResult.value;
      laneStakeReadState.value = "available";
      laneStakeError.value = "";
    } else {
      laneStakeReadState.value = "unavailable";
      laneStakeError.value = toUserFacingErrorMessage(
        laneStakeResult.reason,
        t("Failed to load lane stake."),
      );
    }

    const nextValidator = pickDefaultValidator(
      validators.value,
      selectedValidator.value,
      stakerAccountId.value,
    );
    const [stakeResult] = await Promise.allSettled([
      nextValidator
        ? getNexusPublicLaneStake({
            toriiUrl,
            laneId: currentLaneId,
            validator: nextValidator,
          })
        : Promise.resolve(null),
    ]);
    if (
      requestGeneration !== laneRequestGeneration.value ||
      session.connection.toriiUrl !== toriiUrl ||
      stakerAccountId.value !== accountId ||
      laneId.value !== currentLaneId
    ) {
      return;
    }

    suppressValidatorReload.value = nextValidator !== selectedValidator.value;
    selectedValidator.value = nextValidator;
    if (stakeResult.status === "fulfilled") {
      stakeResponse.value = stakeResult.value;
      selectedStakeReadState.value =
        nextValidator || validatorsReadState.value === "available"
          ? "available"
          : "unavailable";
      selectedStakeError.value =
        selectedStakeReadState.value === "available"
          ? ""
          : validatorsError.value;
    } else {
      selectedStakeReadState.value = "unavailable";
      selectedStakeError.value = toUserFacingErrorMessage(
        stakeResult.reason,
        t("Failed to load wallet stake."),
      );
    }
  } catch (error) {
    if (
      requestGeneration !== laneRequestGeneration.value ||
      session.connection.toriiUrl !== toriiUrl ||
      stakerAccountId.value !== accountId ||
      laneId.value !== currentLaneId
    ) {
      return;
    }
    validatorsReadState.value = "unavailable";
    validatorsError.value = toUserFacingErrorMessage(
      error,
      t("Failed to load lane validators."),
    );
  } finally {
    if (requestGeneration === laneRequestGeneration.value) {
      loadingLaneData.value = false;
    }
  }
};

const refresh = async () => {
  const toriiUrl = session.connection.toriiUrl;
  const accountId = activeAccount.value?.accountId;
  if (!toriiUrl || !accountId) {
    refreshGeneration.value += 1;
    laneRequestGeneration.value += 1;
    bootstrapContextKey.value = "";
    errorMessage.value = "";
    actionMessage.value = "";
    statusMessage.value = t("Set up network and wallet first.");
    loadingBootstrap.value = false;
    resetBootstrapState();
    return;
  }

  const requestGeneration = refreshGeneration.value + 1;
  refreshGeneration.value = requestGeneration;
  laneRequestGeneration.value += 1;
  const currentBootstrapContextKey = [
    toriiUrl,
    session.connection.networkId,
    session.connection.networkPrefix,
    accountId,
    session.connection.assetDefinitionId,
  ].join("|");
  if (bootstrapContextKey.value !== currentBootstrapContextKey) {
    resetBootstrapState();
    bootstrapContextKey.value = currentBootstrapContextKey;
  }
  loadingBootstrap.value = true;
  errorMessage.value = "";
  actionMessage.value = "";

  try {
    const [lifecycleResult, accountAssetsResult] = await Promise.allSettled([
      getNexusLifecycle(toriiUrl),
      readWalletHoldings(
        (page) =>
          fetchAccountAssets({
            toriiUrl,
            networkId: session.connection.networkId,
            networkPrefix: session.connection.networkPrefix,
            accountId,
            ...page,
          }),
        () => requestGeneration === refreshGeneration.value,
      ),
    ]);
    if (
      requestGeneration !== refreshGeneration.value ||
      session.connection.toriiUrl !== toriiUrl ||
      activeAccount.value?.accountId !== accountId
    ) {
      return;
    }

    if (accountAssetsResult.status === "fulfilled") {
      const detectedStakeAsset = resolveToriiXorAsset(
        accountAssetsResult.value,
        [SORA_XOR_ASSET_DEFINITION_ID],
      );
      if (detectedStakeAsset) {
        stakeTokenBalance.value = detectedStakeAsset.quantity;
        stakeTokenSymbol.value = "XOR";
        assetBalanceReadState.value = "available";
        assetBalanceError.value = "";
      } else {
        assetBalanceReadState.value = "unavailable";
        assetBalanceError.value = t("Wallet stake balance is unavailable.");
      }
    } else {
      assetBalanceReadState.value = "unavailable";
      assetBalanceError.value = toUserFacingErrorMessage(
        accountAssetsResult.reason,
        t("Wallet stake balance is unavailable."),
      );
    }

    if (lifecycleResult.status === "rejected") {
      throw lifecycleResult.reason;
    }

    // Only lane zero elects global NPoS validators. Never substitute a committee lane.
    const catalog = lifecycleResult.value;
    const options = collectDataspaceOptions(
      props.npos
        ? { ...catalog, lanes: catalog.lanes.filter((lane) => lane.id === 0) }
        : catalog,
    );
    dataspaceOptions.value = options;
    const globalGroup = options.find((option) =>
      option.lanes.some((lane) => lane.laneId === 0),
    );
    selectedDataspaceId.value = chooseDefaultDataspaceId(
      options,
      selectedDataspaceId.value ?? globalGroup?.dataspaceId ?? null,
    );
    selectedLaneId.value = laneId.value;
    if (!options.length) {
      statusMessage.value = props.npos
        ? t("NPoS staking requires public lane 0.")
        : t("No public lanes found on this Torii endpoint.");
      resetLaneState();
      return;
    }

    // The unstaking limitation is stated once beside the Stake action, so a
    // successful load needs no status line.
    statusMessage.value =
      accountAssetsResult.status === "rejected"
        ? t("Wallet stake balance is unavailable.")
        : "";
    await loadLaneData();
  } catch (error) {
    if (
      requestGeneration !== refreshGeneration.value ||
      session.connection.toriiUrl !== toriiUrl ||
      activeAccount.value?.accountId !== accountId
    ) {
      return;
    }
    resetLaneState();
    dataspaceOptions.value = [];
    statusMessage.value = "";
    errorMessage.value = toUserFacingErrorMessage(
      error,
      t("Failed to load staking state."),
    );
  } finally {
    if (requestGeneration === refreshGeneration.value) {
      loadingBootstrap.value = false;
    }
  }
};

const handleDataspaceChange = () => {
  selectedLaneId.value = laneOptions.value[0]?.laneId ?? null;
  loadLaneData();
};

const stakingContext = (): StakingContext => {
  if (!hasActiveLaneContext.value || laneId.value === null)
    throw new Error(t("Set up network and wallet first."));
  const { toriiUrl, chainId, networkId, networkPrefix } = session.connection;
  return {
    toriiUrl,
    chainId,
    networkId,
    networkPrefix,
    accountId: stakerAccountId.value,
    laneId: laneId.value,
  };
};
const cancelReview = () => {
  actionGeneration++;
  if (isActionBusy.value) cancelStaking();
  actionBusy.value = null;
  submitting.value = false;
  review.value = null;
};
onBeforeUnmount(cancelReview);
watch(stakingWritesSupported, (supported) => {
  if (!supported && !submitting.value) cancelReview();
});

const runAction = async (
  kind: StakingAction["kind"],
  build: () => StakingAction,
) => {
  if (isActionBusy.value) return;
  const generation = ++actionGeneration;
  errorMessage.value = "";
  actionMessage.value = "";
  operatorError.value = kind === "registration";
  try {
    if (!stakingWritesSupported.value)
      throw new Error(stakingWritePrerequisite.value);
    const context = stakingContext();
    const action = build();
    actionBusy.value = kind;
    let prepared = await prepareStaking({ context, action });
    if (generation !== actionGeneration) return;
    if ("amount" in action) {
      const excess = (quote: StakingReview) => {
        const debit = quote.maximumDebits.find(
          (line) => line.assetDefinitionId === SORA_XOR_ASSET_DEFINITION_ID,
        );
        if (!debit) throw new Error(t("Action failed."));
        return (
          xorMinor(debit.maximumAmount) - xorMinor(stakeTokenBalance.value)
        );
      };
      const over = excess(prepared);
      // Max is the only request allowed to adjust for fees. Always prepare and
      // quote the smaller amount anew, then show that exact amount for consent.
      if (
        action.kind === "bond" &&
        useMaximum.value &&
        over > 0n &&
        over < xorMinor(action.amount)
      ) {
        const amount = xorLiteral(xorMinor(action.amount) - over);
        prepared = await prepareStaking({
          context,
          action: { ...action, amount },
        });
        if (generation !== actionGeneration) return;
        bondAmount.value = amount;
        useMaximum.value = false;
      }
      if (excess(prepared) > 0n)
        throw new Error(t("Stake and fees exceed your available XOR."));
    }
    review.value = prepared;
  } catch (error) {
    if (generation !== actionGeneration) return;
    cancelReview();
    const message = toUserFacingErrorMessage(error, t("Action failed."));
    errorMessage.value =
      message === "Validator terms changed. Refresh and review the new terms."
        ? t("Validator terms changed. Refresh and review the new terms.")
        : message;
  }
};

const confirmReview = async () => {
  const pending = review.value;
  if (!pending || submitting.value || !stakingWritesSupported.value) return;
  const generation = actionGeneration;
  submitting.value = true;
  try {
    const result = await confirmStaking({
      token: pending.token,
      context: stakingContext(),
    });
    if (generation !== actionGeneration) return;
    assertFinalizedSubmissionResult(result);
    const args = { block: result.finality.blockHeight, hash: result.hash };
    const message = {
      bond: t("Stake finalized in block {block}: {hash}", args),
      registration: t(
        "Validator registration finalized in block {block}: {hash}",
        args,
      ),
      finalize_unbond: t("Withdrawal finalized in block {block}: {hash}", args),
      claim_rewards: t("Reward claim finalized in block {block}: {hash}", args),
    }[pending.action.kind];
    review.value = null;
    if (pending.action.kind === "bond") {
      bondAmount.value = "";
      useMaximum.value = false;
    }
    if (pending.action.kind === "registration") operatorSelfStake.value = "";
    await refresh();
    if (generation === actionGeneration)
      actionMessage.value = appendTransactionFee(message, result, t);
  } catch (error) {
    if (generation === actionGeneration)
      errorMessage.value = toUserFacingErrorMessage(error, t("Action failed."));
  } finally {
    if (generation === actionGeneration) cancelReview();
  }
};

const handleBond = () =>
  runAction("bond", () => {
    const record = selectedValidatorRecord.value;
    if (!canBond.value || !record) throw new Error(t("Not accepting stake"));
    const amount = toPositiveAmount(bondAmount.value, t("Amount"));
    enforceAmountWithinLimit(
      amount,
      stakeTokenBalance.value,
      t("stake balance"),
    );
    return {
      kind: "bond",
      validator: record.validator,
      peerId: record.peer_id,
      amount,
      delegation: selectedTerms.value,
    };
  });

const handleRegisterValidator = () =>
  runAction("registration", () => {
    if (!canRegisterValidator.value)
      throw new Error(
        t("Connection, account, dataspace, and validator are required."),
      );
    const amount = toPositiveAmount(operatorSelfStake.value, t("Self stake"));
    enforceAmountWithinLimit(
      amount,
      stakeTokenBalance.value,
      t("stake balance"),
    );
    if (operatorCommissionPercent.value && !operatorDelegation.value)
      throw new Error(
        t("Enter a commission from 0% to 100% with up to two decimal places."),
      );
    return {
      kind: "registration",
      amount,
      peerId: operatorPeerId.value,
      endpoint: operatorEndpoint.value,
      delegation: operatorDelegation.value,
    };
  });

const handleFinalizeUnbond = () =>
  runAction("finalize_unbond", () => {
    const requestId = selectedFinalizeRequestId.value;
    if (
      !canSubmit.value ||
      !pendingUnbonds.value.some((entry) => entry.request_id === requestId)
    )
      throw new Error(t("Select an unstake request first."));
    return {
      kind: "finalize_unbond",
      validator: selectedValidator.value,
      requestId,
    };
  });

const handleClaimRewards = () =>
  runAction("claim_rewards", () => {
    if (!hasClaimableRewards.value)
      throw new Error(t("No pending rewards available to claim."));
    return { kind: "claim_rewards" };
  });

watch(
  selectedValidator,
  async (next, previous) => {
    if (suppressValidatorReload.value) {
      suppressValidatorReload.value = false;
      return;
    }
    const toriiUrl = session.connection.toriiUrl;
    const accountId = stakerAccountId.value;
    const currentLaneId = laneId.value;
    if (
      !next ||
      next === previous ||
      !toriiUrl ||
      !accountId ||
      currentLaneId === null
    ) {
      return;
    }
    const requestGeneration = laneRequestGeneration.value + 1;
    laneRequestGeneration.value = requestGeneration;
    loadingLaneData.value = true;
    stakeResponse.value = null;
    selectedStakeReadState.value = "idle";
    selectedStakeError.value = "";
    try {
      const nextStakeResponse = await getNexusPublicLaneStake({
        toriiUrl,
        laneId: currentLaneId,
        validator: next,
      });
      if (
        requestGeneration !== laneRequestGeneration.value ||
        session.connection.toriiUrl !== toriiUrl ||
        stakerAccountId.value !== accountId ||
        laneId.value !== currentLaneId ||
        selectedValidator.value !== next
      ) {
        return;
      }
      stakeResponse.value = nextStakeResponse;
      selectedStakeReadState.value = "available";
      selectedStakeError.value = "";
    } catch (error) {
      if (
        requestGeneration !== laneRequestGeneration.value ||
        session.connection.toriiUrl !== toriiUrl ||
        stakerAccountId.value !== accountId ||
        laneId.value !== currentLaneId ||
        selectedValidator.value !== next
      ) {
        return;
      }
      selectedStakeReadState.value = "unavailable";
      selectedStakeError.value = toUserFacingErrorMessage(
        error,
        t("Failed to load wallet stake."),
      );
    } finally {
      if (requestGeneration === laneRequestGeneration.value) {
        loadingLaneData.value = false;
      }
    }
  },
  { flush: "post" },
);

watch(
  pendingUnbonds,
  (items) => {
    if (!items.length) {
      selectedFinalizeRequestId.value = "";
      return;
    }
    const stillExists = items.some(
      (item) => item.request_id === selectedFinalizeRequestId.value,
    );
    if (!stillExists) {
      selectedFinalizeRequestId.value = items[0].request_id;
    }
  },
  { immediate: true },
);

watch(
  () => [
    session.connection.toriiUrl,
    session.connection.chainId,
    session.connection.networkId,
    session.connection.networkPrefix,
    session.connection.assetDefinitionId,
    activeAccount.value?.accountId,
  ],
  () => {
    cancelReview();
    refresh();
  },
  { immediate: true },
);

const rewardsSection = ref<HTMLElement>();
if (window.location.hash === "#/staking#staking-rewards") {
  watch(
    loadingBootstrap,
    () => {
      if (window.location.hash !== "#/staking#staking-rewards") return;
      rewardsSection.value?.focus({ preventScroll: true });
      rewardsSection.value?.scrollIntoView?.({ block: "center" });
    },
    { once: true, flush: "post" },
  );
}
</script>

<style scoped>
.npos-workspace {
  display: grid;
  position: relative;
  z-index: 1;
  grid-template-columns: minmax(0, 1fr);
  gap: 24px;
}

.staking-overview {
  display: grid;
  grid-template-columns: minmax(0, 1.45fr) minmax(280px, 1fr);
  gap: 24px;
  align-items: start;
}

.staking-command-card,
.staking-summary-card,
.validator-operator-card {
  min-width: 0;
}

.staking-command-card,
.staking-summary-card {
  display: grid;
  align-content: start;
  gap: 18px;
  padding: clamp(18px, 2.4vw, 28px);
  border: 1px solid var(--frost-border);
  border-radius: 22px;
  box-shadow: var(--shadow-raised);
}

.staking-command-card {
  background: var(--frost-panel);
  -webkit-backdrop-filter: var(--frost-filter-panel);
  backdrop-filter: var(--frost-filter-panel);
}

.staking-summary-card {
  background: var(--frost-panel-raised);
  -webkit-backdrop-filter: var(--frost-filter-panel);
  backdrop-filter: var(--frost-filter-panel);
}

.staking-summary-card h2,
.staking-section-heading h2,
.staking-section-heading h3,
.staking-withdraw h3 {
  margin: 0;
}

.staking-summary-card h2 {
  font-size: 1.05rem;
}

.staking-section-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
}

.staking-section-heading h3,
.staking-withdraw h3 {
  font-size: 0.95rem;
}

.staking-write-prerequisite {
  margin: 0;
}

/* Stake: amount first, then the action, then who receives the stake. */

.stake-form {
  display: grid;
  gap: 12px;
  min-width: 0;
}

.amount-field-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 10px;
  align-items: end;
}

.stake-amount-field,
.finalize-select {
  display: grid;
  gap: 8px;
  min-width: 0;
  margin: 0;
}

.stake-amount-field {
  color: var(--color-text-strong);
  font-weight: 700;
}

.stake-amount-field input,
.finalize-select select {
  width: 100%;
  min-width: 0;
}

.stake-amount-field input {
  min-height: 52px;
  font-size: clamp(1.15rem, 2vw, 1.4rem);
  font-variant-numeric: tabular-nums;
}

.amount-max {
  min-width: 64px;
  min-height: 52px;
  background: transparent;
  box-shadow: none;
}

.stake-available {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 4px 8px;
  margin: 0;
  color: var(--iroha-muted);
  font-size: 0.85rem;
}

.stake-available strong {
  color: var(--color-text-strong);
  font-variant-numeric: tabular-nums;
}

.staking-action-footer,
.operator-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.staking-action-footer .transaction-fee-note,
.validator-operator-card > .transaction-fee-note {
  margin: 0;
}

.stake-submit {
  min-width: 10rem;
  min-height: 48px;
}

.stake-validator {
  display: grid;
  gap: 14px;
  min-width: 0;
  padding-top: 16px;
  border-top: 1px solid var(--panel-border);
}

.stake-validator-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  margin: 0;
}

.stake-validator-summary {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 8px;
  min-width: 0;
}

.stake-validator-label,
.stake-validator-note,
.stake-validator-separator {
  color: var(--iroha-muted);
  font-size: 0.85rem;
}

.stake-validator-name {
  overflow-wrap: anywhere;
}

.stake-validator-change {
  min-height: 44px;
  padding: 0 4px;
  border: 0;
  background: transparent;
  box-shadow: none;
  color: var(--iroha-accent);
  font-weight: 700;
  text-decoration: underline;
  text-underline-offset: 3px;
}

.stake-validator-change:hover:not(:disabled),
.stake-validator-change:active:not(:disabled) {
  color: var(--color-accent-strong);
  background: transparent;
  box-shadow: none;
  transform: none;
}

.stake-validator-chooser {
  display: grid;
  gap: 16px;
  min-width: 0;
}

.staking-context-card {
  display: grid;
  grid-template-columns: minmax(200px, 1fr) minmax(0, 1fr);
  gap: 16px;
  align-items: end;
}

.staking-context-control {
  min-width: 0;
  display: grid;
  gap: 7px;
}

.staking-context-control select {
  width: 100%;
  min-width: 0;
}

.staking-context-control label {
  color: var(--iroha-muted);
  font-size: 0.72rem;
  font-weight: 800;
  letter-spacing: 0.06em;
  text-transform: uppercase;
}

.directory-panel {
  grid-row: span 2;
}
.directory-layout {
  grid-template-columns: minmax(0, 1.25fr) minmax(350px, 1fr);
}
.directory-layout .staking-command-card h2 {
  margin: 0;
  font-size: 1.05rem;
}
.selected-identity summary {
  color: var(--iroha-muted);
  font-size: 0.8rem;
  cursor: pointer;
}
.directory-layout .staking-command-card {
  gap: 14px;
}
.selected-identity {
  display: grid;
  gap: 5px;
  overflow-wrap: anywhere;
}
.terms-line {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 18px;
  margin: 0;
}
.terms-line dt {
  color: var(--iroha-muted);
  font-size: 0.76rem;
}
.terms-line dd {
  font-weight: 700;
  font-size: 0.88rem;
  font-variant-numeric: tabular-nums;
  margin: 4px 0 0;
  overflow-wrap: anywhere;
}
.staking-messages,
.staking-reward-details-body,
.message {
  min-width: 0;
  overflow-wrap: anywhere;
}
.validator-inspector-heading {
  margin: 0;
  color: var(--iroha-muted);
  font-size: 0.72rem;
  font-weight: 800;
  letter-spacing: 0.06em;
  text-transform: uppercase;
}

.validator-inspector-facts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(8.5rem, 1fr));
  gap: 4px 12px;
  margin: 0;
  padding: 6px 4px;
  border: 1px solid var(--panel-border);
  border-radius: 14px;
  background: var(--color-surface-inset);
  box-shadow: var(--shadow-inset);
}

.validator-inspector-facts > div {
  min-width: 0;
  padding: 8px 12px;
}

.validator-inspector-facts dt {
  color: var(--iroha-muted);
  font-size: 0.68rem;
  font-weight: 700;
  text-transform: uppercase;
}

.validator-inspector-facts dd {
  margin: 5px 0 0;
  overflow-wrap: anywhere;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.stake-unstake-note {
  margin: 0;
}

.staking-messages:empty {
  display: none;
}

/* Your stake: totals, rewards, and withdrawals only when one exists. */

.staking-summary-list {
  display: grid;
  margin: 0;
}

.staking-stat {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 4px 16px;
  min-width: 0;
  padding: 12px 0;
  border-bottom: 1px solid var(--panel-border);
}

.staking-stat dt {
  color: var(--iroha-muted);
  font-size: 0.8rem;
  font-weight: 700;
}

.staking-stat dd {
  margin: 0;
  overflow-wrap: anywhere;
  font-size: 1.05rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  text-align: end;
}

.staking-rewards-card,
.staking-withdraw {
  display: grid;
  gap: 14px;
  min-width: 0;
}

.staking-reward-details-body {
  display: grid;
  gap: 12px;
}

.rewards-table-wrap {
  max-height: 220px;
  border: 1px solid var(--panel-border);
  border-radius: 12px;
}

.staking-withdraw {
  padding-top: 16px;
  border-top: 1px solid var(--panel-border);
}

/* Validator operation stays behind its own closed disclosure. */

.staking-advanced {
  margin-top: 0;
  border-color: var(--frost-border);
  border-radius: 18px;
  background: var(--frost-panel-raised);
  box-shadow: var(--shadow-control);
  -webkit-backdrop-filter: var(--frost-filter-panel);
  backdrop-filter: var(--frost-filter-panel);
}

.staking-advanced > summary small {
  color: var(--iroha-muted);
  font-size: 0.72rem;
  font-weight: 500;
  letter-spacing: 0;
  text-transform: none;
}

.validator-operator-card {
  display: grid;
  gap: 20px;
  padding-top: 8px;
}

.operator-status-grid,
.operator-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.operator-detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(280px, 0.75fr);
  gap: 24px;
  align-items: start;
}

.staking-network-details {
  display: grid;
  gap: 12px;
  padding-inline-start: 24px;
  border-inline-start: 1px solid var(--panel-border);
}

.helper {
  margin-top: 10px;
  color: var(--iroha-muted);
  font-size: 0.85rem;
}

.helper.tight {
  margin-top: 4px;
}

.message {
  margin-top: 12px;
  padding: 10px 12px;
  border-radius: 12px;
  font-size: 0.85rem;
}

.message.success {
  border: 1px solid color-mix(in srgb, var(--qs-success) 40%, transparent);
  background: var(--qs-success-soft);
  color: var(--qs-success);
}

.message.error {
  border: 1px solid color-mix(in srgb, var(--qs-danger) 42%, transparent);
  background: var(--qs-danger-soft);
  color: var(--qs-danger);
}

.mono {
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, "Liberation Mono",
    "Courier New", monospace;
  font-size: 0.8rem;
  unicode-bidi: plaintext;
}

@media (max-width: 1120px) {
  .staking-overview,
  .operator-detail-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .staking-network-details {
    padding: 20px 0 0;
    border-inline-start: 0;
    border-top: 1px solid var(--panel-border);
  }
}

@media (min-width: 901px) and (max-height: 760px) {
  .npos-workspace,
  .staking-overview {
    gap: 12px;
  }

  .staking-command-card,
  .staking-summary-card {
    gap: 12px;
    padding-block: 16px;
  }

  .stake-validator {
    padding-top: 12px;
  }

  .validator-inspector-facts > div {
    padding-block: 9px;
  }

  .staking-stat {
    padding-block: 8px;
  }
}

@media (max-width: 760px) {
  .staking-action-footer,
  .operator-actions {
    align-items: stretch;
    flex-direction: column;
  }

  .staking-context-card {
    grid-template-columns: minmax(0, 1fr);
  }

  .staking-command-card,
  .staking-summary-card {
    padding-inline: 18px;
  }

  .operator-actions button,
  .staking-action-footer button {
    width: 100%;
  }
}

@media (max-width: 520px) {
  .amount-field-row,
  .operator-status-grid,
  .operator-form-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .amount-max {
    width: 100%;
  }
}
</style>
