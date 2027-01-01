/**
 * A sample `window.iroha` for looking at the wallet UI in a browser. All data is
 * made up, no request leaves the page, and every write is refused.
 * Open with `?empty` for first run, or `?theme=light` / `?theme=dark`.
 */
import type { AppearancePreference, AppearanceState } from "@/types/appearance";
import type { AccountActivityItem } from "@/types/activity";
import type {
  EndpointFeature,
  EndpointFeatureMap,
} from "@/types/endpointInspection";
import type {
  IrohaBridge,
  NexusLifecycleLaneView,
  PublicLaneValidatorRecordView,
} from "@/types/iroha";
import { ACCOUNT_ID, PUBLIC_KEY } from "../tests/helpers/singleAccountBridge";
import { TEST_TAIRA_NETWORK_ID } from "../tests/helpers/networkIdentityFixture";
import {
  citizenship,
  governanceCapabilities,
  referendum,
  XOR,
  clock,
} from "../tests/helpers/civicFixtures";

const query = new URLSearchParams(location.search);
const now = Date.now();
const minute = 60_000;
const hour = 60 * minute;
const day = 24 * hour;

const peers = ["Hana", "Kumo", "Sora", "Ren", "Yui"].map(
  (_, index) => `${ACCOUNT_ID.slice(0, 40)}${index}${ACCOUNT_ID.slice(41)}`,
);

const movement = (
  index: number,
  direction: "incoming" | "outgoing",
  amount: string,
  age: number,
  ok = true,
): AccountActivityItem => ({
  block_height: 22_560 - index * 37,
  block_index: 0,
  movement_index: 0,
  id: `sample-${index}`,
  source: "ledger",
  type: "transfer",
  timestamp_ms: now - age,
  status: ok ? "Settled" : "Rejected",
  result_ok: ok,
  direction,
  account_id: ACCOUNT_ID,
  counterparty_account_id: peers[index % peers.length],
  asset_id: XOR,
  asset_definition_id: XOR,
  amount,
  tx_hash: String(index).padStart(64, "a"),
});

const activity = [
  movement(0, "incoming", "1250", 12 * minute),
  movement(1, "outgoing", "84.5", 3 * hour),
  movement(2, "outgoing", "12.0075", 9 * hour),
  movement(3, "incoming", "400", 1 * day),
  movement(4, "outgoing", "2000", 2 * day, false),
  movement(5, "incoming", "31.25", 3 * day),
  movement(6, "outgoing", "9.99", 4 * day),
];

const featureNames: EndpointFeature[] = [
  "accountRegistration",
  "assetTransfers",
  "kaigiMeetings",
  "governanceWrites",
  "courtWrites",
  "stakingWrites",
  "subscriptionWrites",
  "soraCloudLeases",
  "vpnSessions",
  "irohaConnectSessions",
];
const features = Object.fromEntries(
  featureNames.map((name) => [
    name,
    {
      supported: true,
      source: "openapi",
      requiredOperations: [],
      missingOperations: [],
    },
  ]),
) as unknown as EndpointFeatureMap;

const lane = (id: number, alias: string): NexusLifecycleLaneView => ({
  id,
  shard_id: null,
  dataspace_id: "0",
  alias,
  description: null,
  visibility: "public",
  lane_type: null,
  governance: null,
  settlement: null,
  storage: "full_replica",
  proof_scheme: "sorafs_por_blake3",
  manifest_policy: "strict",
  confidential_compute: null,
  scheduler: null,
  settlement_buffer: null,
  metadata: {},
});

const validators: PublicLaneValidatorRecordView[] = peers.map(
  (validator, index) => ({
    lane_id: 0,
    validator,
    peer_id: `ea0130${String(index).repeat(90)}`,
    stake_account: validator,
    total_stake: String(4_800_000 - index * 640_000),
    self_stake: String(1_000_000 - index * 90_000),
    status: { type: "Active" },
    activation_height: 100,
    deactivation_height: null,
    election_exit_height: null,
    authority_source: "staking",
    metadata: {},
  }),
);

let preference: AppearancePreference =
  (query.get("theme") as AppearancePreference | null) ?? "dark";
const appearance = (): AppearanceState => ({
  preference,
  effective:
    preference === "system"
      ? matchMedia("(prefers-color-scheme: light)").matches
        ? "light"
        : "dark"
      : preference,
});
const appearanceListeners = new Set<(state: AppearanceState) => void>();

