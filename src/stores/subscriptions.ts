import { defineStore } from "pinia";
import { toRaw } from "vue";
import {
  cancelSubscription,
  chargeSubscriptionNow,
  createSubscription,
  keepSubscription,
  listSubscriptionPlans,
  listSubscriptions,
  pauseSubscription,
  reconcileSubscriptionMutation,
  resumeSubscription,
} from "@/services/iroha";
import type {
  SubscriptionActionResponseView,
  SubscriptionCancelInput,
  SubscriptionChargeInput,
  SubscriptionCreateInput,
  SubscriptionListItemView,
  SubscriptionMutationActionView,
  SubscriptionMutationInput,
  SubscriptionPlanListItemView,
  WalletAccountContext,
} from "@/types/iroha";

export const SUBSCRIPTION_STORAGE_KEY = "iroha-demo:subscriptions";

type SubscriptionState = {
  hydrated: boolean;
  loading: boolean;
  recordsLoading: boolean;
  plansLoading: boolean;
  records: SubscriptionListItemView[];
  plans: SubscriptionPlanListItemView[];
  total: number;
  planTotal: number;
  error: string;
  recordsError: string;
  plansError: string;
  lastUpdatedAtMs: number | null;
  activeContext: SubscriptionDataContext | null;
  contextGeneration: number;
  requestGeneration: number;
  recordsGeneration: number | null;
  pendingReconciliations: SubscriptionPendingReconciliation[];
  mutationKeysInFlight: string[];
  reconcilingKey: string;
  reconciliationError: string;
};

export type SubscriptionDataContext = WalletAccountContext & {
  observedNetworkId: string;
  observedNetworkPrefix: number | null;
  identityStatus: string;
};

export type SubscriptionPendingReconciliation = {
  context: SubscriptionDataContext;
  action: SubscriptionMutationActionView;
  subscriptionId: string;
  transactionHash: string;
  finality: SubscriptionActionResponseView["finality"];
  message: string;
  recordedAtMs: number;
};

type SignedSubscriptionInput = SubscriptionDataContext &
  SubscriptionMutationInput;
type CreateSubscriptionInput = SubscriptionDataContext &
  SubscriptionCreateInput;
type CancelSubscriptionInput = SubscriptionDataContext &
  SubscriptionCancelInput;
type ChargeSubscriptionInput = SubscriptionDataContext &
  SubscriptionChargeInput;

const defaultState = (): SubscriptionState => ({
  hydrated: false,
  loading: false,
  recordsLoading: false,
  plansLoading: false,
  records: [],
  plans: [],
  total: 0,
  planTotal: 0,
  error: "",
  recordsError: "",
  plansError: "",
  lastUpdatedAtMs: null,
  activeContext: null,
  contextGeneration: 0,
  requestGeneration: 0,
  recordsGeneration: null,
  pendingReconciliations: [],
  mutationKeysInFlight: [],
  reconcilingKey: "",
  reconciliationError: "",
});

const errorMessage = (error: unknown): string =>
  error instanceof Error ? error.message : String(error ?? "Unknown error");

const normalizeSubscriptionContext = (
  input: SubscriptionDataContext,
): SubscriptionDataContext => {
  const toriiUrl = input.toriiUrl.trim();
  if (!toriiUrl) {
    throw new Error("Torii endpoint is required for subscription data.");
  }
  const networkId = input.networkId.trim();
  if (!networkId) {
    throw new Error("NetworkId is required for subscription data.");
  }
  const chainId = input.chainId.trim();
  if (!chainId) {
    throw new Error("Chain id is required for subscription data.");
  }
  if (
    !Number.isInteger(input.networkPrefix) ||
    input.networkPrefix < 0 ||
    input.networkPrefix > 0xffff
  ) {
    throw new Error("Network prefix is invalid for subscription data.");
  }
  if (
    input.observedNetworkPrefix !== null &&
    (!Number.isInteger(input.observedNetworkPrefix) ||
      input.observedNetworkPrefix < 0 ||
      input.observedNetworkPrefix > 0xffff)
  ) {
    throw new Error(
      "Observed network prefix is invalid for subscription data.",
    );
  }
  return {
    toriiUrl,
    accountId: input.accountId.trim(),
    chainId,
    networkId,
    networkPrefix: input.networkPrefix,
    observedNetworkId: input.observedNetworkId.trim(),
    observedNetworkPrefix: input.observedNetworkPrefix,
    identityStatus: input.identityStatus.trim(),
  };
};

