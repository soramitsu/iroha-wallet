#!/usr/bin/env node

import assert from "node:assert/strict";
import {
  CIVIC_OPERATIONS,
  DEFAULT_TORII_URL,
  normalizeToriiUrl,
} from "./testnet-preflight.mjs";
import { configureCurrentWalletNative } from "../current-wallet-native.mjs";
import {
  assertReferendaActive,
  readCivicSurfaces,
  readRefusal,
} from "./civic-reads.mjs";

const args = process.argv.slice(2);
const requireReferenda = args.length === 1 && args[0] === "--referenda";
const civicOnly =
  requireReferenda || (args.length === 1 && args[0] === "--civic");
if (args.length && !civicOnly) {
  throw new Error(
    "Usage: node scripts/e2e/taira-api-smoke.mjs [--civic|--referenda]",
  );
}
configureCurrentWalletNative();
const {
  AccountAddress,
  LocalSigningContext,
  NetworkId,
  ToriiClient,
  ToriiHttpError,
  discoverNetworkIdentity,
} = await import("@iroha/iroha-js");
const { buildCanonicalRequestHeaders } = await import(
  "@iroha/iroha-js/canonical-request"
);

const TAIRA_NETWORK_PREFIX = 369;
const GOVERNANCE_ABI_VERSION = 1;
const DATA_MODEL_VERSION = 5;

const REQUIRED_OPERATIONS = [
  ...CIVIC_OPERATIONS,
  "GET /v1/sccp/capabilities",
  "GET /v1/sccp/registry",
  "GET /v1/sccp/messages/recent",
  "GET /v1/kaigi/calls/{call_id}",
  "GET /v1/kaigi/calls/{call_id}/signals",
  "GET /v1/soracloud/hf/lease/status",
  "POST /v1/soracloud/hf/lease/join",
  "GET /v1/subscriptions",
  "GET /v1/subscriptions/plans",
  "GET /v1/subscriptions/{id}",
  "POST /v1/subscriptions",
  "POST /v1/subscriptions/{id}/pause",
  "POST /v1/subscriptions/{id}/resume",
  "POST /v1/subscriptions/{id}/cancel",
  "POST /v1/subscriptions/{id}/keep",
  "POST /v1/subscriptions/{id}/charge-now",
  "GET /v1/vpn/profile",
  "POST /v1/vpn/quotes",
  "POST /v1/vpn/sessions",
  "GET /v1/vpn/sessions/{id}",
  "GET /v1/vpn/receipts",
  "POST /v1/vpn/receipts",
  "POST /v1/connect/session",
  "POST /v1/fees/quote",
  "POST /v1/pipeline/transactions",
  "GET /v1/pipeline/transactions/status",
  "GET /v1/explorer/transactions/{id}",
  "GET /v1/explorer/blocks/{id}",
  "GET /v1/explorer/metrics",
];

const toriiUrl = normalizeToriiUrl(
  process.env.E2E_TORII_URL ?? DEFAULT_TORII_URL,
);
const requireOperatorCredential = (name) => {
  const value = String(process.env[name] ?? "").trim();
  if (!value) {
    throw new Error(
      `Current Torii governance reads require canonical authentication. Set ${name} for this read-only operator gate.`,
    );
  }
  return value;
};

const operatorAccountId = requireOperatorCredential("E2E_ACCOUNT_ID");
AccountAddress.parseEncoded(operatorAccountId, TAIRA_NETWORK_PREFIX);
const operatorPrivateKeyHex = requireOperatorCredential("E2E_PRIVATE_KEY_HEX");
if (!/^(?:[0-9a-fA-F]{2})+$/u.test(operatorPrivateKeyHex)) {
  throw new Error(
    "E2E_PRIVATE_KEY_HEX must be non-empty, even-length hexadecimal.",
  );
}
const identity = await discoverNetworkIdentity(new ToriiClient(toriiUrl), {
  signal: AbortSignal.timeout(15_000),
});
const expectedNetworkId = identity.networkId;
assert.equal(identity.networkPrefix, TAIRA_NETWORK_PREFIX);
if (process.env.E2E_NETWORK_ID)
  assert.equal(
    expectedNetworkId.literal,
    NetworkId.parse(process.env.E2E_NETWORK_ID).literal,
  );

const operatorPrivateKey = Buffer.from(operatorPrivateKeyHex, "hex");

const fetchJson = async (path, init = {}) => {
  const response = await fetch(`${toriiUrl}${path}`, {
    method: "GET",
    ...init,
    headers: { accept: "application/json", ...init.headers },
    signal: AbortSignal.timeout(15_000),
  });
  if (!response.ok) {
    throw readRefusal(
      path,
      response.status,
      await response.text().catch(() => ""),
    );
  }
  const contentType = response.headers.get("content-type") ?? "";
  if (!contentType.toLowerCase().includes("json")) {
    throw new Error(`GET ${path} did not return JSON.`);
  }
  return response.json();
};

const normalizeOperation = (method, path) =>
  `${method.toUpperCase()} ${path.replace(/\{[^}]+\}/gu, "{id}")}`;

const operationsFromOpenApi = (openApi) => {
  assert.ok(openApi && typeof openApi === "object" && !Array.isArray(openApi));
  assert.ok(
    openApi.paths &&
      typeof openApi.paths === "object" &&
      !Array.isArray(openApi.paths),
    "OpenAPI must expose a paths object.",
  );
  const operations = new Set();
  for (const [path, item] of Object.entries(openApi.paths)) {
    if (!item || typeof item !== "object" || Array.isArray(item)) continue;
    for (const method of ["get", "post", "put", "patch", "delete"]) {
      if (item[method] && typeof item[method] === "object") {
        operations.add(normalizeOperation(method, path));
      }
    }
  }
  return operations;
};