const sample: Partial<IrohaBridge> = {
  getAppearance: async () => appearance(),
  setAppearance: async (next) => {
    preference = next;
    appearanceListeners.forEach((listener) => listener(appearance()));
    return appearance();
  },
  appearanceReady: async () => ({ ready: true, state: appearance() }),
  onAppearanceChanged: (listener) => {
    appearanceListeners.add(listener);
    return () => appearanceListeners.delete(listener);
  },
  deriveAccountAddress: () => ({
    accountId: ACCOUNT_ID,
    publicKeyHex: PUBLIC_KEY,
    signingAlgorithm: "ed25519",
  }),
  normalizeAccountId: ({ accountId }) => accountId,
  isSecureVaultAvailable: async () => true,
  listAccountSecretFlags: async ({ accountIds }) =>
    Object.fromEntries(accountIds.map((id) => [id, true])),
  getWalletSigningAlgorithms: async () => [
    { id: "ed25519", label: "Ed25519", isDefault: true },
  ],
  copyTextToClipboard: ({ text }) => navigator.clipboard.writeText(text),
  setIrohaConnectContext: () => undefined,
  resetIrohaConnectBoundary: () => undefined,
  takePendingIrohaConnectDeepLink: async () => null,
  cancelStaking: () => undefined,
  cancelAssetTransfer: () => undefined,
  cancelCivicAction: () => undefined,
  cancelBackupOperation: () => undefined,
  ping: async () => null,
  inspectEndpoint: async (input) => {
    const identity = {
      networkId: TEST_TAIRA_NETWORK_ID,
      networkPrefix: input.networkPrefix,
      chainId: input.chainId,
    };
    return {
      schema: "iroha.wallet.endpoint-inspection.v1",
      toriiUrl: input.toriiUrl,
      expected: identity,
      observed: identity,
      identityStatus: "matched",
      accessMode: "read-write",
      checkedAtMs: now,
      evidence: [],
      features,
      diagnostic: { code: "endpoint_identity_matched", message: "" },
    };
  },
  fetchAccountAssets: async () => ({
    items: [
      {
        account_id: ACCOUNT_ID,
        asset: XOR,
        scope: "global",
        quantity: "12480.5075",
        asset_alias: "xor#sora",
        asset_name: "XOR",
      },
      {
        account_id: ACCOUNT_ID,
        asset: "4cuvDVPuLBKJyN6dPbRQhmLh68sU",
        scope: "global",
        quantity: "830.25",
      },
    ],
    nextCursor: null,
  }),
  fetchAccountActivity: async () => ({ items: activity, nextCursor: null }),
  getAccountTransactionDetail: async ({ hash }) => ({
    hash,
    authority: ACCOUNT_ID,
    createdAt: new Date(now - hour).toISOString(),
    blockHeight: 22_560,
    blockHash: "b".repeat(64),
    status: "Settled",
    rejectionReason: null,
    fee: null,
  }),
  getPendingAssetTransfer: async () => null,
  getPendingCivicAction: async () => null,
  getGovernanceCapabilities: async () =>
    governanceCapabilities(TEST_TAIRA_NETWORK_ID, 369),
  getCitizenshipRelease: async () => citizenship(ACCOUNT_ID),
  listReferenda: async () => ({
    version: 1,
    clock,
    referenda: [
      referendum(),
      referendum({
        referendum_id: "bridge-2026",
        proposal: {
          proposer: "proposer-account",
          title: "Fund the river bridge",
          question: "Should the treasury fund a second river crossing?",
          details_digest: null,
          created_at_height: "22400",
        },
      }),
    ],
    next_cursor: null,
  }),
  listParliamentAttempts: async () =>
    ({ version: 1, clock, attempts: [], next_cursor: null }) as never,
  listEscrows: async () =>
    ({ version: 1, clock, escrows: [], next_cursor: null }) as never,
  listCourtDisputes: async () => null,
  getNexusLifecycle: async () => ({
    version: 1,
    lane_count: 1,
    lanes: [lane(0, "nexus")],
    catalog_hash: "c".repeat(64),
    incarnations: [],
    incarnation_root: "d".repeat(64),
    runtime_catalog_hash: null,
  }),
  getNexusPublicLaneValidators: async () => ({
    lane_id: 0,
    total: validators.length,
    items: validators,
  }),
  getNexusPublicLaneStake: async () => ({
    lane_id: 0,
    total: 1,
    items: [
      {
        lane_id: 0,
        validator: validators[0].validator,
        staker: ACCOUNT_ID,
        bonded: "3200",
        lots: [{ liability_start_height: 100, amount: "3200" }],
        metadata: {},
        pending_unbonds: [],
      },
    ],
  }),
  getNexusPublicLaneRewards: async () => ({ lane_id: 0, total: 0, items: [] }),
  getExplorerAccountQr: async () => ({
    canonicalId: ACCOUNT_ID,
    literal: ACCOUNT_ID,
    networkPrefix: 369,
    errorCorrection: "M",
    modules: 21,
    qrVersion: 1,
    svg: sampleQrSvg(),
  }),
  // As long as a real request, but no wallet can read it.
  encodePaymentRequest: () => "0123456789".repeat(40),
  decodePaymentRequest: () => ({
    accountId: ACCOUNT_ID,
    assetDefinitionId: XOR,
    amount: "150.5",
    note: "Tea",
  }),
  getNetworkStats: async () => ({
    collectedAtMs: now,
    xorAssetDefinitionId: XOR,
    explorer: {
      peers: 21,
      domains: 14,
      accounts: 48_213,
      assets: 312,
      transactionsAccepted: 9_481_220,
      transactionsRejected: 18_411,
      blockHeight: 22_560,
      blockCreatedAt: new Date(now - 4_000).toISOString(),
      finalizedBlockHeight: 22_559,
      averageCommitTimeMs: 410,
      averageBlockTimeMs: 1_020,
    },
    supply: null,
    econometrics: null,
    runtime: {
      queueSize: null,
      queueCapacity: null,
      commitTimeMs: 410,
      effectiveBlockTimeMs: 1_020,
      txQueueSaturated: null,
      highestQcHeight: null,
      lockedQcHeight: null,
      currentBlockHeight: 22_560,
      finalizedBlockHeight: 22_559,
      finalizationLag: 1,
    },
    governance: { laneCount: 1, dataspaceCount: 1, validatorCount: 5 },
    warnings: [],
    partial: true,
    accountNotOnLedger: false,
  }),
  listSubscriptionPlans: async () => ({ items: [], nextCursor: null }),
  listSubscriptions: async () => ({ items: [], nextCursor: null }),
  listVpnReceipts: async () => [],
};