const contextsMatch = (
  left: SubscriptionDataContext | null,
  right: SubscriptionDataContext | null,
) =>
  left?.toriiUrl === right?.toriiUrl &&
  left?.accountId === right?.accountId &&
  left?.chainId === right?.chainId &&
  left?.networkId === right?.networkId &&
  left?.networkPrefix === right?.networkPrefix &&
  left?.observedNetworkId === right?.observedNetworkId &&
  left?.observedNetworkPrefix === right?.observedNetworkPrefix &&
  left?.identityStatus === right?.identityStatus;

const subscriptionMutationKey = (
  context: SubscriptionDataContext,
  subscriptionId: string,
) =>
  JSON.stringify([
    context.toriiUrl,
    context.accountId,
    context.chainId,
    context.networkId,
    context.networkPrefix,
    context.observedNetworkId,
    context.observedNetworkPrefix,
    context.identityStatus,
    subscriptionId,
  ]);

const pendingMutationKey = (pending: SubscriptionPendingReconciliation) =>
  subscriptionMutationKey(pending.context, pending.subscriptionId);

const reconciliationKey = (pending: SubscriptionPendingReconciliation) =>
  JSON.stringify([
    pendingMutationKey(pending),
    pending.action,
    pending.transactionHash,
  ]);

const assertSuccessfulSubscriptionResult = (
  result: SubscriptionActionResponseView,
  expectedSubscriptionId: string,
  expectedAction: SubscriptionMutationActionView,
) => {
  if (result.ok !== true) {
    throw new Error("Subscription response did not confirm success.");
  }
  if (result.action !== expectedAction) {
    throw new Error(
      "Subscription response does not match the requested action.",
    );
  }
  if (result.subscription_id !== expectedSubscriptionId) {
    throw new Error(
      "Subscription response does not match the requested subscription.",
    );
  }
  if (!/^[0-9a-f]{64}$/u.test(result.tx_hash_hex)) {
    throw new Error(
      "Subscription response did not include a valid transaction hash.",
    );
  }
  if (
    result.finality?.status !== "finalized" ||
    result.finality.transactionHash !== result.tx_hash_hex ||
    !Number.isSafeInteger(result.finality.blockHeight) ||
    result.finality.blockHeight < 1 ||
    !/^[0-9a-f]{64}$/u.test(result.finality.blockHash) ||
    !Number.isSafeInteger(result.finality.finalizedBlockHeight) ||
    result.finality.finalizedBlockHeight < result.finality.blockHeight
  ) {
    throw new Error(
      "Subscription response did not prove the transaction in a finalized block.",
    );
  }
  if (
    result.state_status !== "confirmed" &&
    result.state_status !== "advanced" &&
    result.state_status !== "indexing"
  ) {
    throw new Error(
      "Subscription response did not include authoritative state reconciliation.",
    );
  }
  if (
    result.state_status === "indexing" &&
    (typeof result.reconciliation_message !== "string" ||
      !result.reconciliation_message ||
      result.reconciliation_message.trim() !== result.reconciliation_message)
  ) {
    throw new Error(
      "Subscription indexing response did not include reconciliation guidance.",
    );
  }
};

const SUBSCRIPTION_PAGE_SIZE = 100;

