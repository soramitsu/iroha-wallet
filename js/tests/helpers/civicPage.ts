import { DOMWrapper, flushPromises, mount } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import type { Component } from "vue";
import { createMemoryHistory, createRouter } from "vue-router";
import { useEndpointStore } from "../../src/stores/endpoint";
import { useSessionStore } from "../../src/stores/session";
import type {
  EndpointFeature,
  EndpointInspection,
} from "../../src/types/endpointInspection";
import type { CivicAction } from "../../src/types/parliament";
import type { TransactionReviewContext } from "../../src/types/transactionReview";
import { XOR } from "./civicFixtures";
import { ACCOUNT_ID, PUBLIC_KEY } from "./singleAccountBridge";

export const TORII_URL = "https://torii.example";
export const CHAIN_ID = "fc56984b-2be7-431d-840e-21514d1883f0";
export const NETWORK_ID =
  "hash:2536F596F1F9A74B94A73CF5E35943C2EEF76B27B00DC8CFE1D39C8E16EC31AD#FFFA";
export const SECOND_NETWORK_ID =
  "hash:59121A39E8EADD78D47F29F8E0DC978971ADA23E08D595D5AE24933768B5EAF1#7396";
export const NETWORK_PREFIX = 369;

export const readContext = {
  toriiUrl: TORII_URL,
  networkId: NETWORK_ID,
  networkPrefix: NETWORK_PREFIX,
  accountId: ACCOUNT_ID,
};
export const reviewContext: TransactionReviewContext = {
  ...readContext,
  chainId: CHAIN_ID,
};

export const holdings = (quantity: string) => ({
  items: [
    {
      account_id: ACCOUNT_ID,
      asset: XOR,
      scope: "global",
      quantity,
    },
  ],
  nextCursor: null,
});

export const inspection = (
  supported: readonly EndpointFeature[],
  accessMode: EndpointInspection["accessMode"] = "read-write",
): EndpointInspection =>
  ({
    schema: "iroha.wallet.endpoint-inspection.v1",
    toriiUrl: TORII_URL,
    expected: { networkId: NETWORK_ID, networkPrefix: NETWORK_PREFIX },
    observed: { networkId: NETWORK_ID, networkPrefix: NETWORK_PREFIX },
    identityStatus: accessMode === "read-write" ? "matched" : "mismatched",
    accessMode,
    checkedAtMs: 1,
    evidence: [],
    features: Object.fromEntries(
      supported.map((feature) => [
        feature,
        {
          supported: true,
          source: "openapi",
          requiredOperations: [],
          missingOperations: [],
        },
      ]),
    ),
    diagnostic: {
      code:
        accessMode === "read-write"
          ? "endpoint_identity_matched"
          : "endpoint_identity_mismatch",
      message:
        accessMode === "read-write" ? "" : "This is a different network.",
    },
  }) as unknown as EndpointInspection;

export const account = {
  displayName: "Alice",
  domain: "default",
  accountId: ACCOUNT_ID,
  publicKeyHex: PUBLIC_KEY,
  signingAlgorithm: "ed25519",
  hasStoredSecret: true,
  localOnly: false,
};

export const mountCivicPage = async (
  page: Component,
  options: {
    activeAccount?: typeof account | null;
    endpoint: EndpointInspection;
  },
) => {
  const active =
    options.activeAccount === undefined ? account : options.activeAccount;
  const pinia = createPinia();
  setActivePinia(pinia);
  const session = useSessionStore();
  session.$patch({
    connection: {
      toriiUrl: TORII_URL,
      chainId: CHAIN_ID,
      networkId: NETWORK_ID,
      assetDefinitionId: XOR,
      networkPrefix: NETWORK_PREFIX,
    },
    accounts: active ? [active] : [],
    activeAccountId: active?.accountId ?? null,
  });
  useEndpointStore().adoptInspection(options.endpoint);
  // The pages link to other views; the router only has to resolve them.
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: "/:view(.*)", component: { template: "<i />" } }],
  });
  const wrapper = mount(page, {
    attachTo: document.body,
    global: { plugins: [pinia, router] },
  });
  await flushPromises();
  return { wrapper, session };
};

/** Dialogs are teleported, so page tests look at the whole document. */
export const screen = () => new DOMWrapper(document.body);
export const press = async (testId: string) => {
  await screen().get(`[data-testid="${testId}"]`).trigger("click");
  await flushPromises();
};
export const dialogText = () =>
  screen().get('[data-testid="civic-action-dialog"]').text();

export const preparedReview = (
  input: TransactionReviewContext & { action: CivicAction },
  createdId: string | null = null,
) => {
  const { action, ...context } = input;
  return {
    action,
    createdId,
    reviewToken: "review-1",
    context,
    feeLines: [
      {
        kind: "nexus" as const,
        assetDefinitionId: XOR,
        maximumAmount: "0.02",
      },
    ],
    maximumDebits: [{ assetDefinitionId: XOR, maximumAmount: "150.02" }],
    observation: { ledgerTimeMs: 1, nextBlockHeight: 2, routeDataspaceId: 0 },
    reviewExpiresAtMs: Date.now() + 60_000,
  };
};

export const finalized = () => ({
  kind: "finalized" as const,
  result: {
    hash: "ab".repeat(32),
    finality: {
      status: "finalized" as const,
      transactionHash: "ab".repeat(32),
      blockHeight: 22600,
      blockHash: "cd".repeat(32),
      finalizedBlockHeight: 22601,
    },
  },
});