/** A made-up module pattern: it looks like a QR code and encodes nothing. */
function sampleQrSvg(): string {
  const size = 29;
  const finder = (x: number, y: number) =>
    (x < 7 && y < 7) || (x >= size - 7 && y < 7) || (x < 7 && y >= size - 7);
  let path = "";
  for (let y = 0; y < size; y += 1)
    for (let x = 0; x < size; x += 1) {
      const lx = x >= size - 7 ? x - (size - 7) : x;
      const ly = y >= size - 7 ? y - (size - 7) : y;
      const on = finder(x, y)
        ? lx === 0 ||
          lx === 6 ||
          ly === 0 ||
          ly === 6 ||
          (lx > 1 && lx < 5 && ly > 1 && ly < 5)
        : (x * 7 + y * 13 + x * y) % 5 < 2;
      if (on) path += `M${x} ${y}h1v1h-1z`;
    }
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${size} ${size}"><path d="${path}"/></svg>`;
}

window.iroha = new Proxy(sample, {
  get(target, property) {
    const value = Reflect.get(target, property);
    if (value !== undefined || typeof property === "symbol") return value;
    return async () => {
      throw new Error(`${property} is not part of the UI preview.`);
    };
  },
}) as IrohaBridge;

const SESSION_KEY = "iroha-demo:session:v1";
if (query.has("empty")) {
  localStorage.removeItem(SESSION_KEY);
} else {
  localStorage.setItem(
    SESSION_KEY,
    JSON.stringify({
      schema: "iroha-demo-session/v1",
      connection: {
        toriiUrl: "https://taira.sora.org",
        chainId: "fc56984b-2be7-431d-840e-21514d1883f0",
        networkId: TEST_TAIRA_NETWORK_ID,
        assetDefinitionId: XOR,
        networkPrefix: 369,
      },
      authority: {
        accountId: "",
        signingAlgorithm: "ed25519",
        hasStoredSecret: false,
      },
      accounts: [
        {
          displayName: "Hana",
          domain: "default",
          accountId: ACCOUNT_ID,
          publicKeyHex: PUBLIC_KEY,
          signingAlgorithm: "ed25519",
          hasStoredSecret: true,
          localOnly: false,
        },
      ],
      activeAccountId: ACCOUNT_ID,
    }),
  );
}