const loadSubscriptionPages = async <Item>(
  label: string,
  fetchPage: (params: { limit: number; offset: number }) => Promise<{
    items: Item[];
    total: number;
  }>,
  idOf: (item: Item) => string,
) => {
  const items: Item[] = [];
  const seen = new Set<string>();
  let expectedTotal: number | null = null;
  while (expectedTotal === null || items.length < expectedTotal) {
    const page = await fetchPage({
      limit: SUBSCRIPTION_PAGE_SIZE,
      offset: items.length,
    });
    if (
      !Number.isSafeInteger(page.total) ||
      page.total < 0 ||
      (expectedTotal !== null && page.total !== expectedTotal)
    ) {
      throw new Error(`${label} pagination returned an invalid total.`);
    }
    expectedTotal ??= page.total;
    if (page.items.length === 0 && items.length < expectedTotal) {
      throw new Error(`${label} pagination ended before its declared total.`);
    }
    for (const item of page.items) {
      const id = idOf(item);
      if (seen.has(id)) {
        throw new Error(`${label} pagination returned a duplicate id.`);
      }
      seen.add(id);
      items.push(item);
    }
    if (items.length > expectedTotal) {
      throw new Error(`${label} pagination exceeded its declared total.`);
    }
  }
  return { items, total: expectedTotal };
};

const loadAllSubscriptionRecords = (context: SubscriptionDataContext) =>
  loadSubscriptionPages(
    "Subscription",
    (page) =>
      listSubscriptions({
        toriiUrl: context.toriiUrl,
        ownedBy: context.accountId,
        ...page,
      }),
    (item) => item.subscription_id,
  );

const loadAllSubscriptionPlans = (context: SubscriptionDataContext) =>
  loadSubscriptionPages(
    "Subscription plan",
    (page) => listSubscriptionPlans({ toriiUrl: context.toriiUrl, ...page }),
    (item) => item.plan_id,
  );

type SubscriptionRecordOwnership = {
  store: object;
  contextGeneration: number;
  recordsGeneration: number;
};

const subscriptionRecordOwnership = new WeakMap<
  object,
  SubscriptionRecordOwnership
>();