const governanceHeaders = buildCanonicalRequestHeaders({
  accountId: operatorAccountId,
  networkId: expectedNetworkId,
  method: "GET",
  path: new URL("/v1/gov/capabilities", toriiUrl).pathname,
  privateKey: operatorPrivateKey,
  includePublicKeyHeader: true,
});

const [openApi, governance] = await Promise.all([
  fetchJson("/openapi.json"),
  fetchJson("/v1/gov/capabilities", {
    method: "GET",
    headers: governanceHeaders,
    redirect: "error",
  }),
]);

const operations = operationsFromOpenApi(openApi);
const required = civicOnly ? CIVIC_OPERATIONS : REQUIRED_OPERATIONS;
const missingOperations = required.filter(
  (operation) =>
    !operations.has(normalizeOperation(...operation.split(" ", 2))),
);
assert.deepEqual(
  missingOperations,
  [],
  `OpenAPI is missing current wallet operations: ${missingOperations.join(", ")}`,
);

assert.equal(governance.schema, "iroha.governance.capabilities.v1");
assert.equal(governance.version, 1);
assert.equal(
  NetworkId.parse(governance.network_id).literal,
  expectedNetworkId.literal,
);
assert.equal(Number(governance.network_prefix), TAIRA_NETWORK_PREFIX);
assert.equal(Number(governance.abi_version), GOVERNANCE_ABI_VERSION);
assert.equal(Number(governance.data_model_version), DATA_MODEL_VERSION);
assert.deepEqual(
  Object.keys(governance).sort(),
  [
    "abi_version",
    "bond_escrow_account",
    "citizenship_asset_id",
    "citizenship_bond_amount",
    "citizenship_escrow_account",
    "current_height",
    "data_model_version",
    "invitation_phase_blocks",
    "min_bond_amount",
    "min_enactment_delay",
    "network_id",
    "network_prefix",
    "proposal_backed_referendum_ballots_supported",
    "schema",
    "standalone_plain_ballots_supported",
    "standalone_zk_ballots_supported",
    "supported_proposal_kinds",
    "supported_routes",
    "target_body_sizes",
    "version",
    "voting_asset_id",
  ].sort(),
);
assert.equal(governance.proposal_backed_referendum_ballots_supported, false);
assert.equal(governance.standalone_zk_ballots_supported, false);

const client = new ToriiClient(toriiUrl, {
  localSigningContext: new LocalSigningContext(
    expectedNetworkId,
    TAIRA_NETWORK_PREFIX,
  ),
  canonicalRequestAuth: {
    accountId: operatorAccountId,
    privateKey: operatorPrivateKey,
  },
});
// Signed governance reads answer for the operator account and change nothing.
const { release, referenda, docket } = await readCivicSurfaces(
  client,
  {
    canonicalAuth: {
      accountId: operatorAccountId,
      privateKey: operatorPrivateKey,
    },
    signal: AbortSignal.timeout(15_000),
  },
  ToriiHttpError,
);

const civicSummary = [
  `NetworkId: ${expectedNetworkId.literal}.`,
  `Governance: ABI ${GOVERNANCE_ABI_VERSION}, data model ${DATA_MODEL_VERSION}.`,
  `Citizen: ${release.is_citizen ? "yes" : "no"}. New questions: ${referenda.creation.refusal ?? "available"}. Court docket: ${docket ? "readable" : "not a court member"}.`,
];
if (requireReferenda) {
  assertReferendaActive(governance, referenda.creation);
  civicSummary.push(
    `Citizen referenda are active. The voting asset is ${governance.voting_asset_id} and the ballot escrow is ${governance.bond_escrow_account}.`,
  );
}

if (civicOnly) {
  console.log(
    [
      `Current TAIRA API verified for Parliament and Courts at ${toriiUrl}.`,
      ...civicSummary,
    ].join("\n"),
  );
} else {
  // SCCP is explicitly public: the typed SDK omits configured credentials.
  const sccpSignal = AbortSignal.timeout(15_000);
  const sccpCapabilities = await client.getSccpCapabilitiesV1({
    signal: sccpSignal,
  });
  assert.equal(
    sccpCapabilities.network_id,
    Buffer.from(expectedNetworkId.toBytes()).toString("hex").toUpperCase(),
  );
  const [sccpRegistry, sccpMessages] = await Promise.all([
    client.getSccpRegistryV1({ signal: sccpSignal }),
    client.listSccpRecentMessagesV1({ limit: 10, signal: sccpSignal }),
  ]);
  // Offline originals require exact caller-owned selectors. The local HTTPS
  // Electron smoke exercises all five; this gate never probes arbitrary records.
  const [vpnProfile, explorerMetrics] = await Promise.all([
    client.getVpnProfile(),
    client.getExplorerMetrics(),
  ]);

  assert.ok(vpnProfile, "The current VPN profile must be available.");
  assert.ok(
    explorerMetrics,
    "Explorer metrics are unavailable. The full gate requires CanReadAllLedgerData. Use verify:live:taira:civic for a registered wallet.",
  );

  console.log(
    [
      `Current TAIRA API verified at ${toriiUrl}.`,
      ...civicSummary,
      `VPN profile: ${vpnProfile.available ? "available" : "disabled"}.`,
      `SCCP: ${sccpRegistry.length} route(s), ${sccpMessages.messages.length} recent message(s).`,
    ].join("\n"),
  );
}