export const useSubscriptionStore = defineStore("subscriptions", {
  state: defaultState,
  actions: {
    hydrate() {
      if (this.hydrated) return;
      localStorage.removeItem(SUBSCRIPTION_STORAGE_KEY);
      this.hydrated = true;
    },
    activateContext(input: SubscriptionDataContext | null) {
      const context = input ? normalizeSubscriptionContext(input) : null;
      if (contextsMatch(this.activeContext, context)) {
        return;
      }
      this.contextGeneration += 1;
      this.requestGeneration += 1;
      this.activeContext = context;
      this.loading = false;
      this.recordsLoading = false;
      this.plansLoading = false;
      this.records = [];
      this.plans = [];
      this.total = 0;
      this.planTotal = 0;
      this.error = "";
      this.recordsError = "";
      this.plansError = "";
      this.lastUpdatedAtMs = null;
      this.recordsGeneration = null;
      this.reconciliationError = "";
    },
    isCurrentContext(input: SubscriptionDataContext) {
      return contextsMatch(
        this.activeContext,
        normalizeSubscriptionContext(input),
      );
    },
    ownsRecord(
      record: SubscriptionListItemView,
      input: SubscriptionDataContext,
    ): boolean {
      if (!this.isCurrentContext(input) || this.recordsGeneration === null) {
        return false;
      }
      const rawRecord = toRaw(record);
      const ownership = subscriptionRecordOwnership.get(rawRecord);
      return Boolean(
        ownership &&
          ownership.store === toRaw(this) &&
          ownership.contextGeneration === this.contextGeneration &&
          ownership.recordsGeneration === this.recordsGeneration &&
          this.records.some((current) => toRaw(current) === rawRecord),
      );
    },
    assertOwnedRecord(
      record: SubscriptionListItemView,
      input: SignedSubscriptionInput,
    ) {
      if (
        input.subscriptionId !== record.subscription_id ||
        !this.ownsRecord(record, input)
      ) {
        throw new Error(
          "Subscription record does not belong to the active endpoint and account context.",
        );
      }
    },
    pendingForContext(
      input: SubscriptionDataContext,
    ): SubscriptionPendingReconciliation[] {
      const context = normalizeSubscriptionContext(input);
      return this.pendingReconciliations.filter((pending) =>
        contextsMatch(pending.context, context),
      );
    },
    hasPendingForSubscription(
      input: SubscriptionDataContext,
      subscriptionId: string,
    ): boolean {
      const context = normalizeSubscriptionContext(input);
      const key = subscriptionMutationKey(context, subscriptionId);
      return this.pendingReconciliations.some(
        (pending) => pendingMutationKey(pending) === key,
      );
    },
    isReconciling(pending: SubscriptionPendingReconciliation): boolean {
      return this.reconcilingKey === reconciliationKey(pending);
    },
    async refresh(input: SubscriptionDataContext) {
      const context = normalizeSubscriptionContext(input);
      this.activateContext(context);
      const contextGeneration = this.contextGeneration;
      const requestGeneration = this.requestGeneration + 1;
      this.requestGeneration = requestGeneration;
      this.loading = true;
      this.error = "";
      this.recordsLoading = true;
      this.plansLoading = true;
      this.recordsError = "";
      this.plansError = "";
      const ownsRequest = () =>
        this.contextGeneration === contextGeneration &&
        this.requestGeneration === requestGeneration &&
        contextsMatch(this.activeContext, context);
      const updateCombinedState = () => {
        this.loading = this.recordsLoading || this.plansLoading;
        this.error = [this.recordsError, this.plansError]
          .filter(Boolean)
          .join(" ");
        this.lastUpdatedAtMs = Date.now();
      };
      const refreshRecords = async () => {
        try {
          const response = context.accountId
            ? await loadAllSubscriptionRecords(context)
            : { items: [], total: 0 };
          if (!ownsRequest()) return;
          this.records = response.items;
          this.total = response.total;
          this.recordsGeneration = requestGeneration;
          const store = toRaw(this);
          for (const record of response.items) {
            subscriptionRecordOwnership.set(toRaw(record), {
              store,
              contextGeneration,
              recordsGeneration: requestGeneration,
            });
          }
        } catch (error) {
          if (!ownsRequest()) return;
          this.records = [];
          this.total = 0;
          this.recordsGeneration = null;
          this.recordsError = errorMessage(error);
        } finally {
          if (ownsRequest()) {
            this.recordsLoading = false;
            updateCombinedState();
          }
        }
      };
      const refreshPlans = async () => {
        try {
          const response = await loadAllSubscriptionPlans(context);
          if (!ownsRequest()) return;
          this.plans = response.items;
          this.planTotal = response.total;
        } catch (error) {
          if (!ownsRequest()) return;
          this.plans = [];
          this.planTotal = 0;
          this.plansError = errorMessage(error);
        } finally {
          if (ownsRequest()) {
            this.plansLoading = false;
            updateCombinedState();
          }
        }
      };
      await Promise.allSettled([refreshRecords(), refreshPlans()]);
    },
    async performMutation(
      input: SignedSubscriptionInput,
      action: SubscriptionMutationActionView,
      execute: () => Promise<SubscriptionActionResponseView>,
    ) {
      if (!this.isCurrentContext(input)) {
        throw new Error(
          "Subscription action does not match the active endpoint and account context.",
        );
      }
      const context = normalizeSubscriptionContext(input);
      const mutationKey = subscriptionMutationKey(
        context,
        input.subscriptionId,
      );
      if (
        this.pendingReconciliations.some(
          (pending) => pendingMutationKey(pending) === mutationKey,
        )
      ) {
        throw new Error(
          "A finalized transaction for this subscription is still indexing. Reconcile it before submitting another action.",
        );
      }
      if (this.mutationKeysInFlight.includes(mutationKey)) {
        throw new Error(
          "A subscription transaction for this subscription is already in progress.",
        );
      }
      this.mutationKeysInFlight = [...this.mutationKeysInFlight, mutationKey];
      try {
        const result = await execute();
        assertSuccessfulSubscriptionResult(
          result,
          input.subscriptionId,
          action,
        );
        const otherPending = this.pendingReconciliations.filter(
          (pending) => pendingMutationKey(pending) !== mutationKey,
        );
        if (result.state_status === "indexing") {
          otherPending.push({
            context,
            action,
            subscriptionId: input.subscriptionId,
            transactionHash: result.tx_hash_hex,
            finality: result.finality,
            message: result.reconciliation_message!,
            recordedAtMs: Date.now(),
          });
        }
        this.pendingReconciliations = otherPending;
        return result;
      } finally {
        this.mutationKeysInFlight = this.mutationKeysInFlight.filter(
          (current) => current !== mutationKey,
        );
      }
    },
    create(input: CreateSubscriptionInput) {
      return this.performMutation(input, "create", () =>
        createSubscription(input),
      );
    },
    pause(record: SubscriptionListItemView, input: SignedSubscriptionInput) {
      this.assertOwnedRecord(record, input);
      return this.performMutation(input, "pause", () =>
        pauseSubscription(input),
      );
    },
    resume(record: SubscriptionListItemView, input: ChargeSubscriptionInput) {
      this.assertOwnedRecord(record, input);
      return this.performMutation(input, "resume", () =>
        resumeSubscription(input),
      );
    },
    cancel(record: SubscriptionListItemView, input: CancelSubscriptionInput) {
      this.assertOwnedRecord(record, input);
      return this.performMutation(input, "cancel", () =>
        cancelSubscription(input),
      );
    },
    keep(record: SubscriptionListItemView, input: SignedSubscriptionInput) {
      this.assertOwnedRecord(record, input);
      return this.performMutation(input, "keep", () => keepSubscription(input));
    },
    chargeNow(
      record: SubscriptionListItemView,
      input: ChargeSubscriptionInput,
    ) {
      this.assertOwnedRecord(record, input);
      return this.performMutation(input, "charge_now", () =>
        chargeSubscriptionNow(input),
      );
    },
    async reconcilePending(
      pending: SubscriptionPendingReconciliation,
      input: SubscriptionDataContext,
    ) {
      const context = normalizeSubscriptionContext(input);
      if (
        !contextsMatch(this.activeContext, context) ||
        !contextsMatch(pending.context, context)
      ) {
        throw new Error(
          "Subscription reconciliation does not match the active endpoint and account context.",
        );
      }
      const reconcileKey = reconciliationKey(pending);
      const matchesPending = (candidate: SubscriptionPendingReconciliation) =>
        reconciliationKey(candidate) === reconcileKey;
      const current = this.pendingReconciliations.find(matchesPending);
      if (!current) {
        throw new Error(
          "There is no matching finalized subscription transaction to reconcile.",
        );
      }
      if (this.reconcilingKey) {
        throw new Error(
          "A subscription reconciliation read is already in progress.",
        );
      }
      this.reconcilingKey = reconcileKey;
      this.reconciliationError = "";
      try {
        const result = await reconcileSubscriptionMutation({
          toriiUrl: context.toriiUrl,
          chainId: context.chainId,
          networkId: context.networkId,
          networkPrefix: context.networkPrefix,
          accountId: context.accountId,
          subscriptionId: current.subscriptionId,
          action: current.action,
          transactionHash: current.transactionHash,
        });
        assertSuccessfulSubscriptionResult(
          result,
          current.subscriptionId,
          current.action,
        );
        if (result.tx_hash_hex !== current.transactionHash) {
          throw new Error(
            "Subscription reconciliation returned a different finalized transaction.",
          );
        }
        if (result.state_status === "indexing") {
          this.pendingReconciliations = this.pendingReconciliations.map(
            (candidate) =>
              matchesPending(candidate)
                ? { ...candidate, message: result.reconciliation_message! }
                : candidate,
          );
        } else {
          this.pendingReconciliations = this.pendingReconciliations.filter(
            (candidate) => !matchesPending(candidate),
          );
        }
        return result;
      } catch (error) {
        if (contextsMatch(this.activeContext, context)) {
          this.reconciliationError = errorMessage(error);
        }
        throw error;
      } finally {
        if (this.reconcilingKey === reconcileKey) {
          this.reconcilingKey = "";
        }
      }
    },
  },
});
